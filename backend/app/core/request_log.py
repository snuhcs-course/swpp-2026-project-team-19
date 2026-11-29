"""One log line per HTTP request with its route, status and duration, for p50/p95 and 5xx (I5-P39).

    request method=GET path=/api/bars/{barId} status=200 ms=42

`path` is the route's template, never the path as sent: the IDs stay out, and so do the query
(the customer's location, the search text), the body and the headers. A request that matched no
route logs `<unmatched>`, and one that ended in an exception logs `status=500`.

The service log in journald shows only WARNING and above from the app (the root logger), so these
lines have a logger and a handler of their own. `scripts/request_stats.py` reads them back from
journalctl (DEPLOY.md, section 6).
"""

import logging
import sys
import time

from starlette.types import ASGIApp, Message, Receive, Scope, Send

REQUEST_LOGGER = "bottlemap.request"
UNMATCHED = "<unmatched>"
# systemd sends the process's stderr to journald.
HANDLER_NAME = "bottlemap-request-stderr"


def install_request_logger() -> logging.Logger:
    """Give the request logger its own handler once; it does not pass its lines to the root logger."""
    logger = logging.getLogger(REQUEST_LOGGER)
    logger.setLevel(logging.INFO)
    logger.propagate = False
    if not any(h.name == HANDLER_NAME for h in logger.handlers):
        handler = logging.StreamHandler(sys.stderr)
        handler.name = HANDLER_NAME
        handler.setFormatter(logging.Formatter("%(message)s"))
        logger.addHandler(handler)
    return logger


def route_template(scope: Scope, root_path: str = "") -> str:
    """The template of the route that handled the request, as the router left it in the scope.

    `root_path` is the scope's root path before routing. A mount (the static files of /admin)
    leaves no route, only its prefix added to the root path, and logs as `/admin/{path}`.
    """
    path = getattr(scope.get("route"), "path", None)
    if isinstance(path, str):
        return path or "/"
    mounted = scope.get("root_path", "")
    if mounted != root_path and mounted.startswith(root_path):
        return f"{mounted[len(root_path):]}/{{path}}"
    return UNMATCHED


class RequestLogMiddleware:
    """Pure ASGI. The line is written when the last part of the body has been sent, so the time is
    the response's and not that of the background work run after it (menu photo extraction)."""

    def __init__(self, app: ASGIApp) -> None:
        self.app = app
        self.logger = logging.getLogger(REQUEST_LOGGER)

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        if scope["type"] != "http":
            await self.app(scope, receive, send)
            return

        root_path = scope.get("root_path", "")
        started = time.perf_counter()
        status = 500
        logged = False

        def log(status: int) -> None:
            nonlocal logged
            logged = True
            ms = round((time.perf_counter() - started) * 1000)
            self.logger.info(
                "request method=%s path=%s status=%d ms=%d", scope["method"], route_template(scope, root_path), status, ms
            )

        async def send_and_log(message: Message) -> None:
            nonlocal status
            if message["type"] == "http.response.start":
                status = message["status"]
            await send(message)
            if message["type"] == "http.response.body" and not message.get("more_body", False) and not logged:
                log(status)

        try:
            await self.app(scope, receive, send_and_log)
        finally:
            # A request that ended before its response did (an exception, which the error handler
            # answers with 500, or a response cut off) logs 500. An exception in the background
            # work after a complete response leaves the line as it was.
            if not logged:
                log(500)
