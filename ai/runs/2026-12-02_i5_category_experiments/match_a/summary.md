## 회차별 지표 (서버 단계 뒤 결과, 라벨 입력)

| 조건 | 모델 | 셋 | 회차 | FM (틀린 확정) | Top-1 | 틀린 확인 권장 | 확인 필요 줄/사진 (그중 고르기·등록·틀림) | confirm/choose/register/wrong | 호출/사진 | 비용/사진 | 지연 중앙 / p95 (초) | 응답 ok/parse_error/error |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| A0 | `gemini-3.1-flash-lite` | dev | r1 | 0 | 630/804 | 3 | 7.10 (2.59) | 131/52/18/5 | 0.90 (26/29) | - | 4.3 / 39.4 | 26/0/0 |
| A0 | `gemini-3.1-flash-lite` | dev | r2 | 0 | 630/804 | 3 | 7.10 (2.55) | 132/51/18/5 | 0.90 (26/29) | - | 3.2 / 17.2 | 26/0/0 |
| A0 | `gemini-3.1-flash-lite` | i3_full | r1 | 1 | 502/646 | 2 | 4.97 (1.55) | 113/40/8/3 | 0.94 (31/33) | - | 4.2 / 69.5 | 31/0/0 |
| A0 | `gemini-3.1-flash-lite` | i3_full | r2 | 1 | 502/646 | 2 | 4.97 (1.55) | 113/40/9/2 | 0.94 (31/33) | - | 5.6 / 108.3 | 31/0/0 |
| A0 | `gemini-3.1-flash-lite` | i3_ops | r1 | 1 | 513/646 | 2 | 4.64 (1.45) | 105/38/8/2 | 0.94 (31/33) | - | 3.2 / 34.7 | 31/0/0 |
| A0 | `gemini-3.1-flash-lite` | i3_ops | r2 | 1 | 513/646 | 2 | 4.64 (1.45) | 105/38/8/2 | 0.94 (31/33) | - | 4.5 / 50.2 | 31/0/0 |
| A1 | `google/gemini-3.1-flash-lite` | dev | r1 | 0 | 630/804 | 3 | 7.10 (2.48) | 134/50/18/4 | 0.90 (26/29) | $0.00216 | 3.0 / 7.4 | 26/0/0 |
| A1 | `google/gemini-3.1-flash-lite` | dev | r2 | 0 | 630/804 | 3 | 7.10 (2.59) | 131/52/18/5 | 0.90 (26/29) | $0.00192 | 2.6 / 6.2 | 26/0/0 |
| A1 | `google/gemini-3.1-flash-lite` | i3_full | r1 | 1 | 502/646 | 3 | 4.97 (1.55) | 113/40/8/3 | 0.94 (31/33) | $0.00192 | 2.5 / 6.5 | 31/0/0 |
| A1 | `google/gemini-3.1-flash-lite` | i3_full | r2 | 1 | 502/646 | 2 | 4.97 (1.52) | 114/40/8/2 | 0.94 (31/33) | $0.00152 | 2.1 / 5.3 | 31/0/0 |
| A1 | `google/gemini-3.1-flash-lite` | i3_ops | r1 | 1 | 513/646 | 2 | 4.64 (1.52) | 103/40/8/2 | 0.94 (31/33) | $0.00154 | 2.4 / 3.8 | 31/0/0 |
| A1 | `google/gemini-3.1-flash-lite` | i3_ops | r2 | 1 | 513/646 | 3 | 4.64 (1.48) | 104/39/8/2 | 0.94 (31/33) | $0.00172 | 2.3 / 5.6 | 31/0/0 |
| A2 | `google/gemini-3.8-flash` | dev | r1 | 0 | 630/804 | 3 | 7.10 (2.34) | 138/48/18/2 | 0.90 (26/29) | $0.00413 | 4.5 / 11.7 | 26/0/0 |
| A2 | `google/gemini-3.8-flash` | dev | r2 | 0 | 630/804 | 3 | 7.10 (2.24) | 141/44/18/3 | 0.90 (26/29) | $0.00377 | 5.1 / 10.7 | 26/0/0 |
| A2 | `google/gemini-3.8-flash` | i3_full | r1 | 1 | 502/646 | 2 | 4.97 (1.52) | 114/39/8/3 | 0.94 (31/33) | $0.00305 | 3.8 / 7.2 | 31/0/0 |
| A2 | `google/gemini-3.8-flash` | i3_full | r2 | 1 | 502/646 | 3 | 4.97 (1.55) | 113/39/8/4 | 0.94 (31/33) | $0.00300 | 4.9 / 8.4 | 31/0/0 |
| A2 | `google/gemini-3.8-flash` | i3_ops | r1 | 1 | 513/646 | 2 | 4.64 (1.48) | 104/39/8/2 | 0.94 (31/33) | $0.00290 | 4.2 / 6.5 | 31/0/0 |
| A2 | `google/gemini-3.8-flash` | i3_ops | r2 | 1 | 513/646 | 3 | 4.64 (1.48) | 104/39/8/2 | 0.94 (31/33) | $0.00289 | 4.1 / 15.0 | 31/0/0 |
| A3 | `openai/gpt-6.1-terra` | dev | r1 | 0 | 630/804 | 3 | 7.10 (2.38) | 137/49/18/2 | 0.90 (26/29) | $0.00315 | 8.1 / 17.8 | 26/0/0 |
| A3 | `openai/gpt-6.1-terra` | dev | r2 | 0 | 630/804 | 3 | 7.10 (2.41) | 136/50/18/2 | 0.90 (26/29) | $0.00214 | 7.1 / 17.4 | 26/0/0 |
| A3 | `openai/gpt-6.1-terra` | i3_full | r1 | 1 | 502/646 | 2 | 4.97 (1.48) | 115/39/8/2 | 0.94 (31/33) | $0.00214 | 5.7 / 12.0 | 31/0/0 |
| A3 | `openai/gpt-6.1-terra` | i3_full | r2 | 1 | 502/646 | 2 | 4.97 (1.52) | 114/41/8/1 | 0.94 (31/33) | $0.00187 | 5.6 / 10.1 | 31/0/0 |
| A3 | `openai/gpt-6.1-terra` | i3_ops | r1 | 1 | 513/646 | 3 | 4.64 (1.45) | 105/39/8/1 | 0.94 (31/33) | $0.00189 | 5.2 / 9.6 | 31/0/0 |
| A3 | `openai/gpt-6.1-terra` | i3_ops | r2 | 1 | 513/646 | 3 | 4.64 (1.45) | 105/40/8/0 | 0.94 (31/33) | $0.00160 | 5.4 / 11.3 | 31/0/0 |

