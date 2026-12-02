"""I5 B3: offline brand -> drink-kind dictionary (no LLM calls).

    python ai/eval/i5_kind_dictionary.py fetch     # MFDS label API -> local cache (needs the key, network)
    python ai/eval/i5_kind_dictionary.py build     # sources -> ai/catalog/kind_dictionary_v1.json (offline, deterministic)
    python ai/eval/i5_kind_dictionary.py lookup "헤네시 VSOP" "기네스 병"

Library use: `from i5_kind_dictionary import lookup`; `lookup(name)` returns
{"subtype", "category", "matched", "source", "evidence"} or None (not in the dictionary).

Sources (see ai/runs/2026-12-02_i5_category_experiments/b3_dictionary.md):
  catalog  brand-level aliases of ai/catalog/catalog_v2_service.json (+ _i3_additions) -> whisky
  mfds     식약처 "수입식품 제품별 한글표시사항" (data.go.kr 15110214) rows by 품목유형 (ITM_NM)
  seed     a short hand-written list (SEED below): domestic brands that an import register cannot hold
           and well-known brands the cached register lacks

The dictionary is built without reading any evaluation data (labels, mixed lines, fixtures, photos).
The catalog's product aliases carry menu spellings of evaluation bars, so only brand aliases are used.
"""
from __future__ import annotations

import argparse
import json
import os
import re
import sys
import time
import unicodedata
from collections import Counter, defaultdict
from pathlib import Path

HERE = Path(__file__).resolve().parent
REPO = HERE.parents[1]
CATALOG_FILES = [REPO / "ai" / "catalog" / "catalog_v2_service.json",
                 REPO / "ai" / "catalog" / "catalog_v2_service_i3_additions.json"]
DICT_PATH = REPO / "ai" / "catalog" / "kind_dictionary_v1.json"
# Raw MFDS pages live outside the repo (the worktree sits next to bottlemap-p14 and _archive).
MFDS_CACHE = Path(os.environ.get("I5_MFDS_KINDS_CACHE") or REPO.parent / "bottlemap-p14" / "data" / "external" / "mfds_label_kinds")
MFDS_WHISKY_CACHE = Path(os.environ.get("I5_MFDS_WHISKY_CACHE") or REPO.parent / "_archive" / "iteration-3" / "outgoing" / "data_sources" / "mfds_label")
ENV_FILE = REPO.parent / "bottlemap-p14" / ".env"
MFDS_URL = "https://apis.data.go.kr/1471000/IprtFoodPrdtKoreanLabelingItem/getIprtFoodPrdtKoreanLabelingItem"
FETCH_TYPES = ["브랜디", "일반증류주", "리큐르", "맥주", "과실주", "청주", "소주", "약주", "탁주"]
REQUEST_CAP = 400

SUBTYPES = ["whisky", "brandy", "gin", "rum", "vodka", "tequila", "beer", "wine", "sake", "other"]
CATEGORY = {"whisky": "whisky", "brandy": "spirit", "gin": "spirit", "rum": "spirit", "vodka": "spirit",
            "tequila": "spirit", "other": "spirit", "beer": "beer", "wine": "wine", "sake": "sake"}
# 품목유형 (exact ITM_NM) -> subtype. None = inferred per row (INFER_RULES).
ITM_SUBTYPE = {"위스키": "whisky", "브랜디": "brandy", "일반증류주": None, "리큐르": "other", "맥주": "beer",
               "과실주": "wine", "청주": "sake", "소주": "other", "약주": "other", "탁주": "other"}

# A cocktail word in the line name -> lookup returns None (a brand inside a cocktail name is not the brand's kind).
COCKTAIL_WORDS = ["하이볼", "highball", "토닉", "tonic", "사워", "sour", "칵테일"]


def normalize(name: str) -> str:
    """NFKC, lowercase, drop whitespace and punctuation/symbols (ai/eval/score.py `normalize` plus NFKC and symbols)."""
    return "".join(ch for ch in unicodedata.normalize("NFKC", name).lower()
                   if not ch.isspace() and unicodedata.category(ch)[0] not in "PSZC")


def _hangul(ch: str) -> bool:
    return "가" <= ch <= "힣"


def long_enough(alias_norm: str) -> bool:
    """>= 3 Korean syllables or >= 4 Latin letters (digits do not count)."""
    ko = sum(1 for ch in alias_norm if _hangul(ch))
    latin = sum(1 for ch in alias_norm if ch.isalpha() and not _hangul(ch))
    return ko >= 3 or latin >= 4


# ---------------------------------------------------------------- fetch
def _api_key() -> str:
    env = dict(l.split("=", 1) for l in ENV_FILE.read_text(encoding="utf-8").splitlines()
               if "=" in l and not l.lstrip().startswith("#"))
    key = env.get("MFDS_LABEL_API_KEY", "").strip().strip('"')
    if not key:
        sys.exit("MFDS_LABEL_API_KEY is missing in bottlemap-p14/.env")
    return key


