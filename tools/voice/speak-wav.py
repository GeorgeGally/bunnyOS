#!/usr/bin/env python3
"""Saves what the gateway's voice sends as a plain 16-bit WAV, untouched, and checks it. Invented sentences only.

  tools/voice/speak-wav.py <token-file> <base-url> <out.wav> ["text"] [friend]

The stream has no header: it is raw 16-bit little-endian mono PCM. Opened as 8-bit, big-endian or one byte off it sounds
like harsh noise, "1-bit". The token is read from the file and never printed. Exit 1 when the sound looks wrong.
"""
import array, math, re, sys, urllib.request, wave


def samples(raw, skip=0, swap=False):
    raw = raw[skip:]
    a = array.array('h', raw[:len(raw) // 2 * 2])
    if swap != (sys.byteorder == 'big'):
        a.byteswap()
    return a


def smooth(a):
    """How alike neighbouring samples are: near 1 for speech, near 0 for noise."""
    power = sum(x * x for x in a) or 1
    return sum(x * y for x, y in zip(a, a[1:])) / power


def db(x):
    return 20 * math.log10(max(x, 1) / 32768)


def check(raw, rate):
    a = samples(raw)
    if not a:
        return 'FAIL no sound', False
    peak = max(map(abs, a))
    rms = math.sqrt(sum(x * x for x in a) / len(a))
    clipped = sum(abs(x) >= 32767 for x in a)
    likes = {'little-endian': smooth(a), 'big-endian': smooth(samples(raw, swap=True)), 'one byte off': smooth(samples(raw, skip=1))}
    best = max(likes, key=likes.get)
    # speech is never this loud on average: 8-bit data read as 16-bit is
    ok = best == 'little-endian' and likes[best] > .5 and db(rms) < -8 and len(raw) % 2 == 0 and clipped < len(a) / 10000
    return (f'{"OK" if ok else "FAIL"} {len(a) / rate:.1f} s, {rate} Hz 16-bit mono, {len(raw)} bytes, peak {db(peak):.1f} dBFS, '
            f'rms {db(rms):.1f} dBFS, {clipped} clipped, {len(set(a))} different levels, reads best as {best} ({likes[best]:.2f})'), ok


def main():
    if len(sys.argv) < 4:
        sys.exit(__doc__)
    token_file, base, out = sys.argv[1:4]
    text = sys.argv[4] if len(sys.argv) > 4 else 'Hello! The moon is very round tonight. I think it looks like a big shiny pancake.'
    friend = sys.argv[5] if len(sys.argv) > 5 else 'bunny'
    with open(token_file) as f:
        token = f.readline().strip()
    import json
    ask = urllib.request.Request(base.rstrip('/') + '/v1/speak', json.dumps({'text': text, 'friend': friend}).encode(),
                                 {'authorization': 'Bearer ' + token, 'content-type': 'application/json'})
    with urllib.request.urlopen(ask, timeout=30) as r:
        kind, raw = r.headers.get('content-type', ''), r.read()
    rate = int((re.search(r'rate=(\d+)', kind) or [0, 24000])[1])
    with wave.open(out, 'wb') as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(rate)
        w.writeframes(raw[:len(raw) // 2 * 2])
    line, ok = check(raw, rate)
    print(f'{line}; sent as "{kind}"; saved {out}')
    sys.exit(0 if ok else 1)


if __name__ == '__main__':
    main()
