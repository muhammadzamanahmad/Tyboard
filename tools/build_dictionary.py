#!/usr/bin/env python3
"""Builds app/src/main/assets/dict_en.txt and bigrams_en.txt.

Inputs (not committed, see NOTICE.md for licences):
  --freq    SymSpell frequency_dictionary_en_82_765.txt        (MIT)
  --bigram  SymSpell frequency_bigramdictionary_en_243_342.txt (MIT)
  --hunspell-dic / --hunspell-aff  en_US Hunspell dictionary    (SCOWL, permissive)
  --old-dict / --old-bigrams       the previous hand-made assets (contractions, curated pairs)

Output dict format: first line "#pool=<N>", then one word per line, most frequent first.
The first N words are the "pool" used to propose corrections; the rest are only used to recognise
valid words (so that rare but correct words are never "corrected").
"""
import argparse, re, collections

ap = argparse.ArgumentParser()
ap.add_argument("--freq"); ap.add_argument("--bigram")
ap.add_argument("--hunspell-dic"); ap.add_argument("--hunspell-aff")
ap.add_argument("--old-dict"); ap.add_argument("--old-bigrams")
ap.add_argument("--out-dir")
ap.add_argument("--pool", type=int, default=50000)
a = ap.parse_args()

# ---- Hunspell expansion (single prefix OR suffix; enough to validate word forms) --------------------
rules = collections.defaultdict(list)  # flag -> [(kind, strip, add, cond_regex)]
for line in open(a.hunspell_aff, encoding="utf-8"):
    p = line.split()
    if len(p) >= 5 and p[0] in ("PFX", "SFX"):
        kind, flag, strip, add, cond = p[0], p[1], p[2], p[3], p[4]
        strip = "" if strip == "0" else strip
        add = add.split("/")[0]
        add = "" if add == "0" else add
        rx = re.compile((cond + "$") if kind == "SFX" else ("^" + cond)) if cond != "." else None
        rules[flag].append((kind, strip, add, rx))

valid = set()
lines = open(a.hunspell_dic, encoding="utf-8").read().splitlines()[1:]
for ln in lines:
    ln = ln.split("\t")[0]
    word, _, flags = ln.partition("/")
    if not word or not word[0].islower():
        continue  # skip proper nouns / abbreviations
    if not re.fullmatch(r"[a-z']+", word):
        continue
    valid.add(word)
    for f in flags:
        for kind, strip, add, rx in rules.get(f, []):
            if kind == "SFX":
                if rx and not rx.search(word): continue
                if strip and not word.endswith(strip): continue
                w = (word[: len(word) - len(strip)] if strip else word) + add
            else:
                if rx and not rx.search(word): continue
                if strip and not word.startswith(strip): continue
                w = add + (word[len(strip):] if strip else word)
            if re.fullmatch(r"[a-z']+", w):
                valid.add(w)

# ---- frequency list ----------------------------------------------------------------------------------
freq = []
for ln in open(a.freq, encoding="utf-8-sig"):
    p = ln.split()
    if len(p) == 2 and p[1].isdigit():
        freq.append((p[0].lower(), int(p[1])))
freq.sort(key=lambda x: -x[1])

old_tokens = open(a.old_dict, encoding="utf-8").read().split()
contractions = [w for w in old_tokens if "'" in w]
slang = """lol omg btw imo idk fyi asap ok okay yeah yep yup nope hey hmm wow ya tho gonna wanna gotta kinda sorta lemme gimme dunno
cuz thx thanks pls plz bff brb tbh smh ikr np nvm rn irl fomo selfie emoji app apps wifi email online website internet
smartphone whatsapp youtube google facebook instagram twitter tiktok android iphone ipad""".split()
extra_known = set(contractions) | set(slang)

out, seen = [], set()
def add(w):
    if w not in seen:
        seen.add(w); out.append(w)

# contractions keep roughly the rank they had in the hand-made list, scaled
slots = {}
for i, w in enumerate(old_tokens):
    if "'" in w:
        slots[min(i * 5, 4000)] = slots.get(min(i * 5, 4000), []) + [w]

ranked = []
for w, c in freq:
    if not re.fullmatch(r"[a-z]+", w):
        continue
    if len(w) == 1 and w not in ("a", "i"):
        continue
    if w in valid or w in extra_known or c >= 40_000_000 and len(w) >= 2 and w in valid:
        ranked.append(w)
ranked = ranked[: a.pool]
pos = 0
for w in ranked:
    for s in sorted(k for k in slots if k <= pos and slots[k]):
        for cw in slots.pop(s):
            add(cw)
    add(w); pos += 1
for s in sorted(slots):
    for cw in slots[s]: add(cw)
for w in sorted(slang):
    add(w)
pool = len(out)
rest = sorted(w for w in valid if w not in seen and 2 <= len(w) <= 16)
for w in rest:
    add(w)

with open(a.out_dir + "/dict_en.txt", "w", encoding="utf-8") as f:
    f.write("#pool=%d\n" % pool)
    f.write("\n".join(out) + "\n")

# ---- bigrams -----------------------------------------------------------------------------------------
dictset = set(out[:pool])
nxt = collections.defaultdict(list)
for ln in open(a.bigram, encoding="utf-8-sig"):
    p = ln.split()
    if len(p) != 3 or not p[2].isdigit(): continue
    w1, w2, c = p[0].lower(), p[1].lower(), int(p[2])
    if w1 in dictset and w2 in dictset and len(w2) > 1 or (w1 in dictset and w2 in ("a", "i")):
        nxt[w1].append((c, w2))
curated = collections.OrderedDict()
for ln in open(a.old_bigrams, encoding="utf-8"):
    if ":" in ln:
        k, v = ln.split(":", 1)
        curated[k.strip()] = v.split()
rank = {w: i for i, w in enumerate(out[:pool])}
with open(a.out_dir + "/bigrams_en.txt", "w", encoding="utf-8") as f:
    keys = set(curated) | {k for k in nxt if rank.get(k, 10**9) < 20000}
    for k in sorted(keys, key=lambda x: rank.get(x.split()[-1], 10**9)):
        lst = list(curated.get(k, []))
        for c, w in sorted(nxt.get(k, []), reverse=True):
            if w not in lst: lst.append(w)
            if len(lst) >= 6: break
        if lst: f.write("%s: %s\n" % (k, " ".join(lst[:6])))
print("pool", pool, "total", len(out), "valid forms", len(valid))
