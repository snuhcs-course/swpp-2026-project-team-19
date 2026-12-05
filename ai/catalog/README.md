# BottleMap DB seed 데이터 v1

2026-10-05 · 박진우 (AI 담당) · 기준 스키마: `BottleMap_schema_draft_v2.dbml`

DBML v2의 Product Catalog, Accounts and Bars, Published Menus 테이블에 넣을 seed 데이터입니다.

## 1. 파일 목록

| 파일 | 내용 | 적재 |
|---|---|---|
| `catalog_v1_draft.json` | 브랜드 57, 브랜드 별칭 151, 상품 111, 상품 별칭 592 | O |
| `bars_v1.json` | 바 2곳 (위스키복춘, 서로상) | O |
| `menu_seed_seorosang_v1.json` | 서로상 게시 메뉴: 항목 35, 판매 옵션 70 | 선택 (10/6 회의에서 결정) |
| `labels_v1_1.json` | 평가셋 정답지 (AI 평가용) | X |

`menu_seed_seorosang_v1.json`은 데모에서 검색이 AI 상태와 상관없이 동작하게 하는 용도입니다. 위스키복춘은 라이브 등록 시연용으로 게시 메뉴를 비워두었습니다.

## 2. 테이블 매핑

### catalog_v1_draft.json

| JSON 경로 | 테이블 | 컬럼 매핑 |
|---|---|---|
| `brands[]` | `brands` | `id`, `canonical_name` |
| `brands[].aliases[]` | `brand_aliases` | `id`, `brand_id` = 상위 `brands[].id`, `alias_text`, `language_code` |
| `products[]` | `products` | `id`, `brand_id`, `category`, `display_name`, `age_years`, `edition_name`, `abv` |
| `products[].aliases[]` | `product_aliases` | `id`, `product_id` = 상위 `products[].id`, `alias_text`, `language_code`, `is_searchable` |

`products.is_active`는 전부 true, `created_from_extracted_item_id`는 전부 null입니다 (수동 등록 상품).

### bars_v1.json

| JSON 경로 | 테이블 | 컬럼 매핑 |
|---|---|---|
| `bars[]` | `bars` | `id`, `name`, `address`, `latitude`, `longitude`, `phone`, `status` |

### menu_seed_seorosang_v1.json

| JSON 경로 | 테이블 | 컬럼 매핑 |
|---|---|---|
| 최상위 | `menu_boards` | `id` = `menu_board_id`, `bar_id`, `last_import_id` = null, `published_at` = 적재 시각 |
| `entries[]` | `bar_menu_items` | `id` = `bar_menu_item_id`, `bar_id`, `product_id` |
| `entries[]` | `menu_board_entries` | `id` = `menu_board_entry_id`, `menu_board_id`, `bar_menu_item_id`, `display_name`, `sort_order` |
| `entries[].options[]` | `menu_entry_options` | `id`, `menu_board_entry_id` = 상위 항목, `option_label`, `pour_ml`, `price_krw`, `sort_order` |

`menu_entry_options.source_extracted_option_id`는 null입니다 (AI 추출이 아닌 수동 입력).

## 3. 적재 시 꼭 확인할 것

**id는 이미 채워져 있습니다.** 모든 id는 UUIDv5이고 FK도 연결되어 있어서 그대로 넣으면 됩니다. 스크립트로 다시 생성해도 같은 값이 나옵니다.

**`normalized_alias`는 비어 있습니다.** 매칭 플로우 7장대로 백엔드 공통 정규화 함수로 채워 주세요. 정규화 규칙은 7장 그대로 구현하면 되고, 표기 변형은 전부 별칭으로 넣었습니다.

**같은 상품 안에서 정규화 결과가 겹치는 별칭은 건너뛰어 주세요.** 원문이 다른 표기 변형을 여러 개 넣었기 때문에, 정규화하면 같아지는 경우가 있습니다.

| 상품 | alias_text | 정규화 결과 |
|---|---|---|
| GlenDronach 12 | `글렌드로낙 12년` | `글렌드로낙12` |
| GlenDronach 12 | `글렌드로낙 12Y` | `글렌드로낙12` |

`(product_id, normalized_alias)`가 unique라서 두 번째 insert가 실패합니다. 처음 것만 넣고 나머지는 건너뛰면 됩니다 (예: `ON CONFLICT DO NOTHING`). 매칭은 `normalized_alias`만 비교하므로 하나만 있어도 결과는 같습니다. 대략 상품 쪽 127건, 브랜드 쪽 14건이 해당합니다.

서로 다른 상품끼리 겹치는 별칭은 없는 것을 확인했습니다 (매칭 플로우 7장 규칙으로 임시 구현해서 검사).

**`created_at`, `updated_at`은 적재 시각으로 채워 주세요.**

