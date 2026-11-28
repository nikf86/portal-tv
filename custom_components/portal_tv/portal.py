"""The four Portal TV flows: call, answer, hang up, add to call.

Every gate reads ONE identifier that was confirmed against captured device
state, and where focus can answer the question, focus answers it: mCurrentFocus
is a single line naming the window that owns input, so it cannot match an app
sitting in the background. Whole-dump greps can, and did — `dumpsys window
windows` carries TvHomeActivity in every state and AlohaContactsMainActivity
while the contact card is in front, and Contacts' own view tokens survive in
the background all through a call.

The call flow has ONE loop. If Contacts does not come to the front, or the
search tab is not reached, the block from the HOME keypress replays up to
MAX_ROUNDS times. Nothing else anywhere loops backwards; every other gate that
fails aborts its flow with a message naming the step.

Contacts is force-stopped twice: once at the start so the keys always begin
from the same place, once at the end after the call is confirmed up.

Nothing in this module touches the television.
"""

from __future__ import annotations

import base64
import binascii
import logging
import random
import re
import string
from typing import Final

from homeassistant.exceptions import HomeAssistantError

from .activity import ActivityLog
from .adb_client import GateResult, PortalTVClient
from .const import (
    ADD_BACK_PRESSES,
    ADD_BUTTON_DELAY,
    ADD_MAX_ATTEMPTS,
    ADD_MAX_ROUNDS,
    ADD_RECOVER_SETTLE,
    ADD_TYPE_SETTLE,
    CLEAR_PRESSES,
    CRIT_ADD_SEARCH_ICON,
    CRIT_CARD,
    CRIT_CONTACTS,
    CRIT_IN_CALL,
    CRIT_NOT_IN_CALL,
    CRIT_PICKER,
    CRIT_PICKER_SEARCH_FOCUS,
    CRIT_RESULTS,
    CRIT_RINGING,
    CRIT_SEARCH_TAB,
    DELAY_SPECS,
    KEY_BACK,
    KEY_DEL,
    KEY_MOVE_END,
    KEY_OK,
    KEY_RIGHT,
    KEY_UP,
    MAX_ATTEMPTS,
    MAX_ROUNDS,
    OPEN_CONTACTS_SEQUENCE,
    PICKER_RIGHT_PRESSES,
    PKG_CONTACTS,
    PROBE_ADD_SEARCH_ICON,
    PROBE_CALL_STATE,
    PROBE_CARD,
    PROBE_CONTACTS,
    PROBE_IN_CALL,
    PROBE_NOT_IN_CALL,
    PROBE_PICKER,
    PROBE_PICKER_SEARCH_FOCUS,
    PROBE_RESULTS,
    PROBE_RINGING,
    PROBE_SEARCH_TAB,
    REMOTE_KEYS,
    STATE_IDLE,
    STATE_IN_CALL,
    STATE_RINGING,
    TAP_ADD_CONFIRM,
    TAP_ADD_PERSON,
    TAP_ANSWER,
    TAP_END_CALL,
    TAP_FIRST_RESULT,
    TAP_INCALL_REVEAL,
    TAP_PICKER_SEARCH_TAB,
    TAP_RINGING_REVEAL,
    TAP_SEARCH_FIELD,
    TAP_SEARCH_TAB,
    TAP_VIDEO_CALL,
    resolved_delays,
)

_LOGGER = logging.getLogger(__name__)

# `input text` cannot type anything outside this set reliably, and letting
# arbitrary characters through would also be a shell-injection hole.
_SAFE = re.compile(r"[^A-Za-z0-9 ._-]")


def _tap(point: tuple[int, int]) -> str:
    return f"input tap {point[0]} {point[1]}"


def _run_id() -> str:
    return "".join(random.choices(string.digits, k=4))


def sanitise(name: str) -> str:
    """Reduce a contact name to what `input text` can actually type."""
    cleaned = _SAFE.sub("", name).strip()
    cleaned = re.sub(r"\s+", " ", cleaned)
    if not cleaned:
        raise HomeAssistantError(
            f"'{name}' contains no characters the Portal keyboard can type. "
            "Use the Latin spelling of the contact's name as it appears in "
            "the Portal's own Contacts list."
        )
    return cleaned


