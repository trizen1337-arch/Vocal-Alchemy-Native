import csv,glob,hashlib,json,os,struct,wave
from pathlib import Path
import numpy as np
from scipy.signal import resample_poly
root=Path('beatbox-work'); raw=root/'raw'; out=root/'out'; out.mkdir(exist_ok=True)
# Four explicitly annotated examples per class, each with at least 0.38 s until next onset.
mapping=[('Kick',8,'Vocal kick 1'),('Snare',23,'Vocal snare 1'),('Snare',2,'Vocal snare 2'),('HHclosed',2,'Closed vocal hat 1'),('Kick',17,'Vocal kick 2'),('Snare',5,'Vocal snare 3'),('HHclosed',5,'Closed vocal hat 2'),('HHopened',14,'Open vocal hat 1'),('Kick',23,'Vocal kick 3'),('Kick',2,'Vocal kick 4'),('Snare',13,'Vocal snare 4'),('HHclosed',20,'Closed vocal hat 3'),('HHopened',11,'Open vocal hat 2'),('HHclosed',23,'Closed vocal hat 4'),('HHopened',23,'Open vocal hat 3'),('HHopened',8,'Open vocal hat 4')]
manifest=[]; pcm=[]
for i,(kind,j,name) in enumerate(mapping):
 p=raw/f'P10_{kind}_Personal.wav'
 with wave.open(str(p)) as w:
  assert w.getnchannels()==1 and w.getsampwidth()==2; fs=w.getframerate(); x=np.frombuffer(w.readframes(w.getnframes()),'<i2').astype(float)/32768
 rows=list(csv.reader(p.with_suffix('.csv').open())); start=float(rows[j][0]); next_on=float(rows[j+1][0]) if j+1<len(rows) else len(x)/fs
 a=max(0,round((start-.006)*fs)); b=min(len(x),round((min(start+.29,next_on-.035))*fs))
 assert b>a and b/fs<next_on
 y=x[a:b].copy(); y-=np.mean(y)
 # Short fades avoid click boundaries; peak normalization is per hit, not a claimed velocity layer.
 n=int(.002*fs); m=int(.035*fs); y[:n]*=np.linspace(0,1,n); y[-m:]*=np.linspace(1,0,m)
 y=resample_poly(y,160,147); y*=.78/max(abs(y)); samples=np.round(y*32767).astype('<i2'); assert max(abs(samples.astype(int)))<32767
 f=out/f'{i:02d}.wav'
 with wave.open(str(f),'wb') as w: w.setparams((1,2,48000,0,'NONE','not compressed')); w.writeframes(samples.tobytes())
 pcm.append(samples)
 manifest.append(dict(pad=i,midi=48+i,name=name,source=p.name,annotation_row=j+1,label=rows[j][1],start_sec=a/fs,end_sec=b/fs,frames=len(samples),peak=int(max(abs(samples.astype(int)))),rms=round(float(np.sqrt(np.mean(samples.astype(float)**2))),1),source_sha256=hashlib.sha256(p.read_bytes()).hexdigest(),wav_sha256=hashlib.sha256(f.read_bytes()).hexdigest()))
def p(fmt,*v):return struct.pack('<'+fmt,*v)
def name(x):return x.encode('ascii')[:20].ljust(20,b'\0')
def chunk(tag,payload):return tag.encode()+p('I',len(payload))+payload+(b'\0' if len(payload)%2 else b'')
def listchunk(tag,*parts):return chunk('LIST',tag.encode()+b''.join(parts))
def textchunk(tag,txt):
 data=txt.encode()+bytes(1);return chunk(tag,data+bytes(len(data)%2))
info=listchunk('INFO',chunk('ifil',p('HH',2,1)),textchunk('isng','EMU8000'),textchunk('INAM','Deivox Beatbox Keys'),textchunk('ICRD','2026-12-31'),textchunk('IENG','Alejandro Delgado / AVP dataset; clip preparation by Deivox'),textchunk('ICMT','CC BY 4.0 https://doi.org/10.5281/zenodo.3250230'))
smpl=bytearray(); sh=bytearray(); gen=bytearray(); bags=bytearray()
for i,y in enumerate(pcm):
 pos=len(smpl)//2; end=pos+len(y); smpl+=y.tobytes()+bytes(92); key=48+i
 sh+=p('20sIIIIIBbHH',name(mapping[i][2]),pos,end,pos+8,end-8,48000,key,0,0,1)
 bags+=p('HH',len(gen)//4,0)
 gen+=p('HBB',43,key,key)+p('Hh',38,0)+p('HH',58,key)+p('HH',53,i)
bags+=p('HH',len(gen)//4,0);gen+=bytes(4)
pos=len(smpl)//2;sh+=p('20sIIIIIBbHH',name('EOS'),pos,pos,pos,pos,48000,0,0,0,1)
pdta=listchunk('pdta',chunk('phdr',p('20sHHHIII',name('Beatbox Keys'),0,0,0,0,0,0)+p('20sHHHIII',name('EOP'),0,0,1,0,0,0)),chunk('pbag',p('HHHH',0,0,1,0)),chunk('pmod',bytes(10)),chunk('pgen',p('HH',41,0)+bytes(4)),chunk('inst',p('20sH',name('Beatbox Kit'),0)+p('20sH',name('EOI'),16)),chunk('ibag',bags),chunk('imod',bytes(10)),chunk('igen',gen),chunk('shdr',sh))
sf=chunk('RIFF',b'sfbk'+info+listchunk('sdta',chunk('smpl',smpl))+pdta); (out/'beatbox-keys-1.sf2').write_bytes(sf)
(out/'manifest.json').write_text(json.dumps(dict(id='beatbox-1',name='Human percussion · Vocal',license='CC BY 4.0',source='https://doi.org/10.5281/zenodo.3250230',mirror='https://github.com/arul28/BEATBOX/tree/ed1613afbb3437de96608b6365f78f8c2eebf533/AVP-LVT_Dataset/AVP_Dataset/Personal/Participant_10',processing='Selected annotated class-only onsets; 6 ms preroll, up to 290 ms after onset, DC removal, fades, resample to 48 kHz mono PCM16, individual peak normalization; no model, no voice clone',samples=manifest,sf2_sha256=hashlib.sha256(sf).hexdigest()),indent=2)+'\n')
print('WAVs',len(pcm),'SF2',len(sf),'WAV frames',sum(len(y) for y in pcm))
