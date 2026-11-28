"""Constants, screen coordinates and gate criteria for the Portal TV integration.

Everything device-specific lives in this file. If Facebook ships a UI update
that moves a button, this is the only file you need to touch.

Changing a coordinate or a keycode here also changes what call-steps.png draws.
Update it in the same edit — it is a static file and nothing regenerates it.
"""

from __future__ import annotations

import contextlib
from typing import Final

DOMAIN: Final = "portal_tv"

# --- config entry keys ------------------------------------------------------
CONF_HOST: Final = "host"
CONF_PORT: Final = "port"
CONF_ADBKEY: Final = "adbkey"
CONF_SCAN_INTERVAL: Final = "scan_interval"
CONF_CONTACTS: Final = "contacts"

# A saved contact is {"name": <Facebook name>, "nickname": <optional short name>}
CONTACT_NAME: Final = "name"
CONTACT_NICKNAME: Final = "nickname"

DEFAULT_PORT: Final = 5555
DEFAULT_SCAN_INTERVAL: Final = 15  # seconds; 0 disables polling

# --- packages ---------------------------------------------------------------
PKG_CONTACTS: Final = "com.facebook.alohaapps.contacts"

# ---------------------------------------------------------------------------
# SCREEN COORDINATES (1920x1080)
#
# These are the coordinates verified on the device. Nothing else in the
# integration hard-codes a tap.
# ---------------------------------------------------------------------------
# The Contacts tile on Portal Home. Kept for reference only — the call flow no
# longer taps it (see OPEN_CONTACTS_KEYS below for why).
TAP_CONTACTS_TILE: Final = (220, 1034)
TAP_SEARCH_TAB: Final = (1549, 105)  # Search tab inside Contacts
TAP_SEARCH_FIELD: Final = (960, 230)  # the search text field
TAP_FIRST_RESULT: Final = (220, 478)  # first row of the results list
TAP_VIDEO_CALL: Final = (616, 867)  # video-call button on a contact card

TAP_INCALL_REVEAL: Final = (960, 540)  # tap to reveal the in-call controls
TAP_END_CALL: Final = (1208, 984)  # hang up
TAP_ADD_PERSON: Final = (712, 984)  # add-person button in the in-call controls

TAP_RINGING_REVEAL: Final = (910, 540)  # reveal/activate the answer controls
TAP_ANSWER: Final = (1078, 942)  # answer

# The last tile in the add-person picker — the one that opens search. Kept for
# reference only: the add-to-call flow no longer taps it. Its position moves
# with the number of suggested contacts, so a fixed coordinate was only ever
# right for one length of row. RIGHT presses walk to it instead.
TAP_PICKER_LAST_TILE: Final = (1758, 918)

# MEASURED 2026-08-26 on the device: 10 RIGHT presses reach the search tile
# from the row's starting position, but 11 fell one short in practice — the
# starting position is not always the same. 13 clears it with margin, and
# RIGHT at the end of the row is a no-op, so the spare presses cost nothing.
#
# They are sent as ONE `input keyevent 22 22 22 ...`, with no sleeps between:
# measured to work, and it removes about three seconds of waiting.
PICKER_RIGHT_PRESSES: Final = 16

TAP_PICKER_SEARCH_TAB: Final = (439, 105)  # search tab inside that picker
# The confirm button at the bottom of the picker ("Call 1 Contact"). MEASURED
# from a 1920x1080 screenshot: the button spans 721,960 to 1198,1039, so the
# centre is 960,1000. Selecting the search result only ticks the person - this
# is the press that actually adds them to the call.
TAP_ADD_CONFIRM: Final = (960, 1000)

