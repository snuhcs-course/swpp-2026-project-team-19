# 가격 가드 사전 집계 (실험 A, 2026-12-02, API 호출 0회)

스크립트 `ai/eval/i5_price_guard_count.py`. 매칭 코드는 바꾸지 않았다. 매처는 규칙(S1+S2+S2b+S3) + 서버 단계(임베딩 후보, 연결 가드, 저장 상태)이고 LLM 층은 없다. 카탈로그는 하네스가 매장별로 만드는 것(v1.1·final 매장은 `service`, I3 매장은 `ops`).

## 정의

- **줄**: 한 사진의 메뉴 줄 하나(같은 이름의 잔·병 행은 한 줄). **정답 행**은 잔·병을 따로 센 것.
- **브랜드+연수만 적힌 줄**: 브랜드 규칙이 브랜드를 찾고 연수 말고는 남는 말이 없는 줄(`i5_p59_age_only.age_only_readings`, P59 1c와 같은 정의).
- **(a) 가격 가드가 볼 줄**: 브랜드+연수만 적힌 줄이 확정(exact_match)됐고, 확정된 상품에 **형제 상품**(같은 브랜드, 같은 연수를 받는 다른 상품)이 카탈로그에 있는 줄.
- **같은 연수대**: 같은 사진에서 적힌 연수가 ±3년 안인 다른 줄. 같은 단위·용량(잔은 잔끼리)의 가격만 비교하고, 비교할 다른 줄이 3개 이상일 때만 판단한다(그보다 적으면 "비교 불가").
- **크게 벗어남**: 그 줄 가격이 연수대 중앙값(자기 줄 제외)의 2배 초과 또는 0.5배 미만. 민감도로 1.5배 / 0.67배도 같이 적는다.
- **(c) 가드가 맞았을까**: 벗어난 줄의 정답이 확정된 상품과 다른 상품이면 맞음, 같으면 틀림(맞는 확정을 막음).

## 1. 정답 줄 수

|  | v1_1 (복춘·서로상·미라보·Beck·포레스트) | final (수이·오드비) | I3 (8곳) | 합 |
|---|---|---|---|---|
| 정답 행 (잔·병 따로) | 794 | 313 | 978 | 2085 |
| 사진 | 23 | 14 | 33 | 70 |
| 줄 | 655 | 313 | 675 | 1643 |
| 연수가 적힌 줄 | 343 | 126 | 349 | 818 |
| 확정(exact_match)된 줄 | 518 | 217 | 522 | 1257 |
| 그중 정답과 다른 상품으로 확정 (FM) | 0 | 0 | 1 | 1 |
| 카탈로그 | service (catalog_v2_7_service) | service (catalog_v2_7_service) | ops (catalog_v2_7_service) |  |

## 2. (a) 브랜드+연수만 적힌 줄

|  | v1_1 (복춘·서로상·미라보·Beck·포레스트) | final (수이·오드비) | I3 (8곳) | 합 |
|---|---|---|---|---|
| 브랜드+연수만 적힌 줄 | 219 | 102 | 274 | 595 |
| 그중 확정 | 213 | 97 | 259 | 569 |
| **(a) 그중 확정된 상품에 형제 상품이 있음** | 39 | 25 | 58 | 122 |
| (a) 중 정답 = 확정 상품 | 39 | 25 | 58 | 122 |
| (a) 중 정답 ≠ 확정 상품 (가드가 잡아야 할 줄) | 0 | 0 | 0 | 0 |
| (a) 중 확정 상품에 에디션 이름이 있음 | 3 | 3 | 7 | 13 |

## 3. (b) 같은 사진 같은 연수대에서 가격이 크게 벗어난 줄 (2배 초과 / 0.50배 미만)

