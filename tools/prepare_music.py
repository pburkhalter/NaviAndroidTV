#!/usr/bin/env python3
"""Background music for Start: the owner's song (art/music/<name>.mp3) → app/src/main/assets/sounds/music.m4a.

Decodes with macOS afconvert, normalises the peak to -1.5 dBFS (the generated songs are mastered very quietly,
peak about -15 dBFS) and encodes AAC-LC 128 kbit/s stereo. Usage: python3 -I tools/prepare_music.py [art/music/x.mp3]
"""
import array, math, os, subprocess, sys, tempfile, wave

src = sys.argv[1] if len(sys.argv) > 1 else "art/music/waldlicht.mp3"
out = "app/src/main/assets/sounds/music.m4a"
with tempfile.TemporaryDirectory() as tmp:
    raw, norm = os.path.join(tmp, "raw.wav"), os.path.join(tmp, "norm.wav")
    subprocess.run(["afconvert", "-f", "WAVE", "-d", "LEI16@44100", src, raw], check=True)
    with wave.open(raw) as w:
        params, frames = w.getparams(), array.array("h", w.readframes(w.getnframes()))
    peak = max(max(frames), -min(frames)) or 1
    gain = 32768 * 10 ** (-1.5 / 20) / peak
    frames = array.array("h", (max(-32768, min(32767, int(round(x * gain)))) for x in frames))
    with wave.open(norm, "wb") as w:
        w.setparams(params)
        w.writeframes(frames.tobytes())
    subprocess.run(["afconvert", "-f", "m4af", "-d", "aac", "-b", "128000", "-s", "0", norm, out], check=True)
print(f"{out}: gain {20 * math.log10(gain):+.1f} dB, {os.path.getsize(out) // 1024} KB")