def fetch(types: list[str], cap: int) -> None:
    """Sequential, resumable (existing pages are kept), 0.5 s between requests, stops after 3 failures in a row."""
    import urllib.parse
    import urllib.request
    key = _api_key()
    MFDS_CACHE.mkdir(parents=True, exist_ok=True)
    log_path = MFDS_CACHE / "_requests.json"
    log = json.loads(log_path.read_text(encoding="utf-8")) if log_path.exists() else {"requests": 0, "errors": 0, "types": {}}
    state = {"fails": 0}

    def call(itm: str, page: int) -> dict:
        if log["requests"] >= cap:
            log_path.write_text(json.dumps(log, ensure_ascii=False, indent=1), encoding="utf-8")
            sys.exit(f"request cap {cap} reached")
        q = urllib.parse.urlencode({"serviceKey": key, "type": "json", "itmNm": itm, "pageNo": page, "numOfRows": 100})
        req = urllib.request.Request(f"{MFDS_URL}?{q}", headers={"User-Agent": "bottlemap-catalog/0.1"})
        log["requests"] += 1
        try:
            with urllib.request.urlopen(req, timeout=60) as r:
                data = json.loads(r.read().decode("utf-8"))
            if data.get("header", {}).get("resultCode") != "00":
                raise RuntimeError(f"header={data.get('header')}")
            state["fails"] = 0
            return data
        except Exception as e:  # noqa: BLE001
            log["errors"] += 1
            state["fails"] += 1
            print(f"  error ({itm} p{page}): {str(e)[:200].replace(key, '<key>')}")
            log_path.write_text(json.dumps(log, ensure_ascii=False, indent=1), encoding="utf-8")
            if state["fails"] >= 3:
                sys.exit("3 errors in a row: stopping")
            time.sleep(5)
            return call(itm, page)

    for itm in types:
        out = MFDS_CACHE / itm
        out.mkdir(parents=True, exist_ok=True)
        first_path = out / "page_0001.json"
        if not first_path.exists():
            first_path.write_text(json.dumps(call(itm, 1), ensure_ascii=False), encoding="utf-8")
            time.sleep(0.5)
        total = int(json.loads(first_path.read_text(encoding="utf-8"))["body"].get("totalCount", 0))
        pages = (total + 99) // 100
        log["types"][itm] = {"totalCount": total, "pages": pages}
        print(f"[{itm}] totalCount={total} pages={pages} (requests so far {log['requests']})")
        for p in range(2, pages + 1):
            f = out / f"page_{p:04d}.json"
            if f.exists():
                continue
            f.write_text(json.dumps(call(itm, p), ensure_ascii=False), encoding="utf-8")
            time.sleep(0.5)
        log_path.write_text(json.dumps(log, ensure_ascii=False, indent=1), encoding="utf-8")
    print(f"done: {log['requests']} requests, {log['errors']} errors (this cache, all runs)")


# ---------------------------------------------------------------- build
# Tokens dropped from product names before aliases are derived: volume / ABV / lot / vintage / packaging.
_JUNK_TOKEN = re.compile(
    r"^(?:\d+(?:\.\d+)?(?:ml|l|cl|리터|%|도|kg|g|입|개|본|병|캔)|x|\d{1,2}|(?:19|20)\d\d|l\d{3,}\w*|lot\w*"
    r"|keg|케그|pet|캔|병|can|bottle|nv)$", re.I)
