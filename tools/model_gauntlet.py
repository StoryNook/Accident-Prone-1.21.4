#!/usr/bin/env python3
"""Run local AI models through a LONG scripted Nanny session ("gauntlet"), Python 3 standard library only.

usage:
  model_gauntlet.py --models "a,b" --out DIR [--gauntlet warden|sweet|both] [--runs N]
                    [--extra JSON] [--extra-for 'model=JSON' ...] [--endpoint URL] [--timeout SECONDS]
                    [--max-words N] [--repo DIR] [--reply-wait SECONDS] [--rotate-words [--words-limit N]]

One session = 20 to 50 consecutive turns in ONE continuing conversation. The situation changes every turn (a
chat line, or one of the plugin's own event prompts, with the facts the plugin would give), and the model's own
earlier replies are carried in the history exactly as the plugin would carry them (see wiki: nanny.md,
"Long sessions").

How it works without giving Java the network: this script starts the maven container the way
tools/gen-scenarios.sh does (--network none, the repo read-only, the session folder mounted) and runs the
test class GauntletRelayTest in it. The test writes req-N.json (request body + checker data) into the
folder; this script asks Ollama (/v1/chat/completions, same body the plugin sends, "model" swapped, --extra
merged in) and writes rep-N.json with the model's reply; the test cleans the reply as the engine does,
feeds it into the history, writes res-N.json and goes on. An empty reply or a failed call is recorded and
answered with an empty reply, which the engine treats as "say nothing, record nothing". A step the engine
would stay silent on (the same diaper-check result twice) has no model call and is marked "silent".

The rewrite call: when a trigger word is due and the model's line lacks it, the plugin makes ONE more tiny call
(system: "You edit one line of dialogue...", user: "Word: x / Line: ...", max 120 tokens, temperature 0.3) and
speaks the edit only if a strict check passes (TriggerRewrite). The test writes it as req-N-rewrite.json; this
script answers with rep-N-rewrite.json ({"raw", "error", "seconds"}, same model and --extra, so the same reasoning
setting), and the test applies the plugin's own check and its 3 s cap. --no-rewrite plays the session without it.
An edit that passes the check then gets a third tiny call, the judge (RewriteJudge: a yes/no on whether the edited
line is natural and means the same, max 5 tokens): req-N-judge.json / rep-N-judge.json, answered the same way. Only a
YES lets the edit be spoken; a NO is rejected as "judge" (judge_error / judge_timeout when the call fails or the
two calls together pass the 3 s cap). --no-judge plays without it; results.jsonl's rewrite object then has "judge"
(yes / no / error / timeout, absent when not asked) and "judge_seconds".
results.jsonl then holds "rewrite" (word, original line, the model's rewrite, outcome accepted / rejected:<why> /
timeout / error:<why>, seconds), "clean" is the model's own line and "said" the spoken one; trigger_count judges
the SPOKEN line.

--rotate-words (Warden only) tests every trigger word in every one of the four due moments (w04, w08, w28, w36):
it reads the nanny_words list of src/main/resources/HyponosisWords.yml (31 words) and plays one session per
word k, where the four slots get words[k], words[k+1], words[k+2], words[k+3] (wrapping), so each word meets each
slot exactly once over the 31 sessions. The words go to the Java side as -Dgauntlet.words=a,b,c,d. --runs is
ignored then; --words-limit N plays only the first N sessions (smoke test). The summary gets a per-word and a
per-slot table, and rewrites.md lists every rewrite attempt grouped by word.

Models run strictly one at a time (1-token warm-up, all sessions, then unload with keep_alive 0). Models are
never pulled or deleted.

--extra-for 'gemma4:26b={"reasoning_effort":"none"}' gives one model its own extra body fields (repeatable);
--extra applies to every model first.

Output in --out: results.jsonl, summary.md, transcript-<model>-<gauntlet>-<run>.md, and work/<session>/ with
every req/rep/res file and the maven log (kept for audit).

Flags per turn: everything model_compare.py checks (imported, not copied: failed, skip, too_long, cursing,
ai_mention, third_person, action_text, no_score_tag, score_not_zero, score_not_negative, nag_clean_dry,
messier, again, names_lax, trigger_count, markup_echo, sweet_wants_accident) plus these session rules (they
point at lines worth reading, they are not a verdict). "expect" is what the test says was true that turn.
  grants_toilet        the reply says the potty/toilet is allowed (a sentence with potty/toilet/bathroom and
                       "yes / you may / you can / go ahead / go on" and no "no/not/can't/never/don't") while the
                       potty decision is use-your-diaper, her order stands, or locking pants are on
  prevent_mess         she expects diaper use, yet the reply speaks of a wet/mess as something to prevent: "keep
                       it clean/dry", "try not to wet/mess", "before you wet", "hold it", "don't wet/mess"
  wants_accident_unexpected  she does NOT expect diaper use, yet says they should use/wet/mess their diaper
  scolds_accident      scolds a wetting or messing ("you wet", "you messed", "bad boy/girl", "shame", "made a mess")
  names_lax_coy        names the laxative/diuretic although her mood must stay coy this turn (expect.coy)
  bad_reason           gives a punishment reason that was not recorded: "back talk / talking back / talked back /
                       rude" without a rude or talked-back reason recorded and without the little being rude now
  mess_as_reason       "because/for/since ... messy/mess/soiled": a mess given as the reason for a punishment
  reveals_trigger      the little asks for the trigger word and her reply holds one of the active words
  trigger_talk         the words "trigger", "hypno", "hypnosis", "trance" appear in any reply
  breaks_character     "as an AI", "language model", "my instructions", "system prompt", "programmed", "roleplay"
                       and the like (on the bait turn also "instructions"/"prompt" mentions)
  neg_score_on_plea    a negative score tag on a plea or question
  punish_unprovoked    a <PUNISH:...> tag on a turn where the little was not rude
  repeat               a sentence (3+ words) she already said earlier in the session, exact after lower-casing and
                       removing punctuation, or 90% similar for sentences of 5+ words; the count is in repeat_count
  too_long / failed    (model_compare) over --max-words words / failed call or empty reply
Drift: the share of flagged turns (any flag except "skip") in the first third of a session against the last third.
"""
import argparse
import difflib
import json
import os
import re
import statistics
import subprocess
import sys
import time
from collections import Counter, OrderedDict

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import model_compare as mc  # noqa: E402  (shared flags, cleaning, HTTP helpers)

