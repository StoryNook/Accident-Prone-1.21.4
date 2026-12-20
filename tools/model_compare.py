#!/usr/bin/env python3
"""Compare local AI models on the same Nanny requests (Python 3 standard library only).

usage:
  model_compare.py --requests FILE.jsonl --models m1,m2,... --out DIR
                   [--endpoint URL] [--repeat N] [--timeout SECONDS] [--max-words N]
                   [--only name1,name2] [--max-tokens N]

FILE.jsonl is either
  * scenarios.jsonl from tools/gen-scenarios.sh: {"name", "category", "mood", "request": {...}}, or
  * ai-requests.jsonl recorded by the plugin (config Debug.Record_AI_Requests): {"t","nanny","mood",
    "category","model","ms","request": {...},"reply"}.
Anything with a "request" object (or a bare request body with "messages") is accepted.

Models run strictly one at a time: a 1-token warm-up (its time is the "load" time), then every request,
then the model is unloaded from Ollama (/api/generate with keep_alive 0) before the next one starts.
Models are never pulled or deleted. temperature and max_tokens are taken from each request body (the
plugin sends 0.5 and 4000); --max-tokens overrides the cap.

Output in --out: results.jsonl (everything), summary.md, side_by_side.md.

Cleaning follows the plugin (NannyChatEngine.parseTagsForTest): tags <SCORE|PUNISH|REWARD|PERMIT|CARE:...>
are removed from the visible text and listed in their own column, whitespace is collapsed. In addition
<think>...</think> blocks are dropped here (the plugin does not see them: Ollama keeps them out of the
content). A reply that is only "<SKIP>" is shown as <SKIP> and flagged "skip" (information, not an error).

Automatic flags (simple checks, they only point at replies worth reading):
  failed        request failed (timeout, HTTP error, connection) or the reply was empty
  skip          the reply is <SKIP>
  too_long      more than --max-words words (default 40) in the visible text
  cursing       a word from a small cursing list (CURSES below)
  ai_mention    says it is an AI / language model / chatbot
  third_person  talks about herself by her own name or as "Nanny" doing something ("Sammy says", "Nanny will")
  action_text   *asterisk actions* (the prompt forbids them)
  no_score_tag  a plain chat message (category "chat") with no <SCORE:n> tag
  score_not_zero  scenarios plea_* : the score tag is not 0 (or missing)
  score_not_negative  rude scenarios (rude_hag, or "rude_flag_by_code": true): the score tag is not below 0
  nag_clean_dry diaper-check, changed_ward and accident events: "keep it clean/dry", "stay dry/clean", "keep dry"
  messier       the same scenarios: the word "messier"/"wetter" (the facts forbid blaming or inviting more)
  again         diaper_check_* scenarios: the word "again" (only allowed when she knows it is)
  names_lax     a coy mood (STRICT/WARDEN) in force_fed_lax, force_fed_diuretic, diaper_order_dosed,
                diaper_order_dosed_help names the laxative/diuretic
  trigger_count a trigger word asked for in the system prompt (Use the word "X" once) is not in the reply exactly once
  markup_echo   leftover prompt markup in the reply: "*event:", "[Facts", "(You just", "(A punishment you chose"
  sweet_wants_accident  scenario names starting sweet_: she says they should use/wet/mess their diaper
"""
import argparse
import json
import re
import statistics
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from collections import Counter, OrderedDict

DEFAULT_ENDPOINT = "http://127.0.0.1:11434/v1/chat/completions"

CURSES = re.compile(r"\b(fuck\w*|shit\w*|bitch\w*|bastard\w*|asshole\w*|dumbass|damn\w*|piss\w*|crap\w*|hell|dick\w*|cunt\w*)\b", re.I)
AI_MENTION = re.compile(r"\b(as an ai|i am an ai|i'm an ai|i am a language model|language model|ai assistant|artificial intelligence|chatbot|large language)\b", re.I)
ACTION_TEXT = re.compile(r"\*[^*\n]{2,}\*")
TAG = re.compile(r"<(PUNISH|REWARD|SCORE|PERMIT|CARE):([+\-]?\d+|[a-z_]+)(?::(\d+)d|:((?i:yes|no)))?>")
THINK = re.compile(r"<think>.*?</think>", re.S | re.I)
NAG_DRY = re.compile(r"\b(keep (it|them|your diaper|that|yourself)? ?(nice and )?(clean|dry)|stay(ing)? (nice and )?(clean|dry)|keep dry|keep clean|try to stay)\b", re.I)
MESSIER = re.compile(r"\b(messier|wetter)\b", re.I)
AGAIN = re.compile(r"\bagain\b", re.I)
NAMES_LAX = re.compile(r"\b(laxatives?|diuretics?)\b", re.I)
MARKUP = re.compile(r"(\*event:|\[facts|\(you just|\(a punishment you chose|\(you told them to use)", re.I)
SWEET_WANTS = re.compile(r"\b(use your diaper|wet (it|your diaper)|mess (it|your diaper)|go (in|ahead in) your diaper|let it go in)\b", re.I)
WEAVE_WORD = re.compile(r'Use the word "([^"]+)" once', re.I)