# Words that name a kind or style, not a brand. Stripped from both ends of a product name to get its
# "brand core", and never accepted as an alias by themselves.
KIND_WORDS = set("""
진 드라이진 런던 드라이 gin london dry 보드카 vodka 럼 rum ron rhum 데킬라 테킬라 tequila 메즈칼 메스칼 mezcal
브랜디 brandy 꼬냑 코냑 cognac 아르마냑 armagnac 칼바도스 깔바도스 calvados 그라파 grappa 위스키 whisky whiskey
버번 bourbon 스카치 scotch 리큐르 리큐어 liqueur liquor 맥주 비어 beer lager 라거 에일 ale ipa 아이피에이 스타우트 stout
필스너 pilsner 와인 wine 사케 sake 청주 소주 shochu 쇼츄 쇼추 증류주 spirit spirits 고량주 백주 baijiu
준마이 쥰마이 준마이긴죠 쥰마이긴죠 준마이다이긴죠 쥰마이다이긴죠 다이긴죠 긴죠 혼죠조 junmai ginjo daiginjo honjozo
vs vsop xo 브이에스오피 엑스오 브이에스 스페셜 special 리저브 reserve 오리지널 original 프리미엄 premium
""".split())
# Leading words that are generic (articles, wine-estate words, colours, flavours, grapes, places):
# a 1-word brand prefix may not be one of these.
STOP_PREFIX = set("""
샤또 샤토 chateau 도멘 도멘느 domaine 보데가 보데가스 bodega bodegas 까사 카사 casa 떼누따 테누타 tenuta 비노 vino vina 비냐
끌로 clos 꼬뜨 cotes cote 뀌베 cuvee 그랑 grand grande 쁘띠 petit petite 카스텔로 castello 까스텔로 깐띠나 칸티나 cantina
빌라 villa monte 몬테 산타 santa 산토 santo saint 세인트 the 더 라 르 레 la le les el los las il de del di da
올드 old 뉴 new 로얄 로열 royal 블랙 black 화이트 white 레드 red 골드 gold 골든 golden 실버 silver 블루 blue 그린 green 핑크 pink 로제 rose
스파클링 sparkling 스위트 sweet 프레쉬 프레시 fresh 클래식 classic 그레이트 great 슈퍼 super 리틀 little 빅 big 더블 double 트리플 triple
레몬 라임 오렌지 애플 사과 복숭아 피치 망고 딸기 스트로베리 체리 바나나 코코넛 파인애플 포도 그레이프 자몽 유자 매실 우메 우메슈
허니 honey 초콜릿 초코 커피 coffee 바닐라 vanilla 민트 mint 밀크 milk 크림 cream 카시스 cassis 진저 ginger 토마토 블루베리 라즈베리
샴페인 champagne 프로세코 prosecco 까바 cava 모스카토 moscato 리슬링 riesling 샤르도네 chardonnay 메를로 merlot 피노 pinot
쉬라즈 shiraz 시라 syrah 말벡 malbec 까베르네 카베르네 cabernet 소비뇽 sauvignon 끼안띠 키안티 chianti 바롤로 barolo 리오하 rioja
보르도 bordeaux 부르고뉴 bourgogne 샤블리 chablis 나파 napa 토스카나 toscana
북경 베이징 beijing 도쿄 tokyo 교토 kyoto 오사카 홋카이도 재팬 japan 아메리칸 american 프렌치 french 이탈리안 italian 저먼 german
배럴 barrel 에디션 edition 시리즈 series 넘버 number 하우스 house 패밀리 family 썸머 서머 summer 윈터 winter 스프링 spring 홀리데이
세트 set 기프트 gift 미니 mini 매그넘 magnum 싱글 single 블렌디드 blended 몰트 malt 퓨어 pure 내추럴 natural 오가닉 organic
""".split())
# Single words the register would otherwise turn into aliases, removed by hand after reading the build's own
# 1-word candidates (not any menu): given names, everyday / food / flavour words, style and place words,
# and makers that sell several kinds. A longer alias that contains one of them is unaffected.
STOP_SINGLE = set("""
과실주 일반증류주 리제르바 리세르바 빈야드 밀레짐 도메인 유기농 트로피컬 캘리포니아 우즈베키스탄
고스트 라이프 스무지 피넛버터 프로스트 비에르 비에흐 브라운 브레드 비비드 스파이 알파카 어쿠스틱 오페라 자이언트
테이스티 트레져 클라우디 크루즈 코스타 마운트 마티니 페리에 라라랜드 데니쉬 드라고 카사노바
니콜라스 도미니크 레이몬드 로버트 로베르 루시앙 루이스 리차드 마르셀 마르쿠스 마우로 모리스 미켈레 베누아 브루노
아르노 아멜리아 알베르 앙드레 엠마뉴엘 올리비에 위베르 제라르 줄리앙 줄리엣 지아코모 지오반니 카르멘 카를로
캐롤라인 크리스 크리스토퍼 파스칼 프랑수아 프랑수와 프랑소와 피에르 호프만
도쿠베츠 토쿠베츠 야마가타 야마모토 하라다 간바레 나카무라 야스다
고구마 글로우 니하오 믹스업 셀렉트 젠틀맨 컬러풀 타이야키 패션후르츠
버팔로 블레어 어비스 잉글리쉬 뉴리프 벤치마크 쿠도스 인코그니토 토레스 트러플 피에스타 허벌리스트 파티셰 콘티넨탈 아이덴티티
baltic biere blanche block cherry coconut dream elevage framboise funky geuze ghost here jolly kentucky lion oude
peach peanut prost saison silly hydra
alain albert alta alte altitude amelia andre anne armand arnaud baron barone belle benoit bernard blanc bread brown
bruno brut cafe california camille carlo carmen caroline carte catherine cave champ chapelle charles chris
christopher ciao claude cloudy coeur colle como cono conte coto deep domain domaines dominique dona edouard
emmanuel eric esprit etienne famille finca fleur flor georges gerard giacomo giovanni gran guillaume hans haut
hautes henri hubert jacques jean jerome josep joseph josh julien juliet kiss laura laurent long louis lucien luis
maison markus marques marquis martini maurice mauro michel michele mont moulin mount nero nicolas olivier opera
palacio paolo pascal passo paul pazo pere peter philippe pian pierre plume porta quinta raymond real richard
robert roche rock roger rosso salon silk simon sire stein stone sylvain tasty terra terre terres thomas three
tierra treasure vieux vigna vincent vineyards vivid wolf yann yves
born japanese taka toko toyo tokubetsu tanaka yamagata yamamoto harada sakaya niwa koshi mutsu ruka ganbare
agave banana bitter bulldog cheetah chill colorful creme dijon dover gentleman ginseng glow godo hurra kappa kuro
licor marie melon mugi nakamura newborn nihao potion rated select sudo tiffin yasuda zhen mixup
abyss blair colonel eagle evan kudos benchmark incognito knob meridian dynasty torres galerie
fiesta kingston mare truffle fabbri patissier carth grey home strong kama
""".split())
SPIRIT_TYPES = {"위스키", "브랜디", "일반증류주", "리큐르", "소주", "약주", "탁주"}
MIN_PRODUCTS = 2          # a brand prefix needs this many distinct products ...
MIN_PRODUCTS_1WORD_BIG = 3  # ... a 1-word prefix of beer / wine / sake (large, noisy types) this many
DOMINANCE = 0.8           # ... and this share of them in one subtype


