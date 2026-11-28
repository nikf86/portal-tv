"""ADB transport and the gate engine.

THE GATE ENGINE IS THE WHOLE POINT OF THIS MODULE.

A "gate" is one ADB round trip that:

  1. runs a `pre` command (a tap, a keyevent, a force-stop),
  2. polls a `probe` up to `attempts` times ON THE DEVICE, and
  3. prints one token per attempt so we can log exactly what happened.

Polling on the device instead of from Home Assistant turns ~60 ADB round trips
per call into ~8. The per-attempt token is not only for the log: it keeps data
flowing on the ADB stream, so a single command can sit there for 30 seconds
without tripping adb_shell's read timeout.

A gate can also `retap` — re-issue its tap every N missed attempts. That exists
because of a real, measured failure: the Contacts WINDOW appears in dumpsys
before the landing UI has finished drawing, so a tap fired the instant the
window gate passes lands on nothing. Every retap must be guarded by a check
that we are still on the screen the tap belongs to, so a late tap can never
land somewhere unexpected.
"""

from __future__ import annotations

import asyncio
import contextlib
import logging
import os
import re
from dataclasses import dataclass, field

from adb_shell.adb_device_async import AdbDeviceTcpAsync
from adb_shell.auth.keygen import keygen
from adb_shell.auth.sign_pythonrsa import PythonRSASigner
from homeassistant.exceptions import HomeAssistantError

from .const import ADB_HINT

_LOGGER = logging.getLogger(__name__)

# adb_shell's read timeout is per packet, not per command. Our heartbeat tokens
# keep packets flowing, so this only has to cover the gap between two attempts.
TRANSPORT_TIMEOUT_S = 12.0
READ_TIMEOUT_S = 25.0

_TOKEN_RE = re.compile(r"#(a\d+:(?:HIT|miss)|R\d+)")


class PortalTVConnectionError(HomeAssistantError):
    """Raised when the Portal cannot be reached over ADB.

    A HomeAssistantError, so a button or service shows the reason instead of
    "Unknown error".
    """


@dataclass
class GateResult:
    """The outcome of one gate, and the story of how it got there."""

    step: str
    criterion: str
    passed: bool
    attempts_used: int
    raw: str
    events: list[tuple[str, str]] = field(default_factory=list)

    @property
    def log_line(self) -> str:
        """One greppable line naming the step, the criterion and every attempt."""
        parts = [self.step, f"criterion: {self.criterion}"]
        for kind, value in self.events:
            if kind == "retap":
                parts.append(f">> re-tapped after attempt {value}")
            else:
                parts.append(
                    f"attempt {value}: "
                    + ("DETECTED" if kind == "hit" else "not detected")
                )
        parts.append(
            f"result: {'PASS' if self.passed else 'FAIL'} "
            f"after {self.attempts_used} attempt(s)"
        )
        return " | ".join(parts)


def _load_signer(adbkey_path: str) -> PythonRSASigner:
    """Load an ADB private key, generating one if the path does not exist."""
    if not os.path.isfile(adbkey_path):
        _LOGGER.warning(
            "No ADB key at %s — generating a new one. The Portal may show an "
            "'Allow USB debugging?' prompt the first time this key is used",
            adbkey_path,
        )
        keygen(adbkey_path)

    with open(adbkey_path, encoding="utf-8") as handle:
        priv = handle.read()
    try:
        with open(f"{adbkey_path}.pub", encoding="utf-8") as handle:
            pub = handle.read()
    except FileNotFoundError:
        pub = ""
    return PythonRSASigner(pub, priv)


