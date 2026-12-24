#!/usr/bin/env python3
"""Create only an isolated diagnostic oscillator sample (no songs or recordings).
The SF2 is temporary test data, not a bundled instrument pack.
"""
import math, struct, sys
from pathlib import Path

def pack(fmt,*a): return struct.pack("<"+fmt,*a)
def chunk(name, data): return name+pack("I",len(data))+data+(b"\0" if len(data)&1 else b"")
def listchunk(kind,*children): return chunk(b"LIST",kind+b"".join(children))
def name(s): return s.encode("ascii")[:20].ljust(20,b"\0")
def text(s):
    v=s.encode("ascii")+b"\0"; return v+(b"\0" if len(v)&1 else b"")
# 168 frames at 44100 Hz near middle C. Integer periods and guards.
period=168; length=period*40; loop_start=period*2; loop_end=period*38
samples=[int(14000*math.sin(2*math.pi*i/period)) for i in range(length)]+[0]*46
smpl=pack("%dh"%len(samples),*samples)
def ph(n,prog,bank,bag): return name(n)+pack("HHHIII",prog,bank,bag,0,0,0)
def inst(n,bag): return name(n)+pack("H",bag)
def gen(op,val): return pack("Hh",op,val)
def sh(n,start,end,l0,l1,sr,root): return name(n)+pack("IIIIIBbHH",start,end,l0,l1,sr,root,0,0,1)
info=listchunk(b"INFO",chunk(b"ifil",pack("HH",2,1)),chunk(b"isng",text("EMU8000")),chunk(b"INAM",text("VA diagnostic only")))
sdta=listchunk(b"sdta",chunk(b"smpl",smpl))
pdta=listchunk(b"pdta",
 chunk(b"phdr",ph("Diagnostic A",0,0,0)+ph("Diagnostic B",1,0,1)+ph("EOP",0,0,2)),
 chunk(b"pbag",pack("HHHHHH",0,0,1,0,2,0)),
 chunk(b"pmod",bytes(10)),chunk(b"pgen",gen(41,0)+gen(41,0)+gen(0,0)),
 chunk(b"inst",inst("Diagnostic oscillator",0)+inst("EOI",1)),
 chunk(b"ibag",pack("HHHH",0,0,3,0)),
 chunk(b"imod",bytes(10)),chunk(b"igen",gen(38,-3600)+gen(54,1)+gen(53,0)+gen(0,0)),
 chunk(b"shdr",sh("Diagnostic tone",0,length,loop_start,loop_end,44100,60)+sh("EOS",len(samples),len(samples),len(samples),len(samples),44100,60)))
Path(sys.argv[1]).write_bytes(chunk(b"RIFF",b"sfbk"+info+sdta+pdta))