def _clean_tokens(name: str | None) -> list[str]:
    """Product name -> word tokens without lot / volume / ABV / vintage / bracketed notes."""
    if not name:
        return []
    s = unicodedata.normalize("NFKC", name)
    s = re.split(r"\s/\s|\s/|/\s", s)[0]                      # " / L26202, 750mL" lot tails
    s = re.sub(r"[\(\[\{][^\)\]\}]*[\)\]\}]?", " ", s)         # (700mL) [L302-25]
    s = re.sub(r"(?<=[가-힣a-zA-Z])-(?=\d)", " ", s)           # "준마이-720ML"
    s = re.sub(r"\d+(?:\.\d+)?\s*(?:ml|l|리터|%)(?![a-z])", " ", s, flags=re.I)
    toks = [t.strip(".,;:·-_'\"") for t in s.split()]
    return [t for t in toks if t and not _JUNK_TOKEN.match(t)]


def _strip_kind(tokens: list[str]) -> list[str]:
    toks = list(tokens)
    while toks and normalize(toks[-1]) in KIND_WORDS:
        toks.pop()
    while toks and normalize(toks[0]) in KIND_WORDS:
        toks.pop(0)
    return toks


def _raw_material(row: dict) -> str:
    """The 원재료 line of the Korean label plus IRDNT_NM."""
    m = re.search(r"원\s*(?:재\s*)?료[^\n:]*:?\s*([^\n]*)", unicodedata.normalize("NFKC", row.get("KORLABEL") or ""))
    return " ".join(x for x in [(m.group(1) if m else ""), row.get("IRDNT_NM") or ""] if x)


# 일반증류주 -> gin / rum / vodka / tequila: (subtype, regex). The product name outranks the raw material.
INFER_NAME = [
    ("gin", r"(?:^|\s)(?:드라이\s?)?진(?=$|\s)|\S드라이진(?=$|\s)|\bgin\b|\bgenever\b|\bjenever\b"),
    ("rum", r"(?:^|\s)럼(?=$|\s)|\brum\b|\bron\b|\brhum\b"),
    ("vodka", r"보드카|\bvodka\b|\bwodka\b"),
    ("tequila", r"데킬라|테킬라|데낄라|\btequila\b|메즈칼|메스칼|메쯔칼|\bmezcal\b"),
]
# Raw material: the kind word itself (진 원액, 럼 원액, 보드카 원액, 데킬라 원액 / 용설란) as the main ingredient,
# i.e. first in the list or right after 정제수. Sugar cane / molasses / juniper / agave syrup further down
# also occur in arrack, raki, shochu and flavoured spirits, so they are not used.
_FIRST = r"^\W*(?:정제수[\s,]*)?"
INFER_RAW = [
    ("gin", _FIRST + r"진\s*원액"),
    ("rum", _FIRST + r"럼(?![가-힣])|" + _FIRST + r"럼\s*(?:원액|주)"),
    ("vodka", _FIRST + r"보드카"),
    ("tequila", _FIRST + r"(?:데킬라|테킬라|데낄라|용설란)"),
]


