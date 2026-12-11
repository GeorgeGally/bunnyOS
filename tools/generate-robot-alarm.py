#!/usr/bin/env python3
"""Original gentle robot beep sequence, with raised-cosine edges and loop silence."""
import math,struct,wave
from pathlib import Path
rate=22050
samples=[0.] * int(.08*rate)
for freq,duration,gap in [(660,.13,.10),(880,.13,.10),(1100,.20,.25),(880,.13,.10),(1100,.24,1.4)]:
 for i in range(int(duration*rate)):
  t=i/rate
  edge=min(1,t/.018,(duration-t)/.035)
  envelope=(1-math.cos(math.pi*max(0,edge)))/2
  samples.append(.42*envelope*(math.sin(2*math.pi*freq*t)+.12*math.sin(2*math.pi*freq*2*t)))
 samples += [0.]*int(gap*rate)
out=Path(__file__).resolve().parents[1]/'app/src/main/res/raw/alarm_robot.wav'
with wave.open(str(out),'wb') as f:
 f.setparams((1,2,rate,0,'NONE','not compressed'))
 f.writeframes(struct.pack('<'+'h'*len(samples),*(round(s*32767) for s in samples)))