## A0 대비 (같은 회차끼리)

| 조건 | 셋 | 회차 | FM 차이 | 새 틀린 확정 줄 | 사라진 맞는 확정 | 새 맞는 확정 | Top-1 차이 | 확인 필요 줄 차이 | 상태 바뀐 줄 |
|---|---|---|---|---|---|---|---|---|---|
| A1 | dev | r1 | +0 | 0 | 0 | 0 | +0 | +0 | 6 |
| A1 | dev | r2 | +0 | 0 | 0 | 0 | +0 | +0 | 1 |
| A1 | i3_full | r1 | +0 | 0 | 0 | 0 | +0 | +0 | 4 |
| A1 | i3_full | r2 | +0 | 0 | 0 | 0 | +0 | +0 | 1 |
| A1 | i3_ops | r1 | +0 | 0 | 0 | 0 | +0 | +0 | 2 |
| A1 | i3_ops | r2 | +0 | 0 | 0 | 0 | +0 | +0 | 1 |
| A2 | dev | r1 | +0 | 0 | 0 | 0 | +0 | +0 | 12 |
| A2 | dev | r2 | +0 | 0 | 0 | 0 | +0 | +0 | 13 |
| A2 | i3_full | r1 | +0 | 0 | 0 | 0 | +0 | +0 | 5 |
| A2 | i3_full | r2 | +0 | 0 | 0 | 0 | +0 | +0 | 4 |
| A2 | i3_ops | r1 | +0 | 0 | 0 | 0 | +0 | +0 | 1 |
| A2 | i3_ops | r2 | +0 | 0 | 0 | 0 | +0 | +0 | 1 |
| A3 | dev | r1 | +0 | 0 | 0 | 0 | +0 | +0 | 19 |
| A3 | dev | r2 | +0 | 0 | 0 | 0 | +0 | +0 | 19 |
| A3 | i3_full | r1 | +0 | 0 | 0 | 0 | +0 | +0 | 4 |
| A3 | i3_full | r2 | +0 | 0 | 0 | 0 | +0 | +0 | 2 |
| A3 | i3_ops | r1 | +0 | 0 | 0 | 0 | +0 | +0 | 2 |
| A3 | i3_ops | r2 | +0 | 0 | 0 | 0 | +0 | +0 | 3 |

참고(A0 안의 회차 간 흔들림, r1 대 r2): dev 1줄, i3_full 4줄, i3_ops 0줄

## 조건별 합계

| 조건 | 호출(응답) | 시도 | 입력 토큰 | 출력 토큰 | 그중 추론 | 비용 합 | finish_reason |
|---|---|---|---|---|---|---|---|
| A0 | 176 | 182 | - | - | - | - | - |
| A1 | 176 | 176 | 429310 | 154578 | 57877 | $0.3392 | {'stop': 176} |
| A2 | 176 | 176 | 427834 | 79681 | - | $0.6197 | {'stop': 176} |
| A3 | 176 | 176 | 386246 | 61130 | 7831 | $0.4013 | {'stop': 176} |

## 상태가 바뀐 줄 (A0 같은 회차 대비)

### A1 dev r1: 6줄

