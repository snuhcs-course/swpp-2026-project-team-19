"""The spending guard of the I5 category runs: calls in flight count against the limit."""

from concurrent.futures import ThreadPoolExecutor

from i5_spend_guard import SpendGuard


def test_only_the_calls_that_fit_are_let_through_when_workers_ask_together():
    guard = SpendGuard(30.0, spent=lambda: 27.5)  # room for 2.5 calls of $1

    with ThreadPoolExecutor(6) as pool:
        answers = list(pool.map(lambda _: guard.ask(1.0, "model", reserve=True), range(6)))

    assert sum(ok for ok, _, _ in answers) == 2
    assert "calls in flight hold $2.00" in next(why for ok, why, _ in answers if not ok)


def test_a_finished_call_gives_its_reservation_back():
    guard = SpendGuard(30.0, spent=lambda: 28.0)
    first = guard.ask(1.0, "model", reserve=True)
    second = guard.ask(1.0, "model", reserve=True)
    assert guard.ask(1.0, "model", reserve=True) == (
        False, "spent $28.00 of $30.0 (calls in flight hold $2.00); one more model call can cost $1.00", None)

    guard.release(first[2])

    assert guard.ask(1.0, "model") == (True, "spent $28.00", None)  # asking without `reserve` holds nothing
    assert guard.ask(1.0, "model", reserve=True)[0] is True
    assert guard.ask(1.0, "model")[0] is False
    guard.release(second[2])
    guard.release(None)