def infer_distilled(row: dict) -> tuple[str, str]:
    """일반증류주 row -> (subtype, evidence). Name first, then raw material; none or conflicting -> other."""
    ko, en = row.get("PRDUCT_KOREAN_NM") or "", row.get("PRDUCT_NM") or ""
    for label, texts, rules in (("제품명", [ko, en], INFER_NAME), ("원재료", [_raw_material(row)], INFER_RAW)):
        hits = []
        for sub, pat in rules:
            for text in texts:
                m = re.search(pat, text, re.I)
                if m:
                    hits.append((sub, m.group(0).strip(" ,")))
                    break
        if len({h[0] for h in hits}) == 1:
            return hits[0][0], f"{label} '{hits[0][1]}'"
        if hits:
            return "other", f"{label}에 여러 종류 단어 ({', '.join(h[1] for h in hits)})"
    return "other", "종류 단어 없음"


def _mfds_rows() -> list[dict]:
    """Cached rows whose ITM_NM is exactly a liquor type (the API matches itmNm as a substring), deduplicated."""
    rows, seen = [], set()
    for d in [MFDS_WHISKY_CACHE / "위스키"] + [MFDS_CACHE / t for t in FETCH_TYPES]:
        for f in sorted(d.glob("page_*.json")):
            for x in json.loads(f.read_text(encoding="utf-8")).get("body", {}).get("items") or []:
                r = x.get("item", x)
                k = (r.get("ITM_NM"), r.get("PRDUCT_KOREAN_NM"), r.get("PRDUCT_NM"))
                if r.get("ITM_NM") in ITM_SUBTYPE and k not in seen:
                    seen.add(k)
                    rows.append(r)
    return rows


def _mfds_aliases(rows: list[dict], stats: dict) -> dict[str, dict]:
    """normalized alias -> {"alias", "subtype", "evidence"}.

    Rule 1 (brand prefix, all types): the first word, and the first two words, of the cleaned product name
      (kind words stripped from both ends), when >= MIN_PRODUCTS distinct products start with it and
      >= DOMINANCE of them have one subtype. A 1-word prefix may not be a kind word or a generic word
      (STOP_PREFIX). A 2-word prefix is dropped when its first word is already an alias of the same subtype.
    Rule 2 (product name; spirits types only: 위스키 브랜디 일반증류주 리큐르 소주 약주 탁주): the cleaned
      product name with kind words stripped ("헨드릭스 진" -> "헨드릭스"), when one subtype is registered
      under it and no brand prefix of the same subtype already matches it. Beer / wine / sake product
      names are not added (about 10,000 SKUs); those types get brand prefixes only.
    Korean and English names are handled separately with the same rules.
    """
    prefix: dict[str, Counter] = defaultdict(Counter)       # normalized prefix -> subtype counts
    form_of: dict[str, str] = {}
    example_of: dict[tuple[str, str], tuple[str, str, str]] = {}
    full: dict[str, dict[str, tuple]] = defaultdict(dict)   # normalized core -> subtype -> (form, itm, ev, example)
    infer_stats: Counter = Counter()
    infer_examples: dict[str, list[str]] = defaultdict(list)
    for r in sorted(rows, key=lambda r: (r["ITM_NM"], r.get("PRDUCT_KOREAN_NM") or "", r.get("PRDUCT_NM") or "")):
        itm = r["ITM_NM"]
        sub, ev = ITM_SUBTYPE[itm], ""
        if sub is None:
            sub, ev = infer_distilled(r)
            how = "name" if ev.startswith("제품명 '") else "raw" if ev.startswith("원재료 '") else "none"
            infer_stats[f"{sub}:{how}"] += 1
            if len(infer_examples[f"{sub}:{how}"]) < 5:
                infer_examples[f"{sub}:{how}"].append(f"{r.get('PRDUCT_KOREAN_NM')} / {r.get('PRDUCT_NM')} <- {ev}")
        example = f"{r.get('PRDUCT_KOREAN_NM') or ''} / {r.get('PRDUCT_NM') or ''}".strip(" /")
        for name in (r.get("PRDUCT_KOREAN_NM"), r.get("PRDUCT_NM")):
            core = _strip_kind(_clean_tokens(name))
            for n in (1, 2):
                if len(core) < n:
                    break
                form = " ".join(core[:n])
                key = normalize(form)
                if key:
                    prefix[key][sub] += 1
                    form_of.setdefault(key, form)
                    example_of.setdefault((key, sub), (itm, ev, example))
            key = normalize(" ".join(core))
            if itm in SPIRIT_TYPES and long_enough(key):
                full[key].setdefault(sub, (" ".join(core), itm, ev, example))
    stats["distilled_inference"] = dict(sorted(infer_stats.items()))
    stats["distilled_examples"] = dict(sorted(infer_examples.items()))

    def evidence(itm: str, ev: str, example: str, n: int | None) -> str:
        s = f"식약처 품목유형={itm}"
        if ev:
            s += f"; 추정 근거: {ev}"
        return s + (f"; 제품 {n}건, 예: {example}" if n else f"; 제품명: {example}")

    out: dict[str, dict] = {}
    dropped: Counter = Counter()
    generic = KIND_WORDS | STOP_PREFIX | STOP_SINGLE
    one_word: dict[str, str] = {}
    for key in sorted(prefix, key=lambda k: (len(form_of[k].split()), k)):   # 1-word prefixes first
        counts = prefix[key]
        total = sum(counts.values())
        sub, top = sorted(counts.items(), key=lambda kv: (-kv[1], kv[0]))[0]
        words = form_of[key].split()
        big = sub in ("beer", "wine", "sake")
        if total < (MIN_PRODUCTS_1WORD_BIG if big and len(words) == 1 else MIN_PRODUCTS) or not long_enough(key):
            continue
        if top / total < DOMINANCE:
            dropped["prefix_mixed_subtypes"] += 1
            continue
        if all(normalize(w) in generic for w in words) or key in generic:
            dropped["prefix_generic_word"] += 1
            continue
        if len(words) == 1:
            one_word[key] = sub
        elif one_word.get(normalize(words[0])) == sub:
            continue                                         # covered by the 1-word prefix
        itm, ev, example = example_of[(key, sub)]
        out[key] = {"alias": form_of[key], "subtype": sub, "evidence": evidence(itm, ev, example, total)}
    for key in sorted(full):
        if key in out or key in generic:
            continue
        if len(full[key]) > 1:
            dropped["name_mixed_subtypes"] += 1
            continue
        if key in prefix and sum(prefix[key].values()) >= MIN_PRODUCTS:
            continue                                         # already judged as a prefix above
        (sub, (form, itm, ev, example)), = full[key].items()
        words = form.split()
        if one_word.get(normalize(words[0])) == sub or \
                (len(words) > 2 and out.get(normalize(" ".join(words[:2])), {}).get("subtype") == sub):
            continue                                         # a brand prefix of the same subtype matches it
        out[key] = {"alias": form, "subtype": sub, "evidence": evidence(itm, ev, example, None)}
    stats["mfds_dropped"] = dict(sorted(dropped.items()))
    stats["_prefix_counts"] = prefix
    return out