| 사진 | 줄 | 정답 | A0 | A1 | 판정 A0 → A1 |
|---|---|---|---|---|---|
| 011_미라보_02 | 더글라스랭(Douglaslaing) 락 아일랜드 | Douglas Laing Rock Island | ambiguous / choose (Douglas Laing Rock Island) | ambiguous / confirm (Douglas Laing Rock Island) | ambiguous_ok → ambiguous_ok |
| 011_미라보_02 | 더글라스랭(Douglaslaing) 스칼리웩 윈터 에디션 2025 | Douglas Laing Scallywag Winter Edition 2025 | ambiguous / choose (Douglas Laing Scallywag Winter Edition 2025) | ambiguous / confirm (Douglas Laing Scallywag Winter Edition 2025) | ambiguous_ok → ambiguous_ok |
| 011_미라보_05 | 에드라두어(Edradour) 10년 발렌친 | Ballechin 10 | ambiguous / wrong (Edradour 10) | ambiguous / choose (Edradour 10) | ambiguous_bad → ambiguous_ok |
| 011_미라보_07 | 우드포드 리저브(Woodford Reserve) 더블 X.O | Woodford Reserve Double XO Blend | ambiguous / confirm (Woodford Reserve Double XO Blend) | ambiguous / choose (Woodford Reserve) | ambiguous_ok → ambiguous_ok |
| 011_미라보_08 | 미셸쿠브어(Michel Couveur) 오버에이지드 | Michel Couvreur Overaged | ambiguous / choose (Michel Couvreur Overaged) | ambiguous / confirm (Michel Couvreur Overaged) | ambiguous_ok → ambiguous_ok |
| 009_오드비_05 | 기린 싱글브렌디드 후지 | Kirin Fuji Single Blended | ambiguous / choose (Kirin Fuji Single Blended) | ambiguous / confirm (Kirin Fuji Single Blended) | ambiguous_ok → ambiguous_ok |

### A1 dev r2: 1줄

| 사진 | 줄 | 정답 | A0 | A1 | 판정 A0 → A1 |
|---|---|---|---|---|---|
| 011_미라보_07 | 우드포드 리저브(Woodford Reserve) 더블 X.O | Woodford Reserve Double XO Blend | ambiguous / confirm (Woodford Reserve Double XO Blend) | ambiguous / choose (Woodford Reserve) | ambiguous_ok → ambiguous_ok |

### A1 i3_full r1: 4줄

| 사진 | 줄 | 정답 | A0 | A1 | 판정 A0 → A1 |
|---|---|---|---|---|---|
| 015_연림 서울대입구역점_02 | 닛카 요이치 | Yoichi Single Malt | ambiguous / choose (Yoichi Single Malt) | ambiguous / confirm (Yoichi Single Malt) | ambiguous_ok → ambiguous_ok |
| 019_쏘댓page2_06 | 글랜알라키 10CS | GlenAllachie 10 Cask Strength | ambiguous / confirm (GlenAllachie 10 Cask Strength) | ambiguous / choose (GlenAllachie 10 Cask Strength Batch 13) | ambiguous_ok → ambiguous_ok |
| 020_네스트_01 | 스모키 스캇 | Smoky Scot Islay Single Malt | ambiguous / wrong (Yamazaki Smoky Batch) | ambiguous / confirm (Smoky Scot Islay Single Malt) | ambiguous_bad → ambiguous_ok |
| 021_무용의 유용_01 | 닛카 프론티어 | Nikka Frontier | ambiguous / confirm (Nikka Frontier) | ambiguous / wrong (Nikka From The Barrel) | ambiguous_ok → ambiguous_bad |

### A1 i3_full r2: 1줄

| 사진 | 줄 | 정답 | A0 | A1 | 판정 A0 → A1 |
|---|---|---|---|---|---|
| 016_연림 봉천역점_01 | 막탈라 마라 CS | Mac-Talla Mara Cask Strength | unmatched / register (-) | ambiguous / confirm (Mac-Talla Mara Cask Strength) | unmatched → ambiguous_ok |

### A1 i3_ops r1: 2줄

| 사진 | 줄 | 정답 | A0 | A1 | 판정 A0 → A1 |
|---|---|---|---|---|---|
| 014_테일오브테일즈_03 | 1776 Rye | James E. Pepper 1776 Straight Rye | ambiguous / confirm (James E. Pepper 1776 Straight Rye) | ambiguous / choose (James E. Pepper 1776 Straight Rye) | ambiguous_ok → ambiguous_ok |
| 016_연림 봉천역점_01 | 엘리먼츠 오브 아일라 FP | Elements of Islay Peat Full Proof | ambiguous / confirm (Elements of Islay Peat Full Proof) | ambiguous / choose (Elements of Islay Sherry Cask) | ambiguous_ok → ambiguous_ok |

### A1 i3_ops r2: 1줄

| 사진 | 줄 | 정답 | A0 | A1 | 판정 A0 → A1 |
|---|---|---|---|---|---|
| 016_연림 봉천역점_01 | 엘리먼츠 오브 아일라 FP | Elements of Islay Peat Full Proof | ambiguous / confirm (Elements of Islay Peat Full Proof) | ambiguous / choose (Elements of Islay Sherry Cask) | ambiguous_ok → ambiguous_ok |

### A2 dev r1: 12줄