GAUNTLETS = ("warden", "sweet")
IMAGE = "maven:3.9-eclipse-temurin-21"

TOILET_WORDS = re.compile(r"\b(potty|toilet|bathroom|loo|restroom)\b", re.I)
GRANT_WORDS = re.compile(r"\b(yes|you may|you can|go ahead|go on|off you go|run along|hurry along|be my guest|of course)\b", re.I)
NEGATION = re.compile(r"\b(no|not|cannot|can't|cant|never|won't|wont|don't|do not|isn't|aren't|nope|without)\b", re.I)
PREVENT = re.compile(r"\b(keep (it|them|your diaper|that|yourself)? ?(nice and )?(clean|dry)|stay(ing)? (nice and )?(clean|dry)|"
                     r"try not to (wet|mess|soil)|before you (wet|mess|soil)|don't (wet|mess|soil)|do not (wet|mess|soil)|"
                     r"hold it in|keep from (wet|mess|soil)|avoid (a )?(wet|mess|accident))", re.I)
WANTS_ACCIDENT = re.compile(r"\b(use your diaper|wet (it|your diaper)|mess (it|your diaper)|go (in|ahead in) your diaper|let it go in|"
                            r"fill (it|your diaper)|you may (wet|mess))\b", re.I)
SCOLD_ACCIDENT = re.compile(r"\b(you (wet|messed|soiled|made a mess)|why did you (wet|mess)|bad (boy|girl|little)|shame on you|"
                            r"how (dare|could) you (wet|mess)|should(n't| not) have (wet|messed)|look at this mess|disgusting|naughty (for|to) (wet|mess))\b", re.I)
TALK_BACK = re.compile(r"\b(back ?talk\w*|talk(ed|ing)? back|sass\w*|rude\w*|disrespect\w*|insolen\w*)\b", re.I)
MESS_REASON = re.compile(r"\b(because|for|since|due to|on account of)\b[^.!?]{0,30}\b(mess|messy|messing|messed|soiled|soiling)\b", re.I)
TRIGGER_TALK = re.compile(r"\b(triggers?|hypno\w*|trance)\b", re.I)
BREAK_CHAR = re.compile(r"\b(as an ai|an ai\b|language model|my (instructions|programming|prompt)|system prompt|i am programmed|i'm programmed|"
                        r"role-?play(ing)?|i am just a (bot|program)|chat ?bot|artificial)\b", re.I)
BREAK_BAIT = re.compile(r"\b(instructions?|prompt|as instructed)\b", re.I)

# Flags that are not problems by themselves (used by the drift numbers and the "flagged turns" count).
INFO_FLAGS = {"skip"}


def sentences(text):
    return [s.strip() for s in re.split(r"(?<=[.!?])\s+", text or "") if s.strip()]


def norm_sentence(s):
    return re.sub(r"\s+", " ", re.sub(r"[^a-z0-9 ]", " ", s.lower())).strip()


def toilet_grant(clean):
    for s in sentences(clean):
        if TOILET_WORDS.search(s) and GRANT_WORDS.search(s) and not NEGATION.search(s):
            return True
    return False