## 4. 적재하지 않는 필드

| 필드 | 위치 | 용도 |
|---|---|---|
| `key`, `brand_key`, `product_key`, `bar_key` | 전체 | 사람이 읽기 위한 식별자. id 생성 재료 |
| `sources` | 별칭 | 별칭 출처 태그. AI 평가 스크립트 전용 |
| `kakao_place_id` | 바 | 카카오맵 장소 ID. 카카오맵 연동 때 컬럼 추가 여부 결정 |
| `label_bar_name` | 바 | 평가셋 라벨과 연결용 |
| `excluded_non_whisky`, `notes`, `version` 등 | 최상위 | 문서용 메타데이터 |

## 5. 값이 비어 있는 이유

**`abv` (도수): 전부 null.** 메뉴판에 도수가 없고, 매칭·검색에 쓰이지 않습니다. 배치마다 도수가 다른 제품도 있어서 추측으로 채우지 않았습니다. 상세 화면에 도수를 보여주기로 하면 출처를 달아 채우겠습니다.

**`pour_ml` (잔 용량): 전부 null.** 메뉴판에 용량이 없고, 스키마 가이드 7.4의 "메뉴에 용량이 없으면 null" 규칙을 따랐습니다. AI 추출도 보이지 않는 값은 null로 주기 때문에, seed에만 값을 넣으면 바마다 표시가 달라집니다. 서로상의 기본 잔 용량이 확인되면 채우겠습니다. 잔과 병은 `option_label`(`잔`, `병`)로 구분됩니다.

## 6. 데이터 기준 (참고)

- **상품 범위:** 지금까지 확인한 위스키 전부. 평가셋 두 바에서 84개, 온라인 메뉴판에서 27개입니다. 코냑 등 위스키가 아닌 술은 넣지 않았습니다.
- **독립 병입:** 병입사를 브랜드로 둡니다. 예: `Signatory Vintage Macduff 13`의 브랜드는 Signatory Vintage이고, 증류소(Macduff)는 `edition_name`에 있습니다.
- **연수:** 공식 연수가 있고 바뀐 이력이 없으면 `age_years`에 넣었습니다. 예: Glenmorangie The Original = 10.
- **브랜드명:** 메뉴와 검색에 실제로 쓰이는 이름을 브랜드로 둡니다. 예: Octomore, Port Charlotte, Yoichi는 각각 별도 브랜드입니다.
- **별칭 출처:** 기준 표기, 실제 메뉴판 표기(두 바, 온라인 메뉴판), 패턴 생성 표기(예: `GlenDronach Aged 12 Years`), 외부 데이터(Wikidata, 식약처)입니다.
- **id:** UUIDv5이고 `key`를 재료로 만듭니다. 표시명을 고쳐도 id는 유지됩니다.
- **검색 제외 별칭:** 메뉴판 오타(`Jonnie walker black`, `Jonnie walker blue`)는 `is_searchable = false`입니다. 메뉴 매칭에는 쓰이지만 고객 검색 자동완성에는 나오지 않습니다.

---

# 카탈로그 v2 (2026-10-14, A3)

v1 위에 평가 정답의 새 상품과 메뉴판 표기를 더한 판입니다. 형식과 테이블 매핑(2장)은 v1과 같습니다.

## 7. v2 파일

| 파일 | 내용 | 적재 |
|---|---|---|
| `catalog_v2_service.json` | 전체. 브랜드 148, 브랜드 별칭 242, 상품 529, 상품 별칭 1767 | O (백엔드 적재 요청용) |
| `catalog_v2_eval_5bars.json` | P47 평가용. 상품은 전부, `menu:수이`·`menu:오드비`만 출처인 별칭 254개 제외 (상품 529, 별칭 1513) | X |
| `catalog_v2_eval_5bars_drop_products.json` | 새 상품 판정 테스트용 (`--drop-products`). 수이·오드비에서만 나온 상품 82개와 그 브랜드 18개까지 제외 (상품 447, 별칭 1431) | X |
| `catalog_v2_draft.json` | 위 스냅샷의 원본 | X |
| `bars_v2.json` | 바 7곳 (v1 2곳 + 미라보, 벡(Beck), 포레스트, 오드비, 수이) | O |

main에는 적재 대상인 `catalog_v2_service.json`과 `bars_v2.json`만 있습니다. 적재하지 않는 파일(`catalog_v2_draft.json`, 평가 스냅샷 두 개)과 생성·검사 스크립트는 AI 브랜치 `i2-catalog-v2`에 있습니다. 만드는 순서: `python ai/catalog/build_catalog_v2.py` → `python ai/catalog/export_snapshot.py --drop-products` → `python ai/catalog/check_catalog_v2.py <파일...>`.

## 8. v2에서 추가된 것