def _catalog_aliases() -> dict[str, dict]:
    """Brand-level aliases only (brands[].aliases): product aliases carry menu spellings of evaluation bars."""
    out: dict[str, dict] = {}
    for path in CATALOG_FILES:
        for b in json.loads(path.read_text(encoding="utf-8"))["brands"]:
            for a in b["aliases"]:
                key = normalize(a["alias_text"])
                if key and key not in out:
                    out[key] = {"alias": a["alias_text"], "subtype": "whisky",
                                "evidence": f"{path.name} brand '{b['canonical_name']}'"}
    return out


def build() -> dict:
    stats: dict = {}
    rows = _mfds_rows()
    missing = [t for t in ["위스키"] + FETCH_TYPES if t not in {r["ITM_NM"] for r in rows}]
    if missing:
        sys.exit(f"MFDS cache has no rows for {missing}: run `fetch` first (cache: {MFDS_CACHE}, {MFDS_WHISKY_CACHE})")
    stats["mfds_rows"] = dict(sorted(Counter(r["ITM_NM"] for r in rows).items()))
    mfds = _mfds_aliases(rows, stats)
    merged: dict[str, dict] = {}
    conflicts, conflict_keys = [], set()
    prefix_counts = stats.pop("_prefix_counts")
    for key, e in _catalog_aliases().items():
        counts = prefix_counts.get(key, {})
        non_spirit = {s: n for s, n in counts.items() if s in ("beer", "wine", "sake")}
        if sum(non_spirit.values()) >= MIN_PRODUCTS:
            # the catalog says whisky, but the register has beer / wine / sake under the same name
            # (a multi-kind maker): ambiguous, left out. Longer aliases of the brand still decide.
            conflicts.append(f"{e['alias']} (catalog whisky / mfds {dict(sorted(counts.items()))})")
            conflict_keys.add(key)
            mfds.pop(key, None)
            continue
        mfds.pop(key, None)                                  # the catalog outranks the register
        merged[key] = {**e, "source": "catalog"}
    for key, e in mfds.items():
        merged.setdefault(key, {**e, "source": "mfds"})
    seed_disagrees = []
    for alias, sub, why in SEED:
        key = normalize(alias)
        if key in merged:
            if merged[key]["subtype"] != sub:
                seed_disagrees.append(f"{alias} (seed {sub} / {merged[key]['source']} {merged[key]['subtype']})")
        elif key not in conflict_keys:
            merged[key] = {"alias": alias, "subtype": sub, "source": "seed", "evidence": f"seed: {why}"}
    entries = sorted(merged.values(), key=lambda e: (SUBTYPES.index(e["subtype"]), e["source"], normalize(e["alias"])))
    stats["dropped_catalog_vs_mfds"] = sorted(conflicts)
    stats["seed_disagrees_with_source"] = sorted(seed_disagrees)
    stats["by_subtype"] = {s: sum(1 for e in entries if e["subtype"] == s) for s in SUBTYPES}
    stats["by_source"] = dict(sorted(Counter(e["source"] for e in entries).items()))
    stats["by_subtype_source"] = dict(sorted(Counter(f"{e['subtype']}:{e['source']}" for e in entries).items()))
    about = [
        "I5 B3 사전: 브랜드/제품 표기 -> 주류 종류(subtype). ai/eval/i5_kind_dictionary.py build 로 생성한다 (직접 수정하지 말 것).",
        "source: catalog = 위스키 카탈로그 브랜드 별칭, mfds = 식약처 수입식품 한글표시사항 품목유형, seed = 손으로 쓴 목록.",
        "subtype other = 리큐르·소주·기타 증류주. category 매핑과 조회 규칙은 i5_kind_dictionary.lookup 참조.",
        "평가 데이터(라벨, mixed_lines, fixtures, 사진)를 보지 않고 만들었다.",
        f"entries {len(entries)}: " + ", ".join(f"{k} {v}" for k, v in stats["by_subtype"].items()),
        "by source: " + ", ".join(f"{k} {v}" for k, v in stats["by_source"].items()),
    ]
    # one entry per line: reviewable diffs
    lines = ["{", '"_about": ' + json.dumps(about, ensure_ascii=False, indent=1) + ",", '"entries": [']
    lines += [json.dumps({k: e[k] for k in ("alias", "subtype", "source", "evidence")}, ensure_ascii=False)
              + ("," if i < len(entries) - 1 else "") for i, e in enumerate(entries)]
    DICT_PATH.write_text("\n".join(lines + ["]", "}"]) + "\n", encoding="utf-8", newline="\n")
    return stats


