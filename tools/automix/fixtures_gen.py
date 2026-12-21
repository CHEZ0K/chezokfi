#!/usr/bin/env python3
"""Deterministic fixture generator for the automix native regression suite.

Writes raw 44.1 kHz mono float WAVs plus a JSON ground truth per fixture into
tools/automix/fixtures/. The beat fixtures carry authored beat and bar times so
the harness can score the native grid; the silence fixtures carry the silence
the analyzer's own thresholds should measure, computed by a faithful port of
the analyzer's block-level logic on the same decimated signal the device feeds
the core. Run from anywhere; the output directory is resolved from this file.
"""

import json
import math
import struct
import sys
from pathlib import Path

import numpy as np

RATE = 44100
FIXTURES_DIR = Path(__file__).resolve().parent / "fixtures"
DURATION = 24.0


def band_noise(rate, amplitude, low_hz, high_hz, seed):
    n = int(0.25 * rate)
    rng = np.random.default_rng(seed)
    noise = rng.uniform(-1.0, 1.0, n)
    spectrum = np.fft.rfft(noise)
    freqs = np.fft.rfftfreq(n, 1.0 / rate)
    spectrum[(freqs < low_hz) | (freqs > high_hz)] = 0.0
    shaped = np.fft.irfft(spectrum, n)
    peak = float(np.max(np.abs(shaped)))
    if peak > 0.0:
        shaped = shaped / peak * amplitude
    return shaped.astype(np.float32)


def with_attack(burst, rate, attack):
    n = len(burst)
    attack_n = int(attack * rate)
    if attack_n <= 0 or attack_n >= n:
        return burst
    ramp = np.ones(n, dtype=np.float32)
    ramp[:attack_n] = np.linspace(0.0, 1.0, attack_n, dtype=np.float32)
    return (burst * ramp).astype(np.float32)


def kick(rate, amplitude):
    n = int(0.09 * rate)
    t = np.arange(n) / rate
    body = np.sin(2.0 * np.pi * 60.0 * t) * np.exp(-t * 36.0)
    click = band_noise(rate, 1.0, 1000.0, 3000.0, 7)[:n] * np.exp(-t * 300.0) * 0.4
    return with_attack((amplitude * (body + click)).astype(np.float32), rate, 0.012)


def snare(rate, amplitude):
    n = int(0.14 * rate)
    t = np.arange(n) / rate
    body = band_noise(rate, 1.0, 2500.0, 4500.0, 11)[:n] * np.exp(-t * 26.0)
    crack = 0.3 * np.sin(2.0 * np.pi * 3000.0 * t) * np.exp(-t * 90.0)
    return with_attack((amplitude * (body + crack)).astype(np.float32), rate, 0.025)


def hat(rate, amplitude):
    n = int(0.02 * rate)
    t = np.arange(n) / rate
    burst = band_noise(rate, 1.0, 3000.0, 5000.0, 3)[:n] * np.exp(-t * 220.0)
    return with_attack((amplitude * burst).astype(np.float32), rate, 0.005)


def chord(rate, amplitude, hz):
    n = int(0.16 * rate)
    t = np.arange(n) / rate
    wave = sum(0.3 * np.sin(2.0 * np.pi * f * t) for f in (hz, hz * 1.25, hz * 1.5))
    return with_attack((amplitude * wave * np.exp(-t * 22.0)).astype(np.float32), rate, 0.02)


def add_into(pcm, burst, at):
    start = int(at * RATE)
    end = min(len(pcm), start + len(burst))
    if start < len(pcm):
        pcm[start:end] += burst[: end - start]


def bass(rate, amplitude):
    n = int(0.35 * rate)
    t = np.arange(n) / rate
    wave = np.sin(2.0 * np.pi * 41.0 * t) + 0.3 * np.sin(2.0 * np.pi * 82.0 * t)
    return with_attack((amplitude * wave * np.exp(-t * 4.0)).astype(np.float32), rate, 0.02)


def beat_grid(bpm, duration, drift=0.0):
    interval = 60.0 / bpm
    beats = []
    t = 0.0
    while t < duration:
        beats.append(round(t, 6))
        t += interval * (1.0 + drift * t / duration)
    return beats