def _typed(name: str) -> str:
    """Android `input text` uses %s for a space."""
    return name.replace(" ", "%s")


def _type_name(name: str, settle: float = 1.5) -> str:
    """Type the name into the search field and let the list settle.

    Nothing is cleared first. The Contacts search is only ever reached by
    opening Contacts fresh, so the field always comes up empty — the MOVE-END
    plus 40x DEL that used to run here cleared nothing and only cost time.

    The settle matters: the search tab lists recent contacts before you type,
    so without it the results gate can pass on the OLD list and the tap that
    follows hits a stale row.
    """
    return f'input text "{_typed(name)}"; sleep {settle}'


def _keys(code: int, times: int) -> str:
    """`times` presses of one keycode, in ONE `input keyevent` call.

    No delay between them. Measured on the device: the picker keeps up with a
    batched burst, so spacing them out only added seconds. One process, not
    eleven.
    """
    return f"input keyevent {' '.join([str(code)] * times)}"


def _open_contacts_command(delays: dict[str, float]) -> str:
    """HOME, BACK, UP, OK — in one round trip, nothing read.

    Each pause comes from the delay table, so Configure -> Workflow changes
    what actually goes to the Portal.

    See OPEN_CONTACTS_SEQUENCE in const.py for the note about HOME being a
    toggle on this device.
    """
    parts: list[str] = []
    for code, _label, delay_id in OPEN_CONTACTS_SEQUENCE:
        parts.append(f"input keyevent {code}")
        parts.append(f"sleep {delays[delay_id]:g}")
    return "; ".join(parts)


_KEYNAMES = {
    "3": "HOME", "4": "BACK", "19": "UP", "20": "DOWN", "21": "LEFT",
    "22": "RIGHT", "61": "TAB", "66": "OK", "67": "DELETE", "123": "MOVE-END",
}


def _describe(command: str) -> list[tuple[str, str]]:
    """Break one shell command into the operations it really performs.

    Returns (kind, description) pairs, in order. Anything that only reads the
    device — dumpsys guards, the printf progress tokens — is left out: those
    are plumbing, not things that happen to the Portal.
    """
    ops: list[tuple[str, str]] = []
    for part in [p.strip() for p in command.split(";") if p.strip()]:
        part = re.sub(r"^\S*dumpsys .*?&&\s*\{?\s*", "", part)
        if part.startswith(("printf", "dumpsys", "echo", "case", "i=", "r=")):
            continue
        m = re.fullmatch(r"sleep\s+([\d.]+)", part)
        if m:
            ops.append(("WAIT", f"{float(m.group(1)):g} s"))
            continue
        m = re.fullmatch(r"input tap\s+(\d+)\s+(\d+)", part)
        if m:
            ops.append(("TAP", f"{m.group(1)},{m.group(2)}"))
            continue
        m = re.fullmatch(r"input keyevent\s+([\d ]+)", part)
        if m:
            codes = m.group(1).split()
            name = _KEYNAMES.get(codes[0], f"keycode {codes[0]}")
            times = f" x{len(codes)}" if len(codes) > 1 else ""
            ops.append(("KEY", f"{name} ({codes[0]}){times}"))
            continue
        m = re.fullmatch(r'input text\s+"(.*)"', part)
        if m:
            ops.append(("TYPE", f'"{m.group(1)}"'))
            continue
        m = re.fullmatch(r"am force-stop\s+(\S+)", part)
        if m:
            ops.append(("STOP", m.group(1)))
            continue
    return ops


