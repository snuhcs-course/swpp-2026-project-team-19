"""The request timing log (I5-P39, app/core/request_log.py)."""

import logging
import re
import time

import pytest
from fastapi import BackgroundTasks, FastAPI
from fastapi.responses import StreamingResponse
from fastapi.testclient import TestClient

import app.main
from app.core.errors import register_error_handlers
from app.core.request_log import (
    HANDLER_NAME,
    REQUEST_LOGGER,
    UNMATCHED,
    RequestLogMiddleware,
    install_request_logger,
    route_template,
)

LINE = re.compile(r"^request method=[A-Z]+ path=\S+ status=\d{3} ms=\d+$")
BAR_ID = "11111111-1111-4111-8111-111111111111"


class ListHandler(logging.Handler):
    def __init__(self) -> None:
        super().__init__()
        self.lines: list[str] = []

    def emit(self, record: logging.LogRecord) -> None:
        self.lines.append(record.getMessage())


@pytest.fixture
def logged():
    handler = ListHandler()
    logger = logging.getLogger(REQUEST_LOGGER)
    logger.addHandler(handler)
    yield handler.lines
    logger.removeHandler(handler)


def fields(line: str) -> dict[str, str]:
    assert LINE.match(line), line
    return dict(part.split("=", 1) for part in line.split()[1:])


# ---- the API ----


def test_a_line_has_the_method_template_status_and_duration(client, logged):
    response = client.get(f"/api/bars/{BAR_ID}")

    assert response.status_code == 401
    [line] = logged
    assert {k: v for k, v in fields(line).items() if k != "ms"} == {
        "method": "GET",
        "path": "/api/bars/{barId}",
        "status": "401",
    }
    assert int(fields(line)["ms"]) >= 0


def test_the_query_and_the_ids_are_not_logged(client, logged):
    response = client.get("/api/search/nearby-bars?lat=37.4781&lng=126.959&radiusMeters=500&query=secret")

    assert response.status_code == 200, response.text
    [line] = logged
    assert fields(line)["path"] == "/api/search/nearby-bars"
    for text in ("?", "lat", "37.4781", "126.959", "radiusMeters", "secret"):
        assert text not in line
    client.get(f"/api/bars/{BAR_ID}/menu")
    assert BAR_ID not in logged[1]
    assert fields(logged[1])["path"] == "/api/bars/{barId}/menu"


def test_no_header_or_body_is_logged(client, logged):
    client.post(
        "/api/auth/temp-login",
        headers={"Authorization": "Bearer token-value", "User-Agent": "agent-value"},
        json={"secret": "body-value"},
    )

    [line] = logged
    for text in ("token-value", "agent-value", "body-value", "Bearer"):
        assert text not in line


def test_a_path_that_matches_no_route_is_unmatched(client, logged):
    response = client.get("/api/no-such-thing/123?lat=1")

    assert response.status_code == 404
    assert [{k: v for k, v in fields(line).items() if k != "ms"} for line in logged] == [
        {"method": "GET", "path": "<unmatched>", "status": "404"}
    ]


def test_a_method_the_route_does_not_take_logs_the_template(client, logged):
    response = client.delete("/health")

    assert response.status_code == 405
    assert fields(logged[0])["path"] == "/health"


def test_files_under_a_mount_log_the_mount(client, logged):
    client.get("/admin/index.html")

    assert fields(logged[0])["path"] == "/admin/{path}"


class Route:
    def __init__(self, path: str) -> None:
        self.path = path


@pytest.mark.parametrize(
    ("scope", "root_path", "template"),
    [
        ({"route": Route("/api/bars/{barId}")}, "", "/api/bars/{barId}"),
        ({"route": Route("")}, "", "/"),
        ({"route": object()}, "", UNMATCHED),
        ({}, "", UNMATCHED),
        ({"root_path": "/admin"}, "", "/admin/{path}"),
        # Behind a proxy that sets a root path of its own.
        ({"root_path": "/base/admin"}, "/base", "/admin/{path}"),
        ({"root_path": "/base"}, "/base", UNMATCHED),
        ({"root_path": "/other"}, "/base", UNMATCHED),
    ],
)
def test_route_template(scope, root_path, template):
    assert route_template(scope, root_path) == template


# ---- exceptions ----


def failing_app() -> FastAPI:
    api = FastAPI()
    register_error_handlers(api)
    api.add_middleware(RequestLogMiddleware)

    @api.get("/boom/{itemId}")
    def boom(itemId: str) -> None:
        raise RuntimeError("boom")

    @api.get("/slow-background")
    def slow_background(background_tasks: BackgroundTasks) -> dict:
        background_tasks.add_task(time.sleep, 0.5)
        return {}

    @api.get("/background-fails")
    def background_fails(background_tasks: BackgroundTasks) -> dict:
        background_tasks.add_task(boom, "x")
        return {}

    @api.get("/stream-fails")
    def stream_fails() -> StreamingResponse:
        def chunks():
            yield b"first"
            raise RuntimeError("cut off")

        return StreamingResponse(chunks())

    return api


def test_a_request_that_ends_in_an_exception_logs_500(logged):
    with TestClient(failing_app(), raise_server_exceptions=False) as client:
        response = client.get("/boom/abc?x=1")

    assert response.status_code == 500
    assert response.json()["error"]["code"] == "INTERNAL_ERROR"
    [line] = logged
    assert {k: v for k, v in fields(line).items() if k != "ms"} == {
        "method": "GET",
        "path": "/boom/{itemId}",
        "status": "500",
    }


def test_the_exception_still_reaches_the_server(logged):
    with TestClient(failing_app()) as client, pytest.raises(RuntimeError, match="boom"):
        client.get("/boom/abc")

    assert fields(logged[0])["status"] == "500"


def test_background_work_after_the_response_is_not_timed(logged):
    with TestClient(failing_app()) as client:
        assert client.get("/slow-background").status_code == 200

    [line] = logged
    assert fields(line)["status"] == "200"
    assert int(fields(line)["ms"]) < 500


def test_an_exception_in_background_work_after_a_complete_response_keeps_its_status(logged):
    with TestClient(failing_app(), raise_server_exceptions=False) as client:
        assert client.get("/background-fails").status_code == 200

    assert [fields(line)["status"] for line in logged] == ["200"]


def test_a_response_cut_off_by_an_exception_logs_500(logged):
    with TestClient(failing_app(), raise_server_exceptions=False) as client:
        client.get("/stream-fails")

    assert [fields(line)["status"] for line in logged] == ["500"]
    assert fields(logged[0])["path"] == "/stream-fails"


def test_lifespan_is_not_logged(logged):
    with TestClient(failing_app()):
        pass

    assert logged == []


# ---- the logger ----


def test_the_logger_has_its_own_handler_once_and_does_not_propagate():
    install_request_logger()
    logger = install_request_logger()

    assert logger is logging.getLogger(REQUEST_LOGGER)
    assert logger.level == logging.INFO
    assert logger.propagate is False
    [handler] = [h for h in logger.handlers if h.name == HANDLER_NAME]
    assert isinstance(handler, logging.StreamHandler)
    record = logger.makeRecord(REQUEST_LOGGER, logging.INFO, __file__, 1, "request method=%s", ("GET",), None)
    assert handler.format(record) == "request method=GET"


def test_the_app_logs_requests_at_info_while_the_root_logger_shows_warnings_only():
    # The app module installs the logger; the service log shows the root logger's WARNING and above.
    assert app.main.app.user_middleware[0].cls is RequestLogMiddleware
    assert logging.getLogger(REQUEST_LOGGER).isEnabledFor(logging.INFO)