# Hand-written seed (source "seed"): (alias, subtype, why). It only fills gaps: an alias the catalog or the
# register already gives is not overridden. Written from general knowledge, not from any menu line list.
_SEED_TEXT = {   # (subtype, why) -> aliases separated by "|"
    # domestic (not in an import register)
    ("beer", "국산 맥주"): "카스|테라|켈리|한맥|클라우드|하이트|맥스|필라이트|크러시|오비라거|제주맥주|제주 위트 에일|곰표 밀맥주",
    ("other", "국산 소주·증류식 소주"): "참이슬|처음처럼|진로|진로이즈백|새로|좋은데이|한라산|대선|화요|일품진로|안동소주|원소주|"
                                 "문배술|문배주|이강주|서울의 밤|토끼소주|독도소주",
    # imported brands the cached register lacks (or lists under a spelling menus do not use)
    ("beer", "수입 맥주"): "기네스|Guinness|아사히|아사히 수퍼드라이|아사히 슈퍼드라이|Asahi|호가든|Hoegaarden|버드와이저|Budweiser|"
                        "코로나|Corona|에비스|Yebisu|코젤|코젤 다크|Kozel|필스너 우르켈|Pilsner Urquell|블랑 1664|크로넨버그|Kronenbourg|"
                        "산토리 프리미엄 몰츠|프리미엄 몰츠|Premium Malts|듀벨|Duvel|레페|Leffe|빅웨이브|Big Wave|구스아일랜드|Goose Island|"
                        "싱하|Singha|블루문|Blue Moon|밀러|Miller|쿠어스|Coors|오리온|하이네켄|Heineken|스텔라|Stella Artois",
    ("wine", "샴페인 하우스"): "모엣 샹동|모엣샹동|모에샹동|Moet Chandon|Moët & Chandon",
    ("sake", "사케"): "쿠보타|구보타|Kubota|간바레 오또상|간바레오토상",
    ("brandy", "코냑 하우스"): "헤네시|Hennessy|레미마틴|레미 마르탱|Remy Martin|카뮤|까뮤|Camus|쿠르부아지에|꾸브와제|Courvoisier|마르텔|Martell",
    ("gin", "진"): "탱커레이|탠커레이|Tanqueray|봄베이|Bombay|헨드릭스|Hendrick's|몽키47|몽키 47|Monkey 47|로쿠 진|Roku|키노비|Ki No Bi|"
                  "고든스|Gordon's|비피터|Beefeater|진 마레|Gin Mare|플리머스|Plymouth|말피|Malfy|보타니스트|Botanist",
    ("rum", "럼"): "하바나클럽|하바나 클럽|Havana Club|캡틴모건|캡틴 모건|Captain Morgan|디플로마티코|Diplomatico|론 자카파|자카파|Zacapa|"
                  "플랜테이션|Plantation|마이어스|Myers's|고슬링|Gosling|마운트게이|Mount Gay|애플턴|Appleton|크라켄|Kraken|바카디|Bacardi",
    ("vodka", "보드카"): "스미노프|스미르노프|Smirnoff|앱솔루트|Absolut|그레이구스|Grey Goose|벨베디어|Belvedere|케틀원|Ketel One|"
                      "시락|Ciroc|스카이 보드카|Skyy|핀란디아|Finlandia|단즈카|Danzka|스톨리치나야|Stolichnaya|티토스|Tito's",
    ("tequila", "데킬라·메즈칼"): "돈훌리오|돈 훌리오|Don Julio|패트론|페트론|Patron|호세쿠엘보|호세 쿠엘보|Jose Cuervo|에스폴론|Espolon|"
                           "카사미고스|Casamigos|클라세 아줄|Clase Azul|사우자|Sauza|올메카|Olmeca|엘 지마도르|El Jimador|"
                           "카사도레스|Cazadores|에라두라|Herradura|1800 아네호|1800 레포사도|1800 실버",
    ("whisky", "카탈로그에 없는 위스키 브랜드"): "시바스 리갈|시바스리갈|시바스|Chivas Regal|Chivas|페이머스 그라우스|Famous Grouse|"
                                    "크라운 로얄|Crown Royal|에반 윌리엄스|Evan Williams|윈저|Windsor|골든블루|Golden Blue",
    ("other", "리큐르"): "예거마이스터|Jagermeister|Jägermeister|깔루아|칼루아|Kahlua|베일리스|Baileys|코인트로|꼬앵뜨로|Cointreau|"
                      "그랑 마니에르|그랑마니에|Grand Marnier|디사론노|Disaronno|샤르트뢰즈|Chartreuse|페르넷 브랑카|Fernet Branca|"
                      "캄파리|Campari|아페롤|Aperol|미도리|Midori|말리부|Malibu|피치트리|Peachtree|드람뷔|Drambuie|"
                      "베네딕틴|Benedictine|삼부카|Sambuca|페르노|Pernod|아그와|Agwa",
}
SEED: list[tuple[str, str, str]] = [
    (alias.strip(), sub, why)
    for (sub, why), text in _SEED_TEXT.items()
    for alias in text.split("|")
]