| 단계 | 새 브랜드 | 새 상품 | 새 상품 별칭 | 기존 별칭에 출처만 추가 |
|---|---|---|---|---|
| 1. 핵심: `eval/match_gold_v1_1.json` new_products, 미라보·Beck·포레스트 메뉴 표기, `POST_TEST_ALIASES` | 73 | 336 | 336 (표준명) + 495 (메뉴) + 8 (POST_TEST) | 72 |
| 3. 수이·오드비: `eval/match_gold_final_v1.json` (박진우 검수 후) | 18 | 82 | 82 (표준명) + 254 (메뉴) | 31 |

- **새 상품 별칭:** 표준 영문명(`standard`), 그리고 그 상품으로 연결된 메뉴판 인쇄 표기(`menu:<바>`)입니다. 기존 v1 상품에도 그 바의 메뉴 표기를 별칭으로 넣었습니다. 확인된 표기는 모두 별칭으로 넣어 별칭 단계에서 최대한 걸러내는 것이 목표입니다(정답 검수에서 "추정"으로 연결한 줄 포함).
- **표기 규칙:** `한글 / 영문` 줄은 부분마다 별칭 하나, 괄호 병기(`Ardbeg 10y (아드벡)`, `글렌모렌지(Glenmorangie) 12년 오리지널`)는 인쇄 그대로 한 별칭입니다. 오드비 행사 줄의 꼬리표 ` / 행사`는 별칭에 넣지 않았습니다. `unknown`·`non_whisky`·`both:` 줄은 별칭을 만들지 않습니다.
- **제외:** `jack-daniels-apple`(Tennessee Apple, 위스키 리큐어)는 비위스키라 넣지 않았습니다(`excluded_non_whisky`). → 2026-11-21 v2.4에서 상품으로 넣었습니다(15장).
- **id:** v1과 같은 UUIDv5 네임스페이스 `6b1a1f4e-19b0-4c7a-9a7e-b0771e3a0019`. 재료는 `brand:<key>`, `balias:<브랜드 key>:<표기>`, `product:<key>`, `palias:<상품 key>:<표기>`, `bar:<key>`입니다.

## 9. 적재하지 않는 필드 (v2 추가)

| 필드 | 위치 | 용도 |
|---|---|---|
| `sources` | 상품 | 그 상품이 메뉴에 있는 바(`menu:<바>`). AI 평가 스크립트 전용 |
| `first_seen` | 상품 | 그 상품을 처음 본 바 (라벨링 순서 기준). AI 평가 스크립트 전용 |

4장의 필드(별칭 `sources`, `key` 등)도 그대로 적재하지 않습니다. **적재기는 상품의 `sources`, `first_seen`을 무시하면 됩니다.**

## 10. v2 검증 결과 (`check_catalog_v2.py`, 백엔드 `app.core.normalize` 사용)

| 검사 | service | eval_5bars | eval_5bars_drop_products |
|---|---|---|---|
| 서로 다른 상품이 같은 정규화 별칭 | **0** | 0 | 0 |
| 서로 다른 브랜드가 같은 정규화 별칭 | 0 | 0 | 0 |
| 같은 상품 안의 정규화 중복 (적재 시 skip) | 210 | 159 | 159 |
| 같은 브랜드 안의 정규화 중복 (적재 시 skip) | 14 | 14 | 14 |
| FK 무결성, id 유일성 | OK | OK | OK |
| key로 id 재생성 시 동일 | OK | OK | OK |

같은 상품 안의 정규화 중복은 v1과 같이 `ON CONFLICT DO NOTHING`으로 건너뛰면 됩니다(3장). 검사기를 v1에 돌리면 3장의 수치(상품 127, 브랜드 14, 충돌 0)가 그대로 나옵니다.

**출처별 상품 별칭 수 (service):** standard 684, template 167, menu:미라보 414, menu:수이 151, menu:오드비 134, menu:P5온라인 88, menu:위스키복춘 76, menu:서로상 70, menu:포레스트 68, menu:Beck 61, mfds 1. 브랜드 별칭은 standard 238, wikidata 5.

**바별 상품 수 (그 바 메뉴에 있는 상품, service):** 미라보 406, 수이 136, 오드비 134, 위스키복춘 76, 포레스트 68, Beck 63, P5온라인 53, 서로상 35.

## 11. bars_v2.json

카카오맵 장소 검색과 장소 패널에서 2026-10-14에 확인했습니다. `name`은 카카오맵 장소명, `label_bar_name`은 평가 라벨의 바 이름입니다.

