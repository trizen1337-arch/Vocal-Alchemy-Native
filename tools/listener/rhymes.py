#!/usr/bin/env python3
"""Writes social/worker/src/listener/sounds.js: how common English words sound,
as far as rhyme cares. Needs: pip install cmudict wordfreq

One letter for each vowel sound from the front to the back of a word, then the
consonants after the last one. "kitchen" is "ia.n", "mission" is "ia.n" too.
The sounds are from the CMU Pronouncing Dictionary (BSD-style licence), which
words are common from wordfreq (Apache 2.0, its data CC BY-SA 4.0)."""
import sys, cmudict, wordfreq
V = dict(AA='o', AE='A', AH='a', AO='o', AW='w', AY='I', EH='e', ER='r', EY='E', IH='i', IY='y', OW='O', OY='Y', UH='u', UW='U')
C = dict(T='t', D='t', K='k', G='k', P='p', B='p', F='f', V='f', TH='f', DH='f', S='s', Z='s', SH='S', ZH='S', CH='S', JH='S', M='n', N='n', NG='n', L='l', R='r', W='w', Y='j', HH='h')
d = cmudict.dict(); out = []
for w in wordfreq.top_n_list('en', 30000):
    if not w.isalpha() or not w.isascii() or w not in d: continue
    p = d[w][0]; key = ''; tail = ''; stress = 0; n = 0
    for x in p:
        if x[-1].isdigit():
            key += V[x[:-1]]; tail = ''; n += 1
            if x[-1] != '0': stress = n
        else: tail += C[x]
    out.append((w, f"{key}{'' if not tail else '.' + tail}{'' if stress == n else '-' + str(n - stress)}"))
out.sort()
text = ' '.join(f'{w}:{k}' for w, k in out)
open(sys.argv[1], 'w').write("// Made by tools/listener/rhymes.py. From the CMU Pronouncing Dictionary, (c) 1993-2015 Carnegie Mellon University,\n// BSD-style licence; which words are common is from wordfreq by Robyn Speer, CC BY-SA 4.0.\nexport const SOUNDS = '" + text + "';\n")
print(len(out), len(text))