| 사진 | 줄 | 정답 | A0 | A2 | 판정 A0 → A2 |
|---|---|---|---|---|---|
| 011_미라보_02 | 더글라스랭(Douglaslaing) 락 아일랜드 | Douglas Laing Rock Island | ambiguous / choose (Douglas Laing Rock Island) | ambiguous / confirm (Douglas Laing Rock Island) | ambiguous_ok → ambiguous_ok |
| 011_미라보_04 | 보모어(Bowmore) 18년 딥 앤 컴플렉스 | Bowmore 18 Deep & Complex | ambiguous / choose (Bowmore 18 Deep & Complex) | ambiguous / confirm (Bowmore 18 Deep & Complex) | ambiguous_ok → ambiguous_ok |
| 011_미라보_05 | 에드라두어(Edradour) 10년 발렌친 | Ballechin 10 | ambiguous / wrong (Edradour 10) | ambiguous / choose (Edradour 10) | ambiguous_bad → ambiguous_ok |
| 011_미라보_08 | 미셸쿠브어(Michel Couveur) 오버에이지드 | Michel Couvreur Overaged | ambiguous / choose (Michel Couvreur Overaged) | ambiguous / confirm (Michel Couvreur Overaged) | ambiguous_ok → ambiguous_ok |
| 010_수이_04 | Eld Vatten 11y (브룩라디) | Svenska Eldvatten Bruichladdich 11 | ambiguous / wrong (Bruichladdich 18) | ambiguous / choose (Svenska Eldvatten Bruichladdich 11) | ambiguous_bad → ambiguous_ok |
| 010_수이_04 | Eld Vatten 14y (벤네비스) | Svenska Eldvatten Ben Nevis 14 | ambiguous / choose (Svenska Eldvatten Ben Nevis 14) | ambiguous / confirm (Svenska Eldvatten Ben Nevis 14) | ambiguous_ok → ambiguous_ok |
| 010_수이_04 | 김과장 #4 (클라이넬리쉬) | Kim Gwajang #4 Clynelish | ambiguous / wrong (Clynelish 14) | ambiguous / choose (Kim Gwajang #4 Clynelish) | ambiguous_bad → ambiguous_ok |
| 009_오드비_01 | 사부로마루3 여황제 | Saburomaru III The Empress | ambiguous / choose (Saburomaru III The Empress) | ambiguous / confirm (Saburomaru III The Empress) | ambiguous_ok → ambiguous_ok |
| 009_오드비_01 | 사부로마루4 황제 | Saburomaru IV The Emperor | ambiguous / choose (Saburomaru IV The Emperor) | ambiguous / confirm (Saburomaru IV The Emperor) | ambiguous_ok → ambiguous_ok |
| 009_오드비_01 | 사부로마루6 연인 | Saburomaru VI The Lovers | ambiguous / choose (Saburomaru VI The Lovers) | ambiguous / confirm (Saburomaru VI The Lovers) | ambiguous_ok → ambiguous_ok |
| 009_오드비_01 | 사부로마루7 전차 | Saburomaru VII The Chariot | ambiguous / choose (Saburomaru VII The Chariot) | ambiguous / confirm (Saburomaru VII The Chariot) | ambiguous_ok → ambiguous_ok |
| 009_오드비_08 | 글렌모렌지 컨타루반 | Glenmorangie Quinta Ruban | ambiguous / confirm (Glenmorangie Quinta Ruban) | ambiguous / choose (Glenmorangie Quinta Ruban) | ambiguous_ok → ambiguous_ok |

### A2 dev r2: 13줄

| 사진 | 줄 | 정답 | A0 | A2 | 판정 A0 → A2 |
|---|---|---|---|---|---|
| 011_미라보_02 | 더글라스랭(Douglaslaing) 락 아일랜드 | Douglas Laing Rock Island | ambiguous / choose (Douglas Laing Rock Island) | ambiguous / confirm (Douglas Laing Rock Island) | ambiguous_ok → ambiguous_ok |
| 011_미라보_02 | 더글라스랭(Douglaslaing) 골드론 | Douglas Laing The Gauldrons | ambiguous / choose (Douglas Laing Rock Island) | ambiguous / confirm (Douglas Laing The Gauldrons) | ambiguous_ok → ambiguous_ok |
| 011_미라보_02 | 더글라스랭(Douglaslaing) 스칼리웩 윈터 에디션 2025 | Douglas Laing Scallywag Winter Edition 2025 | ambiguous / choose (Douglas Laing Scallywag Winter Edition 2025) | ambiguous / confirm (Douglas Laing Scallywag Winter Edition 2025) | ambiguous_ok → ambiguous_ok |
| 011_미라보_04 | 보모어(Bowmore) 18년 딥 앤 컴플렉스 | Bowmore 18 Deep & Complex | ambiguous / choose (Bowmore 18 Deep & Complex) | ambiguous / confirm (Bowmore 18 Deep & Complex) | ambiguous_ok → ambiguous_ok |
| 011_미라보_05 | 에드라두어(Edradour) 10년 발렌친 | Ballechin 10 | ambiguous / wrong (Edradour 10) | ambiguous / choose (Edradour 10) | ambiguous_bad → ambiguous_ok |
| 010_수이_04 | Eld Vatten 11y (브룩라디) | Svenska Eldvatten Bruichladdich 11 | ambiguous / wrong (Bruichladdich 18) | ambiguous / choose (Svenska Eldvatten Bruichladdich 11) | ambiguous_bad → ambiguous_ok |
| 010_수이_04 | Eld Vatten 14y (벤네비스) | Svenska Eldvatten Ben Nevis 14 | ambiguous / choose (Svenska Eldvatten Ben Nevis 14) | ambiguous / confirm (Svenska Eldvatten Ben Nevis 14) | ambiguous_ok → ambiguous_ok |
| 009_오드비_01 | 사부로마루3 여황제 | Saburomaru III The Empress | ambiguous / choose (Saburomaru III The Empress) | ambiguous / confirm (Saburomaru III The Empress) | ambiguous_ok → ambiguous_ok |
| 009_오드비_01 | 사부로마루4 황제 | Saburomaru IV The Emperor | ambiguous / choose (Saburomaru IV The Emperor) | ambiguous / confirm (Saburomaru IV The Emperor) | ambiguous_ok → ambiguous_ok |
| 009_오드비_01 | 사부로마루6 연인 | Saburomaru VI The Lovers | ambiguous / choose (Saburomaru VI The Lovers) | ambiguous / confirm (Saburomaru VI The Lovers) | ambiguous_ok → ambiguous_ok |
| 009_오드비_01 | 사부로마루7 전차 | Saburomaru VII The Chariot | ambiguous / choose (Saburomaru VII The Chariot) | ambiguous / confirm (Saburomaru VII The Chariot) | ambiguous_ok → ambiguous_ok |
| 009_오드비_01 | TWA 맥더프13 잔혹동화 | The Whisky Agency Macduff 13 | ambiguous / choose (The Whisky Agency Macduff 13) | ambiguous / confirm (The Whisky Agency Macduff 13) | ambiguous_ok → ambiguous_ok |
| 009_오드비_08 | 글렌모렌지 컨타루반 | Glenmorangie Quinta Ruban | ambiguous / confirm (Glenmorangie Quinta Ruban) | ambiguous / choose (Glenmorangie Quinta Ruban) | ambiguous_ok → ambiguous_ok |

