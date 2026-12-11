# Recorded rooster

- Recording: Rooster Crow 1, BenjaminNelan (2018).
- Original author and license: https://freesound.org/people/BenjaminNelan/sounds/435508/
- License: CC0 1.0, https://creativecommons.org/publicdomain/zero/1.0/
- Downloaded WAV mirror: https://slapalert.com/assets/sounds/rooster.6296a198.wav
- Mirror attribution: https://slapalert.com/sounds/rooster

The mirror supplies a two-second mono WAV. Its bytes are retained as
`rooster-original.wav`. Run `python3 tools/prepare-rooster-sound.py` to regenerate
the Android resource. Preparation preserves pitch and dynamics, filters low rumble
and excess hiss, applies short fades, sets peak level to -6 dBFS and appends 1.5
seconds of silence. No network or TTS is needed during app playback.