def build_metronome(spec, duration=DURATION, level=1.0):
    pcm = np.zeros(int(duration * RATE), dtype=np.float32)
    beats = beat_grid(spec["bpm"], duration, spec.get("drift", 0.0))
    for index, t in enumerate(beats):
        if t >= duration:
            break
        beat_at = t
        strong = index % spec["beats_per_bar"] == 0
        if spec["pattern"] == "four":
            kick_amp = spec.get("strong_kick", 0.6)
            add_into(pcm, kick(RATE, kick_amp * level), beat_at)
            if index % spec["beats_per_bar"] in (1, 3):
                add_into(pcm, snare(RATE, 0.35 * level), beat_at)
            add_into(pcm, hat(RATE, 0.16 * level), beat_at)
            if strong:
                add_into(pcm, bass(RATE, 0.8 * level), beat_at)
            eighth = t + 0.5 * (60.0 / spec["bpm"])
            if eighth < duration:
                swing = 0.5 * (60.0 / spec["bpm"]) * (0.33 if spec.get("swing") else 0.0)
                add_into(pcm, hat(RATE, 0.10 * level), min(duration - 0.05, eighth + swing))
        elif spec["pattern"] == "halftime":
            add_into(pcm, hat(RATE, 0.12 * level), beat_at)
            if strong:
                add_into(pcm, kick(RATE, 0.9 * level), beat_at)
                add_into(pcm, bass(RATE, 0.45 * level), beat_at)
            if index % 4 == 2:
                add_into(pcm, snare(RATE, 0.5 * level), beat_at)
        elif spec["pattern"] == "waltz":
            if strong:
                add_into(pcm, kick(RATE, 0.9 * level), beat_at)
                add_into(pcm, bass(RATE, 0.5 * level), beat_at)
            else:
                add_into(pcm, chord(RATE, 0.25 * level, 440.0 if index % 3 == 1 else 554.0), beat_at)
    peak = float(np.max(np.abs(pcm))) if len(pcm) else 1.0
    if peak > 0.95:
        pcm *= 0.95 / peak
    return pcm, beats


def add_noise_floor(pcm, level):
    noise = band_noise(RATE, 1.0, 2000.0, 5000.0, 5)
    while len(noise) < len(pcm):
        noise = np.concatenate([noise, noise])
    pcm += noise[: len(pcm)] * level


def decimate(pcm):
    trimmed = pcm[: len(pcm) - len(pcm) % 4]
    return trimmed.reshape(-1, 4).mean(axis=1).astype(np.float32)


def block_rms(pcm, rate, window):
    count = len(pcm) // window
    values = []
    for i in range(count):
        block = pcm[i * window : (i + 1) * window]
        values.append(math.sqrt(float(np.mean(block.astype(np.float64) ** 2))))
    return values


def percentile(values, fraction):
    ordered = sorted(values)
    return ordered[int((len(ordered) - 1) * fraction)]