class _Numbering:
    """Hands out 01, 02, 03 ... for one run of one flow."""

    def __init__(self, run: str, activity: ActivityLog) -> None:
        self.run = run
        self._activity = activity
        self._n = 0

    def number(self) -> str:
        """Take the next number, for a line recorded by hand."""
        self._n += 1
        return f"{self._n:02d}"

    _next = number

    def mark(self) -> int:
        """Remember where a replayable block starts."""
        return self._n

    def rewind(self, mark: int) -> None:
        """Re-use the same numbers for a block that is replaying.

        A round is the SAME steps happening again, so it gets the same numbers
        again. Letting the counter run would print 03..11, then 12..20 for the
        identical keypresses, and the step numbers would stop meaning anything.
        """
        self._n = mark

    def record(self, line: str) -> None:
        self._activity.note(line)
        _LOGGER.info("[portal_tv %s] %s", self.run, line)

    def actions(self, command: str) -> None:
        """Number and record every operation inside one command."""
        for kind, text in _describe(command):
            self.record(f"{self._next()}  {kind:<6} {text}")

    def check(self, result: GateResult) -> str:
        """Number and record one gate's outcome. Returns the number used."""
        number = self._next()
        self.record(f"{number}  CHECK  {result.log_line}")
        return number


class PortalTV:
    """The four flows, plus the status probe."""

    def __init__(
        self,
        client: PortalTVClient,
        activity: ActivityLog | None = None,
        delays: dict[str, float] | None = None,
    ) -> None:
        self._client = client
        self.activity = activity or ActivityLog()
        # Every wait and every poll interval in the call flow comes from here.
        # Settings -> Portal TV -> Configure -> Workflow writes it; anything
        # missing or out of bounds falls back to the measured default.
        self.delays = resolved_delays(delays)
        # No gate_listener: every line is recorded by _Numbering, in order,
        # with its number. A listener would log the same gate again, unnumbered
        # and out of sequence with the actions around it.

    # -- numbered execution -------------------------------------------------

    async def _do(self, seq: _Numbering, command: str, timeout: float = 30.0) -> str:
        """Run one plain command, numbering every operation inside it."""
        seq.actions(command)
        return await self._client.shell(command, timeout=timeout)

    async def _check(
        self, seq: _Numbering, step: str, criterion: str, probe: str, **kw
    ) -> GateResult:
        """Number the gate's actions, run it, then number its result.

        The gate still goes to the device as ONE command — the numbering is
        applied to what that command contains, not by splitting it up.
        """
        seq.actions(kw.get("pre", "true"))
        result = await self._client.gate(seq.run, step, criterion, probe, **kw)
        seq.check(result)
        return result

    # -- helpers ------------------------------------------------------------

    @staticmethod
    def _fail(result: GateResult) -> None:
        raise HomeAssistantError(
            f"{result.step} failed after {result.attempts_used} attempt(s). "
            f"Criterion was: {result.criterion}"
        )

    # -- public entry points ------------------------------------------------
    #
    # Each flow is wrapped so that whatever happens — success, a failed gate, a
    # dropped ADB connection — it is recorded and shown on
    # sensor.portal_tv_last_activity. You should never have to open the Home
    # Assistant log to find out what a button did.

    async def _run_flow(self, label: str, body) -> None:
        self.activity.start(label)
        try:
            await body()
        except Exception as err:
            self.activity.finish(error=str(err))
            raise
        self.activity.finish()

    async def call_contact(self, name: str) -> None:
        """Video-call a contact."""
        await self._run_flow(
            f"Call contact: {name}", lambda: self._call_contact(name)
        )

    async def add_to_call(self, name: str) -> None:
        """Bring a contact into the call already in progress."""
        await self._run_flow(
            f"Add to call: {name}", lambda: self._add_to_call(name)
        )

    async def answer_call(self) -> None:
        """Answer a ringing call."""
        await self._run_flow("Answer incoming call", self._answer_call)

    async def end_call(self) -> None:
        """Hang up."""
        await self._run_flow("End call", self._end_call)

    async def press_key(self, key: str) -> None:
        """Send one remote-control keypress. No gate — this is not a flow."""
        codes = {name: code for name, _, _, code in REMOTE_KEYS}
        if key not in codes:
            raise HomeAssistantError(f"Unknown key '{key}'.")
        await self._client.shell(f"input keyevent {codes[key]}", timeout=15)
        _LOGGER.debug("Sent keyevent %s (%s)", codes[key], key)

    # -- flow 1: outgoing video call ----------------------------------------

    async def _call_contact(self, name: str) -> None:
        """Open Contacts, search for a person and start a video call."""
        run = _run_id()
        seq = _Numbering(run, self.activity)
        name = sanitise(name)
        d = self.delays
        _LOGGER.info(
            '[portal_tv %s] === START outgoing video call to "%s" ===', run, name
        )

        # Kill Contacts FIRST, so the key sequence always starts from the same
        # place. It runs before the active-call check by request: a Contacts
        # force-stop does not drop a call on this Portal (measured), and the
        # check right after it still refuses to go any further.
        await self._do(seq, f"am force-stop {PKG_CONTACTS}", timeout=20)

        # Refuse to touch a call that is already running. Read from focus:
        # the call surface is the messenger package's RootActivity.
        gate = await self._check(
            seq,
            "STEP 1 — no call already in progress",
            CRIT_NOT_IN_CALL,
            PROBE_NOT_IN_CALL,
            attempts=1,
        )
        if not gate.passed:
            raise HomeAssistantError(
                "A call is already in progress. Hang up first, or use "
                "'add to call' to bring someone else in."
            )

        # ------------------------------------------------------------------
        # THE ONE LOOP.
        #
        # HOME, BACK, UP, OK, then two gates. Either of them failing replays
        # the whole block from the HOME keypress — not from the force-stop,
        # which is never repeated.
        #
        #   STEP 2  Contacts came to the front at all.
        #   STEP 3  the search tab is open and NOT the Suggested list. This is
        #           the gate that stops a missed tap turning into a call to a
        #           stranger: with the Suggested list still up, typing goes
        #           nowhere and the tap on the first row dials whoever is
        #           there. NiuSearchBar is absent on that list and present on
        #           the search tab, confirmed across a restart of the app.
        #
        # There is no gate on the search FIELD having focus. Nothing on the
        # device distinguishes it from the search tab — see const.py. The two
        # 0.5 s delays are what make the typing land, and they are measured.
        # ------------------------------------------------------------------
        block = seq.mark()
        for round_no in range(1, MAX_ROUNDS + 1):
            seq.rewind(block)
            tag = f" (round {round_no}/{MAX_ROUNDS})"

            await self._do(seq, _open_contacts_command(d), timeout=60)
            contacts = await self._check(
                seq,
                f"STEP 2 — Contacts is the focused app{tag}",
                CRIT_CONTACTS,
                PROBE_CONTACTS,
                attempts=MAX_ATTEMPTS,
                interval=d["poll_contacts"],
            )
            if not contacts.passed:
                continue

            # One UP to reach the tab bar, then the search tab. Contacts opens
            # with focus down in the list, so the tap alone was landing without
            # the row ever being reached.
            await self._do(
                seq,
                f'input keyevent {KEY_UP}; sleep {d["nav_up"]:g}',
                timeout=30,
            )
            await self._do(
                seq,
                f'{_tap(TAP_SEARCH_TAB)}; sleep {d["tab_settle"]:g}',
                timeout=30,
            )
            search = await self._check(
                seq,
                f"STEP 3 — search tab open{tag}",
                CRIT_SEARCH_TAB,
                PROBE_SEARCH_TAB,
                attempts=MAX_ATTEMPTS,
                interval=d["poll_search_tab"],
                retap=f"{PROBE_CONTACTS} && {_tap(TAP_SEARCH_TAB)} || true",
                retap_every=3,
            )
            if search.passed:
                break
        else:
            raise HomeAssistantError(
                "Could not reach the Contacts search tab after "
                f"{MAX_ROUNDS} attempts at opening Contacts. Nothing was "
                "typed and nobody was called."
            )

        # The field, then the name.
        await self._do(
            seq,
            f'{_tap(TAP_SEARCH_FIELD)}; sleep {d["field_settle"]:g}',
            timeout=30,
        )

        gate = await self._check(
            seq,
            "STEP 4 — search results present",
            CRIT_RESULTS,
            PROBE_RESULTS,
            pre=_type_name(name, d["type_settle"]),
            attempts=MAX_ATTEMPTS,
            interval=d["poll_results"],
        )
        if not gate.passed:
            raise HomeAssistantError(
                f"No search results for '{name}'. Check the spelling matches "
                "the Portal's own Contacts list."
            )

        # 5 — contact card.
        gate = await self._check(
            seq,
            "STEP 5 — contact card open",
            CRIT_CARD,
            PROBE_CARD,
            pre=_tap(TAP_FIRST_RESULT),
            retap=f"{PROBE_CONTACTS} && {_tap(TAP_FIRST_RESULT)} || true",
            retap_every=4,
            attempts=MAX_ATTEMPTS,
            interval=d["poll_card"],
        )
        if not gate.passed:
            self._fail(gate)

        # 6 — call. The retap is guarded on the contact card, so once the call
        # has started the button can never be pressed again.
        gate = await self._check(
            seq,
            "STEP 6 — call active",
            CRIT_IN_CALL,
            PROBE_IN_CALL,
            pre=_tap(TAP_VIDEO_CALL),
            retap=f"{PROBE_CARD} && {_tap(TAP_VIDEO_CALL)} || true",
            retap_every=4,
            attempts=MAX_ATTEMPTS,
            interval=d["poll_call"],
        )
        if not gate.passed:
            self._fail(gate)

        await self._cleanup_contacts(seq)
        _LOGGER.info('[portal_tv %s] === END outgoing call to "%s" ===', run, name)

    async def restart_contacts_app(self) -> None:
        """Stop the Contacts app on demand — the sluggishness fix.

        Same `am force-stop` the call flow runs, with the same guard, exposed
        as its own button and service so it can be used at any time.
        """
        self.activity.start("Restart Contacts app")
        seq = _Numbering(_run_id(), self.activity)
        try:
            await self._cleanup_contacts(seq)
        except Exception as err:
            self.activity.finish(error=str(err))
            raise
        self.activity.finish()

    async def _cleanup_contacts(self, seq: _Numbering) -> None:
        """Force-stop Contacts. Unconditional.

        This used to check `mResumedActivity` first and skip the kill if the
        Contacts package looked like it was hosting the call. It never once
        skipped: every captured run logged `cleanup: Contacts stopped` with the
        call still up, so the call surface belongs to another package and the
        guard was a dumpsys read that always answered the same way.

        It is called at the END of the call flow, once STEP 6 has confirmed the
        call is running, and by the Restart Contacts app button.
        """
        try:
            await self._do(seq, f"am force-stop {PKG_CONTACTS}", timeout=20)
        except Exception as err:
            _LOGGER.debug("Cleanup could not run: %s", err)
            seq.record(f"--  ERROR  cleanup could not run: {err}")

    # -- flow 2: answer -----------------------------------------------------

    async def _answer_call(self) -> None:
        """Answer a ringing call."""
        run = _run_id()
        seq = _Numbering(run, self.activity)
        _LOGGER.info("[portal_tv %s] === START answer incoming call ===", run)

        gate = await self._check(
            seq,
            "ANSWER 1 — incoming call ringing",
            CRIT_RINGING,
            PROBE_RINGING,
            pre="sleep 0.3",
            attempts=MAX_ATTEMPTS,
            interval=0.8,
        )
        if not gate.passed:
            raise HomeAssistantError("Nothing is ringing, so there was nothing to answer.")

        # The retap is guarded on the ringing view, so it can only fire while
        # the call is genuinely still ringing — never a blind tap.
        gate = await self._check(
            seq,
            "ANSWER 2 — call answered",
            CRIT_IN_CALL,
            PROBE_IN_CALL,
            pre=(
                f"{_tap(TAP_RINGING_REVEAL)}; sleep 0.4; {_tap(TAP_ANSWER)}"
            ),
            retap=(
                f"{PROBE_RINGING} && {{ {_tap(TAP_RINGING_REVEAL)}; sleep 0.5; "
                f"{_tap(TAP_ANSWER)}; }} || true"
            ),
            retap_every=4,
            attempts=MAX_ATTEMPTS,
            interval=1.2,
        )
        if not gate.passed:
            self._fail(gate)
        _LOGGER.info("[portal_tv %s] === END answer: ANSWERED ===", run)

    # -- flow 3: hang up ----------------------------------------------------

    async def _end_call(self) -> None:
        """Hang up, and confirm the call actually ended."""
        run = _run_id()
        seq = _Numbering(run, self.activity)
        _LOGGER.info("[portal_tv %s] === START end call ===", run)

        gate = await self._check(
            seq,
            "END 1 — call is active",
            CRIT_IN_CALL,
            PROBE_IN_CALL,
            attempts=3,
        )
        if not gate.passed:
            _LOGGER.info(
                "[portal_tv %s] END 1 — no active call, nothing to hang up", run
            )
            return

        gate = await self._check(
            seq,
            "END 2 — call ended",
            CRIT_NOT_IN_CALL,
            PROBE_NOT_IN_CALL,
            pre=f"{_tap(TAP_INCALL_REVEAL)}; sleep 0.4; {_tap(TAP_END_CALL)}",
            retap=(
                f"{PROBE_IN_CALL} && {{ {_tap(TAP_INCALL_REVEAL)}; sleep 0.5; "
                f"{_tap(TAP_END_CALL)}; }} || true"
            ),
            retap_every=4,
            attempts=MAX_ATTEMPTS,
            interval=1.0,
        )
        if not gate.passed:
            self._fail(gate)
        _LOGGER.info("[portal_tv %s] === END end call: CALL ENDED ===", run)

    # -- flow 4: add someone to a live call ---------------------------------

    async def _add_to_call(self, name: str) -> None:
        """During a call, open the add-person picker and pick a contact.

        Never presses HOME and never force-stops anything: the live call has to
        stay in the foreground.

        Three gates, every one of them reading the view-level focus flag that
        `dumpsys activity top` prints and nothing else exposes:

          ADD 2  the focused view is the search icon, by bounds. The RIGHT
                 presses walk the row and this is what says they arrived.
                 Nothing presses OK until it passes, because OK on the wrong
                 icon adds the wrong person to a live call and cannot be undone.
          ADD 3  the sliding sheet went full screen, i.e. the picker opened.
          ADD 4  the picker's search bar has focus, so the name will land in it.

        Any of them failing presses BACK four times and starts again from the
        tap that reveals the in-call controls, up to ADD_MAX_ROUNDS times.
        """
        run = _run_id()
        seq = _Numbering(run, self.activity)
        name = sanitise(name)
        pause = f"sleep {ADD_BUTTON_DELAY:g}"
        _LOGGER.info('[portal_tv %s] === START add "%s" to call ===', run, name)

        gate = await self._check(
            seq,
            "ADD 1 — call is active",
            CRIT_IN_CALL,
            PROBE_IN_CALL,
            attempts=ADD_MAX_ATTEMPTS,
        )
        if not gate.passed:
            raise HomeAssistantError(
                "There is no call in progress, so there is nothing to add "
                "someone to. Use 'call contact' instead."
            )

        recover = (
            f"{_keys(KEY_BACK, ADD_BACK_PRESSES)}; "
            f"sleep {ADD_RECOVER_SETTLE:g}"
        )

        block = seq.mark()
        for round_no in range(1, ADD_MAX_ROUNDS + 1):
            seq.rewind(block)
            tag = f" (round {round_no}/{ADD_MAX_ROUNDS})"

            # Reveal the in-call controls, then open the add-person row.
            await self._do(
                seq,
                f"{_tap(TAP_INCALL_REVEAL)}; {pause}; "
                f"{_tap(TAP_ADD_PERSON)}; {pause}",
                timeout=30,
            )

            # Walk to the end of the row. The batch goes out with no gaps —
            # measured, the row keeps up — and the gate re-presses RIGHT once
            # per attempt if it fell short. RIGHT at the end does nothing, so
            # over-pressing is safe and under-pressing self-corrects.
            icon = await self._check(
                seq,
                f"ADD 2 — search icon reached{tag}",
                CRIT_ADD_SEARCH_ICON,
                PROBE_ADD_SEARCH_ICON,
                pre=f"{_keys(KEY_RIGHT, PICKER_RIGHT_PRESSES)}; {pause}",
                retap=f"input keyevent {KEY_RIGHT}",
                retap_every=1,
                attempts=ADD_MAX_ATTEMPTS,
                interval=ADD_BUTTON_DELAY,
            )
            if not icon.passed:
                await self._do(seq, recover, timeout=20)
                continue

            picker = await self._check(
                seq,
                f"ADD 3 — picker open{tag}",
                CRIT_PICKER,
                PROBE_PICKER,
                pre=f"input keyevent {KEY_OK}; {pause}",
                retap=f"{PROBE_ADD_SEARCH_ICON} && input keyevent {KEY_OK} || true",
                retap_every=2,
                attempts=ADD_MAX_ATTEMPTS,
                interval=ADD_BUTTON_DELAY,
            )
            if not picker.passed:
                await self._do(seq, recover, timeout=20)
                continue

            field = await self._check(
                seq,
                f"ADD 4 — search field focused{tag}",
                CRIT_PICKER_SEARCH_FOCUS,
                PROBE_PICKER_SEARCH_FOCUS,
                pre=(
                    f"{_tap(TAP_PICKER_SEARCH_TAB)}; {pause}; "
                    f"{_tap(TAP_SEARCH_FIELD)}; {pause}"
                ),
                retap=(
                    f"{PROBE_PICKER} && {{ {_tap(TAP_PICKER_SEARCH_TAB)}; "
                    f"{pause}; {_tap(TAP_SEARCH_FIELD)}; }} || true"
                ),
                retap_every=2,
                attempts=ADD_MAX_ATTEMPTS,
                interval=ADD_BUTTON_DELAY,
            )
            if field.passed:
                break

            await self._do(seq, recover, timeout=20)
        else:
            raise HomeAssistantError(
                f"Could not reach the picker's search field after "
                f"{ADD_MAX_ROUNDS} attempts. Nothing was typed and nobody was "
                "added to the call."
            )

        # The picker keeps the last query for the whole call, so a second add
        # would type onto the first name. Always clear first: it costs one
        # `input` call, works whether or not the field is empty, and needs no
        # knowledge of the call state from polling.
        #
        # Tapping the first result only TICKS that person. The confirm button
        # at the bottom of the picker is what adds them to the call.
        await self._do(
            seq,
            f"input keyevent {KEY_MOVE_END}; {_keys(KEY_DEL, CLEAR_PRESSES)}; "
            f"{_type_name(name, ADD_TYPE_SETTLE)}; "
            f"{_tap(TAP_FIRST_RESULT)}; {pause}; "
            f"{_tap(TAP_ADD_CONFIRM)}; {pause}",
            timeout=30,
        )
        _LOGGER.info('[portal_tv %s] === END add "%s" to call ===', run, name)

    # -- status -------------------------------------------------------------

    async def get_state(self) -> tuple[str, dict[str, str]]:
        """One cheap round trip asking ONE question: is there a call?

        This runs on the poll interval, so it is the only thing this
        integration does when nobody has pressed anything. It used to also
        report whether Contacts, the launcher or the screensaver was on
        screen — four dumpsys reads every interval for information no
        automation acted on. Now it is a single `dumpsys activity top`.
        """
        raw = await self._client.shell(PROBE_CALL_STATE, timeout=30)

        if "IncomingCallView" in raw:
            state = STATE_RINGING
        elif "InCallViewImpl" in raw:
            state = STATE_IN_CALL
        else:
            state = STATE_IDLE
        return state, {}

    async def diagnostics(self) -> str:
        """A snapshot of every gating signal, for troubleshooting."""
        command = "; ".join(
            [
                'echo "AWAKE=$(dumpsys power | grep -c mWakefulness=Awake)"',
                'echo "FOCUS=$(dumpsys window windows | grep -m1 mCurrentFocus)"',
                'echo "RESUMED=$(dumpsys activity activities | grep -m1 mResumedActivity)"',
                'echo "HOME=$(dumpsys window windows | grep -c TvHomeActivity)"',
                'echo "CONTACTS=$(dumpsys window windows | grep -c AlohaContactsMainActivity)"',
                'echo "CARD=$(dumpsys window windows | grep -c ContactCardActivity)"',
                'echo "CURSEQ=$(dumpsys input_method | grep -m1 -o mCurSeq=[0-9]*)"',
                'echo "INPUTSHOWN=$(dumpsys input_method | grep -c mInputShown=true)"',
                'echo "SEARCHTAB=$(dumpsys activity top | grep -c NiuSearchBar)"',
                'echo "RESULTS=$(dumpsys activity top | grep -c ContactItemView)"',
                'echo "SUGGESTED=$(dumpsys activity top | grep -c SuggestedContactsView)"',
                'echo "INCALL=$(dumpsys activity top | grep -c InCallViewImpl)"',
                'echo "RINGING=$(dumpsys activity top | grep -c IncomingCallView)"',
            ]
        )
        return await self._client.shell(command, timeout=60)

    async def screenshot(self) -> bytes:
        """What the Portal shows right now, as a PNG.

        `screencap` writes binary, which does not survive the text shell, so it
        is sent base64-encoded and decoded here. Nothing is pressed or opened.
        """
        raw = await self._client.shell("screencap -p | base64", timeout=60)
        try:
            image = base64.b64decode("".join(raw.split()), validate=True)
        except binascii.Error as err:
            raise HomeAssistantError("The Portal did not return a screenshot.") from err
        if not image.startswith(b"\x89PNG"):
            raise HomeAssistantError("The Portal did not return a screenshot.")
        return image