|  | v1_1 (복춘·서로상·미라보·Beck·포레스트) | final (수이·오드비) | I3 (8곳) | 합 |
|---|---|---|---|---|
| 연수가 적힌 줄 중 비교 가능 | 310 | 103 | 293 | 706 |
| 그중 벗어난 줄 | 13 | 2 | 1 | 16 |
| 벗어난 줄 중 확정된 줄 | 10 | 1 | 1 | 12 |
| └ 정답 ≠ 확정 상품 (가드 맞음) | 0 | 0 | 0 | 0 |
| └ 정답 = 확정 상품 (가드 틀림) | 10 | 1 | 1 | 12 |
| (a) 줄 중 비교 가능 | 39 | 21 | 53 | 113 |
| **(a) 줄 중 벗어난 줄** | 0 | 0 | 0 | 0 |
| └ 정답 ≠ 확정 상품 (가드 맞음) | 0 | 0 | 0 | 0 |
| └ 정답 = 확정 상품 (가드 틀림) | 0 | 0 | 0 | 0 |

### 민감도 (1.5배 초과 / 0.67배 미만)

|  | v1_1 (복춘·서로상·미라보·Beck·포레스트) | final (수이·오드비) | I3 (8곳) | 합 |
|---|---|---|---|---|
| 연수가 적힌 줄 중 비교 가능 | 310 | 103 | 293 | 706 |
| 그중 벗어난 줄 | 48 | 13 | 14 | 75 |
| 벗어난 줄 중 확정된 줄 | 43 | 9 | 13 | 65 |
| └ 정답 ≠ 확정 상품 (가드 맞음) | 0 | 0 | 0 | 0 |
| └ 정답 = 확정 상품 (가드 틀림) | 43 | 9 | 13 | 65 |
| (a) 줄 중 비교 가능 | 39 | 21 | 53 | 113 |
| **(a) 줄 중 벗어난 줄** | 0 | 0 | 0 | 0 |
| └ 정답 ≠ 확정 상품 (가드 맞음) | 0 | 0 | 0 | 0 |
| └ 정답 = 확정 상품 (가드 틀림) | 0 | 0 | 0 | 0 |

## 4. (c) 벗어난 줄 목록 (주 기준, 연수가 적힌 모든 줄)

| 사진 | 줄 | 확정 상품 | 정답 | 형제 수 | 가격 / 연수대 중앙값 | 가드가 막았다면 |
|---|---|---|---|---|---|---|
| 012_Beck_03 | Yamazaki 12yo | Yamazaki 12 | Yamazaki 12 | 0 | 55,000 / 23,000 = 2.39배 (glass, 7줄) | 틀림(같은 상품) |
| 012_Beck_03 | Macallan 18yo | (ambiguous) | unknown | 0 | 80,000 / 30,000 = 2.67배 (glass, 10줄) | - |
| 011_미라보_01 | 더 위스키 에이전시(TWA) 카발란 솔리스트 올로로소 7년 | (ambiguous) | The Whisky Agency Kavalan Oloroso 7 | 0 | 41,000 / 20,000 = 2.05배 (glass, 7줄) | - |
| 011_미라보_01 | 사마롤리(Smaroli) 로얄 브라클라 14년 | Samaroli Royal Brackla 14 | Samaroli Royal Brackla 14 | 0 | 62,000 / 23,000 = 2.70배 (glass, 15줄) | 틀림(같은 상품) |
| 011_미라보_01 | 사마롤리(Smaroli) 쿨일라 13년 | Samaroli Caol Ila 13 | Samaroli Caol Ila 13 | 0 | 63,000 / 22,000 = 2.86배 (glass, 17줄) | 틀림(같은 상품) |
| 011_미라보_04 | 라프로익(Laphroaig) 18년 | Laphroaig 18 | Laphroaig 18 | 0 | 100,000 / 29,500 = 3.39배 (glass, 16줄) | 틀림(같은 상품) |
| 011_미라보_05 | 달모어(Dalmore) 18년 | The Dalmore 18 | The Dalmore 18 | 0 | 78,000 / 30,500 = 2.56배 (glass, 12줄) | 틀림(같은 상품) |
| 011_미라보_05 | 에드라두어(Edradour) 21년 캐스크 스트랭스 | Edradour 21 Cask Strength | Edradour 21 Cask Strength | 0 | 100,000 / 41,000 = 2.44배 (glass, 6줄) | 틀림(같은 상품) |
| 011_미라보_06 | 글렌알라키(Glenallachie) 18년 PX 펀천 | GlenAllachie 18 PX Puncheon | GlenAllachie 18 PX Puncheon | 1 | 68,000 / 30,500 = 2.23배 (glass, 24줄) | 틀림(같은 상품) |
| 011_미라보_09 | 산토리(Santory) 하쿠슈 12년 | (ambiguous) | Hakushu 12 | 0 | 45,000 / 17,000 = 2.65배 (glass, 4줄) | - |
| 011_미라보_09 | 산토리(Santory) 야마자키 12년 | Yamazaki 12 | Yamazaki 12 | 0 | 45,000 / 17,000 = 2.65배 (glass, 4줄) | 틀림(같은 상품) |
| 011_미라보_09 | 부쉬밀(Bushmill) 10년 | Bushmills 10 | Bushmills 10 | 0 | 14,000 / 31,500 = 0.44배 (glass, 4줄) | 틀림(같은 상품) |
| 013_포레스트_01 | 야마자키 12년 | Yamazaki 12 | Yamazaki 12 | 0 | 43,000 / 18,000 = 2.39배 (glass, 29줄) | 틀림(같은 상품) |
| 010_수이_01 | Dalmore 17y | The Dalmore 17 | The Dalmore 17 | 0 | 63,000 / 20,500 = 3.07배 (glass, 12줄) | 틀림(같은 상품) |
| 010_수이_02 | Macallan 18y Sherry cask | (ambiguous) | The Macallan 18 Sherry Oak | 0 | 55,000 / 25,000 = 2.20배 (glass, 10줄) | - |
| 015_연림 서울대입구역점_04 | 야마자키 12 | Yamazaki 12 | Yamazaki 12 | 0 | 33,000 / 16,000 = 2.06배 (glass, 9줄) | 틀림(같은 상품) |

