"""i5_match_openrouter.py: the request body, the cache record, and the spending guard. No network."""

import json
import sys

import i3_match_eval as h
import i5_match_openrouter as m
import pytest

sys.path.insert(0, str(h.REPO_ROOT / "backend"))

from app.matching.llm_layer import Translation  # noqa: E402

PAYLOAD = {"lines": [{"line": 1, "name": "글렌피딕 12년", "target": True}]}
ANSWER = json.dumps({"items": []})


def body_of(cond="A1", strict_required=False):
    return m.build_body(m.CONDITIONS[cond]["model"], "low", "PROMPT", PAYLOAD, Translation.model_json_schema(),
                        strict_required=strict_required)


def reply(cost=0.002):
    return {"id": "gen-1", "model": "x", "provider": "P", "choices": [{"message": {"content": ANSWER},
                                                                      "finish_reason": "stop"}],
            "usage": {"prompt_tokens": 100, "completion_tokens": 50, "total_tokens": 150, "cost": cost,
                      "completion_tokens_details": {"reasoning_tokens": 10}}}


def make(tmp_path, post, cost_limit=5.0, **kw):
    return m.OpenRouterMatchingLLM(tmp_path / "A1" / "cache_dev_r1", cond="A1", set_name="dev", run=1, out_root=tmp_path,
                                   api_key="k", effort="low", kinds={}, cache_only=False, max_calls=10,
                                   cost_limit=cost_limit, strict_required=False, post=post, sleep=lambda s: None, **kw)


def test_the_body_is_the_gemini_request_on_openrouter_conventions():
    body = body_of()
    assert body["messages"] == [{"role": "system", "content": "PROMPT"},
                                {"role": "user", "content": json.dumps(PAYLOAD, ensure_ascii=False)}]
    assert body["reasoning"] == {"effort": "low"}
    assert body["provider"] == {"data_collection": "deny", "require_parameters": True}
    assert body["usage"] == {"include": True}
    fmt = body["response_format"]["json_schema"]
    assert fmt["strict"] is True and fmt["schema"]["additionalProperties"] is False
    line = fmt["schema"]["$defs"]["LineTranslation"]
    assert "expansions" not in line["required"]  # the layer's schema as it is


def test_strict_required_lists_every_property_and_drops_defaults():
    line = body_of("A3", strict_required=True)["response_format"]["json_schema"]["schema"]["$defs"]["LineTranslation"]
    assert line["required"] == list(line["properties"])
    assert "default" not in line["properties"]["expansions"]


def test_an_answer_is_cached_with_cost_and_the_ledger_has_it(tmp_path):
    calls = []
    llm = make(tmp_path, lambda body: calls.append(body) or reply())
    assert llm.generate_json("PROMPT", PAYLOAD, Translation.model_json_schema()) == ANSWER
    assert llm.generate_json("PROMPT", PAYLOAD, Translation.model_json_schema()) == ANSWER  # cache hit
    assert len(calls) == 1 and llm.counts == {"fresh": 1, "cache_hit": 1}
    record = json.loads(next((tmp_path / "A1" / "cache_dev_r1").glob("*.json")).read_text(encoding="utf-8"))
    meta = record["meta"]
    assert (meta["cost_usd"], meta["input_tokens"], meta["output_tokens"], meta["thought_tokens"],
            meta["generation_id"], meta["model"]) == (0.002, 100, 50, 10, "gen-1", "google/gemini-3.1-flash-lite")
    assert m.ledger_total(tmp_path) == pytest.approx(0.002)


def test_the_guard_stops_before_a_call_that_could_pass_the_limit(tmp_path):
    m.ledger_add(tmp_path, {"status": "ok", "cost_usd": 4.99})
    llm = make(tmp_path, lambda body: pytest.fail("no call may be made"))
    with pytest.raises(h.StopRun):
        llm.generate_json("PROMPT", PAYLOAD, Translation.model_json_schema())
    assert llm.stopped.startswith("cost limit") and llm.api_calls == 0


def test_a_transient_error_is_retried_and_a_timeout_is_counted_at_the_worst_case(tmp_path):
    import httpx
    answers = [httpx.ReadTimeout("slow"), reply(0.001)]

    def post(body):
        a = answers.pop(0)
        if isinstance(a, Exception):
            raise a
        return a

    llm = make(tmp_path, post)
    assert llm.generate_json("PROMPT", PAYLOAD, Translation.model_json_schema()) == ANSWER
    worst = m.worst_case_usd(body_of(), m.CONDITIONS["A1"])
    assert m.ledger_total(tmp_path) == pytest.approx(worst + 0.001)
    assert llm.api_calls == 2


def test_check_counts_the_missing_calls_without_calling(tmp_path):
    llm = m.OpenRouterMatchingLLM(tmp_path / "A1" / "cache_dev_r1", cond="A1", set_name="dev", run=1, out_root=tmp_path,
                                  api_key="", effort="low", kinds={}, cache_only=True, max_calls=10, cost_limit=5.0,
                                  strict_required=False, post=lambda body: pytest.fail("no call may be made"))
    with pytest.raises(h.CacheMiss):
        llm.generate_json("PROMPT", PAYLOAD, Translation.model_json_schema())
    assert len(llm.missing) == 1 and llm.missing[0]["targets"] == 1 and llm.missing[0]["est_usd"] > 0