# ---------------------------------------------------------------------------
# GATE PROBES
#
# Each probe is a shell command whose EXIT CODE is the answer. `grep -q` exits
# early on the first match, which also kills the (large) dumpsys write via
# SIGPIPE, so these are cheaper than they look.
#
# `criterion` is the human sentence written into the log next to the result.
# ---------------------------------------------------------------------------
# MEASURED 2026-08-23: the launcher's window is in the window list even when
# the screensaver is in front of it —
#
#   mCurrentFocus=Window{7cb4454 u0 Sys2023:dream}          <- screensaver up
#   mFocusedApp=AppWindowToken{... TvHomeActivity ...}      <- still says home
#
# so grepping the whole window list for TvHomeActivity passes while the
# screensaver holds focus. Only mCurrentFocus tells the truth about what a tap
# will actually hit, so that is what this asks.
# MEASURED 2026-08-27, from nine device captures across every UI state.
#
# mCurrentFocus is the ONE line the window manager prints for the window that
# currently owns input focus. It is single-valued, so it cannot match a
# backgrounded app — unlike `dumpsys window windows` as a whole, which carries
# TvHomeActivity in EVERY state, and AlohaContactsMainActivity while the
# contact card is in front. Every probe that can be answered from focus is
# answered from focus: it is also the cheaper dump, and on a MISS — the normal
# case while polling — the whole dump has to be produced.
_FOCUS: Final = "dumpsys window windows | grep -m1 mCurrentFocus"

PROBE_HOME: Final = f"{_FOCUS} | grep -q TvHomeActivity"
CRIT_HOME: Final = "mCurrentFocus is the launcher (TvHomeActivity)"

PROBE_CONTACTS: Final = f"{_FOCUS} | grep -q AlohaContactsMainActivity"
CRIT_CONTACTS: Final = "mCurrentFocus is the Contacts list (AlohaContactsMainActivity)"

# The search tab, proven properly for the first time.
#
# Captured twice, across a restart of the Contacts app (different pid,
# different task id), byte-for-byte the same both times:
#
#   Suggested tab (the tab Contacts opens on)
#       ContactItemView x7   NiuContact x7   NiuSearchBar x0
#   search tab open
#       ContactItemView x0                   NiuSearchBar x1
#
# So NiuSearchBar is what separates them, and it is the gate that stops the
# flow typing a name into nothing: if the tap at TAP_SEARCH_TAB misses, the
# Suggested list is still up, NiuSearchBar is absent, and the flow replays the
# keys instead of tapping TAP_FIRST_RESULT onto whoever is first in that list.
#
# It is guarded on focus because NiuSearchBar SURVIVES in the backgrounded
# Contacts block during a call — an unguarded grep would pass mid-call.
PROBE_SEARCH_TAB: Final = (
    f"{PROBE_CONTACTS} && dumpsys activity top | grep -q NiuSearchBar"
)
CRIT_SEARCH_TAB: Final = (
    "Contacts has focus AND activity top contains 'NiuSearchBar' (the search "
    "tab is open, not the Suggested list)"
)

# There is NO probe for 'the search field has focus'. The search tab open and
# the field focused produce byte-identical dumps — same view tree, same
# mCurrentFocus, same mResumedActivity, mInputShown=false in both. The only
# thing that moves is mCurSeq, by one, and that is a counter with no absolute
# value: it can only be read before and after, never grepped for. Every gate
# built on this state failed for that reason. The 0.5 s delays around the two
# taps are what make it work, and they are measured, not padding.

# Results. Reached only after PROBE_SEARCH_TAB has ruled the Suggested list
# out — on its own ContactItemView cannot tell 'results' from 'the Suggested
# tab's seven rows', and it too survives in the background during a call.
PROBE_RESULTS: Final = (
    f"{PROBE_CONTACTS} && dumpsys activity top | grep -q ContactItemView"
)
CRIT_RESULTS: Final = (
    "Contacts has focus AND activity top contains 'ContactItemView'"
)

PROBE_CARD: Final = f"{_FOCUS} | grep -q ContactCardActivity"
CRIT_CARD: Final = "mCurrentFocus is the contact card (ContactCardActivity)"

# The call surface belongs to the messenger package, not to Contacts:
#   com.facebook.aloha.app.messenger/com.facebook.alohacommon.pef.RootActivity
PROBE_IN_CALL: Final = f"{_FOCUS} | grep -q pef.RootActivity"
CRIT_IN_CALL: Final = "mCurrentFocus is the call surface (pef.RootActivity)"

