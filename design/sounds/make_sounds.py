"""Synthesizes RetroCrate's original UI sounds (DESIGN.md §1 Delight). Run with python3 -I.

Short, soft, tuned blips in the spirit of console menus. All original synthesis: sine/triangle
partials with fast attacks and exponential decays. Output: app/src/main/res/raw/ui_*.wav
"""
import os, sys, wave
import numpy as np

SR = 44100
OUT = sys.argv[1] if len(sys.argv) > 1 else "app/src/main/res/raw"

def tone(freq, dur, decay=18.0, partials=((1, 1.0), (2, 0.18), (3, 0.06)), attack=0.002, sweep_to=None):
    t = np.arange(int(SR * dur)) / SR
    f = freq if sweep_to is None else freq * (sweep_to / freq) ** (t / dur)
    phase = 2 * np.pi * np.cumsum(f) / SR
    sig = sum(a * np.sin(k * phase) for k, a in partials)
    env = np.minimum(1.0, t / attack) * np.exp(-decay * t)
    return sig * env

def seq(*notes, gap=0.0):
    """notes: (start_seconds, samples)"""
    end = max(int(s * SR) + len(x) for s, x in notes)
    out = np.zeros(end + int(0.02 * SR))
    for s, x in notes:
        i = int(s * SR)
        out[i:i + len(x)] += x
    return out

def write(name, sig, gain):
    sig = sig / max(1e-9, np.abs(sig).max()) * gain
    fade = int(0.004 * SR)
    sig[-fade:] *= np.linspace(1, 0, fade)
    data = (sig * 32767).astype("<i2").tobytes()
    with wave.open(os.path.join(OUT, f"ui_{name}.wav"), "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(SR); w.writeframes(data)

C5, E5, G5, C6, D6, E6, G6, A6, C7 = 523.25, 659.25, 783.99, 1046.5, 1174.7, 1318.5, 1568.0, 1760.0, 2093.0

def highpass(x, cutoff):
    """One-pole high-pass: strips sub-bass mud small speakers can't play anyway."""
    rc = 1 / (2 * np.pi * cutoff); a = rc / (rc + 1 / SR)
    y = np.zeros_like(x)
    for i in range(1, len(x)):
        y[i] = a * (y[i - 1] + x[i] - x[i - 1])
    return y

def click(dur=0.004, seed=7, bright=0.6):
    """A mechanical transient: a few ms of noise, high-passed (first difference) and slightly
    smoothed, with a near-instant attack and very fast decay."""
    rng = np.random.default_rng(seed)
    n = int(SR * dur)
    x = rng.standard_normal(n)
    x = np.diff(x, prepend=0) * bright + x * (1 - bright)  # tilt toward the highs
    x = np.convolve(x, np.ones(7) / 7, mode="same")         # take off the hiss: centre ~2-5 kHz
    t = np.arange(n) / SR
    return x * np.exp(-t / (dur / 4))

# Focus moved: tactile, like a wheel clicking into a detent. A sharp noise transient, a short low
# "knock" for body (pitched where handheld speakers can actually reproduce it), and only a faint
# pip on top. Played a lot, so it's short and quiet.
move = seq(
    (0.0, click(0.005, bright=0.35) * 0.8),
    (0.0, tone(440, 0.030, decay=150, partials=((1, 1.0), (2, 0.35), (3, 0.1)), attack=0.0006)),
    (0.0005, tone(1250, 0.020, decay=190, partials=((1, 1.0),), attack=0.0005) * 0.25),
)
write("move", highpass(move[: int(0.045 * SR)], 350), 0.42)
# Select / open: quick rising pair.
write("select", seq((0, tone(C6, 0.07, decay=45)), (0.045, tone(G6, 0.11, decay=30))), 0.45)
# Back: the same pair, falling.
write("back", seq((0, tone(G5, 0.07, decay=45)), (0.045, tone(C5, 0.11, decay=32))), 0.42)
# Tab switch: a soft upward pop.
write("tab", tone(E5, 0.07, decay=40, sweep_to=E6, partials=((1, 1.0), (2, 0.1))), 0.4)
# Install: a bright rising arpeggio that rings out — the payoff sound.
write("install", seq(*[(i * 0.055, tone(f, 0.32, decay=11)) for i, f in enumerate((C6, E6, G6, C7))]), 0.5)
# Download finished: two-note chime.
write("complete", seq((0, tone(G6, 0.4, decay=9)), (0.09, tone(C7, 0.5, decay=8))), 0.45)
# Error / nothing there: low, dull, unmistakable but not harsh.
write("error", seq((0, tone(330, 0.09, decay=30, partials=((1, 1), (3, 0.3)))), (0.08, tone(311, 0.14, decay=25, partials=((1, 1), (3, 0.3))))), 0.4)
print("ok")
