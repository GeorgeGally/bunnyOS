#!/usr/bin/env python3
"""Generate the original bunnyOS alarm cues. Voice input is a mono 22050Hz WAV.

On macOS: say -v Samantha -r 195 -o /tmp/voice.aiff 'Get up! Get up!'
afconvert -f WAVE -d LEI16@22050 /tmp/voice.aiff /tmp/voice.wav
python3 tools/generate-alarm-sounds.py /tmp/voice.wav

The trumpet is an original C-major fanfare. The rooster is a bundled CC0
recording prepared separately by prepare-rooster-sound.py and is not overwritten.
"""
import math
import struct
import sys
import wave
from pathlib import Path

RATE = 22050
ROOT = Path(__file__).resolve().parents[1] / 'app/src/main/res/raw'

def write(name, data):
    peak = max(abs(x) for x in data) or 1
    with wave.open(str(ROOT / f'alarm_{name}.wav'), 'wb') as f:
        f.setparams((1, 2, RATE, 0, 'NONE', 'not compressed'))
        f.writeframes(b''.join(struct.pack('<h', int(x / peak * 24000)) for x in data))

def silence(seconds):
    return [0.] * int(RATE * seconds)

with wave.open(sys.argv[1], 'rb') as f:
    assert f.getnchannels() == 1 and f.getframerate() == RATE and f.getsampwidth() == 2
    raw = f.readframes(f.getnframes())
    voice = struct.unpack('<' + 'h' * (len(raw) // 2), raw)
# Slightly raise the voice, without relying on TTS being installed on the watch.
voice = [voice[min(len(voice) - 1, int(i * 1.14))] for i in range(int(len(voice) / 1.14))]
write('bunny', silence(.1) + voice + silence(1.4))

# Preserve the recorded rooster. Regenerate it with tools/prepare-rooster-sound.py.

fanfare = silence(.1)
for freq, duration in [(523.25, .16), (523.25, .16), (523.25, .20), (659.25, .26), (783.99, .64)]:
    for i in range(int(RATE * duration)):
        t = i / RATE
        phase = 2 * math.pi * freq * t + .012 * math.sin(2 * math.pi * 5 * t)
        envelope = min(1, t / .015, (duration - t) / .045)
        fanfare.append(envelope * sum(math.sin(phase * h) * amp for h, amp in [(1, .6), (2, .8), (3, .5), (4, .3), (5, .12)]))
    fanfare += silence(.045)
write('trumpet', fanfare + silence(1.4))
