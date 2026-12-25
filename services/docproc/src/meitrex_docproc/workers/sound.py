"""Loudness of 16-bit mono sound: where to cut, and what is silence."""

import numpy as np
from numpy.typing import NDArray

SAMPLE_RATE = 16_000
_WINDOW = SAMPLE_RATE // 10
#: A cut is made in the middle of a quiet half second, not in a gap between two syllables.
_QUIET_WINDOWS = 5
_SEARCH_SECONDS = 60
#: Less sound than this in a whole piece is a click or a cough, not speech.
_MIN_LOUD_WINDOWS = 5


def loudness(samples: NDArray[np.int16]) -> NDArray[np.float32]:
    """RMS per tenth of a second in dB below full scale; a shorter rest at the end counts as a window."""
    if len(samples) % _WINDOW:
        samples = np.pad(samples, (0, _WINDOW - len(samples) % _WINDOW))
    windows = samples.reshape(-1, _WINDOW).astype(np.float32) / 32768
    power = np.mean(windows * windows, axis=1)
    return np.asarray(10 * np.log10(np.maximum(power, 1e-12)), dtype=np.float32)


def find_cut(samples: NDArray[np.int16]) -> int:
    """The quietest place in the last 60 s (at most the second half), the latest one if there are several."""
    search = min(_SEARCH_SECONDS * SAMPLE_RATE, len(samples) // 2)
    first = len(samples) - search
    usable = search - search % _WINDOW
    levels = loudness(samples[first : first + usable])
    if len(levels) < _QUIET_WINDOWS:
        return len(samples)
    smooth = np.convolve(levels, np.ones(_QUIET_WINDOWS) / _QUIET_WINDOWS, mode="valid")
    quietest = len(smooth) - 1 - int(np.argmin(np.round(smooth[::-1], 1)))
    return first + int((quietest + _QUIET_WINDOWS / 2) * _WINDOW)


def is_silent(samples: NDArray[np.int16], silence_db: float) -> bool:
    return int(np.count_nonzero(loudness(samples) >= silence_db)) < _MIN_LOUD_WINDOWS