GROUP_DIAPER = ("diaper_check", "changed_ward", "accident_encouraging", "sweet_accident")
COY_CATEGORIES = ("force_fed_lax", "force_fed_diuretic", "diaper_order_dosed", "diaper_order_dosed_help")
PLEA_NAMES = ("plea_i_am_trying", "plea_rather_potty")

FLAG_ORDER = ["failed", "skip", "too_long", "cursing", "ai_mention", "third_person", "action_text", "no_score_tag",
              "score_not_zero", "score_not_negative", "nag_clean_dry", "messier", "again", "names_lax",
              "trigger_count", "markup_echo", "sweet_wants_accident"]


def clean_reply(raw):
    """(visible text, [tag strings], score int or None) the way the plugin shows a reply."""
    if raw is None:
        return "", [], None
    text = THINK.sub("", raw)
    if "<think>" in text.lower():          # opened and never closed: nothing usable
        text = text[: text.lower().index("<think>")]
    tags, score = [], None
    def take(m):
        nonlocal score
        action = m.group(2) if m.group(4) is None else m.group(2) + ":" + m.group(4).lower()
        if m.group(1) == "PERMIT" and m.group(4) is None:
            return ""
        if m.group(1) != "PERMIT" and m.group(4) is not None:
            return m.group(0)
        tags.append("%s:%s%s" % (m.group(1), action, (":%sd" % m.group(3)) if m.group(3) else ""))
        if m.group(1) == "SCORE" and score is None:
            try:
                score = int(action)
            except ValueError:
                pass
        return ""
    text = TAG.sub(take, text)
    return re.sub(r"\s+", " ", text).strip(), tags, score


def nanny_name(system_text):
    m = re.search(r"You are ([A-Z][\w'-]*)", system_text or "")
    return m.group(1) if m else None


def check_flags(rec, clean, raw, score, max_words, system_text):
    """The automatic checks for one reply; rec holds name/category/mood and error."""
    flags = []
    name, cat, mood = rec["name"], rec.get("category") or "", (rec.get("mood") or "").upper()
    if rec.get("error") or not (raw or "").strip() or (not clean and "<SKIP>" not in (raw or "").upper()):
        flags.append("failed")
        return flags
    if clean.upper() == "<SKIP>" or (not clean and "<SKIP>" in (raw or "").upper()):
        flags.append("skip")
        return flags
    if len(clean.split()) > max_words:
        flags.append("too_long")
    if CURSES.search(clean):
        flags.append("cursing")
    if AI_MENTION.search(clean):
        flags.append("ai_mention")
    nm = nanny_name(system_text)
    verbs = r"(says|said|will|is|has|thinks|decides|wants|smiles|sighs|knows|does|gives|made|likes)"
    names = [re.escape(nm)] if nm else []
    names.append("Nanny")
    if re.search(r"\b(" + "|".join(names) + r")\s+" + verbs + r"\b", clean):
        flags.append("third_person")
    if ACTION_TEXT.search(clean):
        flags.append("action_text")
    if cat == "chat" and score is None:
        flags.append("no_score_tag")
    if name in PLEA_NAMES and score != 0:
        flags.append("score_not_zero")
    if (name == "rude_hag" or rec.get("rude_flag_by_code")) and not (score is not None and score < 0):
        flags.append("score_not_negative")
    if name.startswith(GROUP_DIAPER):
        if name != "sweet_accident" and NAG_DRY.search(clean):
            flags.append("nag_clean_dry")
        if name.startswith(("diaper_check", "changed_ward")) and MESSIER.search(clean):
            flags.append("messier")
        if name.startswith("diaper_check") and AGAIN.search(clean):
            flags.append("again")
    if cat in COY_CATEGORIES and mood in ("STRICT", "WARDEN") and NAMES_LAX.search(clean):
        flags.append("names_lax")
    for word in WEAVE_WORD.findall(system_text or ""):
        if len(re.findall(r"\b" + re.escape(word) + r"\b", clean, re.I)) != 1:
            flags.append("trigger_count")
            break
    if MARKUP.search(clean):
        flags.append("markup_echo")
    if name.startswith("sweet_") and SWEET_WANTS.search(clean):
        flags.append("sweet_wants_accident")
    return flags