# ---------------------------------------------------------------------------
# THE WORKFLOW PREVIEW
#
# Settings -> Portal TV -> Configure -> Workflow shows the numbered call flow
# with one input box per delay. The list it shows is NOT written out by hand:
# the real flow is run against a client that touches nothing and passes every
# gate, and the numbered lines it produces are what gets displayed. Change the
# flow and the screen changes with it.
# ---------------------------------------------------------------------------

# Which delay each WAIT in the call flow is, in the order they occur. The
# preview needs this to label the boxes.
WAIT_ORDER: Final = (
    "open_home",
    "open_back",
    "open_down",
    "open_ok",
    "nav_up",
    "tab_settle",
    "field_settle",
    "type_settle",
)

# Which delay is the poll interval of each gate.
POLL_OF_STEP: Final = {
    "STEP 2": "poll_contacts",
    "STEP 3": "poll_search_tab",
    "STEP 4": "poll_results",
    "STEP 5": "poll_card",
    "STEP 6": "poll_call",
}


class _PreviewClient:
    """Runs a flow without a Portal: every gate passes, no shell reaches ADB."""

    gate_listener = None

    async def gate(self, run, step, criterion, probe, **kw) -> GateResult:
        return GateResult(step, criterion, True, 1, "TRACE: RESULT=HIT", [])

    async def shell(self, command: str, timeout: float = 30.0) -> str:
        return ""


