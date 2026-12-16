#!/usr/bin/env python3
"""Adds reviewed drafted lines to nanny_messages.yml.
usage: merge_lines.py <nanny_messages.yml> <out_dir> <drops.json>
drops.json = {"category": {"MOOD": [indexes the reviewer rejected]}}. Automatic rules reject more (see auto_reject)."""
import io, json, os, re, sys, collections

def auto_reject(cat, g):
    if re.search(r"\b(boy|girl|boys|girls)\b", g, re.I): return "gendered"
    if re.search(r"\b(a|an) [a-z]+,? ?[a-z]* ?\{little\}", g): return "name used as a noun"
    if re.search(r"\{little\} thing", g): return "name used as a noun"
    if "{time}" in g:
        if re.search(r"\{time\}s", g) or not re.search(r"\b(a|an|this|such a) ([a-z]+ )\{time\}", g): return "time placeholder misuse"
    if cat.startswith("ore_spot"):
        if not re.search(r"\{where\}(, [A-Za-z{}' ]{2,22})?[.!?]", g): return "words after {where}"
        if re.search(r"\b(look|check|peek) (closely at )?\{where\}", g, re.I): return "look {where}"
    return None

def fix(g):
    g = re.sub(r"(^|[.!?] )\{you\}", lambda m: m.group(1) + "You", g)
    return g[0].upper() + g[1:] if g and g[0].islower() else g

def main():
    path, out, drops = sys.argv[1], sys.argv[2], json.load(open(sys.argv[3]))
    lines = io.open(path, encoding="utf-8").read().split("\n")
    added = collections.Counter(); rejected = collections.Counter()
    for fn in sorted(os.listdir(out)):
        if not fn.endswith(".json"): continue
        cat = fn[:-5]; data = json.load(io.open(os.path.join(out, fn), encoding="utf-8"))
        for mood, new in data.items():
            keep = []
            for i, g in enumerate(new):
                if i in drops.get(cat, {}).get(mood, []): rejected["reviewer"] += 1; continue
                why = auto_reject(cat, g)
                if why: rejected[why] += 1; continue
                keep.append(fix(g))
            # find the mood block of this category
            start = next(i for i, l in enumerate(lines) if l.startswith(cat + ":"))
            m = next(i for i in range(start + 1, len(lines)) if lines[i] == "  " + mood + ":")
            end = m + 1
            while end < len(lines) and lines[end].startswith("    - "): end += 1
            have = {l.strip()[3:-1] for l in lines[m + 1:end]}
            keep = [k for k in keep if k not in have]
            lines[end:end] = ['    - "' + k + '"' for k in keep]
            added[cat + " " + mood] = len(keep)
    io.open(path, "w", encoding="utf-8").write("\n".join(lines))
    tot = sum(added.values()); print("added", tot, "rejected", dict(rejected))
    low = {k: v for k, v in added.items() if v < 6}
    print("fewer than 6 added:", low)

main()