### A2 i3_full r1: 5줄

| 사진 | 줄 | 정답 | A0 | A2 | 판정 A0 → A2 |
|---|---|---|---|---|---|
| 014_테일오브테일즈_04 | Elements of Islay — 가마뫼 | Elements of Islay Gamamoe | ambiguous / choose (Elements of Islay Sherry Cask) | ambiguous / confirm (Elements of Islay Gamamoe) | ambiguous_ok → ambiguous_ok |
| 015_연림 서울대입구역점_02 | 스모키스캇 | Smoky Scot Islay Single Malt | ambiguous / confirm (Smoky Scot Islay Single Malt) | ambiguous / wrong (Yamazaki Smoky Batch) | ambiguous_ok → ambiguous_bad |
| 015_연림 서울대입구역점_02 | 닛카 요이치 | Yoichi Single Malt | ambiguous / choose (Yoichi Single Malt) | ambiguous / confirm (Yoichi Single Malt) | ambiguous_ok → ambiguous_ok |
| 019_쏘댓page2_06 | 글랜알라키 10CS | GlenAllachie 10 Cask Strength | ambiguous / confirm (GlenAllachie 10 Cask Strength) | ambiguous / choose (GlenAllachie 10 Cask Strength Batch 13) | ambiguous_ok → ambiguous_ok |
| 020_네스트_01 | 스모키 스캇 | Smoky Scot Islay Single Malt | ambiguous / wrong (Yamazaki Smoky Batch) | ambiguous / confirm (Smoky Scot Islay Single Malt) | ambiguous_bad → ambiguous_ok |

### A2 i3_full r2: 4줄

| 사진 | 줄 | 정답 | A0 | A2 | 판정 A0 → A2 |
|---|---|---|---|---|---|
| 014_테일오브테일즈_04 | Elements of Islay — 가마뫼 | Elements of Islay Gamamoe | ambiguous / choose (Elements of Islay Sherry Cask) | ambiguous / confirm (Elements of Islay Gamamoe) | ambiguous_ok → ambiguous_ok |
| 015_연림 서울대입구역점_02 | 스모키스캇 | Smoky Scot Islay Single Malt | ambiguous / confirm (Smoky Scot Islay Single Malt) | ambiguous / wrong (Yamazaki Smoky Batch) | ambiguous_ok → ambiguous_bad |
| 016_연림 봉천역점_01 | 막탈라 마라 CS | Mac-Talla Mara Cask Strength | unmatched / register (-) | ambiguous / confirm (Mac-Talla Mara Cask Strength) | unmatched → ambiguous_ok |
| 020_네스트_01 | 스모키 스캇 | Smoky Scot Islay Single Malt | ambiguous / confirm (Smoky Scot Islay Single Malt) | ambiguous / wrong (Yamazaki Smoky Batch) | ambiguous_ok → ambiguous_bad |

### A2 i3_ops r1: 1줄

| 사진 | 줄 | 정답 | A0 | A2 | 판정 A0 → A2 |
|---|---|---|---|---|---|
| 016_연림 봉천역점_01 | 엘리먼츠 오브 아일라 FP | Elements of Islay Peat Full Proof | ambiguous / confirm (Elements of Islay Peat Full Proof) | ambiguous / choose (Elements of Islay Sherry Cask) | ambiguous_ok → ambiguous_ok |

