"""Finds the moments at which a recording shows something else, usually the next slide.

The thresholds come from synthetic slides and still have to be checked with real recordings.
"""

from collections.abc import Callable
from dataclasses import dataclass

import cv2
import numpy as np
from numpy.typing import NDArray

type Frame = NDArray[np.uint8]

_SMALL = (160, 90)
#: How much a grey value must differ to count as changed: more than noise and compression.
_PIXEL_CHANGE = 20
#: Share of changed pixels from one sample to the next that means a new picture. A small camera picture of the
#: speaker stays below it.
_JUMP = 0.03
#: The same against the beginning of the current picture, for slides that change little by little.
_DRIFT = 0.10


@dataclass(frozen=True)
class Span:
    start: float
    end: float
    frame: Frame | None


def difference(first: Frame, second: Frame) -> float:
    changed = np.abs(first.astype(np.int16) - second.astype(np.int16)) > _PIXEL_CHANGE
    return float(np.count_nonzero(changed)) / changed.size


class Scenes:
    """Takes samples in order and sends spans that cover 0 to ``duration`` without gaps.

    A span shows the picture that stood longest in it, as it looked at the end: slides are often built up step by
    step, and one that was only skipped over should not represent the span.
    """

    def __init__(self, shortest: float, longest: float, duration: float, send: Callable[[Span], None]) -> None:
        self._shortest = min(shortest, longest)
        self._longest = longest
        self._duration = duration
        self._send = send

        self._start = 0.0
        self._last_time = 0.0
        self._last_small: Frame | None = None
        # The current picture: since when it stands, how it looked first, how it looks now.
        self._shown_since = 0.0
        self._first_small: Frame | None = None
        self._shown: Frame | None = None
        # The longest standing picture of the current span so far.
        self._best_time = -1.0
        self._best: Frame | None = None
        # Held back one span long, because the rest at the very end may have to be added to it.
        self._previous: Span | None = None

    def add(self, time: float, frame: Frame) -> None:
        small = cv2.cvtColor(cv2.resize(frame, _SMALL, interpolation=cv2.INTER_AREA), cv2.COLOR_RGB2GRAY)
        small = np.asarray(small, dtype=np.uint8)
        while time - self._start > self._longest:
            self._end_span(self._start + self._longest)
        if self._last_small is not None and self._first_small is not None:
            changed = difference(self._last_small, small) >= _JUMP or difference(self._first_small, small) >= _DRIFT
            if changed:
                # It happened somewhere between the two samples.
                moment = (self._last_time + time) / 2
                if moment - self._start >= self._shortest:
                    self._end_span(moment)
                else:
                    self._keep_if_longest(moment)
                self._shown_since = moment
                self._first_small = small
        else:
            self._first_small = small
        self._shown = frame
        self._last_small = small
        self._last_time = time

    def finish(self) -> None:
        while self._duration - self._start > self._longest:
            self._end_span(self._start + self._longest)
        self._keep_if_longest(self._duration)
        rest = Span(self._start, self._duration, self._best)
        before = self._previous
        too_short = rest.end - rest.start < self._shortest
        if before and too_short and rest.end - before.start <= self._longest:
            self._send(Span(before.start, rest.end, before.frame))
            return
        if before:
            self._send(before)
        if rest.end > rest.start:
            self._send(rest)

    def _keep_if_longest(self, moment: float) -> None:
        stood = moment - max(self._shown_since, self._start)
        if stood > self._best_time:
            self._best_time, self._best = stood, self._shown

    def _end_span(self, moment: float) -> None:
        self._keep_if_longest(moment)
        if self._previous:
            self._send(self._previous)
        self._previous = Span(self._start, moment, self._best)
        self._start = moment
        self._best_time, self._best = -1.0, None
