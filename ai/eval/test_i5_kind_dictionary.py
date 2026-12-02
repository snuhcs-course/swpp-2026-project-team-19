"""Offline tests of the I5 B3 brand -> kind dictionary (ai/catalog/kind_dictionary_v1.json)."""
import json

import pytest

import i5_kind_dictionary as kd


@pytest.mark.parametrize("name, subtype, category", [
    ("헤네시 VSOP", "brandy", "spirit"),
    ("Remy Martin 1738", "brandy", "spirit"),
    ("봄베이사파이어", "gin", "spirit"),
    ("바카디 8", "rum", "spirit"),
    ("Absolut Vodka", "vodka", "spirit"),
    ("돈 훌리오 1942", "tequila", "spirit"),
    ("글렌피딕 12년", "whisky", "whisky"),
    ("Macallan 18", "whisky", "whisky"),
    ("기네스 병", "beer", "beer"),
    ("닷사이 23", "sake", "sake"),
    ("돔 페리뇽", "wine", "wine"),
    ("예거마이스터", "other", "spirit"),
])
def test_lookup_known_names(name, subtype, category):
    hit = kd.lookup(name)
    assert hit is not None
    assert (hit["subtype"], hit["category"]) == (subtype, category)
    assert set(hit) == {"subtype", "category", "matched", "source", "evidence"}
    assert hit["source"] in {"catalog", "mfds", "seed"} and hit["evidence"]


@pytest.mark.parametrize("name", ["감자튀김", "치즈 플래터", "모히또", "", "하우스 와인"])
def test_not_in_dictionary(name):
    assert kd.lookup(name) is None


@pytest.mark.parametrize("name, brand", [
    ("잭다니엘 하이볼", "잭다니엘"), ("Jim Beam Highball", "Jim Beam"), ("헨드릭스 진토닉", "헨드릭스"),
    ("Hendrick's Gin & Tonic", "Hendrick's"), ("메이커스 마크 사워", "메이커스 마크"),
    ("Absolut Sour", "Absolut"), ("맥캘란 칵테일", "맥캘란"),
])
def test_cocktail_word_blocks_the_brand(name, brand):
    assert kd.lookup(brand) is not None   # the brand alone is in the dictionary
    assert kd.lookup(name) is None


def test_short_alias_only_as_whole_name():
    # "카스" (2 syllables) is an alias, but too short to be matched inside a longer name
    assert kd.lookup("카스")["subtype"] == "beer"
    assert kd.lookup("카스테라") is None


def test_longest_alias_wins(monkeypatch):
    index = {kd.normalize(a): {"alias": a, "subtype": s, "source": "seed", "evidence": "test"}
             for a, s in [("가나다", "whisky"), ("가나다 라마", "beer")]}
    monkeypatch.setattr(kd, "_INDEX", index)
    assert kd.lookup("가나다 라마 500ml")["subtype"] == "beer"
    assert kd.lookup("가나다 12년")["subtype"] == "whisky"


def test_tie_between_subtypes_is_none(monkeypatch):
    index = {kd.normalize(a): {"alias": a, "subtype": s, "source": "seed", "evidence": "test"}
             for a, s in [("가나다라", "whisky"), ("마바사아", "beer"), ("자차카타", "beer")]}
    monkeypatch.setattr(kd, "_INDEX", index)
    assert kd.lookup("가나다라 마바사아") is None             # same length, different kinds
    assert kd.lookup("마바사아 자차카타")["subtype"] == "beer"  # same length, same kind


def test_distilled_inference():
    row = {"PRDUCT_KOREAN_NM": "쉽스미스 런던 드라이진", "PRDUCT_NM": "SIPSMITH LONDON DRY GIN", "KORLABEL": ""}
    assert kd.infer_distilled(row)[0] == "gin"
    row = {"PRDUCT_KOREAN_NM": "하바나 클럽 15년", "PRDUCT_NM": "HAVANA CLUB 15 ANOS", "KORLABEL": "원재료명 : 럼 74.1%, 정제수"}
    assert kd.infer_distilled(row) == ("rum", "원재료 '럼'")
    row = {"PRDUCT_KOREAN_NM": "북경이과두주", "PRDUCT_NM": "BEIJING ERGUOTOU JIU", "KORLABEL": "원재료명 : 정제수, 수수, 밀"}
    assert kd.infer_distilled(row)[0] == "other"


def test_dictionary_file_is_consistent():
    data = json.loads(kd.DICT_PATH.read_text(encoding="utf-8"))
    keys = [kd.normalize(e["alias"]) for e in data["entries"]]
    assert len(keys) == len(set(keys)) and all(keys)
    assert {e["subtype"] for e in data["entries"]} <= set(kd.SUBTYPES)
    assert {e["source"] for e in data["entries"]} <= {"catalog", "mfds", "seed"}
    assert not any(w in k for k in keys for w in ("cocktail", "칵테일"))
