"""Telling the team that the operator dashboard (/admin) has new work (I5-A5): the interface and
the Discord implementation.

The webhook URL is a secret: anyone who has it can post to the channel. It is read from
`DISCORD_ADMIN_WEBHOOK_URL`, and never logged or put in an error message; httpx errors carry the
URL in their text, so failures are reported by their kind only.
"""

import logging
import os
from dataclasses import dataclass
from typing import Protocol

import httpx

logger = logging.getLogger(__name__)

WEBHOOK_URL_ENV = "DISCORD_ADMIN_WEBHOOK_URL"
TIMEOUT_S = 3.0
# Discord refuses a message over 2000 characters.
MAX_MESSAGE_LENGTH = 2000


class AdminNotifier(Protocol):
    def send(self, text: str) -> None:
        """Post one message. Raises on any failure; the caller logs it and carries on."""
        ...


@dataclass(frozen=True)
class DiscordAdminNotifier:
    webhook_url: str

    def __repr__(self) -> str:  # keep the URL out of logs and tracebacks
        return "DiscordAdminNotifier()"

    def send(self, text: str) -> None:
        if len(text) > MAX_MESSAGE_LENGTH:
            text = text[: MAX_MESSAGE_LENGTH - 1] + "…"
        response = httpx.post(
            self.webhook_url,
            # No @everyone, @here, role or user mention, whatever a bar name says.
            json={"content": text, "allowed_mentions": {"parse": []}},
            timeout=TIMEOUT_S,
        )
        # Only 2xx is delivered: httpx does not follow a redirect, so a 3xx means Discord never got it.
        if not response.is_success:
            raise AdminNotifyFailed(f"HTTP {response.status_code}")


class AdminNotifyFailed(Exception):
    """The webhook answered with a status other than 2xx. The message has the status only."""


def load_admin_notifier() -> AdminNotifier | None:
    """The Discord notifier, or None (notices off) when DISCORD_ADMIN_WEBHOOK_URL is empty or unset.
    A value that is not an https URL stops the server at start-up."""
    url = os.getenv(WEBHOOK_URL_ENV, "").strip()
    if not url:
        return None
    if not url.startswith("https://"):
        raise RuntimeError(f"{WEBHOOK_URL_ENV} must be an https URL")
    return DiscordAdminNotifier(url)


def send_quietly(notifier: AdminNotifier, text: str) -> None:
    """Send, and on failure log a warning with the kind of failure only (never the URL or the text)."""
    try:
        notifier.send(text)
    except AdminNotifyFailed as error:
        logger.warning("Admin notice was not sent: %s", error)
    except httpx.TimeoutException:
        logger.warning("Admin notice was not sent: timed out after %.0f s", TIMEOUT_S)
    except Exception as error:  # noqa: BLE001 - a notice must never fail anything else
        logger.warning("Admin notice was not sent: %s", type(error).__name__)
