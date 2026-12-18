#!/usr/bin/env python3
"""Generate the original soft walkie-talkie arrival chime (about 0.9 s, mono 22050 Hz)."""
import math
import struct
import wave
from pathlib import Path

RATE = 22050
OUT = Path(__file__).resolve().parents[1] / 'app/src/main/res/raw/walkie_chime.wav'

def note(freq, start, length, data):
    for i in range(int(length * RATE)):
        t = i / RATE
        env = min(1.0, t / 0.012) * math.exp(-t * 5.5)
        s = math.sin(2 * math.pi * freq * t) + 0.28 * math.sin(2 * math.pi * freq * 2 * t) * math.exp(-t * 4)
        j = int((start + t) * RATE)
        if j < len(data):
            data[j] += s * env

data = [0.0] * int(0.95 * RATE)
note(783.99, 0.00, 0.55, data)   # G5
note(1046.50, 0.17, 0.75, data)  # C6
peak = max(abs(x) for x in data)
fade = int(0.04 * RATE)
for i in range(fade):
    data[-1 - i] *= i / fade
with wave.open(str(OUT), 'wb') as f:
    f.setparams((1, 2, RATE, 0, 'NONE', 'not compressed'))
    f.writeframes(b''.join(struct.pack('<h', int(x / peak * 15000)) for x in data))
