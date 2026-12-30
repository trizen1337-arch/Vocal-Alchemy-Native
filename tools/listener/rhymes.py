#!/usr/bin/env python3
"""Writes social/worker/src/listener/sounds.js: how common English words sound,
as far as rhyme cares. Needs: pip install cmudict wordfreq

With a second path it writes the same words for the app as well, the most common
first, so that a rhyme people know comes before one nobody says:
  rhymes.py social/worker/src/listener/sounds.js app/src/main/assets/barvis/rhymes.txt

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
if len(sys.argv) > 2:
    # Barvis never offers a slur, whatever it rhymes with. Whoever writes one gets no list for it either.
    import re
    never = re.compile(r'^(nigg|fagg?|kike|spic$|spics$|chink|gook|trann|retard|coon$|coons$|dyke|wetback|paki$|rape|raping|rapist|molest|pedo)')
    how = dict(out)
    # Two letters are a word only when they are one, and nobody ends a line on "dr".
    short = set('a i go no so do me be we he my by up in on at it is if as am us to of or an oh yo ex ox ma pa hi'.split())
    cut = set('inc etc st dr mr mrs vs prof jr sr ltd corp dept ave blvd feb mon tue wed thu sep oct nov dec jan aug'.split())
    rows = [f'{w}:{how[w]}' for w in wordfreq.top_n_list('en', 30000) if w in how and not never.match(w) and w not in cut and (len(w) > 2 or w in short)]
    open(sys.argv[2], 'w').write('\n'.join(rows) + '\n'); print(len(rows), 'for the app')
