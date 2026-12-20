#!/usr/bin/env python3
"""Per mood, in what share of Nanny lines each word appears (nanny_messages.yml).

Usage: tools/nanny_word_stats.py [--file PATH] [--min N] [--top N] [--words w1,w2,...] [--skip-cat weave_carrier] [--cat-prefix idle_ --cat-prefix keyword_]

Stdlib only. A "line" is one written line of any category; a word counts once per line,
as a whole word, case-insensitive, with the same tokenising as HypnoMatcher (letters,
digits, apostrophes and hyphens make a word). Placeholders such as {little} are removed first.
With --words it prints those words; otherwise the most common words per mood and the
words that are common in every mood.
"""
import argparse, re, sys, collections

def load(path, skip=(), prefixes=()):
    moods = collections.defaultdict(list)
    cat = mood = None
    for raw in open(path, encoding="utf-8"):
        if not raw.strip() or raw.lstrip().startswith("#"):
            continue
        m = re.match(r"^([A-Za-z0-9_]+):\s*$", raw)
        if m: cat, mood = m.group(1), None; continue
        m = re.match(r"^  ([A-Z_]+):\s*$", raw)
        if m: mood = m.group(1); continue
        m = re.match(r"^    - (.*)$", raw)
        if m and cat and mood and cat not in skip and (not prefixes or cat.startswith(tuple(prefixes))):
            s = m.group(1).strip()
            if len(s) >= 2 and s[0] == s[-1] and s[0] in "\"'":
                s = s[1:-1]
            moods[mood].append(s)
    return moods

def tokens(line):
    line = re.sub(r"\{[a-z_]+\}", " ", line.lower())
    out = []
    for t in re.findall(r"[a-z0-9'-]+", line):
        t = t.strip("'-")
        if t: out.append(t)
    return out

def stats(moods):
    share = {}
    for mood, lines in moods.items():
        c = collections.Counter()
        for l in lines: c.update(set(tokens(l)))
        share[mood] = (c, len(lines))
    return share

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--file", default="src/main/resources/nanny_messages.yml")
    ap.add_argument("--min", type=float, default=1.0, help="min share %% in every mood (default 1)")
    ap.add_argument("--max", type=float, default=8.0, help="max share %% in every mood (default 8)")
    ap.add_argument("--top", type=int, default=0)
    ap.add_argument("--words", default="")
    ap.add_argument("--cat-prefix", action="append", default=[], help="only categories starting with this (repeatable), e.g. idle_ keyword_")
    ap.add_argument("--skip-cat", action="append", default=["weave_carrier"])
    a = ap.parse_args()
    moods = load(a.file, a.skip_cat, a.cat_prefix)
    share = stats(moods)
    names = sorted(share)
    print("lines per mood: " + ", ".join(f"{m}={share[m][1]}" for m in names))
    def pct(w, m): c, n = share[m]; return 100.0 * c[w] / n
    if a.words:
        words = [w.strip().lower() for w in a.words.split(",") if w.strip()]
    else:
        vocab = set().union(*[set(share[m][0]) for m in names])
        words = sorted((w for w in vocab if len(w) >= 3 and all(a.min <= pct(w, m) <= a.max for m in names)),
                       key=lambda w: -min(pct(w, m) for m in names))
        if a.top: words = words[:a.top]
    print("%-14s" % "word" + "".join("%9s" % m for m in names) + "   (share of lines, %)")
    for w in words:
        print("%-14s" % w + "".join("%9.2f" % pct(w, m) for m in names))
    if not a.words: print(f"{len(words)} words with {a.min}..{a.max}% in every mood")

if __name__ == "__main__":
    main()