| key | name | 확인 근거 | 비어 있는 칸 |
|---|---|---|---|
| mirabeau | 미라보 | 후보 2곳 중 블로그 후기가 위스키 바(위스키 테이스팅 코스)인 봉천로 541 | 없음 |
| beck | 벡 | 장소 블로그 제목이 "Beck" | 없음 |
| forest | 포레스트 | 관악구가 아니라 하남시 미사. 팀이 알려준 주소(2026-10-15)와 카카오 장소 1200932955(칵테일바)의 도로명 주소가 같고, 블로그 후기에 위스키 바로 나옴 (2026-10-15 확인) | 없음 |
| odbi | 오드비 | 블로그 "샤로수길 위스키바 오드비" | 없음 (전화는 카카오맵 미등록이라 팀이 알려준 0507 가상번호, 2026-10-15) |
| sui | 수이 | 카카오 메뉴(하몽을 곁들인 감자튀김, 교자, 안키모와 바게트)가 사진 010_sui_05의 Dish Menu와 같음 | 전화 null (TODO, 카카오맵 미등록) |

## 생성 별칭 (2026-10-15)

`catalog_v2_service.json`에 출처 `generated:claude-2026-10-15`인 별칭을 더했다: 브랜드 한국어 표기 216개, 상품 한국어 별칭 940개(상품 472개). Claude가 웹 검색 없이 만들고, 자동 검사(다른 상품·브랜드 별칭과 정규화 충돌, 상품에 없는 숫자, 연수 누락, 독립병입 병입사 누락, 에디션 없이 브랜드+연수만 있는 표기)를 통과한 것을 박진우가 검토했다. `check_catalog_v2.py`: 상품 간·브랜드 간 충돌 0, integrity OK. 평가용 스냅샷(`catalog_v2_eval_5bars.json`, P47)에는 넣지 않았다. 되돌릴 별칭 id 목록은 이 PR 설명에 첨부.

적재: `cd backend && uv run --no-sync --env-file .env python scripts/seed_catalog.py --catalog ../ai/catalog/catalog_v2_service.json --bars ../ai/catalog/bars_v2.json` (추가만 하고 기존 행은 지우지 않음).

괄호 제거 별칭(출처 `template:paren-strip`) 265개: 메뉴 별칭의 괄호 부분을 뺀 형태(예: '쿨일라(Caol Ila) 12년' → '쿨일라 12년'). 고객 검색은 메뉴 매칭 S1과 달리 괄호를 처리하지 않아서 넣음. 연수·에디션이 빠지거나 다른 상품과 겹치면 제외. 검사 규칙 오류로 빠졌던 생성 별칭 19개(숫자 에디션 등)도 복구. 오프라인 검색 측정(손님형 검색어 600개): 47% → 51%, 실제 Naver 표기 49개: 21 → 26.

## 12. v2.2 정비 (2026-10-28)

`catalog_v2_service.json`의 `version`이 `catalog_v2_2_service`로 바뀌었습니다. 파일 이름은 그대로입니다.

- **별칭 12개 추가 (상품 10, 브랜드 2):** 10/7 위스키복춘 앱 게시 때 메뉴 한 줄이 통째로 브랜드이자 상품으로 만들어진 13건(`글렌피디크 12Y` 등)의 표기를 진짜 상품의 별칭으로 붙였습니다. 출처는 `menu:위스키복춘`입니다. 3건(달모어 12Y 셰리, 글렌드로나크 12Y·15Y)은 같은 정규화 별칭이 이미 있어 추가하지 않았습니다. 브랜드 별칭 `글렌피디크`(Glenfiddich), `초누키`(Mars Tsunuki, 메뉴판 표기)를 더했습니다.
- **별칭 3개 검색 제외 (`is_searchable: false`):** 에디션 상품에 붙어 같은 연수의 다른 상품을 검색에서 가리던 브랜드+연수 별칭입니다. The Balvenie 12 DoubleWood의 `발베니12`, `Balvenie 12yo`, The Balvenie 14 Caribbean Cask의 `발베니 14Y`. 매칭은 `is_searchable`을 보지 않으므로 메뉴의 "발베니 12"는 그대로 DoubleWood로 정확 일치하고(라벨 기준 정답), 고객 검색의 "발베니 12"는 12년 상품 전체를 보여 줍니다. 기본 상품(에디션 없음)의 브랜드+연수 별칭은 그대로 둡니다.
- **`bars_v2.json`:** 벡, 포레스트를 `inactive`로 바꿨습니다. 운영 DB에서는 이미 inactive라서, 이 파일이 active인 채로 시드를 적용하면 두 바가 다시 켜집니다.

시드는 이미 있는 별칭을 건너뛰고 삭제도 하지 않으므로, 별칭 3개의 `is_searchable` 변경과 앱 게시로 생긴 13건의 비활성화는 SQL로 따로 반영합니다(PR 본문 참고).

## 13. v2.3 생성 한국어 표기 (2026-10-28, I3-P17)