PROBE_NOT_IN_CALL: Final = f"! {_FOCUS} | grep -q pef.RootActivity"
CRIT_NOT_IN_CALL: Final = "mCurrentFocus is NOT the call surface"

# UNVERIFIED. No capture of a ringing Portal exists — the one that was taken
# was overwritten before it could be read, and 'IncomingCallView' appears in
# none of the nine states that were captured. Left as it was rather than
# replaced with a guess.
PROBE_RINGING: Final = "dumpsys activity top | grep -q IncomingCallView"
CRIT_RINGING: Final = "dumpsys activity top contains 'IncomingCallView'"

# ---------------------------------------------------------------------------
# ADD-TO-CALL, MEASURED 2026-08-27 from the live device.
#
# The view-hierarchy lines in `dumpsys activity top` carry two flag columns
# that the earlier token captures threw away:
#
#   NiuSearchBar{8c51228 VFED..C.. .F...... 696,24-1416,94 app:id/search_bar}
#                        ^^^^^^^^^ ^^^^^^^^
#                        what it is  what it is doing
#
# Second group, position 2, is F = THIS VIEW HAS FOCUS. Nothing else on the
# device exposes that, and it is what the three gates below read.
# 'SuggestedContactsView', which every earlier version gated on, exists in no
# captured state at all and could never have passed.
_FOCUSED: Final = "dumpsys activity top | grep '\\.F\\.\\.\\.\\.\\.\\.'"

# The row of icons the add-person button opens. Class names are ProGuard
# output ("X.6DO") and change on app update, so focus is matched on BOUNDS.
# MEASURED: search icon 1660,16-1856,307, the one to its left 1432,16-1628,307
# - pitch 228, and the search one ends at 1856 against a 1920 screen, so it is
# the last in the row and overshooting with RIGHT is harmless.
#
# If the row ever gains an icon these bounds move, this gate fails, and OK is
# never pressed. That is the right failure: OK on the wrong icon adds the wrong
# person to a live call and cannot be undone.
ADD_SEARCH_ICON_BOUNDS: Final = "1660,16-1856,307"
PROBE_ADD_SEARCH_ICON: Final = f"{_FOCUSED} | grep -q '{ADD_SEARCH_ICON_BOUNDS}'"
CRIT_ADD_SEARCH_ICON: Final = (
    f"the focused view is the search icon ({ADD_SEARCH_ICON_BOUNDS})"
)

# The picker itself. The sliding sheet sits at 0,540-1920,1080 while it is only
# the in-call controls and goes FULL SCREEN when the picker opens. Contacts has
# no NiuSlidingSheet at all, so this cannot match the backgrounded app.
PROBE_PICKER: Final = (
    "dumpsys activity top | grep NiuSlidingSheet | grep -q '0,0-1920,1080'"
)
CRIT_PICKER: Final = "the add-person sheet is full screen (0,0-1920,1080)"

# The picker's search field, read off the NiuSearchBar line itself - a focused
# contact tile carries the same .F...... flag, so the line has to be selected
# first.
PROBE_PICKER_SEARCH_FOCUS: Final = (
    "dumpsys activity top | grep NiuSearchBar | "
    "grep -q '\\.F\\.\\.\\.\\.\\.\\.'"
)
CRIT_PICKER_SEARCH_FOCUS: Final = "the picker's search bar has focus (.F......)"