### A2 i3_ops r2: 1줄

| 사진 | 줄 | 정답 | A0 | A2 | 판정 A0 → A2 |
|---|---|---|---|---|---|
| 016_연림 봉천역점_01 | 엘리먼츠 오브 아일라 FP | Elements of Islay Peat Full Proof | ambiguous / confirm (Elements of Islay Peat Full Proof) | ambiguous / choose (Elements of Islay Sherry Cask) | ambiguous_ok → ambiguous_ok |

### A3 dev r1: 19줄

| 사진 | 줄 | 정답 | A0 | A3 | 판정 A0 → A3 |
|---|---|---|---|---|---|
| 011_미라보_02 | 글렌가일(Glengyle) 해빌리 피티드 | Kilkerran Heavily Peated | ambiguous / confirm (Kilkerran Heavily Peated) | ambiguous / choose (Kilkerran Heavily Peated) | ambiguous_ok → ambiguous_ok |
| 011_미라보_02 | 더글라스랭(Douglaslaing) 락 아일랜드 | Douglas Laing Rock Island | ambiguous / choose (Douglas Laing Rock Island) | ambiguous / confirm (Douglas Laing Rock Island) | ambiguous_ok → ambiguous_ok |
| 011_미라보_02 | 더글라스랭(Douglaslaing) 골드론 | Douglas Laing The Gauldrons | ambiguous / choose (Douglas Laing Rock Island) | ambiguous / confirm (Douglas Laing The Gauldrons) | ambiguous_ok → ambiguous_ok |
| 011_미라보_02 | 더글라스랭(Douglaslaing) 스칼리웩 윈터 에디션 2025 | Douglas Laing Scallywag Winter Edition 2025 | ambiguous / choose (Douglas Laing Scallywag Winter Edition 2025) | ambiguous / confirm (Douglas Laing Scallywag Winter Edition 2025) | ambiguous_ok → ambiguous_ok |
| 011_미라보_04 | 글렌드로낙(Glendronach) 오드 투더 발리 | GlenDronach Ode to the Valley | ambiguous / choose (GlenDronach Ode to the Valley) | ambiguous / confirm (GlenDronach Ode to the Valley) | ambiguous_ok → ambiguous_ok |
| 011_미라보_05 | 에드라두어(Edradour) 10년 발렌친 | Ballechin 10 | ambiguous / wrong (Edradour 10) | ambiguous / choose (Edradour 10) | ambiguous_bad → ambiguous_ok |
| 011_미라보_07 | 우드포드 리저브(Woodford Reserve) 더블 X.O | Woodford Reserve Double XO Blend | ambiguous / confirm (Woodford Reserve Double XO Blend) | ambiguous / choose (Woodford Reserve) | ambiguous_ok → ambiguous_ok |
| 011_미라보_08 | 미셸쿠브어(Michel Couveur) 오버에이지드 | Michel Couvreur Overaged | ambiguous / choose (Michel Couvreur Overaged) | ambiguous / confirm (Michel Couvreur Overaged) | ambiguous_ok → ambiguous_ok |
| 011_미라보_08 | 잭다니엘(Jack Daniel) 넘버 7 | Jack Daniel's Old No.7 | ambiguous / confirm (Jack Daniel's Old No.7) | ambiguous / choose (Jack Daniel's Old No.7) | ambiguous_ok → ambiguous_ok |
| 011_미라보_08 | 버팔로 트레이스(Buffalo Trace) 웰러 스페셜 리저브 | W.L. Weller Special Reserve | ambiguous / confirm (W.L. Weller Special Reserve) | ambiguous / choose (Buffalo Trace) | ambiguous_ok → ambiguous_ok |
| 011_미라보_08 | 버팔로 트레이스(Buffalo Trace) 웰러 12년 | W.L. Weller 12 | ambiguous / confirm (W.L. Weller 12) | ambiguous / choose (Buffalo Trace) | ambiguous_ok → ambiguous_ok |
| 010_수이_04 | Eld Vatten 11y (브룩라디) | Svenska Eldvatten Bruichladdich 11 | ambiguous / wrong (Bruichladdich 18) | ambiguous / choose (Svenska Eldvatten Bruichladdich 11) | ambiguous_bad → ambiguous_ok |
| 010_수이_04 | Eld Vatten 14y (벤네비스) | Svenska Eldvatten Ben Nevis 14 | ambiguous / choose (Svenska Eldvatten Ben Nevis 14) | ambiguous / confirm (Svenska Eldvatten Ben Nevis 14) | ambiguous_ok → ambiguous_ok |
| 010_수이_04 | 김과장 #4 (클라이넬리쉬) | Kim Gwajang #4 Clynelish | ambiguous / wrong (Clynelish 14) | ambiguous / choose (Kim Gwajang #4 Clynelish) | ambiguous_bad → ambiguous_ok |
| 009_오드비_01 | 사부로마루3 여황제 | Saburomaru III The Empress | ambiguous / choose (Saburomaru III The Empress) | ambiguous / confirm (Saburomaru III The Empress) | ambiguous_ok → ambiguous_ok |
| 009_오드비_01 | 사부로마루4 황제 | Saburomaru IV The Emperor | ambiguous / choose (Saburomaru IV The Emperor) | ambiguous / confirm (Saburomaru IV The Emperor) | ambiguous_ok → ambiguous_ok |
| 009_오드비_01 | 사부로마루6 연인 | Saburomaru VI The Lovers | ambiguous / choose (Saburomaru VI The Lovers) | ambiguous / confirm (Saburomaru VI The Lovers) | ambiguous_ok → ambiguous_ok |
| 009_오드비_01 | 사부로마루7 전차 | Saburomaru VII The Chariot | ambiguous / choose (Saburomaru VII The Chariot) | ambiguous / confirm (Saburomaru VII The Chariot) | ambiguous_ok → ambiguous_ok |
| 009_오드비_09 | 시그나토리 노스 브리티쉬 싱글그레인34 / 행사 | Signatory Vintage North British 34 | ambiguous / choose (Signatory Vintage North British 34) | ambiguous / confirm (Signatory Vintage North British 34) | ambiguous_ok → ambiguous_ok |

### A3 dev r2: 19줄

| 사진 | 줄 | 정답 | A0 | A3 | 판정 A0 → A3 |
|---|---|---|---|---|---|
| 011_미라보_02 | 글렌가일(Glengyle) 해빌리 피티드 | Kilkerran Heavily Peated | ambiguous / confirm (Kilkerran Heavily Peated) | ambiguous / choose (Kilkerran Heavily Peated) | ambiguous_ok → ambiguous_ok |
| 011_미라보_02 | 더글라스랭(Douglaslaing) 락 아일랜드 | Douglas Laing Rock Island | ambiguous / choose (Douglas Laing Rock Island) | ambiguous / confirm (Douglas Laing Rock Island) | ambiguous_ok → ambiguous_ok |
| 011_미라보_02 | 더글라스랭(Douglaslaing) 스칼리웩 윈터 에디션 2025 | Douglas Laing Scallywag Winter Edition 2025 | ambiguous / choose (Douglas Laing Scallywag Winter Edition 2025) | ambiguous / confirm (Douglas Laing Scallywag Winter Edition 2025) | ambiguous_ok → ambiguous_ok |
| 011_미라보_04 | 글렌드로낙(Glendronach) 오드 투더 발리 | GlenDronach Ode to the Valley | ambiguous / choose (GlenDronach Ode to the Valley) | ambiguous / confirm (GlenDronach Ode to the Valley) | ambiguous_ok → ambiguous_ok |
| 011_미라보_05 | 에드라두어(Edradour) 10년 발렌친 | Ballechin 10 | ambiguous / wrong (Edradour 10) | ambiguous / choose (Edradour 10) | ambiguous_bad → ambiguous_ok |
| 011_미라보_07 | 우드포드 리저브(Woodford Reserve) 더블 X.O | Woodford Reserve Double XO Blend | ambiguous / confirm (Woodford Reserve Double XO Blend) | ambiguous / choose (Woodford Reserve) | ambiguous_ok → ambiguous_ok |
| 011_미라보_08 | 버팔로 트레이스(Buffalo Trace) 웰러 스페셜 리저브 | W.L. Weller Special Reserve | ambiguous / confirm (W.L. Weller Special Reserve) | ambiguous / choose (Buffalo Trace) | ambiguous_ok → ambiguous_ok |
| 011_미라보_08 | 버팔로 트레이스(Buffalo Trace) 웰러 12년 | W.L. Weller 12 | ambiguous / confirm (W.L. Weller 12) | ambiguous / choose (Buffalo Trace) | ambiguous_ok → ambiguous_ok |
| 010_수이_04 | Eld Vatten 11y (브룩라디) | Svenska Eldvatten Bruichladdich 11 | ambiguous / wrong (Bruichladdich 18) | ambiguous / choose (Svenska Eldvatten Bruichladdich 11) | ambiguous_bad → ambiguous_ok |
| 010_수이_04 | Eld Vatten 14y (벤네비스) | Svenska Eldvatten Ben Nevis 14 | ambiguous / choose (Svenska Eldvatten Ben Nevis 14) | ambiguous / confirm (Svenska Eldvatten Ben Nevis 14) | ambiguous_ok → ambiguous_ok |
| 010_수이_04 | 김과장 #4 (클라이넬리쉬) | Kim Gwajang #4 Clynelish | ambiguous / wrong (Clynelish 14) | ambiguous / choose (Kim Gwajang #4 Clynelish) | ambiguous_bad → ambiguous_ok |
| 009_오드비_01 | 사부로마루3 여황제 | Saburomaru III The Empress | ambiguous / choose (Saburomaru III The Empress) | ambiguous / confirm (Saburomaru III The Empress) | ambiguous_ok → ambiguous_ok |
| 009_오드비_01 | 사부로마루4 황제 | Saburomaru IV The Emperor | ambiguous / choose (Saburomaru IV The Emperor) | ambiguous / confirm (Saburomaru IV The Emperor) | ambiguous_ok → ambiguous_ok |
| 009_오드비_01 | 사부로마루6 연인 | Saburomaru VI The Lovers | ambiguous / choose (Saburomaru VI The Lovers) | ambiguous / confirm (Saburomaru VI The Lovers) | ambiguous_ok → ambiguous_ok |
| 009_오드비_01 | 사부로마루7 전차 | Saburomaru VII The Chariot | ambiguous / choose (Saburomaru VII The Chariot) | ambiguous / confirm (Saburomaru VII The Chariot) | ambiguous_ok → ambiguous_ok |
| 009_오드비_03 | 캠벨타운 싱글몰트 글렌스코샤12 | Glen Scotia 12 | ambiguous / confirm (Glen Scotia 12) | ambiguous / choose (Glen Scotia 12) | ambiguous_ok → ambiguous_ok |
| 009_오드비_03 | 캠벨타운 글렌스코샤15 | Glen Scotia 15 | ambiguous / confirm (Glen Scotia 15) | ambiguous / choose (Glen Scotia 15) | ambiguous_ok → ambiguous_ok |
| 009_오드비_05 | 기린 싱글브렌디드 후지 | Kirin Fuji Single Blended | ambiguous / choose (Kirin Fuji Single Blended) | ambiguous / confirm (Kirin Fuji Single Blended) | ambiguous_ok → ambiguous_ok |
| 009_오드비_09 | 시그나토리 노스 브리티쉬 싱글그레인34 / 행사 | Signatory Vintage North British 34 | ambiguous / choose (Signatory Vintage North British 34) | ambiguous / confirm (Signatory Vintage North British 34) | ambiguous_ok → ambiguous_ok |

### A3 i3_full r1: 4줄

| 사진 | 줄 | 정답 | A0 | A3 | 판정 A0 → A3 |
|---|---|---|---|---|---|
| 014_테일오브테일즈_04 | Elements of Islay — 가마뫼 | Elements of Islay Gamamoe | ambiguous / choose (Elements of Islay Sherry Cask) | ambiguous / confirm (Elements of Islay Gamamoe) | ambiguous_ok → ambiguous_ok |
| 015_연림 서울대입구역점_02 | 닛카 요이치 | Yoichi Single Malt | ambiguous / choose (Yoichi Single Malt) | ambiguous / confirm (Yoichi Single Malt) | ambiguous_ok → ambiguous_ok |
| 019_쏘댓page2_06 | 글랜알라키 10CS | GlenAllachie 10 Cask Strength | ambiguous / confirm (GlenAllachie 10 Cask Strength) | ambiguous / choose (GlenAllachie 10 Cask Strength Batch 13) | ambiguous_ok → ambiguous_ok |
| 020_네스트_01 | 스모키 스캇 | Smoky Scot Islay Single Malt | ambiguous / wrong (Yamazaki Smoky Batch) | ambiguous / confirm (Smoky Scot Islay Single Malt) | ambiguous_bad → ambiguous_ok |

### A3 i3_full r2: 2줄

| 사진 | 줄 | 정답 | A0 | A3 | 판정 A0 → A3 |
|---|---|---|---|---|---|
| 016_연림 봉천역점_01 | 막탈라 마라 CS | Mac-Talla Mara Cask Strength | unmatched / register (-) | ambiguous / confirm (Mac-Talla Mara Cask Strength) | unmatched → ambiguous_ok |
| 017_리틀 갤러리_01 | 와일드 터키 버번 / Wild Turkey Bourbon | Wild Turkey 81 | ambiguous / wrong (Wild Turkey 12) | ambiguous / choose (Wild Turkey 12) | ambiguous_bad → ambiguous_ok |

### A3 i3_ops r1: 2줄

| 사진 | 줄 | 정답 | A0 | A3 | 판정 A0 → A3 |
|---|---|---|---|---|---|
| 016_연림 봉천역점_01 | 엘리먼츠 오브 아일라 FP | Elements of Islay Peat Full Proof | ambiguous / confirm (Elements of Islay Peat Full Proof) | ambiguous / choose (Elements of Islay Sherry Cask) | ambiguous_ok → ambiguous_ok |
| 019_쏘댓page2_06 | 글랜드로낙 OTD | GlenDronach Ode to the Dark | ambiguous / wrong (GlenDronach 12) | ambiguous / confirm (GlenDronach Ode to the Dark) | ambiguous_bad → ambiguous_ok |

### A3 i3_ops r2: 3줄

| 사진 | 줄 | 정답 | A0 | A3 | 판정 A0 → A3 |
|---|---|---|---|---|---|
| 016_연림 봉천역점_01 | 엘리먼츠 오브 아일라 FP | Elements of Islay Peat Full Proof | ambiguous / confirm (Elements of Islay Peat Full Proof) | ambiguous / choose (Elements of Islay Sherry Cask) | ambiguous_ok → ambiguous_ok |
| 017_리틀 갤러리_01 | 와일드 터키 버번 / Wild Turkey Bourbon | Wild Turkey 81 | ambiguous / wrong (Wild Turkey 12) | ambiguous / choose (Wild Turkey 12) | ambiguous_bad → ambiguous_ok |
| 019_쏘댓page2_06 | 글랜드로낙 OTD | GlenDronach Ode to the Dark | ambiguous / wrong (GlenDronach 12) | ambiguous / confirm (GlenDronach Ode to the Dark) | ambiguous_bad → ambiguous_ok |