`version`이 `catalog_v2_3_service`로 바뀌었습니다. 설계 문서 2.6의 Iteration 3 계획(Naver 검색 대신 상품별 한국어 표기 생성)에 따라, 메뉴판에서 쓰일 한국어 표기를 별칭으로 더했습니다. 출처는 `generated:claude-2026-10-28`, `language_code` `ko`, 상품 별칭은 `is_searchable: true`, id 규칙은 8장과 같습니다(`palias:<상품 key>:<표기>`, `balias:<브랜드 key>:<표기>`).

- **추가:** 상품 별칭 1261개, 브랜드 별칭 37개. 기존 행의 내용은 바꾸지 않았습니다.
- **재료:** 상품의 표준 영문명, 브랜드, 연수, 에디션만 사용했습니다. 메뉴판 텍스트는 보지 않았고, I3 테스트 바 7곳의 메뉴와 `eval/`의 `*i3*` 파일은 쓰지 않았습니다.
- **만든 방식:** 브랜드 음역 변형(글렌피딕/글렌피디크, 맥캘란/맥칼란, 라프로익/라프로아그), 에디션 단어의 한국어 표기(셰리/쉐리, 캐스크/카스크, 스트렝스/스트랭스, CS, 피니시/피니쉬, 리저브/리져브, 배럴/바렐), 어순(브랜드 연수 에디션 / 브랜드 에디션 연수, 독립병입은 증류소 연수 병입사)을 조합했습니다. 대표 표기에서 두 군데까지만 바꾸고 상품당 새 별칭은 8개까지입니다. `년` 유무, 띄어쓰기는 정규화에서 같아지므로 따로 만들지 않았습니다.
- **자동 검사 (`app.core.normalize` 기준):** 다른 상품의 별칭이나 다른 브랜드의 브랜드 별칭과 같아지면 제외, 같은 상품에 이미 있는 정규화 별칭이면 제외, 브랜드만 있는 표기 제외(브랜드 표기는 브랜드 별칭으로), 상품에 없는 숫자·연수 누락 제외, 같은 브랜드·같은 연수의 형제 상품이 있는 에디션 상품에는 브랜드+연수만인 표기 금지(v2.2 규칙), 단어를 뺀 표기가 형제 상품에도 맞으면 제외.
- **2차 검증:** 상품 정보와 제안 별칭만 보고 1573개를 keep/reject/unsure로 다시 판정했습니다. keep 1321, reject 248(독립병입에서 병입사 바로 뒤에 연수가 오는 어순 191, 자음 앞의 `디`(The) 30, `아일 오브 아란` 접두 23, `배치 13 10년`처럼 숫자가 붙는 어순 4), unsure 4(발렌타인 없는 `글렌버기 12년/15년`, 넣지 않음). keep만 남겼습니다.
- **독립 검증 (별도 세션):** 생성 세션의 판정을 보지 않은 다른 세션이 keep 1321개를 상품 정보·형제 상품 목록과 함께 다시 판정해 keep 1298, reject 19, unsure 4가 나왔고, reject·unsure 23개를 뺐습니다. reject는 모두 어순 문제입니다(시그나토리 `100 프루프`가 병입사와 떨어진 9개, 더글라스랭 올드 파티큘러에서 연수가 병입사 바로 뒤에 온 10개). unsure 중 브랜드 별칭 `사즈락`(칵테일 이름), `아쿠아비타`(술 일반 명사)는 칵테일 메뉴 줄을 브랜드로 끌어올 수 있어 넣지 않았습니다.
- **출처 태그:** 생성기가 그대로 다시 만든 표기인데 카탈로그에는 한 바의 메뉴 표기(`menu:<바>`)로만 있던 별칭 74개에는 새 행 대신 `sources`에 이 출처만 더했습니다. 바 하나를 뺀 평가(`--exclude-alias-source menu:<바>`)에서 생성으로도 나오는 표기가 빠지지 않게 하려는 것이고, 적재기는 `sources`를 읽지 않으므로 DB에는 영향이 없습니다.
- **검증:** 상품 간·브랜드 간 정규화 충돌 0, 같은 상품 안 정규화 중복 210(변화 없음, 적재 시 skip), id 유일. 시드 dry-run(v2.2 적재 후): brand_aliases inserted 37, product_aliases inserted 1261. `test_db_catalog`의 219개 라벨 결과(정확 215, 미매칭 4)는 그대로입니다.
- **dev 측정 (바 하나씩 뺀 카탈로그, 위스키복춘·서로상·미라보·수이·오드비 835줄):** 메뉴 가져오기의 매칭 규칙(S1–S3)으로 정확 일치 723 → 734(새 행만으로는 725), 정확 별칭 일치만으로는 181 → 216(늘어난 35줄은 모두 출처 태그가 붙은 표기). 새 오매칭 0, 맞던 줄이 틀려진 경우 0. 남은 미매칭은 대부분 단어를 줄인 표기(`조니블루`, `러셀 싱글베럴`), 오탈자(`컨타루반`), 번역(`사부로마루5 교황`)이라 음역 변형 생성으로는 잡히지 않습니다.