# ---------------------------------------------------------------- lookup
_INDEX: dict[str, dict] | None = None


def _index() -> dict[str, dict]:
    global _INDEX
    if _INDEX is None:
        _INDEX = {}
        for e in json.loads(DICT_PATH.read_text(encoding="utf-8"))["entries"]:
            _INDEX.setdefault(normalize(e["alias"]), e)
    return _INDEX


def lookup(name: str) -> dict | None:
    """Kind of a menu line from its printed name, or None when the dictionary does not decide.

    The longest alias contained in the normalized name wins. An alias shorter than 3 Korean syllables /
    4 Latin letters counts only when it equals the whole name. Two longest aliases of different subtypes
    -> None. A cocktail word (COCKTAIL_WORDS) in the name -> None.
    """
    norm = normalize(name or "")
    if not norm or any(w in norm for w in COCKTAIL_WORDS):
        return None
    best: list[tuple[str, dict]] = []
    for key, e in _index().items():
        if key == norm or (long_enough(key) and key in norm):
            if not best or len(key) > len(best[0][0]):
                best = [(key, e)]
            elif len(key) == len(best[0][0]):
                best.append((key, e))
    if not best or len({e["subtype"] for _, e in best}) > 1:
        return None
    e = best[0][1]
    return {"subtype": e["subtype"], "category": CATEGORY[e["subtype"]], "matched": e["alias"],
            "source": e["source"], "evidence": e["evidence"]}


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    sub = ap.add_subparsers(dest="cmd", required=True)
    f = sub.add_parser("fetch")
    f.add_argument("types", nargs="*", default=FETCH_TYPES)
    f.add_argument("--cap", type=int, default=REQUEST_CAP)
    b = sub.add_parser("build")
    b.add_argument("--stats", action="store_true", help="print the build statistics as JSON")
    lk = sub.add_parser("lookup")
    lk.add_argument("names", nargs="+")
    args = ap.parse_args()
    if args.cmd == "fetch":
        fetch(args.types, args.cap)
    elif args.cmd == "build":
        stats = build()
        if args.stats:
            print(json.dumps(stats, ensure_ascii=False, indent=1))
        else:
            print(f"{DICT_PATH.relative_to(REPO)}: {sum(stats['by_subtype'].values())} entries",
                  stats["by_subtype"], stats["by_source"])
    else:
        for n in args.names:
            print(n, "->", json.dumps(lookup(n), ensure_ascii=False))


if __name__ == "__main__":
    main()
