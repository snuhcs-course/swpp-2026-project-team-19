"""The spending limit of an experiment whose calls run side by side (ai/eval/i5_category_run.py).

A worker asks before each call. The check and the reservation of the call's worst cost are one
step under a lock, so calls that were let through and have not finished count against the limit
before their cost shows anywhere. Without the reservation, several workers read the same amount
and all pass a limit that has room for one of them.
"""

from __future__ import annotations

import threading
from typing import Callable


class SpendGuard:
    def __init__(self, limit_usd: float, spent: Callable[[], float]):
        """`spent` returns what finished calls have cost so far (the key's usage, the records)."""
        self.limit_usd = limit_usd
        self._spent = spent
        self._lock = threading.Lock()
        self._held: dict[int, float] = {}
        self._next_id = 1

    def ask(self, most: float, what: str, reserve: bool = False) -> tuple[bool, str, int | None]:
        """Whether a call that can cost `most` fits, the line that says why not, and with `reserve`
        the id that holds `most` until `release` (None when the call does not fit)."""
        with self._lock:
            used = self._spent()
            held = sum(self._held.values())
            if used + held + most > self.limit_usd:
                return False, (f"spent ${used:.2f} of ${self.limit_usd} (calls in flight hold ${held:.2f}); "
                               f"one more {what} call can cost ${most:.2f}"), None
            reservation = None
            if reserve:
                reservation, self._next_id = self._next_id, self._next_id + 1
                self._held[reservation] = most
            return True, f"spent ${used:.2f}", reservation

    def release(self, reservation: int | None) -> None:
        """The call is over (recorded, or failed without a record): its real cost is in `spent` now."""
        with self._lock:
            self._held.pop(reservation, None)