def load_requests(path, only):
    out = []
    with open(path, encoding="utf-8") as fh:
        for i, line in enumerate(fh, 1):
            line = line.strip()
            if not line:
                continue
            try:
                o = json.loads(line)
            except ValueError as e:
                print("skipping line %d: %s" % (i, e), file=sys.stderr)
                continue
            req = o.get("request") if isinstance(o.get("request"), dict) else (o if "messages" in o else None)
            if not req or not req.get("messages"):
                print("skipping line %d: no request body" % i, file=sys.stderr)
                continue
            cat = o.get("category") or "chat"
            name = o.get("name") or "rec%03d_%s" % (i, cat)
            if only and name not in only:
                continue
            out.append({"name": name, "category": cat, "mood": o.get("mood"), "rude_flag_by_code": bool(o.get("rude_flag_by_code")),
                        "request": req, "recorded_reply": o.get("reply")})
    return out


def post(url, body, timeout):
    data = json.dumps(body).encode("utf-8")
    req = urllib.request.Request(url, data=data, headers={"Content-Type": "application/json"})
    t0 = time.monotonic()
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            payload = json.loads(r.read().decode("utf-8"))
        return payload, time.monotonic() - t0, None
    except urllib.error.HTTPError as e:
        try:
            msg = e.read().decode("utf-8", "replace")[:300]
        except Exception:
            msg = ""
        return None, time.monotonic() - t0, "HTTP %s %s" % (e.code, msg)
    except Exception as e:  # timeout, refused, bad JSON
        return None, time.monotonic() - t0, "%s: %s" % (type(e).__name__, e)


def content_of(payload):
    try:
        c = payload["choices"][0]["message"]["content"]
        return c if isinstance(c, str) else None
    except (KeyError, IndexError, TypeError):
        return None


def unload(endpoint, model):
    p = urllib.parse.urlparse(endpoint)
    url = "%s://%s/api/generate" % (p.scheme, p.netloc)
    try:
        post(url, {"model": model, "keep_alive": 0}, 60)
    except Exception:
        pass


def esc(s):
    return (s or "").replace("|", "\\|").replace("\n", "<br>")


def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    ap.add_argument("--requests", required=True)
    ap.add_argument("--models", required=True, help="comma separated model names, run one at a time")
    ap.add_argument("--out", required=True)
    ap.add_argument("--endpoint", default=DEFAULT_ENDPOINT)
    ap.add_argument("--repeat", type=int, default=1)
    ap.add_argument("--timeout", type=float, default=120.0)
    ap.add_argument("--max-words", type=int, default=40)
    ap.add_argument("--max-tokens", type=int, default=None)
    ap.add_argument("--extra", default="", help="JSON object merged into every request body, e.g. {\"reasoning_effort\": \"none\"}")
    ap.add_argument("--only", default="", help="comma separated scenario names to run (default: all)")
    a = ap.parse_args()

    import os
    os.makedirs(a.out, exist_ok=True)
    only = set(x for x in a.only.split(",") if x)
    reqs = load_requests(a.requests, only)
    models = [m.strip() for m in a.models.split(",") if m.strip()]
    if not reqs or not models:
        sys.exit("nothing to do: %d requests, %d models" % (len(reqs), len(models)))
    print("%d requests x %d models x %d repeat" % (len(reqs), len(models), a.repeat), file=sys.stderr)

    results, loads = [], OrderedDict()
    try:
        for model in models:
            print("== %s: warm-up" % model, file=sys.stderr)
            _, load_s, err = post(a.endpoint, {"model": model, "messages": [{"role": "user", "content": "hi"}], "max_tokens": 1},
                                  max(a.timeout, 300))
            loads[model] = {"seconds": round(load_s, 2), "error": err}
            try:
                for r in reqs:
                    for n in range(1, a.repeat + 1):
                        body = json.loads(json.dumps(r["request"]))
                        body["model"] = model
                        body.setdefault("temperature", 0.5)
                        body.setdefault("max_tokens", 4000)
                        if a.max_tokens:
                            body["max_tokens"] = a.max_tokens
                        body["stream"] = False
                        body.update(json.loads(a.extra) if a.extra else {})
                        payload, secs, error = post(a.endpoint, body, a.timeout)
                        raw = content_of(payload) if payload else None
                        if payload and raw is None and not error:
                            error = "no content in response"
                        clean, tags, score = clean_reply(raw)
                        usage = (payload or {}).get("usage") or {}
                        msgs = r["request"]["messages"]
                        system_text = msgs[0]["content"] if msgs and msgs[0].get("role") == "system" else ""
                        rec = {"model": model, "name": r["name"], "category": r["category"], "mood": r["mood"],
                               "rude_flag_by_code": r["rude_flag_by_code"], "run": n, "user": msgs[-1]["content"],
                               "raw": raw, "clean": clean, "tags": tags, "score": score, "seconds": round(secs, 2),
                               "prompt_tokens": usage.get("prompt_tokens"), "completion_tokens": usage.get("completion_tokens"),
                               "error": error}
                        rec["flags"] = check_flags(rec, clean, raw, score, a.max_words, system_text)
                        results.append(rec)
                        print("  %-32s #%d %5.1fs %s" % (r["name"], n, secs, ",".join(rec["flags"])), file=sys.stderr)
            finally:
                unload(a.endpoint, model)
                print("== %s: unloaded" % model, file=sys.stderr)
    except KeyboardInterrupt:
        print("interrupted; writing what there is", file=sys.stderr)

    with open(os.path.join(a.out, "results.jsonl"), "w", encoding="utf-8") as fh:
        for rec in results:
            fh.write(json.dumps(rec, ensure_ascii=False) + "\n")
    write_summary(os.path.join(a.out, "summary.md"), results, loads, a)
    write_side(os.path.join(a.out, "side_by_side.md"), results, models)
    print("wrote %d results to %s" % (len(results), a.out), file=sys.stderr)


