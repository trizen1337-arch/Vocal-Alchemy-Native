"""The demo town under names that belong to nobody, and its main beat in the tempo of the tune it plays here."""
import sys
p = sys.argv[1]; s = open(p).read()
for a, b in [("SotS the Artist", "Sunny Side"), ("Be like water. Independent, from the bay.", "Songs from the back porch."), ("Bay City, MI", "Lakeside"), ("youtube.com/@sotstheartist", "youtube.com/@example"), ("Unity Among Humans", "Night Owls"), ("South Wicked", "Second Wind"), ("#southwicked #369", "#secondwind"), ("Bay City", "Lakeside"),
             ("'Hard Booming', 142, 'trap'", "'Hard Booming', 86, 'boom-bap'"), ("'#1a1a2e', 'F#m')", "'#1a1a2e', 'Em')")]:
    if a not in s: print("DID not find", a)
    s = s.replace(a, b)
open(p, "w").write(s)
