"""Generate cute, organic happy puppy sounds (24 kHz 16-bit mono WAV) for petting."""
from pathlib import Path
import numpy as np
from scipy.io import wavfile
from scipy.signal import butter, sosfilt, resample_poly

ROOT = Path(__file__).resolve().parent
OUT_RAW = ROOT.parent / "app/src/main/res/raw"
SR = 24000


def _bandpass(x, lo, hi, sr=SR, order=2):
    sos = butter(order, [lo / (sr * 0.5), hi / (sr * 0.5)], btype="band", output="sos")
    return sosfilt(sos, x)


def _lowpass(x, cut, sr=SR, order=3):
    sos = butter(order, cut / (sr * 0.5), btype="low", output="sos")
    return sosfilt(sos, x)


def _highpass(x, cut, sr=SR, order=2):
    sos = butter(order, cut / (sr * 0.5), btype="high", output="sos")
    return sosfilt(sos, x)


def _formant_bank(x, formants, sr=SR):
    """Filter excitation through parallel vocal-tract resonances (center_hz, bw_hz, gain)."""
    out = np.zeros_like(x)
    for f0, bw, gain in formants:
        lo = max(40.0, f0 - bw * 0.5)
        hi = min(sr * 0.48, f0 + bw * 0.5)
        if hi <= lo + 10.0:
            continue
        out += _bandpass(x, lo, hi, sr=sr, order=2) * gain
    return out


def _pant_burst(rng, dur_s, exhale=True, amp=1.0):
    """Synthesize one soft, warm small-dog happy pant (breathy oral-cavity filtered burst)."""
    n = int(SR * dur_s)
    t = np.linspace(0.0, 1.0, n, dtype=np.float32)
    # Soft natural breath envelope: slightly quicker rise on exhale, softer rounded swell on inhale
    if exhale:
        env = np.maximum(0.0, np.sin(np.pi * t)) ** 1.25 * (1.0 - 0.25 * t)
    else:
        env = np.maximum(0.0, np.sin(np.pi * t)) ** 1.6 * (0.75 + 0.25 * t)

    # Organic pink-ish breath noise with subtle turbulent flutter (tongue/soft palate)
    white = rng.normal(0.0, 1.0, n).astype(np.float32)
    flutter = 1.0 + 0.14 * np.sin(2.0 * np.pi * (28.0 if exhale else 22.0) * t * dur_s)
    noise = _lowpass(white, 5600.0) * flutter

    # Small dog open-mouth happy pant formants (warm mid-oral cavity + soft breath air)
    if exhale:
        formants = [
            (720.0, 380.0, 0.95),
            (1650.0, 620.0, 1.15),
            (2950.0, 950.0, 0.65),
            (4400.0, 1200.0, 0.22),
        ]
    else:
        formants = [
            (920.0, 420.0, 0.70),
            (2150.0, 760.0, 1.00),
            (3550.0, 1100.0, 0.50),
        ]

    shaped = _formant_bank(noise, formants)
    # Tiny soft vocalized warmth on happy exhale ("heh")
    if exhale:
        f0 = 330.0 - 55.0 * t
        phase = np.cumsum(2.0 * np.pi * f0 / SR)
        glottal = np.sin(phase) * 0.6 + np.sin(2 * phase) * 0.3 + np.sin(3 * phase) * 0.1
        warm = _formant_bank(glottal, [(780.0, 340.0, 0.5), (1700.0, 500.0, 0.3)])
        shaped = shaped * 0.85 + warm * 0.18

    shaped = _highpass(shaped, 240.0)
    peak = np.max(np.abs(shaped)) + 1e-6
    return (shaped / peak) * env * amp


def make_happy_pant(rng):
    """Clip 1: Warm, joyful small-dog happy panting ('heh-ha-heh-ha-heh')."""
    total = int(SR * 0.96)
    y = np.zeros(total, dtype=np.float32)
    # 4 natural rhythmic happy breaths (~4.4 Hz, slightly varied timing & loudness)
    events = [
        (0.03, 0.125, True, 0.78),
        (0.165, 0.095, False, 0.42),
        (0.275, 0.130, True, 0.96),
        (0.415, 0.100, False, 0.48),
        (0.530, 0.135, True, 0.92),
        (0.675, 0.095, False, 0.40),
        (0.785, 0.130, True, 0.68),
    ]
    for start_s, dur_s, is_exhale, amp in events:
        b = _pant_burst(rng, dur_s, exhale=is_exhale, amp=amp)
        i0 = int(start_s * SR)
        i1 = min(total, i0 + len(b))
        y[i0:i1] += b[: i1 - i0]
    return _finalize(y, target_peak=0.46)


