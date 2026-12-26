"""Puts invented names into the demo town where it has real ones, for pictures strangers will see."""
import sys
p = sys.argv[1]; s = open(p).read()
for a, b in [("SotS the Artist", "Sunny Side"), ("Be like water. Independent, from the bay.", "Songs from the back porch."), ("Bay City, MI", "Lakeside"),
             ("youtube.com/@sotstheartist", "youtube.com/@example"), ("Unity Among Humans", "Night Owls"), ("South Wicked", "Second Wind"), ("#southwicked #369", "#secondwind"), ("Bay City", "Lakeside")]:
    if a not in s: print("Not in the town any more:", a)
    s = s.replace(a, b)
open(p, "w").write(s)