class PortalTVClient:
    """Owns the ADB connection and knows how to run gates over it."""

    def __init__(
        self,
        host: str,
        port: int,
        adbkey: str,
        gate_listener=None,
    ) -> None:
        self._host = host
        self._port = port
        self._adbkey = adbkey
        # Called with every GateResult, so the UI can show what happened
        # without anyone having to read the Home Assistant log.
        self.gate_listener = gate_listener
        self._device: AdbDeviceTcpAsync | None = None
        self._signer: PythonRSASigner | None = None
        # adb_shell devices are not safe for concurrent shell calls, and a call
        # flow must never be interleaved with a status poll.
        self._lock = asyncio.Lock()
        self.available = False

    # -- connection ---------------------------------------------------------

    async def _ensure_connected(self) -> AdbDeviceTcpAsync:
        if self._device is not None and self._device.available:
            return self._device

        loop = asyncio.get_running_loop()
        if self._signer is None:
            self._signer = await loop.run_in_executor(
                None, _load_signer, self._adbkey
            )

        device = AdbDeviceTcpAsync(
            self._host,
            self._port,
            default_transport_timeout_s=TRANSPORT_TIMEOUT_S,
        )
        try:
            await device.connect(rsa_keys=[self._signer], auth_timeout_s=10.0)
        except Exception as err:
            self.available = False
            self._device = None
            raise PortalTVConnectionError(f"{err}. {ADB_HINT}") from err

        self._device = device
        self.available = True
        _LOGGER.info("Connected to Portal TV at %s:%s", self._host, self._port)
        return device

    async def async_connect(self) -> None:
        """Open the connection, raising PortalTVConnectionError if it fails."""
        async with self._lock:
            await self._ensure_connected()

    async def async_close(self) -> None:
        """Close the connection, ignoring anything that goes wrong doing so."""
        device, self._device = self._device, None
        self.available = False
        if device is not None:
            with contextlib.suppress(Exception):
                await device.close()

    # -- raw shell ----------------------------------------------------------

    async def shell(self, command: str, timeout: float = 30.0) -> str:
        """Run one shell command on the Portal and return its output."""
        async with self._lock:
            return await self._shell_locked(command, timeout)

    async def _shell_locked(self, command: str, timeout: float) -> str:
        device = await self._ensure_connected()
        try:
            out = await device.shell(
                command,
                read_timeout_s=READ_TIMEOUT_S,
                timeout_s=timeout,
            )
        except Exception as err:
            # One retry on a fresh connection: the Portal drops idle sockets,
            # and the first command after a long quiet period often fails.
            _LOGGER.debug("ADB command failed (%s), reconnecting once", err)
            await self.async_close()
            device = await self._ensure_connected()
            try:
                out = await device.shell(
                    command,
                    read_timeout_s=READ_TIMEOUT_S,
                    timeout_s=timeout,
                )
            except Exception as err2:
                self.available = False
                raise PortalTVConnectionError(f"{err2}. {ADB_HINT}") from err2
        return out or ""

    # -- the gate engine ----------------------------------------------------

    @staticmethod
    def _build_gate_command(
        pre: str,
        probe: str,
        attempts: int,
        interval: float,
        retap: str | None,
        retap_every: int,
    ) -> str:
        """Build the device-side poll loop.

        Kept to POSIX sh so it runs under Android's mksh. Every statement is
        semicolon-terminated because this is assembled onto one line.
        """
        retap_block = ""
        if retap and retap_every > 0:
            retap_block = (
                f" if [ $i -le {attempts} ] && "
                f"[ $(( (i-1) % {retap_every} )) -eq 0 ]; then "
                f'printf " #R%s" "$((i-1))"; {retap}; fi;'
            )
        return (
            f"{pre}; printf 'TRACE:'; i=1; r=MISS; "
            f"while [ $i -le {attempts} ]; do "
            f'if {probe}; then printf " #a%s:HIT" "$i"; r=HIT; break; fi; '
            f'printf " #a%s:miss" "$i"; '
            f"i=$((i+1)); sleep {interval};{retap_block} done; "
            f'[ "$r" = MISS ] && i=$((i-1)); '
            f'printf " RESULT=%s ATTEMPTS=%s\\n" "$r" "$i"'
        )

    @staticmethod
    def _parse(step: str, criterion: str, raw: str) -> GateResult:
        events: list[tuple[str, str]] = []
        for match in _TOKEN_RE.finditer(raw):
            token = match.group(1)
            if token.startswith("R"):
                events.append(("retap", token[1:]))
            else:
                number, _, outcome = token[1:].partition(":")
                events.append(("hit" if outcome == "HIT" else "miss", number))

        used_match = re.search(r"ATTEMPTS=(\d+)", raw)
        return GateResult(
            step=step,
            criterion=criterion,
            passed="RESULT=HIT" in raw,
            attempts_used=int(used_match.group(1)) if used_match else 0,
            raw=raw,
            events=events,
        )

    async def gate(
        self,
        run: str,
        step: str,
        criterion: str,
        probe: str,
        *,
        pre: str = "true",
        attempts: int = 20,
        interval: float = 0.3,
        retap: str | None = None,
        retap_every: int = 0,
        timeout: float | None = None,
    ) -> GateResult:
        """Run one gate and log every attempt it made."""
        command = self._build_gate_command(
            pre, probe, attempts, interval, retap, retap_every
        )
        # Generous headroom: each dumpsys costs a few hundred ms on top of the
        # sleep, so the wall-clock cost is well above attempts x interval.
        budget = timeout if timeout is not None else attempts * (interval + 0.6) + 15

        raw = await self.shell(command, timeout=budget)
        result = self._parse(step, criterion, raw)

        line = f"[portal_tv {run}] {result.log_line}"
        if result.passed:
            _LOGGER.info(line)
        else:
            _LOGGER.warning(line)
        _LOGGER.debug("[portal_tv %s] raw device output: %s", run, raw.strip())

        if self.gate_listener is not None:
            self.gate_listener(result)
        return result