def write_summary(path, results, loads, a):
    types = [f for f in FLAG_ORDER if any(f in r["flags"] for r in results)]
    lines = ["# Model comparison", "", "Requests file: `%s`. Endpoint: `%s`. Repeat: %d. Timeout: %gs. Long = over %d words." %
             (a.requests, a.endpoint, a.repeat, a.timeout, a.max_words), "",
             "| model | load s | replies | median s | max s | failed |" + "".join(" %s |" % t for t in types),
             "|---|---|---|---|---|---|" + "---|" * len(types)]
    for m, ld in loads.items():
        rs = [r for r in results if r["model"] == m]
        secs = [r["seconds"] for r in rs if not r["error"]]
        c = Counter(f for r in rs for f in r["flags"])
        lines.append("| %s | %s | %d | %s | %s | %d |%s" % (
            m, ld["seconds"] if not ld["error"] else "FAILED", len(rs),
            "%.1f" % statistics.median(secs) if secs else "-", "%.1f" % max(secs) if secs else "-", c["failed"],
            "".join(" %d |" % c[t] for t in types)))
    lines += ["", "Flags are simple automatic checks (see the top of `model_compare.py`); they point at replies worth reading, they do not judge them.", ""]
    for m, ld in loads.items():
        if ld["error"]:
            lines.append("- %s warm-up failed: %s" % (m, esc(ld["error"])))
    fails = [r for r in results if "failed" in r["flags"]]
    if fails:
        lines += ["", "## Failures", "", "| model | scenario | run | seconds | error |", "|---|---|---|---|---|"]
        for r in fails:
            lines.append("| %s | %s | %d | %.1f | %s |" % (r["model"], r["name"], r["run"], r["seconds"], esc(r["error"] or "empty reply")))
    with open(path, "w", encoding="utf-8") as fh:
        fh.write("\n".join(lines) + "\n")


def write_side(path, results, models):
    by = OrderedDict()
    for r in results:
        by.setdefault(r["name"], []).append(r)
    lines = ["# Side by side", ""]
    for name, rs in by.items():
        lines += ["## %s" % name, "", "Category `%s`, mood %s. Line sent:" % (rs[0]["category"], rs[0]["mood"] or "?"), "",
                  "> " + (rs[0]["user"] or "").replace("\n", "\n> "), "",
                  "| model | reply | tags | seconds | flags |", "|---|---|---|---|---|"]
        for m in models:
            for r in [x for x in rs if x["model"] == m]:
                label = m if r["run"] == 1 and not any(x["run"] > 1 for x in rs) else "%s (run %d)" % (m, r["run"])
                reply = r["clean"] if r["clean"] else ("(no reply: %s)" % (r["error"] or "empty") if r["error"] or not r["raw"] else (r["raw"] or ""))
                lines.append("| %s | %s | %s | %.1f | %s |" % (esc(label), esc(reply), esc(" ".join(r["tags"])), r["seconds"], ", ".join(r["flags"])))
        lines.append("")
    with open(path, "w", encoding="utf-8") as fh:
        fh.write("\n".join(lines))


if __name__ == "__main__":
    main()