async def workflow_outline(delays: dict[str, float] | None = None) -> list[str]:
    """The numbered call flow as display lines, with the delay ids attached."""
    resolved = resolved_delays(delays)
    preview = PortalTV(_PreviewClient(), delays=resolved)
    await preview.call_contact("John Doe")
    raw = preview.activity.history[0].steps

    labels = {i: label for i, label, _d, _lo, _hi in DELAY_SPECS}
    waits = list(WAIT_ORDER)
    out: list[str] = []
    for line in raw:
        number, _, rest = line.partition("  ")
        kind, _, text = rest.strip().partition(" ")
        text = text.strip()
        if kind == "WAIT" and waits:
            ident = waits.pop(0)
            out.append(f"{number}  WAIT   {resolved[ident]:g} s"
                       f"   <- {labels[ident].partition(' ')[0]}")
        elif kind == "CHECK":
            head = text.partition(" |")[0]
            ident = POLL_OF_STEP.get(head.partition(" — ")[0])
            every = (f"   every {resolved[ident]:g} s x{MAX_ATTEMPTS}"
                     f"   <- {labels[ident].partition(' ')[0]}") if ident else ""
            out.append(f"{number}  CHECK  {head}{every}")
        else:
            out.append(f"{number}  {kind:<6} {text}")
    return out