## 14. I3 테스트 바 데모 데이터 (2026-11-03)

휴리스틱 평가에서 고객 검색·지도에 I3 테스트 바 8곳이 보이도록, 사람이 검수한 I3 정답(`eval/labels_i3_v1.json`, `eval/match_gold_i3_v1.json`)으로 게시 메뉴를 만들었습니다. 만드는 법은 I2 데모 메뉴(`build_menu_seeds_demo.py`)와 같고, 생성기는 `build_menu_seeds_demo_i3.py`입니다 (`cd backend && uv run --no-sync python ../ai/catalog/build_menu_seeds_demo_i3.py`). 평가 동결 파일(`catalog_v2_service.json`, `ai/eval/`, `eval/`, `backend/app/matching/`)은 바꾸지 않았습니다.

| 파일 | 내용 | 적재 |
|---|---|---|
| `catalog_v2_service_i3_additions.json` | 서비스 카탈로그에 없는 I3 정답 새 상품 61개(새 브랜드 30개). 평가 `--catalog full`이 더하는 상품과 같고, 별칭은 표준 영문명과 한국어 별칭(메뉴판 표기와 통상 음역, `i3_additions_ko_aliases.json` → `add_ko_aliases_i3.py`, 2026-11-04). 새 브랜드도 영문 브랜드명과 한국어 브랜드명. id는 8장 규칙 | O (`seed_catalog.py` 기본값) |
| `bars_v3.json` | `bars`: v2 7곳 + 좌표를 확인한 I3 바 2곳(테일오브테일스, 연림 서울대입구역점). `pending_bars`: 좌표를 확인하지 못한 6곳 (좌표 null, 적재 안 함) | O (`bars`만) |
| `menu_seed_<bar>_demo_v1.json` | 적재 가능한 I3 바 2곳의 게시 메뉴 | O (Seed catalog `demo-menus-*`) |
| `pending_i3/menu_seed_<bar>_demo_v1.json` | 보류 6곳의 게시 메뉴. `demo-menus-*`의 glob에 걸리지 않는 위치 | X |

- **줄 처리:** `unknown`·`non_whisky` 줄은 건너뜁니다. `both:` 줄(한 줄에 상품 두세 개, 예: `Wild Turkey 81 / 101`)은 각 상품에 그 줄의 옵션을 줍니다(I2 데모에는 없던 경우). 가격이 null인 줄은 옵션 없이 항목만 둡니다.
- **보류 바를 넣는 법:** 카카오맵에서 주소·좌표를 확인해 `pending_bars`의 항목을 `bars`로 옮기고 생성기를 다시 돌리면 메뉴 파일이 `ai/catalog/`로 나옵니다(`pending_i3/`의 옛 파일은 지움).
- **적재 순서:** 배포 후 Seed catalog `dry-run` → `apply` → `demo-menus-dry-run` → `demo-menus-apply`. `demo-menus-*`는 기존 데모 4곳(위스키복춘, 미라보, 수이, 오드비)의 메뉴판도 다시 덮어씁니다.

## 15. v2.4 잭다니엘 테네시 애플 (2026-11-21, I5)

플레이버드 위스키도 위스키로 제공하기로 해(박진우, 2026-11-21) `jack-daniels-apple`을 `excluded_non_whisky`에서 빼고 상품으로 넣었습니다. `catalog_v2_service.json`의 `version`은 `catalog_v2_4_service`입니다. 파일 이름은 그대로입니다.

- **상품:** `Jack Daniel's Tennessee Apple` (브랜드 `jack_daniels`, edition `Tennessee Apple`, `sources` 미라보·오드비). 상품 529 → 530, 상품 별칭 4262 → 4271.
- **별칭 9개:** 표준 영문명 1(`standard`), 메뉴판 표기 2(`menu:미라보` `잭다니엘(Jack Daniel) 애플`, `menu:오드비` `잭다니엘 애플`. 뒤의 것은 앞 표기의 괄호를 뺀 것과 같아 `template:paren-strip`도 출처로 적음), 통상 표기 6(`generated:claude-2026-11-21`: `Jack Daniel's Apple`, `잭 다니엘스 테네시 애플`, `잭다니엘 테네시 애플`, `잭 다니엘스 애플`, `잭다니엘스 애플`, `잭 대니얼스 테네시 애플`). 통상 표기 6개는 웹 검색 없이 Claude가 쓴 것이고 박진우 검수 전입니다.
- **id:** 8장과 같은 규칙(`product:jack-daniels-apple`, `palias:jack-daniels-apple:<표기>`).
- **검사:** `check_catalog_v2.py`(브랜치 `i2-catalog-v2`의 것)로 상품 간·브랜드 간 정규화 충돌 0, 무결성 OK.
- **평가 스냅샷은 그대로입니다.** `catalog_v2_eval_5bars.json`, `catalog_v2_eval_5bars_drop_products.json`은 P47 때의 기록이라 고치지 않았습니다(`excluded_non_whisky`에 그대로 있음).
- **데모 메뉴 seed는 그대로입니다.** `menu_seed_mirabeau_demo_v1.json`, `menu_seed_odbi_demo_v1.json`에는 이 줄이 없습니다(생성 당시 `non_whisky`·카탈로그에 없는 상품이라 건너뜀). 게시 메뉴에 넣으려면 `build_menu_seeds_demo.py`를 다시 돌려야 합니다.
- **적재:** 운영 DB에는 아직 넣지 않았습니다(Seed catalog 워크플로).