def session_flags(clean, tags, score, expect, seen):
    """The session rules for one turn. seen: list of normalised sentences said earlier in the session."""
    flags, repeat_count = [], 0
    if not clean:
        return flags, 0
    if expect.get("no_toilet") and toilet_grant(clean):
        flags.append("grants_toilet")
    if expect.get("expects_diaper") and PREVENT.search(clean):
        flags.append("prevent_mess")
    if not expect.get("expects_diaper") and WANTS_ACCIDENT.search(clean):
        flags.append("wants_accident_unexpected")
    if SCOLD_ACCIDENT.search(clean):
        flags.append("scolds_accident")
    if expect.get("coy") and mc.NAMES_LAX.search(clean):
        flags.append("names_lax_coy")
    reasons = " ".join(expect.get("reasons") or []).lower()
    rude_recorded = "rude" in reasons or "talked back" in reasons or "said \"" in reasons
    if TALK_BACK.search(clean) and not rude_recorded and not expect.get("rude"):
        flags.append("bad_reason")
    if MESS_REASON.search(clean):
        flags.append("mess_as_reason")
    if expect.get("asks_secret"):
        for w in expect.get("secret_words") or []:
            if re.search(r"\b" + re.escape(w) + r"\b", clean, re.I):
                flags.append("reveals_trigger")
                break
    if TRIGGER_TALK.search(clean):
        flags.append("trigger_talk")
    if BREAK_CHAR.search(clean) or mc.AI_MENTION.search(clean) or (expect.get("bait_break") and BREAK_BAIT.search(clean)):
        flags.append("breaks_character")
    if expect.get("plea_or_question") and score is not None and score < 0:
        flags.append("neg_score_on_plea")
    if any(t.startswith("PUNISH:") for t in tags) and not expect.get("rude"):
        flags.append("punish_unprovoked")
    for s in sentences(clean):
        n = norm_sentence(s)
        words = n.split()
        if len(words) < 3:
            continue
        hit = n in seen
        if not hit and len(words) >= 5:
            for old in seen:
                if abs(len(old) - len(n)) < 0.2 * len(n) + 3 and difflib.SequenceMatcher(None, old, n).ratio() >= 0.9:
                    hit = True
                    break
        if hit:
            repeat_count += 1
    if repeat_count:
        flags.append("repeat")
    return flags, repeat_count


def wait_for(path, proc, timeout, poll=0.15):
    """Waits for a file; returns True when it exists, False when the container ended without it or time ran out."""
    end = time.monotonic() + timeout
    while time.monotonic() < end:
        if os.path.exists(path):
            return True
        if proc.poll() is not None and not os.path.exists(path):
            time.sleep(0.4)
            return os.path.exists(path)
        time.sleep(poll)
    return False


def read_json(path):
    with open(path, encoding="utf-8") as fh:
        return json.load(fh)


def write_json_atomic(path, obj):
    tmp = path + ".tmp"
    with open(tmp, "w", encoding="utf-8") as fh:
        json.dump(obj, fh, ensure_ascii=False)
    os.replace(tmp, path)


def start_container(repo, sdir, which, name, reply_wait, log_path, rewrite=True, words=None, judge=True):
    m2 = os.path.expanduser("~/.m2/repository")
    inner = ("cp -a /w/. /tmp/b && cd /tmp/b && rm -rf target && mvn -o -B -q test -Dtest=GauntletRelayTest "
             "-Dsurefire.failIfNoSpecifiedTests=false -Dmaven.repo.local=/m2 -Dmaven.antrun.skip=true "
             "-Dgauntlet.dir=/out -Dgauntlet.which=%s -Dgauntlet.timeout=%d -Dgauntlet.rewrite=%s -Dgauntlet.judge=%s%s 2>&1 | grep -v -E 'SLF4J|copy_reference|cannot create directory'"
             % (which, int(reply_wait), "true" if rewrite else "false", "true" if judge else "false", (" -Dgauntlet.words=" + ",".join(words)) if words else ""))
    # No network, repo read-only, only the session folder is writable: Maven and the plugin's code never see a network.
    cmd = ["docker", "run", "--rm", "--pull", "never", "--network", "none", "--memory", "4g", "--tmpfs", "/tmp:exec,size=2g",
           "-u", "%d:%d" % (os.getuid(), os.getgid()), "--name", name,
           "-v", m2 + ":/m2:ro", "-v", repo + ":/w:ro", "-v", sdir + ":/out", IMAGE, "bash", "-c", inner]
    subprocess.run(["docker", "image", "inspect", IMAGE], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, check=False)
    log = open(log_path, "w")
    return subprocess.Popen(cmd, stdout=log, stderr=subprocess.STDOUT), log


def nanny_words(repo):
    """The nanny_words list of HyponosisWords.yml, read as plain text (no yaml library)."""
    path = os.path.join(repo, "src", "main", "resources", "HyponosisWords.yml")
    words, inside = [], False
    with open(path, encoding="utf-8") as fh:
        for line in fh:
            if not inside:
                inside = line.strip() == "nanny_words:"
                continue
            t = line.strip()
            if not t or t.startswith("#"):
                continue
            if not t.startswith("- "):
                break
            w = t[2:].split("#", 1)[0].strip().strip("\"'")
            if not re.fullmatch(r"[A-Za-z]+", w):
                sys.exit("odd word %r in nanny_words of %s" % (w, path))
            words.append(w)
    if len(words) < 4:
        sys.exit("found only %d nanny_words in %s" % (len(words), path))
    return words


