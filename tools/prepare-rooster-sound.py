#!/usr/bin/env python3
"""Prepare the CC0 recorded crow; provenance is in tools/audio-sources/README.md."""
from pathlib import Path
import shutil
import struct
import subprocess
import wave

root = Path(__file__).resolve().parents[1]
source = root / 'tools/audio-sources/rooster-original.wav'
ffmpeg = shutil.which('ffmpeg')
if not ffmpeg:
    raise SystemExit('ffmpeg is required to prepare the rooster recording')
raw = subprocess.check_output([ffmpeg, '-v', 'error', '-i', str(source), '-ac', '1', '-ar', '22050',
    '-af', 'highpass=f=100,lowpass=f=6500,afade=t=in:d=0.015,afade=t=out:st=1.86:d=0.14',
    '-f', 's16le', '-'])
samples = list(struct.unpack('<' + 'h' * (len(raw) // 2), raw))
# Leave 6 dB of headroom, retaining the recording's dynamics and natural pitch.
gain = (32767 * 10 ** (-6 / 20)) / max(1, max(abs(x) for x in samples))
samples = [round(x * gain) for x in samples] + [0] * 33075
out = root / 'app/src/main/res/raw/alarm_rooster.wav'
with wave.open(str(out), 'wb') as wav:
    wav.setparams((1, 2, 22050, 0, 'NONE', 'not compressed'))
    wav.writeframes(struct.pack('<' + 'h' * len(samples), *samples))
print(out)