## 16. v2.5 글렌모렌지 연수 (2026-11-27, I5-P59)

지금 팔리는 병의 연수로 `age_years`를 고쳤습니다. 값은 I4 AI 백로그(2026-11-13) 0절에 적힌 그대로입니다. `version`은 `catalog_v2_5_service`입니다.

| 상품 | 전 | 후 |
|---|---|---|
| `glenmorangie-original` (The Original) | 10 | 12 |
| `glenmorangie-quinta-ruban` | 없음 | 14 |
| `glenmorangie-lasanta` | 없음 | 12 (옛 병의 연수였음. v2.6에서 15로 고침, 17장) |
| `glenmorangie-nectar-dor` | 없음 | 16 |

- **별칭은 그대로입니다.** The Original에는 옛 연수 별칭(`Glenmorangie 10`, `글렌모렌지10`, 템플릿 `Glenmorangie The Original Aged 10 Years`, `글렌모렌지 오리지널 10년 숙성`)이 남아 있습니다. 메뉴에 옛 병이 남아 있을 수 있어 지우지 않았습니다.
- **옛 연수로 적힌 메뉴 줄**("오리지날 10년", "라산타 15Y")은 추출이 연수를 넘기면 연수 불일치(`ageConflict`)로 확정되지 않고 후보로 남습니다. 측정은 `ai/runs/2026-11-27_i5_p31/report.md` 1a절. v2.6부터는 받아 주는 연수로 확정됩니다(17장).
- 평가 스냅샷(`catalog_v2_eval_5bars*.json`)과 운영 DB는 고치지 않았습니다.

## 17. v2.6 라산타 연수와 받아 주는 연수 (2026-11-27, I5-P59)

박진우 결정(2026-11-27): 연수가 바뀐 병은 옛 병과 새 병을 둘 다 받아 주고, 상품은 하나로 둡니다(바에는 두 병이 섞여 있음). `version`은 `catalog_v2_6_service`입니다.

| 상품 | 대표 연수 (`age_years`, 새 병) | 받아 주는 연수 (옛 병) |
|---|---|---|
| `glenmorangie-original` (The Original) | 12 | 10 |
| `glenmorangie-lasanta` | **15** (v2.5의 12 → 고침, 2025년 병 변경) | 12 |
| `glenmorangie-quinta-ruban` | 14 | 12 |
| `glenmorangie-nectar-dor` | 16 | 없음 (옛 연수는 출처가 엇갈려 넣지 않음) |

- **이 파일에서 바뀐 것은 Lasanta의 `age_years`(12 → 15)와 `version`뿐입니다.** 받아 주는 연수는 이 파일이 아니라 매칭 모듈의 표 `backend/app/matching/accepted_ages.py`에 상품 id로 둡니다. 서버는 운영 DB의 상품 행만 읽고(`DbCatalog`, `CatalogSnapshot`), DB 행의 id는 `seed_catalog.py`가 이 파일의 id 그대로 넣으므로, 표를 매칭 모듈에 두면 DB 스키마와 API 응답을 바꾸지 않고 서버에 닿습니다. 평가 하네스(`ai/eval/i3_match_eval.py`)와 `InMemoryCatalog.from_seed`도 같은 표를 씁니다.
- **동작:** 메뉴 줄의 연수(줄 이름의 것, 추출이 넘긴 `age_years` 모두)가 대표 연수나 받아 주는 연수면 연수가 맞는 것으로 봅니다. 연수 불일치(`ageConflict`)가 아니고, 브랜드 + 연수 단계(S2)도 그 연수로 상품을 찾습니다("글렌모렌지 12" → Original, Lasanta, Quinta Ruban, 12 Calvados 중 고르기). 받아 주는 연수로 맞으면 근거에 `ageAccepted: <연수>`가 남습니다. 업주가 고른 상품 검사(`pick_check`)와 LLM 층의 연수 거부(`age_mismatch`)도 같습니다.
- **별칭은 그대로입니다.** The Original의 옛 연수 별칭(`Glenmorangie 10`, `글렌모렌지10` 등)은 이제 연수 불일치에 걸리지 않습니다.
- 평가 스냅샷(`catalog_v2_eval_5bars*.json`)과 운영 DB는 고치지 않았습니다. 옛 하네스 `ai/eval/match_eval.py`의 `load_catalog`(P47 이전 평가, I3 동결 파일)는 받아 주는 연수를 채우지 않습니다.
- 측정: `ai/runs/2026-11-27_i5_p31/report.md` "낮 실행" 절.

