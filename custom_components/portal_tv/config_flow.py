"""Config and options flow for Portal TV.

The first screen asks for ONE thing: the Portal's IP address. Everything else
has a sensible default and lives behind an optional Advanced screen, so nobody
has to know what an ADB key is to get started.
"""

from __future__ import annotations

import logging
import os
from typing import Any

import voluptuous as vol
from homeassistant.config_entries import ConfigEntry, ConfigFlow, OptionsFlow

try:  # Home Assistant 2024.4+
    from homeassistant.config_entries import ConfigFlowResult
except ImportError:  # pragma: no cover - older cores
    from homeassistant.data_entry_flow import FlowResult as ConfigFlowResult
from homeassistant.core import callback
from homeassistant.helpers import entity_registry as er
from homeassistant.helpers.selector import (
    BooleanSelector,
    NumberSelector,
    NumberSelectorConfig,
    NumberSelectorMode,
    SelectSelector,
    SelectSelectorConfig,
    SelectSelectorMode,
    TextSelector,
)

from .adb_client import PortalTVClient, PortalTVConnectionError
from .const import (
    CONF_ADBKEY,
    CONF_CONTACTS,
    CONF_DELAYS,
    CONF_HOST,
    CONF_PORT,
    CONF_SCAN_INTERVAL,
    CONTACT_NAME,
    CONTACT_NICKNAME,
    DEFAULT_PORT,
    DEFAULT_SCAN_INTERVAL,
    DELAY_SPECS,
    DOMAIN,
    resolved_delays,
)
from .portal import workflow_outline

_LOGGER = logging.getLogger(__name__)

CONF_ADVANCED = "advanced"
CONF_REMOVE = "remove_contacts"


def _default_adbkey(config_dir: str) -> str:
    """Pick an ADB key, preferring one the Portal has already approved.

    If the Android Debug Bridge (androidtv) integration is set up, its key has
    already been accepted by the Portal, so reusing it means no new
    'Allow USB debugging?' prompt to catch on the TV.
    """
    for candidate in ("adbkey", "portal_tv_adbkey", ".storage/androidtv_adbkey"):
        path = os.path.join(config_dir, candidate)
        if os.path.isfile(path):
            return path
    return os.path.join(config_dir, "portal_tv_adbkey")