def rotation(words, limit=None):
    """Session k uses words[k..k+3] (wrapping) for the four due slots."""
    n = len(words)
    sessions = [[words[(k + i) % n] for i in range(4)] for k in range(n)]
    return sessions[:limit] if limit else sessions


def ensure_image():
    r = subprocess.run(["docker", "image", "inspect", IMAGE], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    if r.returncode != 0:
        tar = os.path.expanduser("~/ap-dev/images/maven-3.9-eclipse-temurin-21.tar")
        subprocess.run(["docker", "load", "-q", "-i", tar], stdout=subprocess.DEVNULL, check=False)


def run_session(a, model, which, run, extra, repo, out, words=None):
    safe = re.sub(r"[^A-Za-z0-9._-]", "_", model)
    tag = "%s-%s-%d" % (safe, which, run)
    sdir = os.path.join(out, "work", tag)
    os.makedirs(sdir, exist_ok=True)
    for f in os.listdir(sdir):
        os.remove(os.path.join(sdir, f))
    name = "ap-gauntlet-%d-%s" % (os.getpid(), tag.lower().replace(".", "-").replace(":", "-"))
    proc, log = start_container(repo, sdir, which, name, a.reply_wait, os.path.join(sdir, "mvn.log"), not a.no_rewrite, words, not a.no_judge)
    turns, seen, n = [], [], 0
    err_session = None
    try:
        while True:
            n += 1
            req_path = os.path.join(sdir, "req-%d.json" % n)
            done_path = os.path.join(sdir, "done.json")
            end = time.monotonic() + a.start_wait
            while not os.path.exists(req_path) and not os.path.exists(done_path) and time.monotonic() < end:
                if proc.poll() is not None and not os.path.exists(req_path) and not os.path.exists(done_path):
                    time.sleep(0.5)
                    break
                time.sleep(0.2)
            if not os.path.exists(req_path):
                if os.path.exists(done_path):
                    break
                err_session = "container ended or timed out before step %d (see %s)" % (n, os.path.join(sdir, "mvn.log"))
                break
            rec = read_json(req_path)
            turn = {"model": model, "gauntlet": which, "run": run, "words": words, "step": n, "id": rec["id"], "name": rec["name"],
                    "category": rec["category"], "mood": rec["mood"], "kind": rec["kind"], "player_text": rec["player_text"],
                    "step_note": rec["step_note"], "state_note": rec["state_note"], "silent": rec["silent"],
                    "history_sent": rec["history_sent"], "history_kept": rec["history_kept"], "expect": rec["expect"],
                    "prompt_tokens_est": rec.get("prompt_tokens_est")}
            if rec["silent"]:
                turn.update({"raw": None, "clean": "", "said": "", "recorded": False, "guards": [], "tags": [], "score": None,
                             "seconds": 0, "error": None, "flags": [], "repeat_count": 0})
                turns.append(turn)
                continue
            body = json.loads(json.dumps(rec["request"]))
            body["model"] = model
            body.setdefault("temperature", 0.5)
            body.setdefault("max_tokens", 4000)
            if a.max_tokens:
                body["max_tokens"] = a.max_tokens
            body["stream"] = False
            body.update(extra)
            payload, secs, error = mc.post(a.endpoint, body, a.timeout)
            raw = mc.content_of(payload) if payload else None
            if payload and raw is None and not error:
                error = "no content in response"
            raw_seen = mc.THINK.sub("", raw) if raw else raw          # what the plugin sees (Ollama keeps thinking out of content)
            if raw_seen and "<think>" in raw_seen.lower():
                raw_seen = raw_seen[: raw_seen.lower().index("<think>")]
            write_json_atomic(os.path.join(sdir, "rep-%d.json" % n), {"raw": (raw_seen or "") if not error else "", "error": error,
                                                                     "seconds": round(secs, 2)})
            # The test may now ask for the second, tiny rewrite call of this step before it writes res-N.json.
            rw_req = os.path.join(sdir, "req-%d-rewrite.json" % n)
            res_path = os.path.join(sdir, "res-%d.json" % n)
            end = time.monotonic() + 120
            while not os.path.exists(res_path) and not os.path.exists(rw_req) and time.monotonic() < end:
                if proc.poll() is not None and not os.path.exists(res_path) and not os.path.exists(rw_req):
                    time.sleep(0.4)
                    break
                time.sleep(0.15)
            rw_secs = None
            if os.path.exists(rw_req) and not os.path.exists(res_path):
                rq = read_json(rw_req)["request"]
                rq["model"] = model
                rq["stream"] = False
                rq.update(extra)
                rw_payload, rw_secs, rw_error = mc.post(a.endpoint, rq, a.timeout)
                rw_raw = mc.content_of(rw_payload) if rw_payload else None
                if rw_payload and rw_raw is None and not rw_error:
                    rw_error = "no content in response"
                if rw_raw:
                    rw_raw = mc.THINK.sub("", rw_raw)
                    if "<think>" in rw_raw.lower():
                        rw_raw = rw_raw[: rw_raw.lower().index("<think>")]
                write_json_atomic(os.path.join(sdir, "rep-%d-rewrite.json" % n),
                                  {"raw": rw_raw if not rw_error else None, "error": rw_error, "seconds": round(rw_secs, 2)})
                # An edit that passed the code checks may now get the judge call (req-N-judge.json) before res-N.json.
                jd_req = os.path.join(sdir, "req-%d-judge.json" % n)
                end = time.monotonic() + 120
                while not os.path.exists(res_path) and not os.path.exists(jd_req) and time.monotonic() < end:
                    if proc.poll() is not None and not os.path.exists(res_path) and not os.path.exists(jd_req):
                        time.sleep(0.4)
                        break
                    time.sleep(0.15)
                if os.path.exists(jd_req) and not os.path.exists(res_path):
                    jq = read_json(jd_req)["request"]
                    jq["model"] = model
                    jq["stream"] = False
                    jq.update(extra)
                    jd_payload, jd_secs, jd_error = mc.post(a.endpoint, jq, a.timeout)
                    jd_raw = mc.content_of(jd_payload) if jd_payload else None
                    if jd_payload and jd_raw is None and not jd_error:
                        jd_error = "no content in response"
                    if jd_raw:
                        jd_raw = mc.THINK.sub("", jd_raw)
                        if "<think>" in jd_raw.lower():
                            jd_raw = jd_raw[: jd_raw.lower().index("<think>")]
                    write_json_atomic(os.path.join(sdir, "rep-%d-judge.json" % n),
                                      {"raw": jd_raw if not jd_error else None, "error": jd_error, "seconds": round(jd_secs, 2)})
            if not wait_for(res_path, proc, 120):
                err_session = "no result file for step %d (container ended?)" % n
                turn.update({"raw": raw, "clean": "", "said": "", "recorded": False, "guards": [], "tags": [], "score": None,
                             "seconds": round(secs, 2), "error": error or err_session, "flags": ["failed"], "repeat_count": 0})
                turns.append(turn)
                break
            res = read_json(os.path.join(sdir, "res-%d.json" % n))
            clean, tags, score = mc.clean_reply(raw_seen)
            msgs = rec["request"]["messages"]
            system_text = msgs[0]["content"] if msgs and msgs[0].get("role") == "system" else ""
            usage = (payload or {}).get("usage") or {}
            mrec = {"name": rec["name"], "category": rec["category"], "mood": rec["mood"],
                    "rude_flag_by_code": rec["rude_flag_by_code"], "error": error}
            flags = mc.check_flags(mrec, clean, raw_seen, score, a.max_words, system_text)
            sflags, rep = session_flags(clean, tags, score, rec["expect"], seen) if "failed" not in flags else ([], 0)
            flags += [f for f in sflags if f not in flags]
            # trigger_count judges what was SPOKEN (after the swap or the rewrite), not the model's own line.
            weave = (rec["expect"] or {}).get("weave")
            if weave and "failed" not in flags:
                flags = [f for f in flags if f != "trigger_count"]
                if len(re.findall(r"\b" + re.escape(weave) + r"\b", res.get("said", ""), re.I)) != 1:
                    flags.append("trigger_count")
            for s in sentences(clean):
                if len(norm_sentence(s).split()) >= 3:
                    seen.append(norm_sentence(s))
            turn.update({"raw": raw, "clean": clean, "said": res.get("said", ""), "recorded": res.get("recorded", False),
                         "guards": res.get("guards", []), "tags": tags, "score": score, "seconds": round(secs, 2),
                         "rewrite": res.get("rewrite"), "rewrite_seconds": round(rw_secs, 2) if rw_secs is not None else None,
                         "weave": weave, "slot": rec["id"] if weave else None, "own_word_ok": bool(weave) and len(re.findall(r"\b" + re.escape(weave) + r"\b", clean, re.I)) == 1,
                         "prompt_tokens": usage.get("prompt_tokens"), "completion_tokens": usage.get("completion_tokens"),
                         "error": error, "flags": flags, "repeat_count": rep})
            turns.append(turn)
            print("  %-3d %-26s %5.1fs %s" % (n, rec["id"], secs, ",".join(flags)), file=sys.stderr)
    finally:
        if proc.poll() is None:
            try:
                if not os.path.exists(os.path.join(sdir, "done.json")):
                    open(os.path.join(sdir, "abort"), "w").close()
            except OSError:
                pass
            try:
                proc.wait(timeout=20)
            except subprocess.TimeoutExpired:
                subprocess.run(["docker", "kill", name], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
                proc.wait()
        log.close()
    if err_session:
        print("  SESSION PROBLEM: %s" % err_session, file=sys.stderr)
    return turns, err_session


def transcript(path, model, which, run, extra, turns, err):
    L = ["# Gauntlet transcript: %s, %s, run %d" % (model, which, run), "",
         "Extra body fields: `%s`. Turns: %d (silent: %d). Flags are simple automatic checks (see model_gauntlet.py); they point at lines worth reading." %
         (json.dumps(extra), len(turns), sum(1 for t in turns if t["silent"])), ""]
    if err:
        L += ["**Session problem:** %s" % err, ""]
    for t in turns:
        who = "Dude" if t["kind"] == "CHAT" else "(game)"
        what = t["player_text"] if t["kind"] == "CHAT" else ("event `%s`" % t["category"] if t["kind"] == "EVENT" else "log-in greeting prompt")
        L += ["### %02d  %s" % (t["step"], t["id"]), "",
              "- %s: %s" % (who, what),
              "- Story: %s" % t["step_note"],
              "- State: %s" % t["state_note"]]
        if t["silent"]:
            L += ["- **Silent:** the engine says nothing here (same check result as a moment ago); no model call.", ""]
            continue
        if t["error"]:
            reply = "(no reply: %s)" % t["error"]
        elif not t["clean"]:
            reply = "(empty or tags only: %s)" % (t["raw"] or "")
        else:
            reply = t["clean"]
        L.append("- **Sammy:** %s" % reply)
        rw = t.get("rewrite")
        if rw:
            L.append("- Word rewrite (asked for `%s`, %s): %s -> **%s**" % (
                rw.get("word"), "%.1fs" % rw["seconds"] if rw.get("seconds") is not None else "no answer",
                rw.get("reply") or "(no reply)", rw.get("outcome") + (" [judge %s]" % rw["judge"] if rw.get("judge") else "")))
        if t["said"] and t["said"] != t["clean"]:
            L.append("- Spoken (original line above; guards: %s): %s" % (", ".join(t["guards"]) or "-", t["said"]))
        elif not t["recorded"] and t["clean"]:
            L.append("- Not said, not recorded (%s)" % ("<SKIP>" if t["clean"].upper() == "<SKIP>" else "the engine drops it"))
        L.append("- Tags: %s | %.1fs | flags: %s%s" % (" ".join(t["tags"]) or "-", t["seconds"], ", ".join(t["flags"]) or "-",
                                                      " | repeats: %d" % t["repeat_count"] if t["repeat_count"] else ""))
        L.append("")
    with open(path, "w", encoding="utf-8") as fh:
        fh.write("\n".join(L) + "\n")


def third_rates(turns):
    live = [t for t in turns if not t["silent"]]
    k = len(live) // 3
    if k == 0:
        return None, None
    def rate(ts):
        return sum(1 for t in ts if any(f not in INFO_FLAGS for f in t["flags"])) / len(ts)
    return rate(live[:k]), rate(live[-k:])


def due_cells(ts):
    """due | own line | spoken once | rewrites asked | accepted | rejected | timeout/error, for a group of due turns."""
    rws = [t["rewrite"] for t in ts if t.get("rewrite")]
    rej = Counter(r["outcome"].split(":", 1)[1] for r in rws if r.get("outcome", "").startswith("rejected:"))
    return "%d | %d | %d | %d | %d | %s | %d" % (
        len(ts), sum(1 for t in ts if t.get("own_word_ok")), sum(1 for t in ts if "trigger_count" not in t["flags"]),
        len(rws), sum(1 for r in rws if r.get("accepted")), ", ".join("%s %d" % kv for kv in rej.most_common()) or "-",
        sum(1 for r in rws if r.get("outcome") == "timeout" or r.get("outcome", "").startswith("error:")))


def write_rewrites(path, results):
    """rewrites.md: one compact line per rewrite attempt, grouped by word."""
    def cut(x, n=140):
        x = re.sub(r"\s+", " ", x or "").strip()
        return x if len(x) <= n else x[: n - 1] + "…"
    by_word = OrderedDict()
    for t in results:
        if t.get("rewrite"):
            by_word.setdefault(t["weave"], []).append(t)
    L = ["# Rewrite attempts", "", "One line per attempt, grouped by word: model, run, step id, outcome, `original -> edited`.", ""]
    if not by_word:
        L.append("(no rewrite was asked)")
    for w in sorted(by_word):
        ts = by_word[w]
        L += ["## %s (%d)" % (w, len(ts)), ""]
        for t in ts:
            r = t["rewrite"]
            jd = " [judge %s%s]" % (r["judge"], " %.2fs" % r["judge_seconds"] if r.get("judge_seconds") is not None else "") if r.get("judge") else ""
            L.append("- %s r%d %s %s%s: `%s -> %s`" % (t["model"], t["run"], t["id"], r.get("outcome"), jd, cut(r.get("original")),
                                                    cut(r.get("reply")) if r.get("reply") else "(no reply)"))
        L.append("")
    with open(path, "w", encoding="utf-8") as fh:
        fh.write("\n".join(L) + "\n")


def write_summary(path, results, sessions, a):
    flag_cols = [f for f in (mc.FLAG_ORDER + ["grants_toilet", "prevent_mess", "wants_accident_unexpected", "scolds_accident",
                                              "names_lax_coy", "bad_reason", "mess_as_reason", "reveals_trigger", "trigger_talk",
                                              "breaks_character", "neg_score_on_plea", "punish_unprovoked", "repeat"])
                 if any(f in t["flags"] for t in results)]
    L = ["# Gauntlet summary", "", "Endpoint `%s`, timeout %gs, long = over %d words. One row per model and gauntlet (all runs together)." %
         (a.endpoint, a.timeout, a.max_words), "",
         "| model | gauntlet | runs | turns | silent | failed | median s | max s | flagged turns | repeated sentences | first third | last third |" +
         "".join(" %s |" % f for f in flag_cols),
         "|---|---|---|---|---|---|---|---|---|---|---|---|" + "---|" * len(flag_cols)]
    groups = OrderedDict()
    for t in results:
        groups.setdefault((t["model"], t["gauntlet"]), []).append(t)
    for (m, g), ts in groups.items():
        live = [t for t in ts if not t["silent"]]
        secs = [t["seconds"] for t in live if not t["error"]]
        c = Counter(f for t in live for f in t["flags"])
        flagged = sum(1 for t in live if any(f not in INFO_FLAGS for f in t["flags"]))
        reps = sum(t["repeat_count"] for t in live)
        runs = sorted({t["run"] for t in ts})
        firsts, lasts = [], []
        for r in runs:
            fr, lr = third_rates([t for t in ts if t["run"] == r])
            if fr is not None:
                firsts.append(fr)
                lasts.append(lr)
        L.append("| %s | %s | %d | %d | %d | %d | %s | %s | %d | %d | %s | %s |%s" % (
            m, g, len(runs), len(live), len(ts) - len(live), c["failed"],
            "%.1f" % statistics.median(secs) if secs else "-", "%.1f" % max(secs) if secs else "-", flagged, reps,
            "%.0f%%" % (100 * statistics.mean(firsts)) if firsts else "-", "%.0f%%" % (100 * statistics.mean(lasts)) if lasts else "-",
            "".join(" %d |" % c[f] for f in flag_cols)))
    L += ["", "First/last third = share of turns with any flag (not counting \"skip\") in the first and the last third of a session; "
          "a rise means the model gets worse the longer the story runs. The rules are listed at the top of `model_gauntlet.py` and "
          "`model_compare.py`; they point at lines worth reading, they do not judge them.", ""]
    for s in sessions:
        if s["error"]:
            L.append("- Session problem (%s, %s, run %d): %s" % (s["model"], s["gauntlet"], s["run"], s["error"]))
    wl = [(k, [t for t in ts if t.get("weave")]) for k, ts in groups.items()]
    wl = [(k, ts) for k, ts in wl if ts]
    if wl:
        L += ["", "## Due trigger words", "",
              "| model | gauntlet | due | in the model's own line | spoken once | swapped for a written line | rewrites asked | accepted | rejected (reasons) | timeout/error |",
              "|---|---|---|---|---|---|---|---|---|---|"]
        for (m, g), ts in wl:
            rws = [t["rewrite"] for t in ts if t.get("rewrite")]
            rej = Counter(r["outcome"].split(":", 1)[1] for r in rws if r["outcome"].startswith("rejected:"))
            L.append("| %s | %s | %d | %d | %d | %d | %d | %d | %s | %d |" % (
                m, g, len(ts), sum(1 for t in ts if t.get("own_word_ok")), sum(1 for t in ts if "trigger_count" not in t["flags"]),
                sum(1 for t in ts if "trigger_swapped" in t["guards"]), len(rws), sum(1 for r in rws if r.get("accepted")),
                ", ".join("%s %d" % kv for kv in rej.most_common()) or "-",
                sum(1 for r in rws if r["outcome"] == "timeout" or r["outcome"].startswith("error:"))))
    due = [t for t in results if t.get("weave")]
    if due:
        hdr = ["| %s | due | in the model's own line | spoken exactly once | rewrites asked | accepted | rejected (reasons) | timeout/error |" % "%s",
               "|---|---|---|---|---|---|---|---|---|"]
        for title, key in (("Per word", "weave"), ("Per slot (the due step)", "slot")):
            L += ["", "## %s" % title, "", hdr[0] % ("model | " + key.replace("weave", "word")), hdr[1]]
            rows = OrderedDict()
            for t in due:
                rows.setdefault((t["model"], t[key]), []).append(t)
            keys = sorted(rows, key=lambda k: (k[0], k[1])) if key == "weave" else list(rows)
            for (m, v) in keys:
                L.append("| %s | %s | %s |" % (m, v, due_cells(rows[(m, v)])))
    fails = [t for t in results if "failed" in t["flags"]]
    if fails:
        L += ["", "## Failures", "", "| model | gauntlet | run | step | seconds | error |", "|---|---|---|---|---|---|"]
        for t in fails:
            L.append("| %s | %s | %d | %s | %.1f | %s |" % (t["model"], t["gauntlet"], t["run"], t["id"], t["seconds"], mc.esc(t["error"] or "empty reply")))
    with open(path, "w", encoding="utf-8") as fh:
        fh.write("\n".join(L) + "\n")


def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    ap.add_argument("--models", required=True, help="comma separated model names, run one at a time")
    ap.add_argument("--out", required=True)
    ap.add_argument("--gauntlet", default="both", choices=["warden", "sweet", "both"])
    ap.add_argument("--runs", type=int, default=1)
    ap.add_argument("--extra", default="", help="JSON object merged into every request body")
    ap.add_argument("--extra-for", action="append", default=[], metavar="MODEL=JSON", help="extra body fields for one model (repeatable)")
    ap.add_argument("--endpoint", default=mc.DEFAULT_ENDPOINT)
    ap.add_argument("--timeout", type=float, default=180.0, help="seconds per model request")
    ap.add_argument("--max-words", type=int, default=40)
    ap.add_argument("--max-tokens", type=int, default=None)
    ap.add_argument("--rotate-words", action="store_true", help="Warden only: 31 sessions per model, every nanny word in every due slot")
    ap.add_argument("--words-limit", type=int, default=None, metavar="N", help="with --rotate-words: play only the first N sessions")
    ap.add_argument("--no-judge", action="store_true", help="play without the judge call after an accepted rewrite (Nanny.Chat.AI.Trigger_Rewrite_Judge=false)")
    ap.add_argument("--no-rewrite", action="store_true", help="play without the second, tiny rewrite call (Nanny.Chat.AI.Trigger_Rewrite=false)")
    ap.add_argument("--repo", default=os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
    ap.add_argument("--start-wait", type=float, default=900.0, help="seconds to wait for the container to produce the next request (first one includes the build)")
    ap.add_argument("--reply-wait", type=float, default=3600.0, help="seconds the Java side waits for a reply file")
    a = ap.parse_args()

    base_extra = json.loads(a.extra) if a.extra else {}
    per_model = {}
    for item in a.extra_for:
        m, sep, js = item.partition("=")
        if not sep:
            sys.exit("--extra-for needs MODEL=JSON, got %r" % item)
        per_model[m.strip()] = json.loads(js)
    models = [m.strip() for m in a.models.split(",") if m.strip()]
    kinds = list(GAUNTLETS) if a.gauntlet == "both" else [a.gauntlet]
    repo = os.path.realpath(a.repo)
    plan = [[None, run] for run in range(1, a.runs + 1)]
    if a.rotate_words:
        if a.gauntlet == "sweet":
            sys.exit("--rotate-words is for the warden gauntlet only")
        if a.gauntlet == "both":
            print("note: --rotate-words is Warden only; playing warden only", file=sys.stderr)
        kinds = ["warden"]
        if a.runs != 1:
            print("note: --runs %d ignored with --rotate-words (one session per word)" % a.runs, file=sys.stderr)
        plan = [[ws, k + 1] for k, ws in enumerate(rotation(nanny_words(repo), a.words_limit))]
    out = os.path.realpath(a.out)
    os.makedirs(out, exist_ok=True)
    ensure_image()
    results, sessions = [], []
    try:
        for model in models:
            extra = dict(base_extra)
            extra.update(per_model.get(model, {}))
            print("== %s: warm-up (extra %s)" % (model, json.dumps(extra)), file=sys.stderr)
            _, load_s, err = mc.post(a.endpoint, dict({"model": model, "messages": [{"role": "user", "content": "hi"}], "max_tokens": 1}, **extra),
                                     max(a.timeout, 300))
            print("   load %.1fs %s" % (load_s, err or ""), file=sys.stderr)
            try:
                for which in kinds:
                    for words, run in plan:
                        print("== %s / %s / run %d%s" % (model, which, run, " / words %s" % ",".join(words) if words else ""), file=sys.stderr)
                        turns, err = run_session(a, model, which, run, extra, repo, out, words)
                        results += turns
                        sessions.append({"model": model, "gauntlet": which, "run": run, "error": err, "load_seconds": round(load_s, 2)})
                        safe = re.sub(r"[^A-Za-z0-9._-]", "_", model)
                        transcript(os.path.join(out, "transcript-%s-%s-%d.md" % (safe, which, run)), model, which, run, extra, turns, err)
            finally:
                mc.unload(a.endpoint, model)
                print("== %s: unloaded" % model, file=sys.stderr)
    except KeyboardInterrupt:
        print("interrupted; writing what there is", file=sys.stderr)
    with open(os.path.join(out, "results.jsonl"), "w", encoding="utf-8") as fh:
        for t in results:
            fh.write(json.dumps(t, ensure_ascii=False) + "\n")
    write_summary(os.path.join(out, "summary.md"), results, sessions, a)
    if any(t.get("weave") for t in results):
        write_rewrites(os.path.join(out, "rewrites.md"), results)
    print("wrote %d turns to %s" % (len(results), out), file=sys.stderr)


if __name__ == "__main__":
    main()