## 5. (a) 줄 가운데 정답이 확정 상품과 다른 줄 (가드가 잡아야 할 줄) 과 그 가격

| 사진 | 줄 | 확정 상품 | 정답 | 형제 수 | 가격 / 연수대 중앙값 | 가드가 막았다면 |
|---|---|---|---|---|---|---|

## 6. (a) 줄 가운데 민감도 기준(1.5배 / 0.67배)에서 벗어난 줄

| 사진 | 줄 | 확정 상품 | 정답 | 형제 수 | 가격 / 연수대 중앙값 | 가드가 막았다면 |
|---|---|---|---|---|---|---|

## 7. (a) 줄이 확정된 상품 (많은 순)

| 확정 상품 | 줄 수 | 형제 상품 |
|---|---|---|
| Laphroaig 10 | 16 | Laphroaig 10 Cask Strength, Laphroaig 10 Sherry Oak Finish |
| Glenfiddich 12 | 14 | Glenfiddich 12 Sherry Cask Finish |
| The Dalmore 12 | 14 | The Dalmore 12 Sherry Cask Select |
| Bowmore 12 | 14 | Bowmore 12 Sherry Oak |
| GlenAllachie 12 | 12 | GlenAllachie 12 Moscatel Wood Finish |
| Arran 10 | 11 | Arran Machrie Moor 10 |
| Bowmore 15 | 9 | Bowmore 15 Sherry Oak |
| The Balvenie 12 DoubleWood | 8 | The Balvenie 12 American Oak, The Balvenie 12 Golden Cask, The Balvenie 12 Single Barrel |
| Bowmore 18 | 6 | Bowmore 18 Deep & Complex, Bowmore 18 Sherry Oak |
| Bunnahabhain 12 | 5 | Bunnahabhain 12 Cask Strength |
| BenRiach The Twelve | 4 | BenRiach The Smoky Twelve |
| Edradour 10 | 3 | Edradour 10 Single Cask Cask Strength |
| GlenAllachie 8 | 3 | GlenAllachie 8 Scottish Oak Finish |
| GlenAllachie 18 | 1 | GlenAllachie 18 PX Puncheon |
| Benromach 12 | 1 | Benromach 12 Cask Strength |
| The Balvenie 14 Caribbean Cask | 1 | The Balvenie 14 The Week of Peat |
