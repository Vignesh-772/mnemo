#!/usr/bin/env python3
"""Synthesises Mnemo's notification sounds into shared-assets/sounds.

Generated rather than licensed, so the repository carries no third-party
audio. A phone speaker reproduces almost nothing below about 500 Hz, so every
sound keeps its energy in the 1-3 kHz band; a low note that sounds lovely on a
laptop is silence on a handset. Writes .wav (Android res/raw) and, through
afconvert, .caf (iOS notification sounds must be caf/aiff/wav, under 30 s).
"""
import math, os, random, subprocess, wave, zlib
import numpy as np

RATE = 44100
OUT = os.path.join(os.path.dirname(__file__), "..", "shared-assets", "sounds")


def bell(freq, dur, partials=((1, 1.0), (2.76, 0.35), (5.4, 0.12)), decay=3.0):
    t = np.arange(int(dur * RATE)) / RATE
    tone = sum(a * np.sin(2 * np.pi * freq * r * t) * np.exp(-decay * r ** 0.5 * t) for r, a in partials)
    attack = np.minimum(1, t / 0.004)
    return tone * attack


def pluck(freq, dur, damping=0.996):
    # Karplus-Strong: a noise burst through a tuned delay line rings like a string.
    n = int(dur * RATE); period = int(RATE / freq)
    buf = np.random.uniform(-1, 1, period); out = np.zeros(n)
    for i in range(n):
        out[i] = buf[i % period]
        buf[i % period] = damping * 0.5 * (buf[i % period] + buf[(i + 1) % period])
    return out


def place(track, sound, at):
    i = int(at * RATE); track[i:i + len(sound)] += sound[: len(track) - i]


def sound(name):
    random.seed(name); np.random.seed(zlib.crc32(name.encode()))  # hash() is salted per run
    track = np.zeros(int(1.8 * RATE))
    if name == "chime":            # free default: a rising two-note bell
        place(track, bell(1318.5, 1.2), 0.0); place(track, 0.8 * bell(1975.5, 1.2), 0.14)
    elif name == "bell":
        place(track, bell(1046.5, 1.7, decay=2.2), 0.0)
    elif name == "harp":
        for k, f in enumerate((1046.5, 1318.5, 1568.0, 2093.0)):
            place(track, 0.7 * pluck(f, 1.2), 0.09 * k)
    elif name == "marimba":
        for k, f in enumerate((1174.7, 1568.0)):
            place(track, bell(f, 0.6, partials=((1, 1.0), (4.0, 0.25)), decay=9.0), 0.16 * k)
    elif name == "wind":           # wind chimes: a loose cluster of high bells
        for k in range(6):
            f = random.choice((1567.98, 1760.0, 2093.0, 2349.3, 2637.0))
            place(track, 0.45 * bell(f, 1.2, decay=3.5), 0.08 * k + random.uniform(0, 0.05))
    elif name == "piano":
        place(track, bell(1046.5, 1.6, partials=((1, 1.0), (2, 0.4), (3, 0.2), (4, 0.1)), decay=2.6), 0.0)
    elif name == "drop":           # a water drop: a fast upward pitch sweep
        t = np.arange(int(0.35 * RATE)) / RATE
        f = 900 + 1500 * (t / t[-1]) ** 0.6
        place(track, np.sin(2 * np.pi * np.cumsum(f) / RATE) * np.exp(-11 * t), 0.0)
        place(track, 0.5 * bell(2093.0, 0.8, decay=6.0), 0.12)
    peak = np.max(np.abs(track)) or 1
    track = track / peak * 0.7   # -3 dBFS headroom
    end = np.nonzero(np.abs(track) > 0.003)[0][-1] + RATE // 20
    return track[:end]


def main():
    os.makedirs(OUT, exist_ok=True)
    for name in ("chime", "bell", "harp", "marimba", "wind", "piano", "drop"):
        pcm = (sound(name) * 32767).astype("<i2")
        wav = os.path.join(OUT, f"{name}.wav")
        with wave.open(wav, "wb") as w:
            w.setnchannels(1); w.setsampwidth(2); w.setframerate(RATE); w.writeframes(pcm.tobytes())
        subprocess.run(["afconvert", "-f", "caff", "-d", "ima4", wav, os.path.join(OUT, f"{name}.caf")], check=True)
        spec = np.abs(np.fft.rfft(pcm.astype(float))); freqs = np.fft.rfftfreq(len(pcm), 1 / RATE)
        share = spec[freqs >= 500].sum() / spec.sum()
        print(f"{name}: {len(pcm) / RATE:.2f}s, {share:.0%} of energy at or above 500 Hz")


if __name__ == "__main__":
    main()