def measure_head_silence(pcm, rate):
    window = round(0.25 * rate)
    windows = min(len(pcm) // window, 48)
    if windows < 2:
        return 0.0
    levels = block_rms(pcm, rate, window)[:windows]
    noise_floor = percentile(levels, 0.05)
    reference = percentile(levels, 0.85)
    if reference <= 0.0:
        return 0.0
    active = max(0.0025, min(noise_floor * 2.6, reference * 0.28), reference * 0.1)
    threshold = max(0.0015, min(active * 0.25, reference * 0.04))
    quiet = 0
    while quiet < windows and levels[quiet] < threshold:
        quiet += 1
    silence = quiet * 0.25
    if silence < 0.3:
        return 0.0
    return min(silence, 10.0)


def measure_tail_silence(pcm, rate, duration):
    window_sec = len(pcm) / rate
    if window_sec < 2.0:
        return 0.0
    window = round(0.25 * rate)
    windows = min(int(window_sec / 0.25), len(pcm) // window)
    if windows < 4:
        return 0.0
    levels = block_rms(pcm, rate, window)[:windows]
    noise_floor = percentile(levels, 0.05)
    reference = percentile(levels, 0.85)
    if reference <= 0.0:
        return 0.0
    active = max(0.0025, min(noise_floor * 2.6, reference * 0.28), reference * 0.1)
    threshold = max(0.0015, min(active * 0.25, reference * 0.04))
    quiet_start = windows
    while quiet_start > 0 and levels[quiet_start - 1] < threshold:
        quiet_start -= 1
    if quiet_start == 0:
        return 0.0
    silence = duration - (0.0 + quiet_start * 0.25)
    if silence < 0.5:
        return 0.0
    return min(silence, 12.0)


def write_wav(path, pcm, rate=RATE):
    data = pcm.astype(np.float32).tobytes()
    header = b"".join(
        [
            struct.pack("<4sI4s", b"RIFF", 36 + len(data), b"WAVE"),
            struct.pack(
                "<4sIHHIIHH",
                b"fmt ",
                16,
                3,
                1,
                rate,
                rate * 4,
                4,
                32,
            ),
            struct.pack("<4sI", b"data", len(data)),
        ]
    )
    path.write_bytes(header + data)


BEAT_SPECS = [
    {"name": "beat_120", "bpm": 120.0, "pattern": "four", "beats_per_bar": 4},
    {"name": "beat_098", "bpm": 98.0, "pattern": "four", "beats_per_bar": 4},
    {"name": "beat_140", "bpm": 140.0, "pattern": "four", "beats_per_bar": 4},
    {"name": "beat_174", "bpm": 174.0, "pattern": "four", "beats_per_bar": 4},
    {"name": "beat_drift_128", "bpm": 128.0, "pattern": "four", "beats_per_bar": 4, "drift": 0.02},
    {"name": "beat_swing_112", "bpm": 112.0, "pattern": "four", "beats_per_bar": 4, "swing": True},
    {"name": "beat_halftime_100", "bpm": 100.0, "pattern": "halftime", "beats_per_bar": 4},
    {"name": "beat_waltz_93", "bpm": 93.0, "pattern": "waltz", "beats_per_bar": 3},
    {"name": "beat_quiet_126", "bpm": 126.0, "pattern": "four", "beats_per_bar": 4, "level": 0.3},
    {"name": "beat_accent_152", "bpm": 152.0, "pattern": "four", "beats_per_bar": 4, "strong_kick": 0.95},
]

TONIC_HZ = 130.8127826502993

NOTE_NAMES = ["C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"]

MAJOR_DEGREES = [(0, True), (5, True), (7, True), (9, False)]
MINOR_DEGREES = [(0, False), (5, False), (7, True), (0, False)]
MAJOR_PAIR_DEGREES = [(0, True), (9, False), (5, True), (7, True)]
MINOR_PAIR_DEGREES = [(0, False), (8, True), (7, True), (0, False)]
RELATIVE_PAIRS = [
    (0, 0, True),
    (0, 9, False),
    (2, 11, False),
    (5, 2, True),
    (7, 4, True),
    (9, 6, False),
]

SECTION_LABELS = ["intro", "build", "drop", "breakdown", "verse", "outro"]
SECTION_LEVELS = [0.25, 0.55, 1.0, 0.14, 0.62, 0.28]

KEY_SPECS = [
    {"name": f"key_{NOTE_NAMES[t].lower().replace('#', 's')}_major", "tonic": t, "major": True}
    for t in range(12)
] + [
    {"name": f"key_{NOTE_NAMES[t].lower().replace('#', 's')}_minor", "tonic": t, "major": False}
    for t in range(12)
] + [
    {
        "name": f"key_pair_{NOTE_NAMES[major_tonic].lower().replace('#', 's')}"
        f"{'maj' if major else 'min'}",
        "tonic": major_tonic,
        "major": major,
        "degrees": MAJOR_PAIR_DEGREES if major else MINOR_PAIR_DEGREES,
    }
    for major_tonic, _, major in RELATIVE_PAIRS
]

SECTION_SPECS = [
    {"name": "section_120", "bpm": 120.0},
    {"name": "section_124", "bpm": 124.0},
    {"name": "section_128", "bpm": 128.0},
    {"name": "section_096", "bpm": 96.0},
    {"name": "section_104", "bpm": 104.0},
    {"name": "section_112", "bpm": 112.0},
    {"name": "section_132", "bpm": 132.0},
    {"name": "section_140", "bpm": 140.0},
    {"name": "section_090", "bpm": 90.0},
    {"name": "section_100", "bpm": 100.0},
    {"name": "section_108", "bpm": 108.0},
    {"name": "section_116", "bpm": 116.0},
    {"name": "section_144", "bpm": 144.0},
    {"name": "section_150", "bpm": 150.0},
    {"name": "section_160", "bpm": 160.0},
]

VOCAL_SPECS = [
    {"name": "vocal_blocks_120", "bpm": 120.0, "phase": 0},
    {"name": "vocal_blocks_124", "bpm": 124.0, "phase": 1},
    {"name": "vocal_blocks_128", "bpm": 128.0, "phase": 0},
    {"name": "vocal_blocks_096", "bpm": 96.0, "phase": 1},
    {"name": "vocal_blocks_112", "bpm": 112.0, "phase": 0},
    {"name": "vocal_blocks_104", "bpm": 104.0, "phase": 1},
    {"name": "vocal_blocks_140", "bpm": 140.0, "phase": 0},
    {"name": "vocal_blocks_132", "bpm": 132.0, "phase": 1},
    {"name": "vocal_blocks_100", "bpm": 100.0, "phase": 0},
    {"name": "vocal_blocks_152", "bpm": 152.0, "phase": 1},
]

def sine_tp(amplitude, hz):
    h = abs(np.sin(4.0 * np.pi * hz / RATE) / (4.0 * np.sin(np.pi * hz / RATE)))
    return 20.0 * np.log10(max(amplitude * h, 1e-9))


LOUDNESS_SPECS = [
    {"name": "loudness_sine_440_quiet", "hz": 440.0, "amplitude": 0.0695},
    {"name": "loudness_sine_440_mid", "hz": 440.0, "amplitude": 0.196},
    {"name": "loudness_sine_440_loud", "hz": 440.0, "amplitude": 0.428},
    {"name": "loudness_sine_1000_mid", "hz": 1000.0, "amplitude": 0.196},
    {"name": "loudness_sine_3000_mid", "hz": 3000.0, "amplitude": 0.196},
    {"name": "loudness_square_440_mid", "hz": 440.0, "amplitude": 0.196, "square": True},
    {"name": "loudness_clipped_440", "hz": 440.0, "amplitude": 0.428, "clip": 0.3},
    {"name": "loudness_noise_bed", "hz": None, "amplitude": 0.35},
]


def sustained_chord(rate, amplitude, root_hz, major, bar_seconds):
    sustain = int(bar_seconds * 0.85 * rate)
    t = np.arange(sustain) / rate
    third = 2.0 ** (4.0 / 12.0) if major else 2.0 ** (3.0 / 12.0)
    fifth = 2.0 ** (7.0 / 12.0)
    ratios = [1.0, third, fifth, 2.0, 3.0]
    wave = sum(1.0 / (i + 1) * np.sin(2.0 * np.pi * root_hz * ratio * t) for i, ratio in enumerate(ratios))
    env = np.exp(-t * 1.2)
    attack = int(0.02 * rate)
    ramp = np.ones(sustain, dtype=np.float32)
    ramp[:attack] = np.linspace(0.0, 1.0, attack, dtype=np.float32)
    return (amplitude * wave * env * ramp).astype(np.float32)


def key_fixture(spec):
    duration = 24.0
    pcm = np.zeros(int(duration * RATE), dtype=np.float32)
    bar_seconds = 2.0
    degrees = spec.get("degrees") or (MAJOR_DEGREES if spec["major"] else MINOR_DEGREES)
    tonic_hz = TONIC_HZ * 2.0 ** (spec["tonic"] / 12.0)
    bars = int(duration / bar_seconds)
    beats = []
    for bar in range(bars):
        step, chord_major = degrees[bar % len(degrees)]
        root_hz = tonic_hz * 2.0 ** (step / 12.0)
        chord_pcm = sustained_chord(RATE, 0.55, root_hz, chord_major, bar_seconds)
        add_into(pcm, chord_pcm, bar * bar_seconds)
        for beat in range(4):
            t = bar * bar_seconds + beat * bar_seconds / 4.0
            beats.append(round(t, 6))
            if beat % 4 == 0:
                add_into(pcm, kick(RATE, 0.35), t)
            add_into(pcm, hat(RATE, 0.1), t)
    peak = float(np.max(np.abs(pcm)))
    if peak > 0.95:
        pcm *= 0.95 / peak
    quarter = decimate(pcm)
    key_index = spec["tonic"] if spec["major"] else 12 + spec["tonic"]
    return pcm, {
        "name": spec["name"],
        "kind": "key",
        "rate": RATE,
        "quarter_rate": RATE // 4,
        "duration_sec": duration,
        "bpm": 120.0,
        "beats": beats,
        "downbeats": [b for i, b in enumerate(beats) if i % 4 == 0],
        "beats_per_bar": 4,
        "key_index": key_index,
        "head_silence_sec": 0.0,
        "tail_silence_sec": 0.0,
    }


def section_fixture(spec):
    bpm = spec["bpm"]
    bar_seconds = 4.0 * 60.0 / bpm
    duration = 24.0 * bar_seconds
    pcm = np.zeros(int(duration * RATE), dtype=np.float32)
    beats = beat_grid(bpm, duration)
    for index, t in enumerate(beats):
        if t >= duration:
            break
        bar = int(t / bar_seconds)
        section = min(len(SECTION_LEVELS) - 1, bar // 4)
        level = SECTION_LEVELS[section]
        strong = index % 4 == 0
        add_into(pcm, kick(RATE, 0.6 * level), t)
        if index % 4 in (1, 3):
            add_into(pcm, snare(RATE, 0.35 * level), t)
        add_into(pcm, hat(RATE, 0.16 * level), t)
        if strong:
            add_into(pcm, bass(RATE, 0.8 * level), t)
    peak = float(np.max(np.abs(pcm)))
    if peak > 0.95:
        pcm *= 0.95 / peak
    quarter = decimate(pcm)
    starts = []
    for s in range(6):
        starts.append(round(s * 4 * bar_seconds, 6))
    return pcm, {
        "name": spec["name"],
        "kind": "section",
        "rate": RATE,
        "quarter_rate": RATE // 4,
        "duration_sec": duration,
        "bpm": bpm,
        "beats": beats,
        "downbeats": [b for i, b in enumerate(beats) if i % 4 == 0],
        "beats_per_bar": 4,
        "section_starts": starts,
        "section_labels": list(range(6)),
        "head_silence_sec": measure_head_silence(quarter, RATE // 4),
        "tail_silence_sec": measure_tail_silence(quarter, RATE // 4, duration),
    }


def vocal_stack(rate, amplitude):
    n = int(0.4 * rate)
    t = np.arange(n) / rate
    partials = [220.0, 440.0, 660.0, 880.0, 1100.0, 1320.0]
    tremolo = 1.0 + 0.08 * np.sin(2.0 * np.pi * 5.0 * t)
    wave = sum(1.0 / (i + 1) * np.sin(2.0 * np.pi * f * t) for i, f in enumerate(partials))
    return (amplitude * wave * tremolo).astype(np.float32)


def bass_drone(rate, amplitude, seconds):
    n = int(seconds * rate)
    t = np.arange(n) / rate
    wave = np.sin(2.0 * np.pi * 41.0 * t) + 0.3 * np.sin(2.0 * np.pi * 82.0 * t)
    return (amplitude * wave).astype(np.float32)


def mid_noise(rate, amplitude, count, seed):
    n = int(count)
    rng = np.random.default_rng(seed)
    noise = rng.uniform(-1.0, 1.0, n)
    spectrum = np.fft.rfft(noise)
    freqs = np.fft.rfftfreq(n, 1.0 / rate)
    spectrum[(freqs < 300.0) | (freqs > 3000.0)] = 0.0
    shaped = np.fft.irfft(spectrum, n)
    peak = float(np.max(np.abs(shaped)))
    if peak > 0.0:
        shaped = shaped / peak * amplitude
    return shaped.astype(np.float32)


def vocal_fixture(spec):
    bpm = spec["bpm"]
    bar_seconds = 4.0 * 60.0 / bpm
    duration = 24.0 * bar_seconds
    pcm = np.zeros(int(duration * RATE), dtype=np.float32)
    beats = beat_grid(bpm, duration)
    blocks = int(duration / (2.0 * bar_seconds))
    phase = spec["phase"] % 2
    pcm += bass_drone(RATE, 0.45, duration)[: len(pcm)]
    for index, t in enumerate(beats):
        if t >= duration:
            break
        add_into(pcm, kick(RATE, 0.3), t)
        add_into(pcm, hat(RATE, 0.09), t)
    for block in range(blocks):
        start = block * 2.0 * bar_seconds
        span = 2.0 * bar_seconds
        vocal_block = (block + phase) % 2 == 0
        if vocal_block:
            position = start
            while position + 0.4 <= start + span:
                add_into(pcm, vocal_stack(RATE, 0.5), position)
                position += 0.5
        else:
            from_sample = int(start * RATE)
            to_sample = min(len(pcm), int((start + span) * RATE))
            pcm[from_sample:to_sample] += mid_noise(
                RATE, 0.22, to_sample - from_sample, 31 + block)
    peak = float(np.max(np.abs(pcm)))
    if peak > 0.95:
        pcm *= 0.95 / peak
    vocal_blocks = []
    for block in range(blocks):
        start = block * 2.0 * bar_seconds
        if (block + phase) % 2 == 0:
            vocal_blocks.append([round(start, 6), round(start + 2.0 * bar_seconds, 6)])
    return pcm, {
        "name": spec["name"],
        "kind": "vocal",
        "rate": RATE,
        "quarter_rate": RATE // 4,
        "duration_sec": duration,
        "bpm": bpm,
        "beats": beats,
        "downbeats": [b for i, b in enumerate(beats) if i % 4 == 0],
        "beats_per_bar": 4,
        "vocal_blocks": vocal_blocks,
        "head_silence_sec": 0.0,
        "tail_silence_sec": 0.0,
    }


def loudness_fixture(spec):
    duration = 24.0
    n = int(duration * RATE)
    t = np.arange(n) / RATE
    if spec["hz"] is None:
        rng = np.random.default_rng(21)
        noise = rng.uniform(-1.0, 1.0, n)
        spectrum = np.fft.rfft(noise)
        freqs = np.fft.rfftfreq(n, 1.0 / RATE)
        spectrum[(freqs < 100.0) | (freqs > 6000.0)] = 0.0
        pcm = np.fft.irfft(spectrum, n).astype(np.float32)
        peak = float(np.max(np.abs(pcm)))
        pcm = pcm / peak * spec["amplitude"] if peak > 0.0 else pcm
        pcm = pcm.astype(np.float32)
    elif spec.get("square"):
        pcm = (spec["amplitude"] * np.sign(np.sin(2.0 * np.pi * spec["hz"] * t))).astype(np.float32)
    else:
        pcm = (spec["amplitude"] * np.sin(2.0 * np.pi * spec["hz"] * t)).astype(np.float32)
        if spec.get("clip"):
            pcm = np.clip(pcm, -spec["clip"], spec["clip"]).astype(np.float32)
    quarter = decimate(pcm)
    truth = {
        "name": spec["name"],
        "kind": "loudness",
        "rate": RATE,
        "quarter_rate": RATE // 4,
        "duration_sec": duration,
        "bpm": 0.0,
        "beats": [],
        "downbeats": [],
        "beats_per_bar": 4,
        "quarter_file": f"{spec['name']}_quarter.wav",
        "head_silence_sec": 0.0,
        "tail_silence_sec": 0.0,
    }
    if spec["hz"] is not None and not spec.get("square") and not spec.get("clip"):
        truth["true_peak_db"] = round(sine_tp(spec["amplitude"], spec["hz"]), 2)
    return pcm, truth


def beat_fixture(spec):
    pcm, beats = build_metronome(spec)
    if spec.get("level", 1.0) < 1.0:
        add_noise_floor(pcm, 0.001)
    quarter = decimate(pcm)
    downbeats = [b for i, b in enumerate(beats) if i % spec["beats_per_bar"] == 0]
    return pcm, {
        "name": spec["name"],
        "kind": "beat",
        "rate": RATE,
        "quarter_rate": RATE // 4,
        "duration_sec": DURATION,
        "bpm": spec["bpm"],
        "beats": beats,
        "downbeats": downbeats,
        "beats_per_bar": spec["beats_per_bar"],
        "head_silence_sec": measure_head_silence(quarter, RATE // 4),
        "tail_silence_sec": measure_tail_silence(quarter, RATE // 4, DURATION),
    }


def silence_fixture(name, head_silence, tail_silence):
    spec = {"bpm": 120.0, "pattern": "four", "beats_per_bar": 4}
    pcm, beats = build_metronome(spec, duration=DURATION - head_silence - tail_silence)
    if head_silence > 0:
        pcm = np.concatenate([np.zeros(int(head_silence * RATE), dtype=np.float32), pcm])
    if tail_silence > 0:
        pcm = np.concatenate([pcm, np.zeros(int(tail_silence * RATE), dtype=np.float32)])
    pcm = pcm[: int(DURATION * RATE)]
    quarter = decimate(pcm)
    beats = [round(b + head_silence, 6) for b in beats]
    downbeats = [b for i, b in enumerate(beats) if i % 4 == 0]
    return pcm, {
        "name": name,
        "kind": "silence",
        "rate": RATE,
        "quarter_rate": RATE // 4,
        "duration_sec": DURATION,
        "bpm": spec["bpm"],
        "beats": beats,
        "downbeats": downbeats,
        "beats_per_bar": 4,
        "head_silence_sec": measure_head_silence(quarter, RATE // 4),
        "tail_silence_sec": measure_tail_silence(quarter, RATE // 4, DURATION),
    }


MIX_PAIRS = [
    ("section_120", "section_128"),
    ("section_128", "section_120"),
    ("section_096", "section_104"),
    ("section_104", "section_096"),
    ("section_112", "section_140"),
    ("section_140", "section_112"),
    ("section_132", "section_160"),
    ("section_160", "section_132"),
    ("section_100", "section_124"),
    ("section_124", "section_100"),
    ("section_120", "vocal_blocks_128"),
    ("section_128", "vocal_blocks_120"),
    ("vocal_blocks_120", "section_124"),
    ("vocal_blocks_104", "section_112"),
    ("key_c_major", "key_g_major"),
    ("key_a_minor", "key_e_minor"),
    ("key_d_major", "vocal_blocks_132"),
    ("key_fs_minor", "section_144"),
    ("vocal_blocks_140", "key_as_major"),
    ("section_150", "vocal_blocks_152"),
]


def write_wav_pcm16(path, pcm, rate=RATE):
    scaled = np.clip(pcm, -1.0, 1.0)
    data = (scaled * 32767.0).astype(np.int16).tobytes()
    header = b"".join(
        [
            struct.pack("<4sI4s", b"RIFF", 36 + len(data), b"WAVE"),
            struct.pack(
                "<4sIHHIIHH",
                b"fmt ",
                16,
                1,
                1,
                rate,
                rate * 2,
                2,
                16,
            ),
            struct.pack("<4sI", b"data", len(data)),
        ]
    )
    path.write_bytes(header + data)


def benchmark_fixture():
    bpm = 120.0
    bar_seconds = 2.0
    duration = 24.0
    pcm = np.zeros(int(duration * RATE), dtype=np.float32)
    beats = beat_grid(bpm, duration)
    levels = [0.3, 0.6, 1.0, 0.2]
    for index, t in enumerate(beats):
        if t >= duration:
            break
        bar = int(t / bar_seconds)
        level = levels[min(3, bar // 3)]
        add_into(pcm, kick(RATE, 0.6 * level), t)
        if index % 4 in (1, 3):
            add_into(pcm, snare(RATE, 0.35 * level), t)
        add_into(pcm, hat(RATE, 0.16 * level), t)
        if index % 4 == 0:
            add_into(pcm, bass(RATE, 0.8 * level), t)
    tonic_hz = 261.6255653006
    degrees = [(0, True), (5, True), (7, True), (9, False)]
    for bar in range(12):
        step, chord_major = degrees[bar % 4]
        root_hz = tonic_hz * 2.0 ** (step / 12.0)
        add_into(pcm, sustained_chord(RATE, 0.35, root_hz, chord_major, bar_seconds), bar * bar_seconds)
    blocks = int(duration / (2.0 * bar_seconds))
    for block in range(blocks):
        start = block * 2.0 * bar_seconds
        if block % 2 == 0:
            position = start
            while position + 0.4 <= start + 2.0 * bar_seconds:
                add_into(pcm, vocal_stack(RATE, 0.45), position)
                position += 0.5
        else:
            from_sample = int(start * RATE)
            to_sample = int((start + 2.0 * bar_seconds) * RATE)
            pcm[from_sample:to_sample] += mid_noise(
                RATE, 0.2, to_sample - from_sample, 71 + block)
    peak = float(np.max(np.abs(pcm)))
    if peak > 0.95:
        pcm *= 0.95 / peak
    return pcm


def main():
    FIXTURES_DIR.mkdir(parents=True, exist_ok=True)
    manifest = []
    for spec in BEAT_SPECS:
        pcm, truth = beat_fixture(spec)
        write_wav(FIXTURES_DIR / f"{truth['name']}.wav", pcm)
        manifest.append(truth)
        print(f"{truth['name']}: beats={len(truth['beats'])} head={truth['head_silence_sec']:.2f} tail={truth['tail_silence_sec']:.2f}")
    for name, head, tail in (
        ("silence_head_2s", 2.0, 0.0),
        ("silence_tail_3s", 0.0, 3.0),
        ("silence_both", 1.5, 4.0),
    ):
        pcm, truth = silence_fixture(name, head, tail)
        write_wav(FIXTURES_DIR / f"{name}.wav", pcm)
        manifest.append(truth)
        print(f"{name}: head={truth['head_silence_sec']:.2f} tail={truth['tail_silence_sec']:.2f}")
    for spec in KEY_SPECS:
        pcm, truth = key_fixture(spec)
        write_wav(FIXTURES_DIR / f"{truth['name']}.wav", pcm)
        manifest.append(truth)
        print(f"{truth['name']}: truth key index {truth['key_index']}")
    for spec in SECTION_SPECS:
        pcm, truth = section_fixture(spec)
        write_wav(FIXTURES_DIR / f"{truth['name']}.wav", pcm)
        manifest.append(truth)
        print(f"{truth['name']}: sections at {[round(s, 2) for s in truth['section_starts']]}")
    for spec in VOCAL_SPECS:
        pcm, truth = vocal_fixture(spec)
        write_wav(FIXTURES_DIR / f"{truth['name']}.wav", pcm)
        manifest.append(truth)
        print(f"{truth['name']}: {len(truth['vocal_blocks'])} vocal blocks")
    for spec in LOUDNESS_SPECS:
        pcm, truth = loudness_fixture(spec)
        write_wav(FIXTURES_DIR / f"{truth['name']}.wav", pcm)
        write_wav(FIXTURES_DIR / truth["quarter_file"], decimate(pcm), RATE // 4)
        manifest.append(truth)
        print(f"{truth['name']}: loudness fixture written")
    for out_name, in_name in MIX_PAIRS:
        manifest.append({
            "name": f"mix_{out_name}_into_{in_name}",
            "kind": "mix",
            "out": out_name,
            "in": in_name,
        })
        print(f"mix_{out_name}_into_{in_name}")
    pcm = benchmark_fixture()
    write_wav_pcm16(FIXTURES_DIR / "automix_benchmark.wav", pcm)
    print("automix_benchmark.wav written")
    (FIXTURES_DIR / "manifest.json").write_text(json.dumps(manifest, indent=1))
    print(f"wrote {len(manifest)} fixtures to {FIXTURES_DIR}")


if __name__ == "__main__":
    sys.exit(main())