class PortalTVConfigFlow(ConfigFlow, domain=DOMAIN):
    """Ask for the Portal's address and prove we can actually drive it."""

    VERSION = 1

    def __init__(self) -> None:
        self._host: str = ""
        self._port: int = DEFAULT_PORT
        self._adbkey: str = ""

    # -- step 1: the only thing most people need to enter -------------------

    async def async_step_user(
        self, user_input: dict[str, Any] | None = None
    ) -> ConfigFlowResult:
        errors: dict[str, str] = {}

        if not self._adbkey:
            self._adbkey = await self.hass.async_add_executor_job(
                _default_adbkey, self.hass.config.config_dir
            )

        if user_input is not None:
            self._host = user_input[CONF_HOST].strip()
            if user_input.get(CONF_ADVANCED):
                return await self.async_step_advanced()
            return await self._async_try_connect(errors)

        return self.async_show_form(
            step_id="user",
            data_schema=vol.Schema(
                {
                    vol.Required(CONF_HOST, default=self._host): TextSelector(),
                    vol.Optional(CONF_ADVANCED, default=False): BooleanSelector(),
                }
            ),
            errors=errors,
        )

    # -- step 2 (optional): port and key ------------------------------------

    async def async_step_advanced(
        self, user_input: dict[str, Any] | None = None
    ) -> ConfigFlowResult:
        errors: dict[str, str] = {}

        if user_input is not None:
            self._port = int(user_input[CONF_PORT])
            self._adbkey = user_input[CONF_ADBKEY].strip()
            return await self._async_try_connect(errors, step_id="advanced")

        return self.async_show_form(
            step_id="advanced",
            data_schema=vol.Schema(
                {
                    vol.Required(CONF_PORT, default=self._port): NumberSelector(
                        NumberSelectorConfig(
                            min=1, max=65535, mode=NumberSelectorMode.BOX
                        )
                    ),
                    vol.Required(
                        CONF_ADBKEY, default=self._adbkey
                    ): TextSelector(),
                }
            ),
            errors=errors,
        )

    # -- shared: connect, or show why not -----------------------------------

    async def _async_try_connect(
        self, errors: dict[str, str], step_id: str = "user"
    ) -> ConfigFlowResult:
        await self.async_set_unique_id(f"{self._host}:{self._port}")
        self._abort_if_unique_id_configured()

        client = PortalTVClient(
            host=self._host, port=self._port, adbkey=self._adbkey
        )
        try:
            await client.async_connect()
            # Prove we can actually RUN something, not merely handshake.
            if "portal_tv_ok" not in await client.shell(
                "echo portal_tv_ok", timeout=15
            ):
                raise PortalTVConnectionError("The Portal did not answer a command.")
        except PortalTVConnectionError as err:
            _LOGGER.debug("Connection test failed: %s", err)
            errors["base"] = "cannot_connect"
        except Exception:
            _LOGGER.exception("Unexpected error connecting to the Portal")
            errors["base"] = "unknown"
        finally:
            await client.async_close()

        if errors:
            # Re-show the step the user was on, with the reason.
            if step_id == "advanced":
                return self.async_show_form(
                    step_id="advanced",
                    data_schema=vol.Schema(
                        {
                            vol.Required(
                                CONF_PORT, default=self._port
                            ): NumberSelector(
                                NumberSelectorConfig(
                                    min=1, max=65535, mode=NumberSelectorMode.BOX
                                )
                            ),
                            vol.Required(
                                CONF_ADBKEY, default=self._adbkey
                            ): TextSelector(),
                        }
                    ),
                    errors=errors,
                )
            return self.async_show_form(
                step_id="user",
                data_schema=vol.Schema(
                    {
                        vol.Required(CONF_HOST, default=self._host): TextSelector(),
                        vol.Optional(
                            CONF_ADVANCED, default=False
                        ): BooleanSelector(),
                    }
                ),
                errors=errors,
            )

        return self.async_create_entry(
            title=f"Portal TV ({self._host})",
            data={
                CONF_HOST: self._host,
                CONF_PORT: self._port,
                CONF_ADBKEY: self._adbkey,
            },
            options={CONF_CONTACTS: []},
        )

    @staticmethod
    @callback
    def async_get_options_flow(config_entry: ConfigEntry) -> OptionsFlow:
        return PortalTVOptionsFlow(config_entry)