def make_happy_yip(rng):
    """Clip 2: Soft affectionate happy puppy yip sculpted from art/bark.wav + two happy pants."""
    src_sr, data = wavfile.read(ROOT / "bark.wav")
    mono = data.mean(axis=1).astype(np.float32) / 32768.0
    # Extract the gentler, sweeter second yip (1.10s .. 1.29s)
    yip_raw = mono[int(src_sr * 1.10) : int(src_sr * 1.29)]
    # Resample with gentle pitch lift (+14% sweeter/playful small-puppy timbre) to 24 kHz
    # Target effective rate ratio: 24000 / (48000 * 1.14) ≈ 50 / 114 = 25 / 57
    yip = resample_poly(yip_raw, 25, 57).astype(np.float32)
    # Soften sharp bark attack & tame harsh high frequencies so it sounds like an affectionate happy yip
    yip = _lowpass(yip, 3800.0)
    yip = _highpass(yip, 220.0)
    n = len(yip)
    t = np.linspace(0.0, 1.0, n, dtype=np.float32)
    soft_env = np.minimum(1.0, t / 0.16) ** 1.4 * np.minimum(1.0, (1.0 - t) / 0.22)
    yip *= soft_env
    yip /= (np.max(np.abs(yip)) + 1e-6)

    total = int(SR * 0.88)
    y = np.zeros(total, dtype=np.float32)
    # Place soft joyful yip at 0.05s, followed by two cozy happy pants
    i0 = int(0.05 * SR)
    y[i0 : i0 + n] += yip * 0.82
    for start_s, dur_s, is_exhale, amp in [
        (0.28, 0.125, True, 0.52),
        (0.42, 0.095, False, 0.28),
        (0.53, 0.130, True, 0.58),
        (0.68, 0.095, False, 0.24),
    ]:
        b = _pant_burst(rng, dur_s, exhale=is_exhale, amp=amp)
        k0 = int(start_s * SR)
        k1 = min(total, k0 + len(b))
        y[k0:k1] += b[: k1 - k0]
    return _finalize(y, target_peak=0.52)


def make_happy_chuff(rng):
    """Clip 3: Cozy affectionate soft happy puppy double-chuff + gentle happy pant (from real bark.wav timbre)."""
    src_sr, data = wavfile.read(ROOT / "bark.wav")
    mono = data.mean(axis=1).astype(np.float32) / 32768.0
    # Use the bright playful first yip (0.81..0.95s), softened into a gentle affectionate happy "ruff-heh"
    src1 = mono[int(src_sr * 0.81) : int(src_sr * 0.95)]
    # Slightly higher & sweeter (+22% pitch: 24000 / (48000 * 1.22) = 50 / 122 = 25 / 61)
    chuff1 = resample_poly(src1, 25, 61).astype(np.float32)
    chuff1 = _lowpass(chuff1, 3200.0)
    chuff1 = _highpass(chuff1, 260.0)
    t1 = np.linspace(0.0, 1.0, len(chuff1), dtype=np.float32)
    chuff1 *= np.minimum(1.0, t1 / 0.22) ** 1.5 * np.minimum(1.0, (1.0 - t1) / 0.25)
    chuff1 /= (np.max(np.abs(chuff1)) + 1e-6)

    # A second even softer, warmer little happy sigh-chuff right after
    src2 = mono[int(src_sr * 1.12) : int(src_sr * 1.27)]
    chuff2 = resample_poly(src2, 25, 52).astype(np.float32)  # slightly gentler/warmer (+4%)
    chuff2 = _lowpass(chuff2, 2600.0)
    chuff2 = _highpass(chuff2, 220.0)
    t2 = np.linspace(0.0, 1.0, len(chuff2), dtype=np.float32)
    chuff2 *= np.minimum(1.0, t2 / 0.26) ** 1.6 * np.minimum(1.0, (1.0 - t2) / 0.30)
    chuff2 /= (np.max(np.abs(chuff2)) + 1e-6)

    total = int(SR * 0.94)
    y = np.zeros(total, dtype=np.float32)
    # Soft happy pant -> tiny playful happy chuff -> gentle happy breath
    for start_s, dur_s, is_exhale, amp in [
        (0.02, 0.115, True, 0.45),
        (0.15, 0.085, False, 0.26),
        (0.58, 0.130, True, 0.56),
        (0.73, 0.095, False, 0.28),
    ]:
        b = _pant_burst(rng, dur_s, exhale=is_exhale, amp=amp)
        k0 = int(start_s * SR)
        k1 = min(total, k0 + len(b))
        y[k0:k1] += b[: k1 - k0]

    i1 = int(0.25 * SR)
    y[i1 : i1 + len(chuff1)] += chuff1 * 0.72
    i2 = int(0.41 * SR)
    y[i2 : i2 + len(chuff2)] += chuff2 * 0.54
    return _finalize(y, target_peak=0.48)


def _finalize(y, target_peak=0.50):
    # Remove DC, normalize softly to match warm cozy room volume, add 12ms fade-in/out
    y = y - np.mean(y)
    peak = np.max(np.abs(y)) + 1e-6
    y = y * (target_peak / peak)
    fade = int(SR * 0.012)
    y[:fade] *= np.linspace(0.0, 1.0, fade, dtype=np.float32)
    y[-fade:] *= np.linspace(1.0, 0.0, fade, dtype=np.float32)
    return np.clip(y * 32767.0, -32767, 32767).astype(np.int16)


if __name__ == "__main__":
    rng = np.random.default_rng(2026)
    OUT_RAW.mkdir(parents=True, exist_ok=True)
    clips = {
        "happy_pant.wav": make_happy_pant(rng),
        "happy_yip.wav": make_happy_yip(rng),
        "happy_chuff.wav": make_happy_chuff(rng),
    }
    for name, pcm in clips.items():
        path = OUT_RAW / name
        wavfile.write(path, SR, pcm)
        print(f"Wrote {path} ({len(pcm)/SR:.2f}s, {path.stat().st_size} bytes)")
