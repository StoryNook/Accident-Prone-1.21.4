#!/usr/bin/env python3
"""Drafts extra written Nanny lines with a local Ollama model. Stdlib only.
usage: gen_lines.py <nanny_messages.yml> <out_dir> <category> [category...]
Output: <out_dir>/<category>.json = {mood: [new lines]} after automatic checks. A person reviews before use."""
import io, json, re, sys, os, urllib.request, collections

OLLAMA = os.environ.get("OLLAMA", "http://127.0.0.1:11434")
MODEL = os.environ.get("MODEL", "gemma4:31b")
WANT = int(os.environ.get("WANT", "10"))
MOODS = {
 "SWEET": "doting and gushy; lots of affection and pet names (lovebug, sweet thing, pumpkin, sweetie); never harsh",
 "CARING": "warm, calm and practical; kind but not gushy",
 "STRICT": "firm, no-nonsense, scolding; sharp and a little humiliating is fine; she expects obedience",
 "WARDEN": "cold, controlling and domineering; smug, teasing humiliation is welcome; the little has no say",
}
SITUATION = {
 "idle_ambient": "a passing remark while she is near the little and nothing is happening",
 "idle_outdoors": "a passing remark while the two of them are outdoors",
 "idle_at_home": "a passing remark while the two of them are at home",
 "idle_raining": "a passing remark while it is raining",
 "idle_night": "a passing remark at night",
 "idle_following": "a passing remark while she walks behind the little on a trip away from home",
 "changed_ward": "she has just finished changing the little's diaper",
 "equipped_diaper": "she has just put a fresh diaper on the little",
 "fed_ward": "she has just fed the little",
 "hydrated_ward": "she has just given the little a drink",
 "tucked_in": "she has just tucked the little into bed",
 "accident_reaction": "the little has just had an accident (wet or messed themselves)",
 "bedwetting_reaction": "the little has just wet the bed in their sleep",
 "accident_reaction_encouraging": "the little has just used their diaper, and this Nanny WANTS them to use it, so she approves",
 "bedwetting_reaction_encouraging": "the little has just wet the bed, and this Nanny WANTS them to depend on diapers, so she approves",
 "ore_spot": "while the little is mining she spots ordinary ore and tells them where it is",
 "ore_spot_rare": "while the little is mining she spots RARE, valuable ore and tells them where it is",
}
BANNED = re.compile(r"\b(damn|hell|crap|shit|piss|pissed|ass|arse|bitch|bastard|fuck|fucking|slut|whore|cock|dick|pussy|"
                    r"sexy|sexual|horny|naughty bits|orgasm|cum|bloody)\b", re.I)

def load(path):
    cats = collections.OrderedDict(); cat = tier = None
    for l in io.open(path, encoding="utf-8"):
        l = l.rstrip("\n")
        if not l.strip() or l.strip().startswith("#"): continue
        m = re.match(r"^([A-Za-z0-9_]+):", l)
        if m: cat = m.group(1); cats[cat] = collections.OrderedDict(); tier = None; continue
        m = re.match(r"^  ([A-Z_]+):\s*$", l)
        if m: tier = m.group(1); cats[cat][tier] = []; continue
        m = re.match(r'^\s+- "(.*)"\s*$', l)
        if m and cat and tier: cats[cat][tier].append(m.group(1))
    return cats

def norm(s): return re.sub(r"[^a-z{} ]", "", s.lower()).strip()

def ask(prompt):
    body = {"model": MODEL, "stream": False, "think": False, "options": {"temperature": 0.95, "num_ctx": 4096},
            "format": {"type": "object", "properties": {"lines": {"type": "array", "items": {"type": "string"}}}, "required": ["lines"]},
            "messages": [{"role": "user", "content": prompt}]}
    req = urllib.request.Request(OLLAMA + "/api/chat", data=json.dumps(body).encode(), headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=600) as r:
        return json.loads(json.loads(r.read())["message"]["content"]).get("lines", [])

def main():
    path, out = sys.argv[1], sys.argv[2]
    cats = load(path); os.makedirs(out, exist_ok=True)
    for cat in sys.argv[3:]:
        result = {}
        allowed = set(re.findall(r"\{[a-z]+\}", " ".join(l for t in cats[cat].values() for l in t)))
        ore = cat.startswith("ore_spot")
        for mood, have in cats[cat].items():
            if mood not in MOODS: continue
            keep = []; seen = {norm(x) for x in have}; openings = collections.Counter()
            for attempt in range(3):
                if len(keep) >= WANT: break
                prompt = (
                    "You write short spoken lines for \"Nanny\", a caregiver character in an adults-only (18+) Minecraft plugin. "
                    "Players choose to play her \"little\", who wears diapers and is looked after like a small child. It is a consensual game.\n\n"
                    f"Her mood: {mood} = {MOODS[mood]}.\nSituation: {SITUATION[cat]}.\n\n"
                    "Lines she already has (match this voice, do NOT repeat or lightly reword them):\n"
                    + "\n".join("- " + x for x in have + keep) + "\n\n"
                    f"Write {WANT + 6} NEW lines for this exact situation and mood. Rules:\n"
                    "- one sentence or two short ones, at most 100 characters\n"
                    "- NO cursing or foul language of any kind, nothing sexual\n"
                    "- she calls herself \"Nanny\" or \"I\"\n"
                    "- start the lines in different ways; do not reuse the same opening words\n"
                    "- no emojis, no double quotes, no asterisks\n"
                    f"- you may use these placeholders exactly as written, and no others: {' '.join(sorted(allowed)) or '(none)'}"
                    " ({little} = the little's name; {you} = literally the word you, never a name; {pet} = a pet name)\n"
                    + ("- EVERY line must contain {ore} (the ore's name, e.g. \"diamond ore\") and {where} (e.g. \"ahead on your left, "
                       "about 6 blocks away\" or \"right above you\"). {where} must never start a sentence, and neither placeholder may come "
                       "directly after a full stop, exclamation mark or question mark, except {ore} as the very first word. "
                       "Do not name any particular ore yourself.\n" if ore else "")
                    + "Answer as JSON: {\"lines\": [\"...\", ...]}")
                try: got = ask(prompt)
                except Exception as e:
                    print("  request failed:", e, flush=True); continue
                for g in got:
                    g = " ".join(str(g).split()).replace("’", "'").replace("—", ",").replace("–", ",")
                    n = norm(g)
                    if not (8 <= len(g) <= 110) or '"' in g or "*" in g or BANNED.search(g): continue
                    if set(re.findall(r"\{[^}]*\}", g)) - allowed: continue
                    if ore and ("{ore}" not in g or "{where}" not in g or g.startswith("{where}")
                                or re.search(r"[.!?] \{(ore|where)\}", g)): continue
                    if re.search(r"[,] \{you\}[.!?,]|^\{you\}[,!]", g): continue  # {you} used as a name
                    if n in seen: continue
                    op = " ".join(n.split()[:2])
                    if openings[op] >= 2: continue
                    seen.add(n); openings[op] += 1; keep.append(g)
                    if len(keep) >= WANT: break
            result[mood] = keep
            print(f"{cat} {mood}: {len(keep)}", flush=True)
        json.dump(result, io.open(os.path.join(out, cat + ".json"), "w", encoding="utf-8"), indent=1, ensure_ascii=False)

main()
