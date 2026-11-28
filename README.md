<p align="center">
  <img src="https://raw.githubusercontent.com/nikf86/portal-tv/main/custom_components/portal_tv/brand/icon.png" width="120" alt="Portal TV">
</p>

<h1 align="center">Portal TV</h1>

<p align="center">
  Call your contacts, add people to a call, answer and hang up on a Meta Portal TV, from Home Assistant.
</p>

<p align="center">
  <a href="https://github.com/hacs/integration"><img src="https://img.shields.io/badge/HACS-Custom-orange.svg" alt="HACS"></a>
  <a href="https://github.com/nikf86/portal-tv/releases"><img src="https://img.shields.io/github/release/nikf86/portal-tv.svg" alt="Release"></a>
</p>

## What you get

- **A Call switch and an Add-to-call switch for every contact you save.** A switch stays on while the call is being set up and turns itself off when it's done.
- **Answer call** and **End call** buttons.
- **A State sensor** that reads *Ringing*, *In a call* or *Idle*, for automations like auto-answer.
- **A remote:** Up, Down, Left, Right, Select, Tab, Home, Back.
- **Last activity:** what the integration last did, step by step, and where it stopped if something failed.
- **Take screenshot:** saves what the Portal is showing to *Media*.

Everything runs locally over ADB (Android Debug Bridge). The integration never controls the television itself.

## 1. Turn on ADB

This is done once, in two parts.

**On the Portal**, with its remote:

1. Open **Settings → Debug**.
2. Turn on **ADB Enabled**. Enter your PIN if asked.

**On a computer** with the [Android platform tools](https://developer.android.com/tools/releases/platform-tools) installed (they provide the `adb` command):

1. Connect the Portal to the computer with a USB-C cable. The port is on the back of the Portal.
2. Run `adb devices`, then select **Allow** on the TV.
3. Run `adb tcpip 5555`. This lets the Portal accept ADB over Wi-Fi.
4. Unplug the cable.

> ⚠️ **The Portal undoes the computer part every time it restarts.** After a restart, repeat steps 1–4 on the computer. *ADB Enabled* stays on.

## 2. Install

**HACS:** add `https://github.com/nikf86/portal-tv` as a custom repository (type *Integration*), install **Portal TV**, then restart Home Assistant.

**Manually:** copy `custom_components/portal_tv` into your `config/custom_components`, then restart Home Assistant.

## 3. Set up

**Settings → Devices & services → Add integration → Portal TV**, then enter the Portal's IP address. You can find it in your router's list of devices.

<p align="center">
  <img src="https://raw.githubusercontent.com/nikf86/portal-tv/main/docs/img/setup.png" width="360" alt="The setup dialog">
</p>

The port (5555) and the security key are handled for you. If you already use the Android Debug Bridge integration, its key is reused, so the Portal doesn't ask again.

## 4. Save your contacts

On the **Portal TV** device page, under *Configuration*:

1. **Facebook name:** type it exactly as it appears in the Portal's own Contacts list.
2. **Nickname:** optional. If you fill it in, the switches are named after it, e.g. *Call Mum*.
3. Press **Save contact**.

The contact gets two switches on the **Portal TV Contacts** device: **Call ⟨name⟩** and **Add ⟨name⟩ to call**. Saving the same name again with a new nickname renames its switches.

## Configure

**Settings → Devices & services → Portal TV → ⚙️**

<p align="center">
  <img src="https://raw.githubusercontent.com/nikf86/portal-tv/main/docs/img/configure.png" width="720" alt="The settings menu and the Contacts page">
</p>

| | |
|---|---|
| **Contacts** | Lists your saved contacts. Tick any to remove their switches. Nothing changes on the Portal. |
| **Call steps and timing** | Every step of a call, with its pauses. Only change these if calls fail on your Portal. |
| **Connection** | How often to check for a ringing call (default every 15 s). Set 0 to stop: everything still works except the State sensor and auto-answer. |
| **Voice assistants** | How to use the switches with Alexa, Google or Assist, e.g. *"turn on Call Mum"*. |

## Devices and entities

<p align="center">
  <img src="https://raw.githubusercontent.com/nikf86/portal-tv/main/docs/img/devices.png" width="720" alt="The Portal TV and Portal TV Contacts device pages">
</p>

| Device | Entities |
|---|---|
| **Portal TV** | Answer call, End call · Facebook name, Nickname, Save contact · State, Last activity, Restart Contacts app, Take screenshot |
| **Portal TV Contacts** | Call ⟨name⟩ and Add ⟨name⟩ to call, for each saved contact |
| **Portal TV Remote** | Up, Down, Left, Right, Select, Tab, Home, Back |

**Restart Contacts app** closes the Portal's Contacts app if the Portal feels slow. It doesn't sign you out or delete anything.

## Actions

For scripts and automations. If you have more than one Portal, they act on the first one.

| Action | Does |
|---|---|
| `portal_tv.call_contact` | Video-call a contact. `name`: the Facebook name. |
| `portal_tv.add_to_call` | Add a contact to the call in progress. `name`: the Facebook name. |
| `portal_tv.answer_call` | Answer a ringing call. |
| `portal_tv.end_call` | Hang up. |
| `portal_tv.save_contact` | Save a contact. `name`, and optionally `nickname`. |
| `portal_tv.remove_contact` | Remove a saved contact and its switches. |
| `portal_tv.press_key` | Press one remote key: `up` `down` `left` `right` `select` `tab` `home` `back`. |
| `portal_tv.restart_contacts` | Same as the Restart Contacts app button. |
| `portal_tv.screenshot` | Save what the Portal shows to *Media → portal_tv*. Returns the file path. |
| `portal_tv.reconnect` | Close and reopen the connection to the Portal. |
| `portal_tv.diagnostics` | Show what the Portal reports right now, in a notification. |

**Auto-answer** (use your own State sensor and Answer call button):

```yaml
triggers:
  - trigger: state
    entity_id: sensor.portal_tv_state
    to: ringing
actions:
  - action: button.press
    target:
      entity_id: button.portal_tv_answer_call
```

## Troubleshooting

- **Everything is unavailable:** the Portal has probably restarted. Repeat the computer part of step 1, then run `portal_tv.reconnect`.
- **A call or an add failed:** open **Last activity**. It shows which step failed. Press **Take screenshot** to see what the Portal was showing.
- **The wrong person was found:** check that the Facebook name is spelled exactly as in the Portal's Contacts list.

## Requirements

Home Assistant 2026.8 or newer, and a Meta Portal TV on the same network.