class PortalTVOptionsFlow(OptionsFlow):
    """A small menu, so settings are not one long undifferentiated form.

      Contacts        — remove people you no longer want switches for
      Workflow        — the numbered call flow, with every delay editable
      Connection      — how often to ask the Portal what it is doing
      Voice assistants — how to expose the switches to Alexa/Google/Assist
    """

    def __init__(self, entry: ConfigEntry) -> None:
        self._entry = entry

    async def async_step_init(
        self, user_input: dict[str, Any] | None = None
    ) -> ConfigFlowResult:
        return self.async_show_menu(
            step_id="init",
            menu_options=["contacts", "workflow", "connection", "voice"],
        )

    # -- contacts -----------------------------------------------------------

    async def async_step_contacts(
        self, user_input: dict[str, Any] | None = None
    ) -> ConfigFlowResult:
        options = dict(self._entry.options)
        contacts = _contact_list(options)

        if user_input is not None:
            remove = set(user_input.get(CONF_REMOVE, []))
            options[CONF_CONTACTS] = [
                c for c in contacts if _label(c) not in remove
            ]
            return self.async_create_entry(title="", data=options)

        if not contacts:
            return self.async_show_form(
                step_id="contacts",
                data_schema=vol.Schema({}),
                description_placeholders={"contacts": "None saved yet."},
            )

        return self.async_show_form(
            step_id="contacts",
            data_schema=vol.Schema(
                {
                    vol.Optional(CONF_REMOVE, default=[]): SelectSelector(
                        SelectSelectorConfig(
                            options=sorted(
                                (_label(c) for c in contacts), key=str.casefold
                            ),
                            multiple=True,
                            mode=SelectSelectorMode.LIST,
                            custom_value=False,
                        )
                    )
                }
            ),
            description_placeholders={
                "contacts": "\n".join(
                    f"• {_label(c)}: “Call {_label(c)}” and "
                    f"“Add {_label(c)} to call”"
                    for c in sorted(contacts, key=lambda c: _label(c).casefold())
                )
            },
        )


    # -- workflow -----------------------------------------------------------

    async def async_step_workflow(
        self, user_input: dict[str, Any] | None = None
    ) -> ConfigFlowResult:
        """The call flow, numbered, with one box per delay.

        The list on screen is not written out by hand — it is produced by
        running the real flow, so it can never drift from what the Portal is
        actually sent. Saving re-renders it with the new numbers in place.
        """
        options = dict(self._entry.options)
        stored = resolved_delays(options.get(CONF_DELAYS))

        if user_input is not None:
            options[CONF_DELAYS] = {
                ident: float(user_input[ident])
                for ident, _l, _d, _lo, _hi in DELAY_SPECS
                if ident in user_input
            }
            return self.async_create_entry(title="", data=options)

        outline = await workflow_outline(stored)

        return self.async_show_form(
            step_id="workflow",
            data_schema=vol.Schema(
                {
                    vol.Required(ident, default=stored[ident]): NumberSelector(
                        NumberSelectorConfig(
                            min=low,
                            max=high,
                            step=0.1,
                            unit_of_measurement="s",
                            mode=NumberSelectorMode.BOX,
                        )
                    )
                    for ident, _label, _default, low, high in DELAY_SPECS
                }
            ),
            description_placeholders={"workflow": "\n".join(outline)},
        )

    # -- connection ---------------------------------------------------------

    async def async_step_connection(
        self, user_input: dict[str, Any] | None = None
    ) -> ConfigFlowResult:
        options = dict(self._entry.options)

        if user_input is not None:
            options[CONF_SCAN_INTERVAL] = int(user_input[CONF_SCAN_INTERVAL])
            return self.async_create_entry(title="", data=options)

        return self.async_show_form(
            step_id="connection",
            data_schema=vol.Schema(
                {
                    vol.Required(
                        CONF_SCAN_INTERVAL,
                        default=options.get(
                            CONF_SCAN_INTERVAL, DEFAULT_SCAN_INTERVAL
                        ),
                    ): NumberSelector(
                        NumberSelectorConfig(
                            min=0, max=300, mode=NumberSelectorMode.BOX
                        )
                    )
                }
            ),
        )

    # -- voice assistants (information only) --------------------------------

    async def async_step_voice(
        self, user_input: dict[str, Any] | None = None
    ) -> ConfigFlowResult:
        if user_input is not None:
            return self.async_create_entry(title="", data=dict(self._entry.options))

        recommended, optional, example = self._voice_entity_ids()
        return self.async_show_form(
            step_id="voice",
            data_schema=vol.Schema({}),
            description_placeholders={
                "example": example,
                "recommended": recommended,
                "optional": optional,
            },
        )

    def _voice_entity_ids(self) -> tuple[str, str, str]:
        """The real entity IDs, read from the registry so they are copy-paste.

        Guessing these from the entity names would be wrong — Home Assistant
        builds an entity ID from the device name too, and the contact switches
        live on their own device.
        """
        registry = er.async_get(self.hass)
        entries = er.async_entries_for_config_entry(
            registry, self._entry.entry_id
        )
        prefix = self._entry.entry_id

        calls: list[str] = []
        adds: list[str] = []
        answer = end = ""
        for entity in entries:
            uid = entity.unique_id or ""
            if uid == f"{prefix}_answer_call":
                answer = entity.entity_id
            elif uid == f"{prefix}_end_call":
                end = entity.entity_id
            elif uid.startswith(f"{prefix}_call_"):
                calls.append(entity.entity_id)
            elif uid.startswith(f"{prefix}_add_"):
                adds.append(entity.entity_id)

        recommended = sorted(calls) + [x for x in (answer, end) if x]
        example = (
            registry.async_get(recommended[0]).original_name
            if recommended and registry.async_get(recommended[0])
            else "Call John Doe"
        )
        return (
            "\n".join(recommended) or "(nothing yet — save a contact first)",
            "\n".join(sorted(adds)) or "(none — save a contact first)",
            example,
        )


def _contact_list(options: dict) -> list[dict[str, str]]:
    """Read contacts tolerantly — older versions stored plain strings."""
    out = []
    for item in options.get(CONF_CONTACTS, []):
        if isinstance(item, str):
            out.append({CONTACT_NAME: item, CONTACT_NICKNAME: ""})
        elif isinstance(item, dict) and item.get(CONTACT_NAME):
            out.append(item)
    return out


def _label(contact: dict[str, str]) -> str:
    return contact.get(CONTACT_NICKNAME) or contact[CONTACT_NAME]
