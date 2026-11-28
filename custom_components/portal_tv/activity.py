"""Records what the integration is doing, so you can see it in the UI.

Every flow opens an activity, every gate appends a line to it, and it closes
with a result. `sensor.portal_tv_last_activity` shows the whole thing, so you do
not have to go digging in the Home Assistant log to find out what happened.

The raw device trace for each step is logged at debug level.
"""

from __future__ import annotations

import logging
from collections.abc import Callable
from dataclasses import dataclass, field
from datetime import UTC, datetime

# The logger every module in this integration writes to.
PACKAGE_LOGGER = logging.getLogger(__package__)

RESULT_IDLE = "idle"
RESULT_RUNNING = "running"
RESULT_OK = "succeeded"
RESULT_FAILED = "failed"

MAX_HISTORY = 10


@dataclass
class Activity:
    """One run of one flow."""

    action: str = "Nothing yet"
    result: str = RESULT_IDLE
    started: datetime | None = None
    finished: datetime | None = None
    steps: list[str] = field(default_factory=list)
    error: str | None = None

    @property
    def duration(self) -> float | None:
        if self.started is None or self.finished is None:
            return None
        return round((self.finished - self.started).total_seconds(), 1)

    def as_attributes(self) -> dict:
        return {
            "result": self.result,
            "started": self.started.isoformat() if self.started else None,
            "finished": self.finished.isoformat() if self.finished else None,
            "duration_seconds": self.duration,
            "step_count": len(self.steps),
            "steps": self.steps,
            "error": self.error,
        }


class ActivityLog:
    """The current activity plus a short history, with change notifications."""

    def __init__(self) -> None:
        self.current = Activity()
        self.history: list[Activity] = []
        self._listeners: list[Callable[[], None]] = []

    # -- listeners ----------------------------------------------------------

    def add_listener(self, listener: Callable[[], None]) -> Callable[[], None]:
        self._listeners.append(listener)

        def _remove() -> None:
            if listener in self._listeners:
                self._listeners.remove(listener)

        return _remove

    def _notify(self) -> None:
        for listener in list(self._listeners):
            try:
                listener()
            except Exception:
                PACKAGE_LOGGER.debug("Activity listener raised", exc_info=True)

    # -- recording ----------------------------------------------------------

    def start(self, action: str) -> None:
        self.current = Activity(
            action=action,
            result=RESULT_RUNNING,
            started=datetime.now(UTC),
        )
        self._notify()

    def step(self, line: str) -> None:
        self.current.steps.append(line)
        self._notify()

    def note(self, line: str) -> None:
        """Record something that is not a gate (a verification, a cleanup)."""
        self.current.steps.append(line)
        self._notify()

    def finish(self, error: str | None = None) -> None:
        self.current.result = RESULT_FAILED if error else RESULT_OK
        self.current.error = error
        self.current.finished = datetime.now(UTC)
        self.history.insert(0, self.current)
        del self.history[MAX_HISTORY:]
        self._notify()