# MEASURED 2026-08-23: the Portal reports mWakefulness=Awake WHILE the
# screensaver is showing. On this device the screensaver is a separate window
# that takes focus:
#
#   mCurrentFocus=Window{7cb4454 u0 Sys2023:dream}
#   mFocusedApp=AppWindowToken{... TvHomeActivity ...}
#
# So "Awake" does not mean "ready for input", and mFocusedApp still names the
# launcher underneath. The only signal that catches it is mCurrentFocus naming
# the dream window. Pressing HOME dismisses it — verified on the device.
PROBE_NOT_DREAMING: Final = (
    "dumpsys window windows | grep -m1 mCurrentFocus | grep -qvi dream"
)
PROBE_DREAMING: Final = (
    "dumpsys window windows | grep -m1 mCurrentFocus | grep -qi dream"
)
PROBE_AWAKE: Final = (
    "dumpsys power | grep -q mWakefulness=Awake && " + PROBE_NOT_DREAMING
)
CRIT_AWAKE: Final = (
    "dumpsys power contains 'mWakefulness=Awake' AND mCurrentFocus is not the "
    "screensaver ('dream')"
)
CRIT_NOT_DREAMING: Final = (
    "mCurrentFocus does NOT name the screensaver ('dream')"
)

# ---------------------------------------------------------------------------
# There is deliberately NO wake keycode here.
#
# KEYCODE_WAKEUP (224) was used until it was pointed out that nobody had ever
# shown it works on this Portal — it was assumed from general Android
# knowledge, and in every captured run the device was already awake, so it
# never actually executed. Unverified commands do not belong in the flow.
#
# If you establish that a wake command works, add it here and put it back in
# STEP 0b as the gate's pre-command.
# ---------------------------------------------------------------------------
KEY_HOME: Final = 3
KEY_BACK: Final = 4
KEY_DOWN: Final = 20
KEY_UP: Final = 19
KEY_RIGHT: Final = 22
KEY_OK: Final = 66

# MEASURED 2026-08-24: tapping the Contacts tile at (220,1034) is intermittent.
# The same launcher window (mCurrentFocus=Window{c6fb3f4 ... TvHomeActivity})
# was in front on the run where the tap opened Contacts AND on the runs where
# it did nothing, so no observable signal can predict it. The call flow no
# longer taps the tile at all — it drives the launcher with the D-pad instead:
#
#   HOME -> BACK -> DOWN -> OK
#
# No gate sits between those keys. Whether Contacts actually opened is proven
# by STEP 3 (the search field taking focus); if that fails the flow replays
# THIS sequence — it does not go back and kill Contacts again.
#
# ---------------------------------------------------------------------------
# THE SEQUENCE
#
#   HOME -> BACK -> DOWN -> OK,  0.5 s between each
#
# HOME is a TOGGLE on this Portal: from the screensaver it goes to the main
# screen, and from the main screen it goes BACK to the screensaver. It was
# taken out for exactly that reason and has been put back deliberately — if a
# call starts from the main screen, expect HOME to land on the screensaver and
# the keys after it to do nothing.
# ---------------------------------------------------------------------------
# (keycode, label, id of the delay that follows it — see DELAY_SPECS)
OPEN_CONTACTS_SEQUENCE: Final = (
    (KEY_HOME, "HOME", "open_home"),
    (KEY_BACK, "BACK", "open_back"),
    (KEY_DOWN, "DOWN", "open_down"),
    (KEY_OK, "OK", "open_ok"),
)

# There is deliberately NO settle before the first key. It was 0.6 s spent
# waiting for the launcher to come forward after the force-stop, for the
# benefit of a focus reading that no longer happens — HOME is the first thing
# sent now, and it does not care what is on screen.

# Reads the raw value of mCurrentFocus, for reporting rather than gating.
# STEP 2 prints this after every key it sends, so the log says what each press
# actually did instead of only that it was sent.
PROBE_FOCUS_VALUE: Final = (
    "dumpsys window windows | grep -m1 mCurrentFocus | sed 's/.*mCurrentFocus=//'"
)

# How many times the D-pad sequence (STEP 2) and its STEP 3 check are replayed
# before giving up. STEP 1's force-stop runs ONCE, before the loop: it is there
# to guarantee a cold start, and repeating it between rounds would only discard
# the app that has just finished warming up.
OPEN_CONTACTS_ROUNDS: Final = 3