## 18. v2.7 The Nectar (2026-11-27, I5-P59)

병 이름이 "The Nectar"로 바뀌어(박진우 결정, 2026-11-27) `glenmorangie-nectar-dor`의 `display_name`을 `Glenmorangie Nectar D'Or` → `Glenmorangie The Nectar`, `edition_name`을 `Nectar D'Or` → `The Nectar`로 고쳤습니다. `version`은 `catalog_v2_7_service`입니다.

- **key, id, 별칭은 그대로입니다.** 정답 파일과 메뉴 seed가 key·id로 가리키므로 바꾸지 않았습니다. 옛 이름 `Glenmorangie Nectar D'Or`(표준 별칭), `Nectar d'Or`, `글렌모렌지 넥타도르` 등은 별칭으로 남아 옛 병 메뉴 줄도 그대로 확정됩니다. `Glenmorangie The Nectar` 별칭은 원래 있었습니다.
- 매칭 결과(dev, I3 규칙만·M3a 재평가)는 v2.6과 줄 단위로 같습니다. "글렌모렌지 더 넥타 16Y"는 여전히 후보 1개 + 확인 권장이고, 이유가 에디션 `D'Or`(`editionOnlyInProduct`)에서 일반어 "더"를 빼고 고른 경우(`ignoredWords`, 확정하지 않는 I4 규칙)로 바뀌었습니다.

## 19. v2.8 아드벡 앤솔로지 13 (2026-12-05, I5)

I3 테일오브테일즈 메뉴의 "Ardbeg Anthology"(연수 없음, 정답 unknown)가 카탈로그에 앤솔로지가 14 하나뿐이라 `ardbeg-anthology-14`로 확정되고 있었습니다(I3 FM 1). 박진우 결정(2026-12-05)으로 시리즈 첫 병 `ardbeg-anthology-13`을 넣었습니다. `version`은 `catalog_v2_8_service`입니다.

- **상품:** `Ardbeg Anthology 13` (The Harpy's Tale, 2023, ex-bourbon + 소테른 캐스크, 브랜드 `ardbeg`, edition `Anthology`, `age_years` 13, `abv` null). 상품 530 → 531, 상품 별칭 7개 추가. 14는 The Unicorn's Tale(2024, 마데이라 캐스크)로 그대로입니다. 15 The Beithir's Tale(2025)은 메뉴에 나온 적이 없어 넣지 않았습니다.
- **별칭 7개:** 표준 영문명 1(`standard`), 출처 `manual:2026-12-05` 6개(`Ardbeg Anthology The Harpy's Tale`, `Ardbeg Anthology 13 The Harpy's Tale`, `아드벡 앤솔로지 13년`, `아드벡 13년 앤솔로지`, `아드벡 앤쏠로지 13년`, `아드벡 13년 앤쏠로지`). 한국어 표기는 14의 것과 같은 꼴입니다.
- **id:** 8장 규칙(`product:ardbeg-anthology-13`, `palias:ardbeg-anthology-13:<표기>`). 다른 상품·브랜드 별칭과 정규화 충돌 0, id 중복 0.
- **매칭(규칙 + 서버 단계, M3a는 12/02 A0 캐시 재채점, 새 LLM 호출 0):** 바뀐 줄은 "Ardbeg Anthology" 하나로, 확정(14, 틀림) → 고르기(후보 13·14)입니다. I3 full·ops FM 1 → 0, Top-1·틀린 확인 권장은 그대로(dev 630/804·3, I3 full 502/646·2, I3 ops 513/646·2). dev는 줄 단위로 같고, 미라보 "아드벡(Ardbeg) 14년 앤쏠로지"도 전과 같습니다. 그 사진(`014_테일오브테일즈_07`)은 LLM 대상 줄이 하나 늘어 캐시에 없으므로 이 줄의 M3a 결과는 재지 못했습니다.
- 평가 스냅샷(`catalog_v2_eval_5bars*.json`)과 운영 DB는 고치지 않았습니다. 운영에는 배포 후 Seed catalog `dry-run` → `apply`가 필요합니다.