# ---------------------------------------------------------------------------
# ATTEMPT CAP
#
# No gate polls more than this many times. Six readable lines in the log beat
# forty; anything that has not happened in six looks is not about to.
#
# Each gate waits longer between looks so it does not lose much patience for
# the cap — the search-focus gate went from 40x0.3 s to 10x1.2 s, and it gets
# three rounds of that, so it is more patient than before, not less. Re-press
# cadences were rescaled too: every gate that re-presses still does so two or
# three times across its ten attempts.
#
# validate.py fails the build if any gate asks for more than this.
# ---------------------------------------------------------------------------
MAX_ATTEMPTS: Final = 6

# How many times the whole block from the HOME keypress may replay when the
# Contacts gate or the search-tab gate fails. A round re-sends HOME, BACK, UP,
# OK and tries again; when the rounds run out the flow aborts. Nothing else in
# any flow loops backwards.
MAX_ROUNDS: Final = 6

# add-to-call is stricter: every check there is one press away from adding the
# wrong person to a live call, so it gives up sooner. Requested at 3.
ADD_MAX_ATTEMPTS: Final = 3
ADD_MAX_ROUNDS: Final = 3

# Every button in add-to-call is followed by this; the name by the longer one.
ADD_BUTTON_DELAY: Final = 0.1
ADD_TYPE_SETTLE: Final = 0.5
# Recovery when a check fails: BACK four times, then start again from the tap
# that reveals the in-call controls.
ADD_BACK_PRESSES: Final = 4
ADD_RECOVER_SETTLE: Final = 0.5

# ---------------------------------------------------------------------------
# EVERY DELAY IN THE CALL FLOW, IN ONE PLACE
#
# Settings -> Portal TV -> Configure -> Workflow shows the numbered flow and one
# box per delay. These are the defaults and the bounds those boxes accept.
#
# (id, what it is, default seconds, min, max)
#
# Two of them are MEASURED and should not be reduced without testing:
# tab_settle and field_settle. At 0.2 s the search field comes up highlighted
# rather than open and `input text` goes nowhere. type_settle matters too: the
# search tab lists recent contacts before you type, so a short settle lets the
# results gate pass on the OLD list and the tap that follows hits a stale row.
# ---------------------------------------------------------------------------
CONF_DELAYS: Final = "delays"

DELAY_SPECS: Final = (
    ("open_home", "01 After HOME", 0.5, 0.0, 5.0),
    ("open_back", "02 After BACK", 0.5, 0.0, 5.0),
    ("open_down", "03 After DOWN", 0.5, 0.0, 5.0),
    ("open_ok", "04 After OK", 0.5, 0.0, 5.0),
    ("nav_up", "05 After the UP that reaches the tab bar", 0.5, 0.0, 5.0),
    ("tab_settle", "06 After the search-tab tap (measured)", 0.5, 0.1, 5.0),
    ("field_settle", "07 After the search-field tap (measured)", 0.5, 0.1, 5.0),
    ("type_settle", "08 After typing the name", 1.5, 0.2, 10.0),
    ("poll_contacts", "09 Between looks - Contacts in front", 0.5, 0.1, 5.0),
    ("poll_search_tab", "10 Between looks - search tab open", 0.5, 0.1, 5.0),
    ("poll_results", "11 Between looks - search results", 0.8, 0.1, 5.0),
    ("poll_card", "12 Between looks - contact card", 0.8, 0.1, 5.0),
    ("poll_call", "13 Between looks - call active", 1.2, 0.1, 10.0),
)

DEFAULT_DELAYS: Final = {i: d for i, _l, d, _lo, _hi in DELAY_SPECS}


def resolved_delays(stored: dict | None) -> dict:
    """Defaults, with any stored override applied and clamped to its bounds."""
    out = dict(DEFAULT_DELAYS)
    for ident, _label, _default, low, high in DELAY_SPECS:
        if stored and ident in stored:
            with contextlib.suppress(TypeError, ValueError):
                out[ident] = min(max(float(stored[ident]), low), high)
    return out

# ---------------------------------------------------------------------------
# REMOTE CONTROL
#
# Plain `input keyevent N` — no gate, no waiting. These are for driving the
# Portal's own UI by hand when something needs doing that the call flows do
# not cover.
#
#   (key, label, mdi icon, Android keycode)
# ---------------------------------------------------------------------------
REMOTE_KEYS: Final = (
    ("up", "Up", "mdi:chevron-up", 19),
    ("down", "Down", "mdi:chevron-down", 20),
    ("left", "Left", "mdi:chevron-left", 21),
    ("right", "Right", "mdi:chevron-right", 22),
    ("select", "Select", "mdi:circle-outline", 66),
    ("tab", "Tab (cycle focus)", "mdi:keyboard-tab", 61),
    ("home", "Home", "mdi:home", 3),
    ("back", "Back", "mdi:arrow-left", 4),
)

# ---------------------------------------------------------------------------
# FIELD CLEARING — add-person picker only.
#
# The CALL flow no longer clears anything. It reaches the Contacts search by
# opening Contacts fresh every time, so the field is always empty, and the
# KEYCODE_MOVE_END (123) plus 40x KEYCODE_DEL (67) it used to send cleared
# nothing and only cost time.
#
# The add-person picker is different: it opens from inside a live call and
# keeps the query from the last person added, so that flow always clears. Every
# DEL goes to ONE `input keyevent` call. 80 covers the longest name the
# Facebook name box accepts.
# ---------------------------------------------------------------------------
KEY_MOVE_END: Final = 123
KEY_DEL: Final = 67
CLEAR_PRESSES: Final = 80

# ---------------------------------------------------------------------------
# STATE MACHINE (what the status sensor reports)
# ---------------------------------------------------------------------------
# The background poll asks ONE question: is there a call? Reporting which app
# was on screen meant three more dumpsys reads every interval, for information
# no automation acted on. What is left is what auto-answer needs.
STATE_RINGING: Final = "ringing"
STATE_IN_CALL: Final = "in_call"
STATE_IDLE: Final = "idle"
STATE_UNKNOWN: Final = "unknown"

ALL_STATES: Final = [
    STATE_RINGING,
    STATE_IN_CALL,
    STATE_IDLE,
    STATE_UNKNOWN,
]

# One command, one dumpsys, both call views in a single grep.
PROBE_CALL_STATE: Final = (
    "dumpsys activity top | grep -m1 -o -e IncomingCallView -e InCallViewImpl"
)

# --- services ---------------------------------------------------------------
SERVICE_CALL_CONTACT: Final = "call_contact"
SERVICE_ADD_TO_CALL: Final = "add_to_call"
SERVICE_ANSWER_CALL: Final = "answer_call"
SERVICE_END_CALL: Final = "end_call"
SERVICE_SAVE_CONTACT: Final = "save_contact"
SERVICE_REMOVE_CONTACT: Final = "remove_contact"
SERVICE_PRESS_KEY: Final = "press_key"
SERVICE_RESTART_CONTACTS: Final = "restart_contacts"
SERVICE_RECONNECT: Final = "reconnect"
SERVICE_DIAGNOSTICS: Final = "diagnostics"
SERVICE_SCREENSHOT: Final = "screenshot"

ATTR_NAME: Final = "name"
ATTR_NICKNAME: Final = "nickname"
ATTR_KEY: Final = "key"

# --- dispatcher signals -----------------------------------------------------
SIGNAL_CONTACTS_CHANGED: Final = f"{DOMAIN}_contacts_changed"

# --- the hint we show whenever the device is unreachable --------------------
# ADB over WiFi does not survive a Portal reboot, so this is the single most
# likely cause of a connection failure.
ADB_HINT: Final = (
    "Could not reach the Portal over ADB. ADB over WiFi does not survive a "
    "Portal reboot, so if the Portal has restarted you need to plug it into a "
    "computer over USB-C and run 'adb tcpip 5555' again, then "
    "'adb connect <ip>:5555'. Also check the Portal is powered on and on the "
    "same network."
)
