# BottleMap 메뉴 이미지 AI 추출과 상품 매칭 흐름

## 1 문서 목적

이 문서는 BottleMap에서 운영자가 메뉴판 사진을 업로드한 뒤 AI가 메뉴 정보를 추출하고, 기존 브랜드 및 상품과 매칭하거나 신규 브랜드와 상품을 등록하는 전체 흐름을 설명한다. 프론트엔드, 백엔드, AI 사이의 요청과 응답을 먼저 정의하고, 각 단계에서 현재 DBML의 어떤 테이블과 필드가 생성되거나 갱신되는지 연결한다.

프론트엔드와 백엔드 사이의 구체적인 HTTP 계약은 [frontend_backend_api_spec.md](frontend_backend_api_spec.md)에 별도로 정의한다.

이 문서의 핵심 원칙은 다음과 같다.

- 프론트엔드는 사진 업로드와 운영자 검수를 담당한다.
- 백엔드는 작업 상태, DB 저장, 정규화, 후보 생성, 검증과 최종 반영을 담당한다.
- AI는 이미지 정보 추출과 애매한 후보의 재정렬을 지원하지만 DB를 직접 읽거나 수정하지 않는다.
- AI 결과만으로 상품을 자동 생성하거나 현재 메뉴판에 게시하지 않는다.
- 기존 상품 연결과 신규 상품 생성은 운영자 검수 후 확정한다.
- `normalized_alias`는 프론트엔드나 AI가 아니라 백엔드의 공통 정규화 함수가 생성한다.

전체 흐름은 다음과 같다.

```text
프론트엔드
  → 메뉴 등록 작업 생성 및 사진 업로드
백엔드
  → 이미지 보관 및 AI 실행 작업 생성
AI
  → 상품명 가격 용량 등 구조화 결과 반환
백엔드
  → extracted_items와 options 저장 및 기존 상품 후보 검색
필요한 경우 AI
  → 복수의 기존 상품 후보 비교 및 재정렬
백엔드
  → 신규 상품 제안 및 임시 diff 생성
프론트엔드
  → 항목 역할, 상품 연결, 가격·용량 옵션, 신규 등록 제안, 임시 diff를 한 화면에서 통합 검수
백엔드
  → 최종 요청을 재검증하고 diff를 다시 계산
  → brands products aliases와 현재 메뉴판을 하나의 트랜잭션으로 반영
```

이 문서의 API 경로와 JSON 형식은 현재 논리 스키마를 구현하기 위한 권장 예시이며 확정 API 명세는 아니다.

## 2 구성 요소별 책임

### 2.1 프론트엔드

프론트엔드는 다음 작업을 담당한다.

- 업장 선택
- `full_replace` 또는 `partial_update` 선택
- 메뉴판 사진 여러 장 업로드
- AI 처리 상태 표시
- 이미지별 추출 결과 표시
- 상품 후보와 매칭 점수 표시
- 추출 상품명 가격 용량 수정
- 기존 상품 검색 및 선택
- 신규 브랜드 및 상품 등록 요청
- 현재 메뉴판과 새 결과의 diff 확인
- 변경별 적용 또는 무시 결정
- 위 결정을 한 화면에서 검수하고 한 번의 최종 요청으로 제출

### 2.2 백엔드

백엔드는 다음 작업을 담당한다.

- 사용자 인증 및 권한 확인: `users.user_type = operator`이거나 해당 업장의 현재 업주(`bar_owners`)
- `menu_imports`와 `menu_images` 생성
- 원본 이미지의 객체 저장소 보관
- AI 실행 작업 큐 관리
- AI 요청 생성 및 응답 검증
- `extraction_runs`, `extracted_items`, `extracted_options` 저장
- 상품명 및 별칭 정규화
- 브랜드 및 상품 후보 검색
- 임베딩과 LLM을 이용한 후보 재정렬
- `resolution_candidates` 저장
- 운영자 검수 결과 저장
- 신규 `brands`, `brand_aliases`, `products`, `product_aliases` 생성
- 현재 메뉴판과의 임시 `menu_import_changes` 생성
- 통합 검수 제출 시 diff 재계산과 확정된 변경의 원자적 반영

### 2.3 AI

AI는 다음 역할만 수행한다.

1. 메뉴 이미지에서 상품명 가격 용량 에디션 연수 도수 등의 후보를 추출한다.
2. 백엔드 규칙만으로 구분하기 어려운 기존 상품 후보를 재정렬한다.

## 3 단일 메뉴 등록 요청과 비동기 AI 시작

프론트엔드는 메뉴 등록 정보와 이미지들을 한 번의 요청으로 전송한다. 백엔드는 같은 요청 안에서 원본 이미지 저장, menu_imports 및 menu_images 생성, extraction_runs 생성과 AI 작업 예약까지 수행한다.

AI 결과가 나올 때까지 HTTP 연결을 유지하지는 않는다. 백엔드는 작업을 예약한 직후 202 Accepted와 menuImportId를 반환하고, AI 처리는 별도 워커가 비동기로 진행한다.

~~~text
프론트엔드의 한 번의 요청
→ 요청/이미지 검증
→ 객체 저장소 업로드
→ menu_imports 생성
→ menu_images 생성
→ extraction_runs 생성
→ AI 작업 큐 등록
→ 202 Accepted 응답
→ 비동기 AI 처리
→ 프론트엔드가 백엔드에 작업 상태 조회
~~~

### 3.1 프론트엔드 단일 요청

~~~http
POST /api/bars/{barId}/menu-imports
Authorization: Bearer <access-token>
Idempotency-Key: <고유 요청 키>
Content-Type: multipart/form-data
~~~

~~~text
mode       = full_replace
ownerNote  = 2026년 9월 메뉴판
images[]   = menu-page-1.jpg
images[]   = menu-page-2.jpg
~~~

백엔드는 먼저 로그인 사용자가 operator이거나 해당 업장의 현재 업주인지 확인한다.

업로드 제한은 다음과 같다.

~~~text
허용 형식       JPEG PNG
사진 최대 개수  15장
사진당 최대 크기 10MB
전체 최대 크기  60MB
~~~

파일 형식은 확장자가 아니라 파일 내용으로 판별하며, 선언한 MIME 형식과 다르면 거절한다(`415 UNSUPPORTED_IMAGE_TYPE`). AI 추출 모듈이 JPEG와 PNG만 모델에 보내므로 HEIC 같은 다른 형식은 받지 않는다. 안드로이드 앱은 다른 형식의 사진을 JPEG로 바꿔 올린다.

### 3.1.1 업주 신청 승인으로 시작하는 작업

업주 신청에 메뉴판 사진이 첨부되어 있으면(API 명세 3.11.15), 운영자가 신청을 승인할 때 백엔드가 그 사진으로 메뉴 등록 작업을 직접 만든다(API 명세 3.11.7). 프론트엔드의 업로드 요청은 없다.

- 사진은 이미 객체 저장소에 있으므로 3.2의 요청 검증과 3.3의 업로드를 건너뛰고, 3.4부터 같은 방식으로 `menu_imports`, `menu_images`, `extraction_runs`를 만든다. `menu_images`는 신청 사진의 저장소 key를 그대로 가리킨다.
- `mode`는 업장에 현재 메뉴판이 없으면 `full_replace`, 있으면 `partial_update`다. `ownerNote`는 `null`이다.
- 업장에 미완료 작업이 이미 있으면 작업을 만들지 않는다.
- 승인 트랜잭션을 커밋한 뒤 3.5와 같이 AI 처리를 시작한다. 이후 추출, 매칭, 검수와 반영은 업로드로 만든 작업과 같다. AI 결과만으로 게시하지 않는 원칙도 같다.

### 3.2 백엔드 요청 검증

백엔드는 파일을 저장하기 전에 다음을 검사한다.

- barId에 해당하는 활성 업장이 존재하는지
- mode가 full_replace 또는 partial_update인지
- 이미지 개수와 전체 크기가 제한 범위인지
- MIME type과 실제 파일 형식이 일치하는지(파일 앞부분의 서명으로 JPEG·PNG를 판별)
- image_order를 1부터 중복 없이 부여할 수 있는지
- 같은 Idempotency-Key로 이미 처리한 요청이 있는지
- 같은 업장에 이미 진행 중인 menu_import가 있는지

업로드 단계에서는 파일 전체를 디코딩하지 않는다. 앞부분은 정상이지만 뒤가 손상된 파일은 업로드에 성공한 뒤 추출 단계에서 이미지를 열 때 실패하며, 등록 작업은 `failed`(`IMAGE_EXTRACTION_FAILED`)가 된다. 안드로이드 앱은 필요하면 사진을 다시 인코딩해 올리므로 이런 경우는 드물다.

Idempotency-Key는 모바일 네트워크 재시도 때문에 동일 메뉴 등록 작업과 AI 비용이 중복 생성되는 것을 막기 위한 값이다. 백엔드는 이 값을 `menu_imports.idempotency_key`에 저장하고, 요청 내용은 다음과 같이 SHA-256 fingerprint로 계산해 `request_fingerprint`에 저장한다.

~~~text
canonical request
- barId
- mode
- ownerNote
- 이미지 순서
- 순서별 이미지 원본 바이트의 SHA-256

request_fingerprint = SHA-256(canonical request)
~~~

canonical request는 필드 순서와 null 표현 등을 백엔드의 한 함수로 고정한다. multipart boundary, 임시 URL, 업로드 시각, 전송 단위처럼 같은 요청의 재시도에서도 달라질 수 있는 값은 포함하지 않는다.

같은 키의 재요청에서는 새 요청의 fingerprint를 기존 행과 비교한다.

~~~text
같은 idempotency_key + 같은 request_fingerprint
→ 정상 재시도: 새 DB 행과 AI 작업을 만들지 않고 기존 menu_import 반환

같은 idempotency_key + 다른 request_fingerprint
→ 잘못된 키 재사용: 409 Conflict

다른 idempotency_key + 같은 request_fingerprint
→ 별개의 명시적 등록 요청으로 허용
~~~

`request_fingerprint` 자체에는 UNIQUE 제약을 두지 않는다.

MVP에서는 업장마다 `uploaded`, `processing`, `ready_for_review` 상태의 작업을 하나만 허용한다. 새 작업 생성 시 `bars` 또는 현재 `menu_boards` 행을 잠그고 진행 중인 작업을 다시 조회하며, 이미 있으면 새 작업 대신 기존 작업을 계속하도록 응답한다. 기존 작업을 끝내지 않고 새로 올리려면 그 작업을 취소한다(`canceled`, API 명세 5.7). 취소는 메뉴판과 카탈로그를 바꾸지 않으며, 처리 중에 취소된 작업의 AI 처리 결과는 저장하지 않는다.

### 3.3 객체 저장소 업로드

백엔드는 menuImportId로 사용할 UUID를 먼저 메모리에서 생성하고 해당 값을 포함한 storage key를 만든다.

~~~text
menus/{barId}/{menuImportId}/page-1.jpg
menus/{barId}/{menuImportId}/page-2.jpg
~~~

이미지를 객체 저장소에 업로드한다.

DB와 객체 저장소는 하나의 ACID 트랜잭션으로 묶을 수 없다. 따라서 일부 이미지 업로드가 실패하면 이미 업로드된 객체를 삭제하는 보상 처리가 필요하다.

~~~text
첫 번째 이미지 업로드 성공
→ 두 번째 이미지 업로드 실패
→ 첫 번째 이미지 객체 삭제
→ DB 레코드 생성 없이 오류 응답
~~~

### 3.4 DB 저장과 AI 실행 레코드 생성

모든 이미지가 저장되면 DB 트랜잭션에서 menu_imports, menu_images, extraction_runs를 함께 생성한다.

OCR+LLM과 Vision LLM 중 사용할 방식은 구현 전에 하나로 결정한다. MVP에서는 각 `menu_images` 행에 `extraction_runs`를 하나만 만든다. 모델 호출은 한 번의 추출 호출 안에서 재시도한다. 연결 오류와 HTTP 429·5xx는 5, 10, 20, 40, 60초 간격으로 최대 `EXTRACTION_MAX_ATTEMPTS`(기본 6)번까지 시도한다. 그래도 실패하면 그 실행 행은 `failed`로 끝나고 오류 내용은 `raw_output`에 남으며, 남은 이미지는 처리하지 않고 등록 작업 전체가 `failed`가 된다. 실패한 작업은 이어서 처리하지 않고 운영자가 새로 업로드한다. 실패한 작업을 다시 시도하는 기능은 Iteration 2 이후 필요하면 검토한다.

menu_imports 예시:

~~~text
id                = import-001
idempotency_key   = 요청 헤더의 고유 키
request_fingerprint = canonical request의 SHA-256 16진수 문자열
bar_id            = 요청한 업장 ID
mode              = full_replace
status            = uploaded
review_version    = 0
owner_note        = 2026년 9월 메뉴판
review_confirmed_at = null
created_at        = 현재 시각
completed_at      = null
~~~

full_replace는 검수된 새 결과를 전체 메뉴로 간주하여 누락된 기존 항목도 제거 후보로 만든다. partial_update는 사진에 포함된 항목만 추가하거나 수정하고 나머지는 유지한다.

menu_images 예시:

~~~text
첫 번째 이미지
- id                = image-001
- menu_import_id    = import-001
- storage_key       = menus/bar-001/import-001/page-1.jpg
- original_filename = menu-page-1.jpg
- image_order       = 1
- uploaded_at       = 현재 시각

두 번째 이미지
- id                = image-002
- menu_import_id    = import-001
- storage_key       = menus/bar-001/import-001/page-2.jpg
- original_filename = menu-page-2.jpg
- image_order       = 2
- uploaded_at       = 현재 시각
~~~

각 이미지에 대해 extraction_runs를 생성한다. 모델명과 프롬프트 버전은 백엔드 설정으로 결정한다.

~~~text
첫 번째 실행
- id               = run-001
- menu_image_id    = image-001
- approach         = vision_llm
- provider         = AI 제공자
- model_name       = 실제 모델명
- pipeline_version = bottlemap-menu-v1
- status           = queued
- raw_output       = null
- started_at       = null
- completed_at     = null
- created_at       = 현재 시각

두 번째 실행
- id               = run-002
- menu_image_id    = image-002
- approach         = vision_llm
- provider         = AI 제공자
- model_name       = 실제 모델명
- pipeline_version = bottlemap-menu-v1
- status           = queued
- raw_output       = null
- started_at       = null
- completed_at     = null
- created_at       = 현재 시각
~~~

DB 트랜잭션이 실패하면 객체 저장소에 업로드한 이미지들을 보상 삭제한다.

### 3.5 AI 작업 큐 등록

DB 트랜잭션이 커밋된 후 각 extractionRunId를 작업 큐에 넣는다.

~~~json
{
  "extractionRunId": "run-001"
}
~~~

~~~json
{
  "extractionRunId": "run-002"
}
~~~

작업 큐 등록이 모두 성공하면 menu_imports.status를 processing으로 변경한다.

작업 큐 등록이 실패하더라도 원본 이미지와 DB 데이터를 삭제하지 않는다. 다음 상태로 남긴 후 백그라운드 재시도나 수동 재실행을 지원한다.

~~~text
menu_imports.status    = uploaded
extraction_runs.status = queued
~~~

작업이 DB 커밋 전에 소비되는 문제를 막기 위해 반드시 DB 커밋 후 큐에 넣어야 한다. 신뢰성이 더 필요하면 outbox 패턴을 검토할 수 있다.

### 3.6 프론트엔드 응답

AI 결과를 기다리지 않고 작업 예약 직후 응답한다.

~~~http
HTTP/1.1 202 Accepted
Location: /api/menu-imports/import-001
Retry-After: 3
~~~

~~~json
{
  "menuImportId": "import-001",
  "status": "processing",
  "imageCount": 2,
  "statusUrl": "/api/menu-imports/import-001",
  "pollAfterMs": 3000
}
~~~

프론트엔드는 실행 행(`extraction_runs`)의 ID를 쓰지 않는다. `statusUrl` 하나로 진행률과 결과를 모두 조회하며, 조회 간격은 API 명세 4.2를 따른다(안드로이드 앱과 업주 웹은 2초). 응답 형식은 API 명세 4.2를 기준으로 한다.

프론트엔드 관점에서는 메뉴 등록 버튼을 누르는 한 번의 동작으로 사진 저장과 AI 작업 시작이 모두 완료된다.

### 3.7 비동기 AI 워커 실행

AI 워커는 큐에서 extractionRunId를 가져와 DB에서 extraction_runs와 연결된 menu_images.storage_key를 조회한다.

~~~text
queued
→ running
→ 객체 저장소에서 이미지 조회
→ AI 요청
→ AI 응답 검증
→ raw_output 저장
→ extracted_items와 extracted_options 생성
→ succeeded
~~~

작업 시작 시 다음 값을 갱신한다.

~~~text
extraction_runs.status     = running
extraction_runs.started_at = 현재 시각
~~~

성공 시:

~~~text
extraction_runs.status       = succeeded
extraction_runs.raw_output   = AI 원본 응답
extraction_runs.completed_at = 현재 시각
~~~

실패 시:

~~~text
extraction_runs.status       = failed
extraction_runs.raw_output   = 오류 또는 부분 응답
extraction_runs.completed_at = 현재 시각
~~~

모든 이미지의 실행, 항목 역할 분류, 상품 후보 생성과 임시 diff 생성이 성공하면 `menu_imports.status`를 `ready_for_review`로 변경한다.

#### 3.7.1 서버 재시작 뒤 이어서 처리

현재 AI 처리는 API 프로세스 안의 백그라운드 작업이라, 배포나 장애로 프로세스가 다시 시작되면 처리가 끊긴다. 서버는 시작할 때 요청을 받기 전에 `uploaded` 또는 `processing` 상태로 남은 작업을 찾아, 별도 스레드에서 오래된 작업부터 이어서 처리한다. API 프로세스는 하나라는 전제이므로, 시작 시점에 남아 있는 미완료 작업은 모두 끊긴 작업이다.

끊긴 작업을 이어서 처리해도 안전한 이유는 다음과 같다.

- 사진 한 장의 `extracted_items`와 `extracted_options`는 그 실행이 `succeeded`가 되는 커밋에 함께 저장된다. 끊긴 순간 `running`이던 실행에는 저장된 항목이 없으므로 `queued`로 되돌려 다시 추출하고, 이미 `succeeded`인 사진은 다시 추출하지 않는다.
- 상품 후보, 임시 diff와 `ready_for_review`는 마지막에 한 번에 커밋된다. 매칭 도중 끊기면 아무것도 저장되지 않았으므로 매칭부터 다시 한다.

이어서 처리할 때마다 `menu_imports.recovery_count`를 1 올린다. 특정 사진이 프로세스를 죽여 재시작이 반복되는 것을 막기 위해, 이미 3번 이어서 처리한 작업은 다시 처리하지 않고 `failed`로 바꾼다. 이때 `running`으로 끊긴 실행이 있으면 그 실행을 `failed`로 바꾸므로 API는 `IMAGE_EXTRACTION_FAILED`를 반환하고, 없으면 `PROCESSING_FAILED`를 반환한다(API 명세 5.3).

#### 3.7.2 처리 중 취소

처리 중인 작업을 취소하면(API 명세 5.7) 취소 요청과 백그라운드 처리가 같은 `menu_imports` 행을 잠근다. 백그라운드 처리는 커밋하기 전마다(사진 추출 시작, 사진 한 장의 결과 저장, 후보와 임시 diff 저장) 행을 잠그고 아직 `processing`인지 확인하며, 아니면 저장하지 않고 끝난다.

- 이미 `succeeded`인 사진의 추출 결과는 그대로 남는다.
- 취소 시점에 추출 중이던 사진의 실행은 취소 요청이 `failed`로 끝내고 `raw_output`에 취소를 기록한다. 그 사진의 추출 결과와 오류는 저장하지 않는다. 취소 뒤 서버가 재시작돼도 `running`으로 남지 않는다.
- 아직 시작하지 않은 사진의 실행은 `queued`로 남는다.
- 매칭 도중 취소되면 후보와 임시 diff는 롤백되어 저장되지 않는다.
- `canceled`는 미완료 상태가 아니므로 서버 재시작 뒤 이어서 처리하지 않는다(3.7.1).

### 3.8 프론트엔드 상태 조회

프론트엔드는 응답받은 `statusUrl`로 처리 상태를 조회한다. 조회 간격은 API 명세 4.2를 따른다(안드로이드 앱과 업주 웹은 2초, 서버가 권장하는 `pollAfterMs`는 현재 3초). 응답 형식은 API 명세 5장을 기준으로 한다.

~~~http
GET /api/menu-imports/import-001
~~~

처리 중 응답:

~~~json
{
  "menuImportId": "import-001",
  "status": "processing",
  "progress": {
    "totalImages": 2,
    "completedImages": 1,
    "failedImages": 0
  },
  "pollAfterMs": 3000
}
~~~

처리가 끝나 `ready_for_review`가 되면 같은 조회가 통합 검수 데이터 전체(이미지, 추출 항목과 옵션, 후보, 변경 제안)를 바로 반환한다. 형식은 14장과 API 명세 5.4를 따른다. 실패하면 `status = failed`와 `failure`를 반환한다(API 명세 5.3).

추후 필요하면 polling 대신 Server-Sent Events를 사용할 수 있다. 현재 흐름에는 양방향 실시간 통신이 필요하지 않으므로 WebSocket까지 사용할 필요는 없다.


## 4 AI 이미지 추출 요청과 응답

### 4.1 OCR LLM 방식

`approach = ocr_llm`이면 다음 순서로 처리한다.

```text
원본 이미지
→ OCR 텍스트와 위치 추출
→ 백엔드가 위치를 기준으로 단어를 라인 단위로 묶음
→ LLM이 라인 역할을 1차 분류하고 상품 정보를 구조화
→ 역할과 옵션이 표시된 전체 항목 JSON
```

OCR 응답 예시:

```json
{
  "words": [
    {
      "text": "딘스톤",
      "confidence": 0.97,
      "boundingBox": [120, 340, 280, 385]
    },
    {
      "text": "12년",
      "confidence": 0.95,
      "boundingBox": [290, 340, 370, 385]
    },
    {
      "text": "15ml",
      "confidence": 0.94,
      "boundingBox": [460, 340, 530, 385]
    },
    {
      "text": "8.0",
      "confidence": 0.89,
      "boundingBox": [550, 340, 610, 385]
    }
  ]
}
```

백엔드는 OCR 텍스트와 위치를 줄 단위로 정리한 후 LLM에 구조화를 요청한다.

```json
{
  "task": "Extract whisky menu items without inventing missing values.",
  "currency": "KRW",
  "ocrLines": [
    {
      "text": "딘스톤 12년 15ml 8.0 / 30ml 15.0",
      "page": 1,
      "line": 7
    }
  ],
  "rules": [
    "Do not invent values not visible in the menu.",
    "Return null when a value is uncertain.",
    "Preserve the relation between pour size and price.",
    "Do not treat section titles as products."
  ]
}
```

### 4.2 Vision LLM 방식

`approach = vision_llm`이면 이미지와 동일한 구조화 규칙을 모델에 직접 전달한다.

```text
원본 이미지
→ Vision LLM
→ 라인 역할 1차 분류와 상품 정보 구조화
→ 역할과 옵션이 표시된 전체 항목 JSON
```

### 4.3 권장 AI 응답 형식

OCR LLM과 Vision LLM의 최종 응답 형식은 동일하게 맞추는 것이 좋다.

OCR LLM과 Vision LLM은 메뉴에서 인식한 모든 상품 또는 비상품 블록을 `product`, `section_header`, `description`, `unknown` 중 하나로 1차 분류하고 `items`에 반환한다. 실제 상품인지에 대한 1차 판별은 상품 매칭을 시작하는 6장보다 앞선 AI 추출 단계에서 수행되지만, 비상품 블록도 누락하지 않고 함께 반환한다.

이 판단은 최종 확정이 아니다. AI가 헤더나 설명을 `product`로 잘못 분류하거나 실제 상품을 다른 유형으로 분류할 수 있으므로 운영자 검수가 끝날 때까지 `lineType`은 1차 분류로만 취급한다.

`lineType = product`인 줄에는 메뉴 종류 `kind`도 함께 반환한다. 위스키면 `whisky`, 칵테일, 하이볼, 맥주, 와인, 음료, 안주처럼 위스키가 아닌 메뉴면 `other`다. 비상품 줄은 `null`이다. `kind`가 없으면 백엔드는 `whisky`로 본다. 업주가 위스키가 아닌 메뉴도 메뉴판에 올릴 수 있게 하기 위해서다(API 명세 2.3, 8.10). `lineType`과 마찬가지로 1차 판단이며, 업주가 검수에서 바꿀 수 있다.

```json
{
  "items": [
    {
      "itemOrder": 6,
      "rawText": "싱글 몰트",
      "lineType": "section_header",
      "productName": null,
      "brandText": null,
      "ageYears": null,
      "editionName": null,
      "abv": null,
      "options": [],
      "confidence": 0.98
    },
    {
      "itemOrder": 7,
      "rawText": "딘스톤 12년 15ml 8.0 / 30ml 15.0",
      "lineType": "product",
      "kind": "whisky",
      "productName": "딘스톤 12년",
      "brandText": "딘스톤",
      "ageYears": 12,
      "editionName": null,
      "abv": null,
      "options": [
        {
          "optionLabel": null,
          "pourMl": 15,
          "priceKrw": 8000
        },
        {
          "optionLabel": null,
          "pourMl": 30,
          "priceKrw": 15000
        }
      ],
      "confidence": 0.92
    }
  ]
}
```

백엔드는 JSON 스키마, `lineType` Enum, 길이, 숫자 범위, 가격과 용량의 대응 관계를 검증한다. 이 검증은 형식 검증이며 문구가 실제 상품인지 의미적으로 최종 확정하는 단계는 아니다. 성공하면 전체 응답을 `extraction_runs.raw_output`에 저장하고 `status = succeeded`로 변경한다. 실패하면 `status = failed`와 오류 또는 부분 응답을 기록한다.

### 4.4 현재 구현 상태 (Gemini prompt v1)

4.3의 형식은 백엔드가 받는 공통 형식이며, 개발용 mock 추출기는 이 형식을 모두 채운다. 실제 Gemini 추출은 P14에서 평가한 prompt v1(`backend/app/extraction/prompt_v1.md`)을 그대로 사용하며, 모델은 위스키 한 줄의 가격 단위마다 다음 네 필드만 반환한다.

```json
{ "raw_name": "딘스톤 12년", "price_krw": 8000, "pour_ml": 15, "unit": "glass" }
```

- 섹션 제목, 열 제목, 설명, 세트 메뉴, 비위스키 섹션(칵테일·와인·맥주·음식 등)은 프롬프트가 반환하지 않게 한다.
- 한 줄에 잔·병 가격이 모두 있으면 두 항목으로 나눠 반환한다. 어댑터(`backend/app/extraction/convert.py`)는 이름이 같은 인접한 잔·병 항목을 옵션 두 개(`잔`, `병`)를 가진 한 항목으로 묶어 4.3 형식으로 바꾼다.
- 따라서 현재 모든 항목의 `lineType`은 `product`이고, `brandText`, `ageYears`, `editionName`, `abv`, `confidence`는 항상 `null`이다. 이름에 적힌 연수(예: `12년`)는 7장 정규화로 별칭 조회 키에 반영되지만, 10장의 연수·에디션 비교는 추출값이 없어 동작하지 않는다.
- prompt v1은 위스키 줄만 반환하므로 어댑터는 모든 항목을 `kind = whisky`로 둔다.
- prompt v2(`EXTRACTION_HYBRID_PROMPT=v2`, I4-P12, 기본값은 v1)는 위스키가 아닌 메뉴 줄도 읽는다. 하이브리드 어댑터(`backend/app/adapters/hybrid_extraction.py`의 `in_menu_order`)는 그 줄을 `lineType = product`, `kind = other`인 항목으로 만들어 위스키 줄과 함께 메뉴판에 적힌 순서로 반환한다. 이름과 가격 옵션만 채우고 `brandText`, `ageYears`, `editionName`은 `null`이다.
  - 순서: v2 변환(`backend/app/extraction/hybrid_v2.py`의 `convert_output`)은 위스키 줄(`items`)과 그 외 줄(`otherItems`)에 번호를 따로 매기고, 줄마다 전체 줄 가운데 몇 번째인지(`menuOrder`)를 남긴다. 어댑터는 이 값으로 두 목록을 합쳐 `itemOrder`를 다시 매긴다. 이름이나 옵션이 저장 한도를 넘어 버려진 줄은 순서에서 빠진다.
  - 영역: `raw_output.itemSources`는 합친 뒤의 `itemOrder` 기준으로 모든 줄의 OCR 줄과 영역(`box`)을 가진다. 검수 응답의 `sourceBox`가 위스키가 아닌 줄에도 나온다.
  - `raw_output.otherItems`에는 추출이 준 그대로의 줄이 종류(`cocktail`, `food`, `other`)와 함께 남는다. 이 종류는 저장하는 `kind`에는 반영하지 않는다.
  - OpenRouter 경로(`MENU_EXTRACTOR=openrouter`)의 기본 프롬프트는 v2.2다(`OPENROUTER_EXTRACTION_PROMPT`, I5 종류 실험 `ai/runs/2026-12-02_i5_category_experiments/report.md`). v2.2는 줄마다 대분류 8종(`whisky`, `spirit`, `beer`, `wine`, `sake`, `cocktail`, `food`, `unknown`)과 세부 종류, 칵테일의 잔 모양을 함께 답한다. `whisky`만 위스키 줄로 매칭에 보내고 나머지는 모두 `kind = other`로 저장한다. 대분류·세부 종류·잔은 `raw_output.otherItems`의 `category`, `subtype`, `glass`에 남고, 서버가 아는 값만 추출 항목의 `extracted_menu_category`, `extracted_menu_subtype`, `extracted_glass`에 저장한다(API 명세 2.3, `backend/app/services/menu_type.py`): `whisky`와 `unknown`은 저장하지 않고, 세부 종류는 `spirit`일 때만, 잔은 `cocktail`일 때만 남긴다. 칵테일의 기주(`base`)는 `rawOutput`에만 남고 API로 주지 않는다. 검수자가 분류를 고치지 않으면 이 값이 게시된 메뉴 항목의 분류가 된다(API 명세 8.10).
  - AI 평가가 SHA-256으로 고정한 파일(`backend/app/extraction/schema.py`, `hybrid.py`, `convert.py` 등, `ai/eval/p30_extract.py`의 `FROZEN_CODE`)은 바꾸지 않았다. `kind`는 고정된 검증 모델을 거친 뒤 어댑터에서 붙인다. 평가 스크립트가 쓰는 `convert_output`의 `items`는 그대로 위스키 줄만이다.
  - OCR이 실패해 Gemini 단독으로 되돌아간 사진은 v1과 같이 위스키 줄만 나온다.
- 4.3 형식 전체를 채우는 prompt v2는 후속 과제다. v1과 결과가 달라지므로 새 평가 실행으로 정확도를 확인한 뒤 v1을 대체한다.

### 4.5 PDF 메뉴판 (I4-P13)

업주가 사진 대신 메뉴판 PDF 파일을 올리는 경우를 위한 AI 층이다. PDF의 각 쪽을 사진 한 장처럼 다루어, 추출 이후의 저장·매칭·검수는 사진과 같은 경로를 탄다. 업로드 API와 워커에 연결하는 일은 I4-P35(백엔드)의 범위이며, 이 절은 그때 쓸 수 있도록 AI 층이 제공하는 것만 적는다.

**쪽 읽기** (`backend/app/extraction/pdf.py`, `read_pdf(data, max_pages=15)`)

- 각 쪽을 긴 변 2000px JPEG로 그린다. 반환하는 `PdfPage`는 쪽 번호, 이미지, 크기, 쪽 종류(`kind`), 글자 층 상태(`text_layer`), 글자 층의 줄을 가진다.
- 쪽 종류는 두 가지다. `text`는 PDF 안에 글자가 들어 있는 쪽(워드·디자인 도구에서 내보낸 파일)이고, `scanned`는 그림만 있는 쪽(스캔본, 사진을 PDF로 묶은 파일)이다.
- 글자 층이 있어도 다음 경우에는 쓰지 않고 `scanned`로 다룬다: 글자가 10자 미만인 쪽(`none`), 읽을 수 없는 글자가 5%를 넘는 쪽(`unreadable`, 글꼴의 유니코드 대응이 깨진 파일), 회전된 쪽(`rotated`), 쪽 영역이 원점에서 시작하지 않는 쪽(`offset`, 여백을 잘라낸 PDF 등. 글자 위치가 이미지 모서리 기준이 아니고 PDFium이 글자마다 줄을 나눈다), 그림 하나가 쪽의 절반 이상을 덮고 글자 줄이 5줄 미만인 쪽(`partial`, 스캔본 위에 머리글이나 쪽 번호만 글자로 얹은 파일).
- 쪽 수는 한 번의 등록에서 받을 수 있는 사진 수(15)와 같은 상한을 쓴다.

**업로드 때 검사** (`check_pdf(data, max_pages=15)`)

- 쪽을 그리지 않고 파일만 열어 쪽 수를 돌려준다. 아래 표의 네 경우에 `read_pdf`와 같은 오류를 낸다. `read_pdf`도 같은 검사를 먼저 하므로, 이 검사를 통과한 파일이 나중에 같은 이유로 거절되지 않는다.
- 문서는 열리지만 특정 쪽만 그릴 수 없는 파일은 이 검사로 알 수 없다. 그 경우는 `read_pdf`가 `PdfCorruptError`를 낸다.
- 파일 크기 한도는 여기서 보지 않는다(업로드 쪽에서 정한다).

**쪽 추출** (`backend/app/extraction/pdf_hybrid.py`, `backend/app/adapters/pdf_extraction.py`)

- `text` 쪽: 글자 층의 낱말과 좌표를 CLOVA OCR 응답과 같은 모양으로 바꾸어 기존 하이브리드 추출(4.1)에 넣는다. 따라서 프롬프트, 출력 형식, 줄 번호와 영역 정보(`itemSources`)가 사진과 같고, CLOVA OCR은 호출하지 않는다. 추출 메타의 `ocr.provider`는 `pdf-text-layer`다.
- `scanned` 쪽: 쪽 이미지를 사진과 똑같이 하이브리드 추출기에 넘긴다. CLOVA OCR 실패 시 Gemini 단독으로 되돌아가는 동작도 같다.
- 두 경우 모두 추출 메타에 `pdf = { page, kind, textLayer }`를 남긴다.
- 글자 층의 글은 파일에 든 그대로 쓴다. 숫자와 한글 사이에 조판 간격이 공백으로 읽히는 파일이 있으나(`10 년`), 7장 정규화가 공백을 없애므로 매칭 키는 같다.

**읽을 수 없는 파일**

| 경우 | 오류 | `code` |
| --- | --- | --- |
| 암호가 걸린 PDF | `PdfEncryptedError` | `pdf_encrypted` |
| PDF가 아니거나 손상된 파일, 그릴 수 없는 쪽 | `PdfCorruptError` | `pdf_corrupt` |
| 쪽이 없는 PDF | `PdfEmptyError` | `pdf_empty` |
| 쪽 수가 상한을 넘는 PDF (쪽을 그리기 전에 거절) | `PdfTooManyPagesError` | `pdf_too_many_pages` |

이 `code`를 API 오류 코드로 어떻게 내보낼지는 I4-P35에서 API 명세와 함께 정한다.

**PDF 한 개의 한도 (I4-P37)** (`backend/app/adapters/pdf_guards.py`, `extract_pdf_pages(extractor, pages, guards)`)

사진은 모델 호출 한 번이지만 PDF는 최대 15번이 이어진다. 호출 한 번의 한도(6회 시도, 시도당 최대 330초)를 그대로 쓰면 멈춘 파일 하나가 백그라운드 작업을 몇 시간 붙잡을 수 있어, PDF에는 아래 한도(`PdfGuards`)를 건다.

| 한도 | 기본값 | 뜻 |
| --- | --- | --- |
| `attempt_timeout_s` | 120초 | 모델 호출 한 번의 시도가 이 시간 안에 오지 않으면 끊는다 |
| `page_attempts` | 3 | 한 쪽이 쓸 수 있는 모델 시도 수 |
| `document_retries` | 6 | 모든 쪽을 합친 재시도 수. 다 쓰면 이후 쪽은 한 번만 시도한다 |
| `ocr_deadline_s` | 60초 | 스캔 쪽의 CLOVA 호출 전체(재시도 포함). 넘으면 사진처럼 OCR 줄 없이 모델로 간다. CLOVA 호출은 자기 시간 한도를 소켓 제한 시간만큼 넘길 수 있어, 한도와 소켓 제한 시간에 절반씩(30초) 준다 |
| `page_budget_s` | 쪽당 90초 | PDF 전체 시간 한도는 쪽 수 × 90초이고, 한 쪽의 최악 시간(435초)보다 짧지 않다(15쪽이면 1,350초). 이 시간이 지나면 새 쪽을 시작하지 않는다. 남은 시간이 시도 한 번보다 짧으면 그 쪽은 한 번만, 남은 시간까지만 시도한다 |
| `failed_pages` | 3 | 실패한 쪽이 이만큼 되면 이후 쪽은 시도하지 않는다 |

- 따라서 모델 호출은 최대 `쪽 수 + document_retries`번이고, 전체 시간은 위 시간 한도에 한 쪽의 최악 시간(`PdfGuards.page_seconds`, 기본값 435초)을 더한 것 이하다(15쪽이면 1,785초).
- 기본값의 근거: I4 사진 실측(15장 × 3회)에서 호출 한 번의 중앙값이 18~22초, p95가 58~83초였다. 쪽당 90초는 모든 쪽이 p95만큼 느려도 들어가는 값이다(15쪽 1,245초). PDF로 잰 값은 아니다.
- 실패한 쪽은 예외가 아니라 결과로 돌려준다. 쪽마다 `failure`가 붙는다: `model_timeout`(시도가 시간 안에 오지 않음), `model_call_failed`(그 밖의 호출 실패), `invalid_output`(모델 출력이 형식에 맞지 않음), `page_failed`(호출 전 실패), `not_attempted`(한도 때문에 시도하지 않음). 시도하지 않은 이유는 결과의 `stopped`(`document_deadline`, `too_many_failed_pages`)에 있다.
- 실패한 쪽이 있을 때 등록 전체를 실패시킬지, 나머지 쪽만 살릴지는 이 층이 정하지 않는다. 호출하는 쪽(I4-P35)이 정한다. 사진은 지금 첫 실패에서 등록 전체가 실패한다(3.7).

**알려진 한계**

- 스캐너가 자체 OCR 글자를 쪽 전체에 숨겨 넣은 스캔 PDF는 `text` 쪽으로 읽히며, 그 OCR 품질을 그대로 따른다.
- 쪽을 그리고 글자 층을 읽는 시간(`read_pdf`)은 위 한도에 들어가지 않고, 시작하면 중간에 끊을 수 없다. `check_pdf`는 쪽 수만 센다. 이 시간까지 제한하려면 호출하는 쪽(I4-P35의 워커)이 `read_pdf`를 버릴 수 있는 곳(예: 시간 제한을 둔 별도 프로세스)에서 돌려야 한다. 테스트 파일로는 쪽당 약 50ms다.
- 실제 매장의 PDF로는 아직 평가하지 않았다. 테스트는 가상 메뉴로 만든 PDF(`backend/tests/fixtures/pdf`)로 한다.
- 실제 호출로 확인하는 방법(I4-P30): `backend/scripts/run_uat_inputs.py`가 사진 3개와 PDF 3개(`backend/scripts/uat_inputs.json`)를 서버의 추출 코드로 돌려 입력마다 읽은 이름·가격, 지연, 시도 수, 실패 사유를 보고한다. CLOVA와 Gemini를 실제로 호출하므로 CI에서는 돌리지 않는다.

## 5 extracted_items와 extracted_options 저장

백엔드는 4.3 응답의 `items`를 각각 하나의 `extracted_items` 행으로 저장한다. `extracted_line_type`에는 AI의 1차 분류를 넣고 `corrected_line_type = null`, `review_status = pending`으로 저장한다. `section_header`, `description`, `unknown`도 원문과 함께 보존하지만 `extracted_line_type = product`이고 `extracted_kind = whisky`인 항목만 최초 상품 매칭 단계로 보낸다. AI가 위스키가 아닌 메뉴로 판단한 줄(`extracted_kind = other`)은 매칭하지 않고 `initial_resolution_status = null`로 두며, 검수에서 상품 없는 메뉴 항목으로 게시된다(API 명세 8.10). 검수자가 다른 종류로 게시하면 `corrected_kind`에 남겨, AI의 종류 분류를 `corrected_line_type`처럼 평가할 수 있게 한다.

다만 위스키가 아닌 줄 중 다음 줄은 저장하지 않는다. 모델 원본 출력(`extraction_runs.raw_output`)에는 그대로 남는다.

- 안주(`menuCategory = food`)인 줄
- 옵션 중 하나라도 `optionLabel`과 `pourMl`이 모두 없는 줄 (단위를 읽지 못한 술 등)

제출한 Android 앱은 사진 검수를 게시하기 직전에, 앱이 보관한 추출 옵션과 검수한 옵션의 용량을 비교한다. 앱은 보관할 때 병이 아닌 옵션의 빈 용량을 매장 기본 잔 용량으로 채우지만, 검수 화면은 위스키가 아닌 줄에서는 라벨이 잔일 때만 채운다. 그래서 라벨과 용량이 모두 없는 옵션이 한 줄이라도 있으면 "용량을 지웠다"고 판단해 검수 전체를 게시하지 못한다. 앱을 다시 낼 수 없어 서버가 이런 줄을 저장하지 않는다. 안주는 단위와 용량을 항상 비워 두므로(4.3, 프롬프트 v2.2) 사진으로 등록되지 않고, 업주는 메뉴 관리에서 직접 추가한다(API 명세 3.14.3).

섹션 제목은 옵션 없이 항목만 저장한다.

```text
extracted_items
- id                       = item-006
- extraction_run_id        = run-001
- item_order               = 6
- raw_text                 = 싱글 몰트
- extracted_line_type      = section_header
- corrected_line_type      = null
- extracted_product_name   = null
- extraction_confidence    = 0.9800
- review_status            = pending
```

상품명과 상품 매칭에 필요한 값은 `extracted_items`에 한 번만 저장한다.

```text
extracted_items
- id                       = item-007
- extraction_run_id        = run-001
- item_order               = 7
- raw_text                 = 딘스톤 12년 15ml 8.0 / 30ml 15.0
- extracted_line_type      = product
- corrected_line_type      = null
- extracted_product_name   = 딘스톤 12년
- extracted_brand_name     = 딘스톤
- extracted_age_years      = 12
- extracted_edition_name   = null
- extracted_abv            = null
- extraction_confidence    = 0.9200
- selected_product_id      = null
- selected_match_method    = null
- match_confidence         = null
- review_status            = pending
- corrected_product_name   = null
- reviewed_at              = null
```

가격과 용량은 같은 부모 항목을 참조하는 `extracted_options`로 분리한다.

```text
extracted_options #1
- id                       = option-001
- extracted_item_id        = item-007
- option_order             = 1
- extracted_option_label   = null
- extracted_price_krw      = 8000
- extracted_pour_ml        = 15
- corrected_option_label   = null
- corrected_price_krw      = null
- corrected_pour_ml        = null

extracted_options #2
- id                       = option-002
- extracted_item_id        = item-007
- option_order             = 2
- extracted_option_label   = null
- extracted_price_krw      = 15000
- extracted_pour_ml        = 30
- corrected_option_label   = null
- corrected_price_krw      = null
- corrected_pour_ml        = null
```

하나의 AI 상품 항목이 여러 옵션을 가져도 상품명, 항목 역할, 상품 후보와 검수 상태를 중복 저장하지 않는다. 최종 게시 시 `extracted_items` 하나는 `menu_board_entries` 하나로, 각 `extracted_options`는 `menu_entry_options`로 자연스럽게 대응한다.

운영자는 AI가 실제 상품을 `section_header`, `description`, `unknown`으로 잘못 분류했다면 `corrected_line_type = product`로 교정하고 직접 기존 상품을 선택하거나 새 상품을 등록한다. 상품으로 잘못 분류한 항목은 올바른 비상품 유형을 `corrected_line_type`에 저장한다. OCR 잡음이나 중복처럼 사용할 수 없는 항목만 `review_status = rejected`로 제외한다. `extracted_line_type`은 AI의 최초 분류로 유지되며, 실제 처리 역할은 `COALESCE(corrected_line_type, extracted_line_type)`이다.

## 6 자동 처리 및 통합 최종 검수 순서 요약

이 절은 모든 `extracted_items`의 역할을 검수하고, 그중 AI가 `extracted_line_type = product`로 분류한 항목에 최초 상품 매칭을 수행하는 과정을 한눈에 보기 위한 요약이다. 운영자는 최초 역할과 상품 매칭 결과를 모두 최종 판단한다. 각 단계의 상세 규칙과 저장 필드는 7장부터 18장까지 설명한다.

> **현재 구현 (I2-A18, I2-A22):** 백엔드는 아래 정확 일치(8장) 다음에 단계 규칙 S1(이름 변형), S2(브랜드+연수·에디션), S2b(기본 상품), S3(숫자가 있는 이름의 1글자 오타)를 실행한다(`backend/app/matching/staged.py`). 11장의 점수 계산과 12장의 LLM 재정렬은 서버에 없고, 그 대신 아래 LLM 매칭 층과 임베딩 후보 단계가 있다. 따라서 `exact_match`는 정확 별칭 일치뿐 아니라 이 규칙들이 상품 하나를 확정한 경우에도 나오며, 어느 규칙인지는 후보 `evidence.rule`(`alias`, `S1`, `S2`, `S2b`, `S3`)로 구분한다. 한 줄에 다른 브랜드의 두 상품이 있으면(S1) 두 상품을 후보로 남긴 `ambiguous`로 저장한다.
>
> **LLM 매칭 층 (I3, 기본 꺼짐):** `MATCHING_LLM_ENABLED=true`(와 `GEMINI_API_KEY`)이면 S1~S3가 확정하지 못한 줄에 I2 평가에서 채택한 M3a를 합치기 방식으로 실행한다(`backend/app/matching/llm_layer.py`, `ai/match_llm/m3.py`와 같은 규칙·프롬프트·모델 `gemini-3.1-flash-lite`). 사진마다 한 번 LLM이 대상 줄을 영문(병입사·증류소·브랜드, 연수, 에디션 토큰)으로 풀어 쓰면, 그 이름으로 S1~S3를 다시 돌리고 표준명 핵심 토큰이 모두 맞는 상품도 찾는다. 후보마다 거부권(`bottler_missing`, `age_mismatch`, `alias_of_other`, `edition_mismatch`)을 검사해 걸리면 버린다. 남은 LLM 후보는 `method = llm`, `evidence.rule = M3a`로 S1~S3 후보 앞에 두고 그 줄은 항상 `ambiguous`다. 자동 확정·게시는 하지 않는다. LLM 후보가 하나이고 S1~S3 후보가 없었거나 그 안에 있을 때만 `evidence.confirmRecommended`를 붙여 업주가 한 번에 확인하게 한다(P29). LLM 호출 실패·시간 초과·형식이 틀린 응답·키 없음, 또는 등록 작업당 호출 상한(`MATCHING_LLM_MAX_CALLS`, 기본 30) 초과면 그 줄은 S1~S3 결과 그대로이고 등록 작업은 실패하지 않는다. M3b(브랜드 상품 목록에서 LLM이 고르기)는 평가에서 채택하지 않아 `MATCHING_LLM_M3B_ENABLED=true`일 때만 실행한다.
>
> **tool calling 모드 (I3-E10, `MATCHING_LLM_MODE=tools`):** `MATCHING_LLM_MODE`는 위 LLM 매칭 층의 종류를 고른다. 기본값 `m3a`는 위 설명 그대로이고, `tools`이면 같은 줄(S1~S3가 확정하지 못한 줄)에 M3a 대신 tool calling 층을 쓴다(`backend/app/matching/tool_layer.py`, 프롬프트 `prompts/tool_prompt_v1.md`, 어댑터 `backend/app/adapters/gemini_tool_llm.py`. 세 파일은 `ai/docs/i3_eval_freeze.md` 4.10에 SHA-256으로 동결). 모델은 M3a와 같은 `gemini-3.1-flash-lite`, thinking `low`다. 사진마다 대화 하나로, M3a와 같은 줄 목록(대상 줄 표시)을 보내면 모델이 도구 `search_catalog`(카탈로그 이름 검색, 최대 10개)·`get_product`(연수·에디션·병입사·별칭)로 카탈로그를 직접 찾고 `submit_answers`로 줄마다 상품 하나(또는 없음), `sure`, M3a와 같은 번역 칸을 낸다. 함수 호출을 강제하고 대화는 최대 6턴이다. 모델은 그 대화에서 도구가 보여준 상품만 고를 수 있다(대화마다 임시 id). 고른 상품은 M3a 거부권 중 `bottler_missing`·`age_mismatch`·`alias_of_other`에 걸리면 버리고, `edition_mismatch`는 확인 권장만 막는다(evidence `editionUnverified`). 남은 후보는 M3a와 같은 합치기로 `method = llm`, `evidence.rule = TOOLS`(`via = ["tools"]`, `sure`)로 S1~S3 후보 앞에 두고 그 줄은 항상 `ambiguous`다. 확인 권장은 M3a 조건에 더해 모델이 `sure = true`이고 확인 못 한 에디션·짧은 토큰이 없을 때만 붙는다. 대화 한 턴이 요청 한 번이고 `MATCHING_LLM_MAX_CALLS`에 함께 센다. 상한에 닿으면 그 사진과 뒤 사진은 S1~S3 결과 그대로다(사진당 최대 6턴, 등록 작업당 사진 최대 15장이라 tools 모드에서는 90을 권장). 요청 실패는 일시 오류(HTTP 429·5xx, 네트워크, 시간 초과, 요청당 60초)만 한 번 더 보내고, 그래도 실패하거나 6턴 안에 답을 내지 않으면 그 사진은 S1~S3 결과 그대로이며 등록 작업은 실패하지 않는다. SDK 요청이 응답 없이 멈춰 60초 제한이 걸리지 않는 경우에 대비해 서버가 벽시계 시간도 제한한다(`backend/app/matching/tool_config.py`, 동결 파일 밖): 한 턴은 75초(M3a와 같은 값) 안에 답이 없으면 버리고 다시 보내지 않으며, 사진 한 장의 대화는 모두 합쳐 180초를 넘으면 다음 턴을 보내지 않는다. 둘 다 실패와 같아서 그 사진은 S1~S3 결과 그대로이고 다음 사진으로 넘어가므로 등록 작업이 `processing`에 묶이지 않는다. 버린 호출은 뒤늦게 끝나도 결과를 쓰지 않고(DB에 닿지 않음), 그 클라이언트는 다시 쓰지 않는다. 평가 하네스는 할당량 오류에서 `gemini-3.5-flash-lite`로 바꿔 다시 하지만(4.10) 서버는 바꾸지 않는다. M3b는 tools 모드에 적용되지 않는다(`MATCHING_LLM_M3B_ENABLED=true`는 경고만 남긴다). `MATCHING_LLM_MODE`에 다른 값이 있으면 서버가 시작하지 않는다.

> **임베딩 후보 단계 (I3-P40, 기본 꺼짐):** `EMBEDDING_ENABLED=true`이면 매칭의 마지막 단계로 S1~S3와 (켜져 있으면) LLM 매칭 층이 끝난 결과에 임베딩 후보를 적용한다(`backend/app/matching/embedding.py`, P24 결정 메모의 정책 `unmatched_k5+rerank_only`. 메모 `ai/docs/p24_embedding_decision.md`, 하네스 `ai/eval/p24_embedding_compare.py`(#78, I3-P24). 이 단계가 기대는 숫자는 아래 "근거"에도 옮겨 둔다). 순서는 규칙 → LLM 층 → 임베딩이다.
>
> - **근거 (P24 오프라인 비교, #78):** dev 5곳 라벨 입력(사진 32장, 836줄, 카탈로그 v2.3), 유료 API 호출 없음. 정책·모델 700개 조합 모두에서 Top-1, FM, 틀린 확인 권장이 규칙 결과와 같았다(임베딩은 후보와 순서만 바꾸고 확정하지 않는다). 서비스 카탈로그에서 규칙이 확정하지 못한 알려진 184줄 기준, 화면에 보이는 후보 목록의 @1 / @5는 규칙만 0.62 / 0.71, `tfidf` + `unmatched_k5+rerank_only` 0.83 / 0.95(e5-small int8은 0.91 / 0.96)이고, 업주가 직접 검색해 등록해야 하는 줄이 71 → 0이 된다. M3a 뒤에 붙이면 `tfidf`로 M3a만 0.82 / 0.88에서 `unmatched_k5` 0.90 / 0.97, 재정렬까지 한 권장 정책 0.92 / 0.98이다(생성 별칭이 없는 카탈로그에서만 재정렬이 @1을 0.81 → 0.79로 내린다). 후보가 하나인 `ambiguous` 줄에 후보를 더하면 확인 권장이 고르기로 바뀌어(85 → 46) 추가는 `unmatched` 줄에만 한다. 하한 0.38은 `tfidf`의 dev 값으로, 서비스 카탈로그에서 정답이 상위 5개에 있는 43줄을 모두 남기고 정답이 카탈로그에 없는 26줄 중 8줄만 후보를 받는 값이다. 그 바 상품을 뺀 카탈로그에서는 쓸모 있는 32줄 중 3줄 이상을 잃으므로(29줄을 남기는 하한 0.371) 낙관적인 값이며, 메모는 서버 로그(`embeddingSimilarity`)와 I3 확인 뒤 다시 정하라고 적었다. 모델마다 척도가 달라(e5-small int8 약 0.91) 모델을 바꾸면 하한도 바꾼다.
>
> - **대상과 정책:** `exact_match`와 한 줄 두 상품(`multi`) 줄, 그리고 `confirmRecommended` 후보가 있는 `ambiguous` 줄은 건드리지 않는다. 여전히 `unmatched`인 줄에는 유사도가 하한 이상인 상품을 최대 5개 `method = embedding` 후보로 붙이고 그 줄은 `ambiguous`가 된다. 하한을 넘는 상품이 없으면 `unmatched` 그대로다. `confirmRecommended`가 없는 `ambiguous` 줄은 후보를 더하지 않고 기존 후보(규칙·LLM)만 임베딩 유사도가 높은 순서로 다시 정렬한다. 유사도가 같은 후보끼리는 원래(규칙·LLM) 순서를 지키므로 동점만으로 1순위(`proposedProductId`)가 바뀌지 않는다. 임베딩 상위 10개에 없거나 유사도가 0인(겹치는 n-gram이 없어 아무것도 알려주지 않는) 후보는 원래 순서대로 뒤에 둔다. 후보가 하나인 `ambiguous` 줄에는 아무것도 더하지 않는다. 임베딩은 줄을 확정하지 않고 `confirmRecommended`도 붙이지 않는다.
> - **무엇을 비교하나:** 활성 상품마다 표시명과 모든 별칭 원문(검색에 안 쓰는 별칭 포함, 규칙 매칭이 보는 것과 같음)을 임베딩하고, 상품 점수는 그 텍스트들 중 최고 유사도다. 질의는 그 줄의 추출 상품명(`extracted_product_name`)이다. 1단계 모델 `tfidf`는 문자 1~3-gram TF-IDF(소문자, 공백 제거, sublinear tf, smooth idf, 코사인)로 P24 하네스(`ai/eval/p24_embedding_compare.py`의 `CharTfidf`)와 같은 계산이다. 7장의 정규화는 쓰지 않는다(하네스와 같게 두어야 하한 0.38이 그대로 맞는다).
> - **하한:** `EMBEDDING_MIN_SIMILARITY`(모델마다 기본값, `tfidf` 0.38). 하한은 새 후보에만 적용하고 재정렬에는 적용하지 않는다. 모델마다 유사도 척도가 달라 모델을 바꾸면 하한도 같이 바꾼다.
> - **evidence:** 새 후보는 `{"rule": "embedding", "embeddingSimilarity": 0.912, "matchedText": "<맞은 표시명 또는 별칭 원문>", "model": "tfidf-char"}`이고 `score`는 유사도(소수 넷째 자리)다. 재정렬한 줄의 후보에는 `"rerankedBy": "embedding"`과, 임베딩 순위에 있던 상품이면 `embeddingSimilarity`를 더한다. `method`는 바꾸지 않는다(규칙 후보는 `alias`, LLM 후보는 `llm` 그대로).
> - **인덱스:** API 프로세스 메모리에 두고(테이블·마이그레이션 없음) 첫 등록 작업 때 만든다. 매번 활성 상품 수·최근 `products.updated_at`·그 별칭 수·최근 별칭 `created_at`을 읽어 달라졌으면(검수 반영으로 상품·별칭이 생기거나 상품이 비활성화되면) 다시 만든다. 서버를 다시 시작해도 다시 만든다.
> - **실패:** 임베딩 단계의 예외는 로그만 남기고 그 앞 단계 결과를 그대로 저장한다. 등록 작업은 실패하지 않는다.
> - **고객 검색에서의 재사용:** 고객 검색(API 명세 3.10.1)의 5단계 `similar`(`SEARCH_SIMILAR_ENABLED`, 기본 꺼짐, `backend/app/services/search_similar.py`)도 같은 `tfidf` 계산과 인덱스 캐시(`CatalogIndexCache`)를 쓴다. `EMBEDDING_ENABLED`와는 따로 켜고 끈다. 고객 검색은 검색용 별칭만 쓰므로 그 인덱스는 활성 상품의 표시명과 `is_searchable = true` 별칭 원문만 담고(버전도 검색용 별칭만 센다), 정규화하지 않은 검색어(앞뒤 공백만 지운 원문)와 비교한다. brand·alias_exact·partial이 아무것도 찾지 못한 검색에만 실행되며, 하한 `SEARCH_SIMILAR_MIN_SIMILARITY`(기본 0.38) 이상인 상품을 최대 5개 돌려준다.

> **안전 규칙과 위스키 용어 사전 (I3-A4):** (1) S3는 숫자 앞 이름(앞의 `더`/`The`와 문장부호 제외)이 3음절 이하 한글일 때 1음절 차이로 확정하지 않고 후보도 내지 않는다(`달모어 18` ≠ `보모어 18`, `더 달무어 18`, `아드백-10`). (2) S2가 에디션 토큰으로 상품 하나를 골랐어도 그 상품의 `edition_name`에 줄에 없는 단어가 있으면(cask·oak·finish 같은 중립어 제외) 확정하지 않고 그 상품 하나를 확인 권장(`confirmRecommended`)으로 남기며, 빠진 단어를 evidence `editionOnlyInProduct`에 적는다(`anCnoc Sherry` → anCnoc Peated Sherry Cask). 줄에 사전이 모르는 한글 단어가 있으면(`비노 바리끄`) 사전에 있는 영어 단어만 빠진 것으로 센다. 줄에 연수가 아닌 숫자(연도, `#2`, `16.2`. 도수·용량·잔·가격 표기인 `46%`, `700 ml`, `16,000원`은 제외)가 있으면, 이름에 숫자가 있는데 줄의 숫자가 하나도 없는 상품은 후보에서 뺀다(`클래식컷 2025` ≠ Classic Cut 2020). (3) 줄에 다시 쓴 브랜드명(`Aberlour 12 (아벨라워)`, `(컴파스 박스)`처럼 두 토큰에 걸쳐도)은 에디션 토큰이 아니고, 브랜드명뿐인 이름 변형은 다른 이름이 아무것도 못 찾을 때만 쓴다. 연수가 없을 때 어느 상품에도 맞지 않는 짧은 영문자 토큰(`DR`)은 상품을 지우지 않는다(숫자는 지운다). 어느 상품에 맞으면 다른 토큰처럼 상품을 가른다(아래 I4 규칙). (4) S1–S3가 확정하지 못한 줄은 `backend/app/matching/vocab_ko_en.json`의 한글 위스키 용어를 영어로 바꿔(셰리 캐스크 → sherry cask, 더블우드 → double wood) 한 번 더 찾고, 확정되거나, 후보가 없던 줄에 후보가 생기고 1순위 후보에 맞는 에디션 토큰이 있을 때만(브랜드+연수만 맞는 목록은 버림) 그 결과를 쓴다. 이때 후보 evidence `vocabulary`에 바꾼 이름이 들어가고 `rule`은 그 후보를 찾은 단계 그대로다. 사전의 영어 단어는 카탈로그 에디션·표준명에서만 골랐고, 한글 표기를 만든 경위와 한계는 파일의 `about`에 있다.

> **일반 단어와 짧은 영문자 토큰 (I4):** S2·S2b의 에디션 토큰 규칙 두 가지. (1) 한두 글자 영문자 토큰(`PX`, `CS`, `DR`)은 별칭 안 어디에 들어 있는지로 맞추지 않고, 상품 표준명의 온전한 단어일 때만 그 상품에 맞는다. `CS`는 Cask Strength, `DR`은 Distillers Reserve로 읽는다(`라프로익 10년 CS` → Laphroaig 10 Cask Strength 확정, `Yamazaki Dr` → Yamazaki Distillers Reserve 확정). 풀어 쓴 단어는 `editionOnlyInProduct` 계산에서도 줄에 있는 것으로 센다. (2) 어느 위스키에나 붙는 단어(`싱글몰트`, `스카치`, `버번`, `캐스크`, `오크`, `피니시`, `single malt`, `the` 등, `staged.py`의 `_GENERIC_TOKENS`)가 그 연수의 어떤 상품에도 맞지 않으면 빼고 본다. 일반 단어만 남아 에디션 없는 상품을 권장하려는 경우에는 그 브랜드의 모든 상품(연수와 숫자로 거르기 전, 적힌 그대로와 어휘집의 영문 모두)을 본다. `Glenfiddich 12 Bourbon`의 `bourbon`은 14년 Bourbon Barrel Reserve에 있으므로, `라프로익 10년 캐스크`의 `캐스크`(cask)는 Cask Strength에 있으므로 에디션 없는 상품을 권장하지 않는다. 일반 단어가 아닌 토큰이 상품 하나를 고른 줄은 브랜드의 다른 상품을 보지 않는다(`글렌알라키 12년 모스카텔 캐스크 피니시` → Moscatel Wood Finish 권장). S2b가 켜져 있고 줄이 확정되지 않았을 때만 적용한다. 남은 토큰에 일반 단어가 아닌 것이 있고 그 토큰들이 상품 하나에 모두 맞으면 그 상품을, 남은 토큰이 없고 연수가 있으면 그 연수의 에디션 없는 상품 하나를 확인 권장(`confirmRecommended`)으로 남기고 뺀 단어를 evidence `ignoredWords`에 적는다(`글렌피딕 12년 싱글몰트` → Glenfiddich 12 권장). 자동 확정(`exact_match`)은 하지 않는다. 다른 메뉴에서는 그 단어가 에디션일 수 있기 때문이다. 연수 없이 일반 단어만 있는 줄은 아무것도 고르지 않고, 어느 상품에 맞는 일반 단어(`Cask Strength`의 `cask`)는 빼지 않는다. `위스키`·`whisky`·`whiskey`는 이 규칙의 대상이 아니다. I3부터 에디션 토큰이 되기 전에 빠지는 중립어라(`_NEUTRAL_TOKENS`) 확정을 막지 않는다(`Glenfiddich 12 Whisky` → Glenfiddich 12 확정, `Glenfiddich 12 Scotch` → 권장). 측정(규칙만, LLM 층 없음): dev 836줄 정답 618 → 623, I3 675줄 470 → 472(as-is), 오매칭과 틀린 권장은 그대로.

> **에디션 이름의 관사 (I5-P59, 2026-11-27):** 줄의 관사(`the`, `더`)는 에디션 이름에 "The"가 있는 상품(`The Nectar`, `The Original`)에서, 같은 줄의 다른 토큰도 그 상품에 맞을 때 그 에디션 이름의 일부로 맞는 것으로 친다(`staged._has_article`). 그래서 위 (2)의 일반 단어로 빠지지 않고 확정을 막지 않는다(`글렌모렌지 더 넥타 16Y` → The Nectar 확정, `브룩라디 더 클래식` → The Classic Laddie 확정). 한글 `더`는 한 글자라 원래 어떤 별칭에도 맞지 않았다. 관사만 있거나 관사 없는 상품을 가리키는 줄(`글렌모렌지 더 시그넷`)은 전과 같다. 측정(규칙만 + 서버 단계, 카탈로그 v2.7): dev 627 → 630, I3 full 500 → 502, ops 511 → 513, 사라진 맞는 확정과 새 오매칭 0.

```text
for each extracted_item:
    if extracted_line_type != product:
        candidates = []
        initial_resolution_status = null  # 상품 매칭을 실행하지 않음
        continue

    normalized_name = normalize(extracted_product_name)                 # [7장]

    exact_matches = product_aliases에서 normalized_name 정확 조회       # [8장]

    if exact_matches가 1개이고 추출 속성과 충돌 없음:
        candidates = exact_matches # 원소 1개의 목록
        initial_resolution_status = exact_match

    else:
        if exact_matches가 1개 이상:
            candidates = exact_matches # 단일 충돌 후보 또는 원소 여러 개의 목록
        else:
            brand = brand_aliases로 브랜드 판별                          # [9장]

            if brand를 찾음:
                candidates = 해당 브랜드의 상품
            else:
                candidates = 전체 상품

        candidates의 연수·에디션 충돌을 evidence에 기록 (후보는 남김)    # [10장]
        candidates = 문자열 및 임베딩 유사도로 점수 계산                 # [11장]
        candidates = product_id 기준으로 병합하고 모든 근거를 evidence에 합침

        if candidates가 2개 이상:
            candidates = 반드시 LLM으로 후보 재정렬                       # [12장]

        if candidates가 1개 이상:
            initial_resolution_status = ambiguous
        else:
            initial_resolution_status = unmatched

    product_id당 한 행으로 resolution_candidates에 candidates 저장

각 product 항목에 대해:
    후보가 있으면 proposedProductId = candidate_rank 1의 product_id
    후보가 없으면 proposedProductId = null이고 신규 상품 제안 생성
각 extracted_item과 하위 extracted_options로 게시 구조 초안 생성       # [13장]
현재 메뉴와 비교해 menu_import_changes 초안 생성                        # [13장]
menu_imports.review_version 증가
menu_imports.status = ready_for_review

프론트엔드에 다음 내용을 한 번에 반환                                   # [14장]
    전체 extracted_items, extractedLineType, correctedLineType, effectiveLineType,
    initialResolutionStatus, 하위 extracted_options
    상품별 candidates와 임시 선택
    신규 브랜드·상품 생성 제안
    추가·수정·삭제 proposedChanges

운영자가 통합 검수를 한 번 제출하면:                                    # [14장]
    SERIALIZABLE 트랜잭션 시작
    menu_import.status와 reviewVersion 검증
    menu_imports 행 잠금 (새 작업 생성 때는 bars 행을 잠금)
    if 검수 데이터를 만든 뒤 현재 메뉴판이 바뀜:
        임시 diff 재생성, reviewVersion 증가
        REVIEW_OUTDATED 반환

    for each itemDecision:
        if 운영자가 사용할 수 없는 인식 항목으로 판단:
            review_status = rejected
            continue

        if finalLineType == extracted_line_type:
            corrected_line_type = null
        else:
            corrected_line_type = finalLineType
        effective_line_type = COALESCE(corrected_line_type, extracted_line_type)

        if effective_line_type != product:
            if finalLineType이 AI의 기존 extracted_line_type과 같음:
                review_status = confirmed
            else:
                review_status = corrected
            continue

        switch 상품 처리 판단:
            case 기존 상품 선택:                                         # [15장]
                selected_product_id = 선택한 기존 상품 ID
                if selected_product_id == 현재 reviewVersion의 proposedProductId:
                    selected_match_method = 1순위 resolution_candidate.method
                else:
                    selected_match_method = manual
                if 선택한 상품이 resolution_candidates에 있음:
                    match_confidence = 해당 후보의 score
                else:
                    match_confidence = null
                필요한 경우 검증된 aliases 생성                          # [15.1장]

            case 신규 상품 생성:                                         # [16장]
                selected_match_method = manual
                match_confidence = null
                brandDecision = 운영자가 선택한 기존 brandId 또는 신규 브랜드 정보

                if brandDecision이 기존 브랜드:
                    brandId 존재 여부 검증
                else:
                    duplicate_brand = 정규화한 브랜드명과 별칭 정확 검사 # [16.1장]
                    if 동일 브랜드가 확인됨:
                        전체 트랜잭션 중단, 아무것도 만들지 않음
                        409 DUPLICATE_BRAND_FOUND (기존 브랜드 정보, reviewUrl) 반환

                duplicate_product = 신규 생성 직전 동일 상품 검사        # [16.1장]

                if 동일한 duplicate_product가 확인됨:
                    전체 트랜잭션 중단, 아무것도 만들지 않음
                    409 DUPLICATE_PRODUCT_FOUND (기존 상품 정보, reviewUrl) 반환
                else if 기존 브랜드를 선택함:
                    해당 브랜드에 product와 product_aliases 생성         # [16.2장]
                else:
                    brand와 brand_aliases 생성                            # [16.3장]
                    생성한 브랜드에 product와 product_aliases 생성        # [16.3장]

    확정 결과로 최종 변경 계산                                           # [17장]
    (운영자 결정 때문에 초안과 달라진 변경도 그대로 반영)
    review_confirmed_at 저장
    현재 메뉴판의 entries와 options에 변경을 원자적으로 반영
    menu_imports.status = applied
    트랜잭션 커밋
```

```mermaid
flowchart TD
    saved(["extracted_items와 extracted_options 저장"])
    productType{"extracted_line_type이 product인가?"}
    keepLine["비상품 항목으로 보존"]

    normalize["백엔드 규칙으로 상품명 정규화"]
    exactAlias{"product_aliases 정확 일치?"}
    exactCandidate["충돌 없는 단일 정확 일치"]
    exactStatus["initial_resolution_status = exact_match"]
    scoreCandidates["브랜드·속성·문자열·임베딩 후보 계산"]
    multipleCandidates{"후보가 2개 이상인가?"}
    llmRank["LLM으로 후보 재정렬"]
    candidateExists{"유효 후보가 남았는가?"}
    ambiguousStatus["initial_resolution_status = ambiguous"]
    unmatchedStatus["initial_resolution_status = unmatched"]
    saveCandidates["resolution_candidates 저장"]

    provisional["최고 후보 또는 신규 상품 제안 임시 선택"]
    draftDiff["현재 메뉴와 임시 diff 생성"]
    reviewReady(["ready_for_review"])
    unifiedReview[/운영자 통합 최종 검수/]
    reviewChoice{"운영자 판단"}
    chooseExisting["기존 상품 선택"]
    proposeNew["신규 상품 생성 선택"]
    classifyNonProduct["비상품 유형 확정 또는 제외"]
    duplicate{"신규 상품 중복 발견?"}
    submit["검수 결과 한 번 제출"]

    finalize["항목·옵션·상품·신규 생성 결정 재검증"]
    recalc["확정 결과로 최종 변경 계산"]
    validReview{"reviewVersion이 현재 값이고<br/>메뉴판이 그대로인가?"}
    refresh["전체 롤백 후 갱신된 검수 화면 반환"]
    applyMenu["카탈로그와 메뉴를 원자적으로 반영"]
    applied(["status = applied"])

    saved --> productType
    productType -->|"아니오"| keepLine --> draftDiff
    productType -->|"예"| normalize --> exactAlias
    exactAlias -->|"충돌 없는 1개"| exactCandidate --> exactStatus --> saveCandidates
    exactAlias -->|"0개·여러 개·속성 충돌"| scoreCandidates --> multipleCandidates
    multipleCandidates -->|"예"| llmRank --> candidateExists
    multipleCandidates -->|"아니오"| candidateExists
    candidateExists -->|"예"| ambiguousStatus --> saveCandidates
    candidateExists -->|"아니오"| unmatchedStatus --> saveCandidates

    saveCandidates --> provisional
    provisional --> draftDiff --> reviewReady --> unifiedReview --> reviewChoice

    reviewChoice -->|"기존 상품"| chooseExisting --> submit
    reviewChoice -->|"신규 상품"| proposeNew --> duplicate
    reviewChoice -->|"비상품"| classifyNonProduct --> submit

    duplicate -->|"예"| refresh --> unifiedReview
    duplicate -->|"아니오"| submit

    submit --> validReview
    validReview -->|"아니오"| refresh
    validReview -->|"예"| finalize --> recalc --> applyMenu --> applied

    style reviewReady fill:#FFECBD,stroke:#FFC943
    style unifiedReview fill:#FFECBD,stroke:#FFC943
    style refresh fill:#FFCDC2,stroke:#FF7556
    style applied fill:#CDF4D3,stroke:#66D575
```

18장은 독립된 실행 단계가 아니라 위 과정에서 `brands`, `brand_aliases`, `products`, `product_aliases`, `extracted_items`, `extracted_options`의 각 필드를 누가 어떤 기준으로 결정하는지 설명하는 참조 장이다.

위 순서에서 `product_aliases`, `brand_aliases`, 문자열 유사도, 임베딩과 LLM은 각각 별개의 최종 처리 경로가 아니다. 모두 운영자가 검토할 기존 상품 후보를 만들고 순위를 정하기 위한 수단이다.

AI가 바로 상품을 확정하거나 신규 브랜드·상품을 생성하지 않는다. 백엔드는 후보와 임시 diff까지 먼저 만들고 `ready_for_review`에서 대기한다. 운영자는 한 화면에서 항목 역할, 상품 연결, 가격·용량 옵션, 신규 생성 제안과 메뉴 변경안을 함께 검수하며, 한 번의 최종 제출이 성공한 경우에만 카탈로그와 현재 메뉴판이 함께 반영된다.

## 7 문자열 정규화

정규화는 AI가 수행하지 않는다. 백엔드가 코드로 구현한 하나의 공통 정규화 함수를 사용한다. AI가 반환한 `extracted_product_name`을 검색할 때와 `brand_aliases.normalized_alias`, `product_aliases.normalized_alias`를 저장할 때 모두 같은 정규화 함수를 적용해야 한다.

예시:

```text
원문       = " 딘스톤 12年 "
정규화값   = "딘스톤12"
```

구체적인 규칙과 적용 순서는 `backend/app/core/normalize.py`가 기준이며, 입력과 기대 출력 예시는 `backend/tests/test_normalize.py`에 있다. 규칙을 바꿀 때는 이 문서가 아니라 코드와 테스트를 함께 수정한다.

### 7.1 정규화에 AI를 사용하지 않는 이유

- **결정성:** 같은 입력은 언제 실행해도 반드시 같은 정규화값을 만들어야 한다.
- **비교 일관성:** 추출 문자열과 DB 별칭이 완전히 같은 규칙으로 변환되어야 정확 일치 검색이 가능하다.
- **재현성:** 매칭 오류가 발생했을 때 어떤 규칙으로 해당 값이 생성됐는지 다시 확인할 수 있어야 한다.
- **테스트 가능성:** 입력과 예상 출력의 테스트 케이스를 만들어 정규화 결과를 자동 검증할 수 있어야 한다.
- **일괄 변경:** 별칭 행에 버전 컬럼을 두지 않는다. 규칙이 변경되면 기존 브랜드·상품 별칭의 `normalized_alias` 전체를 새 함수로 한 번에 재생성한 뒤 새 백엔드를 활성화한다.
- **비용과 속도:** 단순 문자열 변환에 모델 호출 비용과 네트워크 지연을 추가할 필요가 없다.
- **오류 방지:** LLM이 문자열을 번역하거나 의미를 추측해 원문에 없는 정보를 추가하는 것을 막을 수 있다.

따라서 AI는 상품명, 브랜드명, 연수, 에디션 같은 의미 있는 정보를 이미지에서 추출하는 역할을 맡고, 백엔드는 그 결과의 표기 형식만 고정 규칙으로 정규화한다. 규칙 정규화와 정확한 별칭 조회로 후보를 결정하기 어려울 때만 임베딩 또는 LLM을 후속 매칭 단계에서 사용한다.

정규화 함수를 변경하는 배포에서는 새 함수로 `brand_aliases.normalized_alias`와 `product_aliases.normalized_alias`를 모두 재계산하고 unique 제약 충돌 여부를 검사한다. 재계산은 `backend/scripts/renormalize_aliases.py`로 수행한다(인자 없이 실행하면 변경 예정 내역만 출력하고, `--apply`로 반영한 뒤 `seed_catalog.py`를 다시 실행). 같은 스크립트가 현재 메뉴판의 미연결 항목 `bar_menu_items.name_key`도 다시 계산하고, 한 메뉴판 안에서 이름 키가 겹치는 줄이 있으면 반영을 멈춘다. 검수 중인 작업의 임시 diff도 다시 만든다(스키마 가이드 7.1). 이 재계산이 성공한 뒤에만 새 함수를 사용하는 백엔드를 활성화한다. 일부 별칭만 새 규칙으로 바꾸거나 구규칙·신규칙 검색을 동시에 운영하지 않는다.

정규화는 번역이 아니다. `Deanston`과 `딘스톤`은 각각 별칭으로 저장되고 같은 브랜드 또는 상품 ID를 가리킨다.

브랜드의 `canonical_name`과 상품의 `display_name`도 각각 기본 별칭으로 저장한다. 따라서 브랜드명은 `brand_aliases.normalized_alias`, 상품명은 `product_aliases.normalized_alias`만 검색하면 된다.

## 8 product_aliases 정확 일치

AI 추출 결과가 `딘스톤 12년`이면 백엔드는 정규화 규칙으로 `딘스톤12`를 생성한 뒤 다음을 조회한다.

정확 일치 검색에서는 `alias_text`와 `normalized_alias`를 함께 비교하지 않고 `normalized_alias` 한 컬럼만 비교한다. `normalized_alias`가 `alias_text`로부터 백엔드 정규화 함수에 의해 항상 동일하게 결정되기 때문이다.

```sql
product_aliases.normalized_alias = '딘스톤12'
```

기존 데이터 예시:

```text
products
- id           = product-deanston-12
- display_name = Deanston 12
- brand_id     = brand-deanston
- age_years    = 12
```

```text
product_aliases
- product_id       = product-deanston-12
- alias_text       = 딘스톤 12년
- normalized_alias = 딘스톤12
- language_code    = ko
- is_searchable    = true
```

한 상품만 일치하면 강한 후보로 저장한다.

```text
resolution_candidates
- extracted_item_id = 현재 추출 상품 항목 ID
- product_id         = product-deanston-12
- candidate_rank     = 1
- score              = 1.000000
- method             = alias
- evidence           = {aliasExact: true}
- created_at         = 현재 시각
```

`normalized_alias`는 전역 unique가 아니므로 같은 별칭이 여러 상품에 연결될 수 있다. 여러 상품이 조회되면 모두 후보로 저장하고 자동 확정하지 않는다.

## 9 브랜드 판별

전체 상품 별칭이 정확히 일치하지 않으면 AI가 제안한 브랜드 문자열을 이용한다.

```json
{
  "productName": "딘스톤 버진 오크",
  "brandText": "딘스톤",
  "ageYears": null,
  "editionName": "버진 오크"
}
```

`딘스톤`을 정규화해 `brand_aliases.normalized_alias`에서 조회한다.

```text
brands
- id             = brand-deanston
- canonical_name = Deanston
```

```text
brand_aliases
- brand_id         = brand-deanston
- alias_text       = 딘스톤
- normalized_alias = 딘스톤
- language_code    = ko
```

브랜드가 확인되면 `products.brand_id = brand-deanston`이고 `is_active = true`인 상품으로 후보 범위를 좁힌다. `canonical_name`도 기본 브랜드 별칭으로 저장되므로 별도의 `brands.canonical_name` 검색은 필요하지 않다.

## 10 구조화된 상품 속성 비교

### 10.1 연수

연수는 강한 충돌 조건이다.

```text
추출값 = Glenfiddich 12
후보   = Glenfiddich 15
결과   = 자동 매칭 금지
```

- 추출 연수와 후보 연수가 같으면 강한 근거로 기록한다(`ageExact`).
- 둘 중 하나가 null이면 비교하지 않으며 충돌로 보지 않는다.
- 받아 주는 연수(I5-P59): 병의 연수가 바뀐 상품은 옛 병의 연수도 그 상품의 연수로 본다(`backend/app/matching/accepted_ages.py`, `ProductInfo.accepted_ages`. The Original 10, Lasanta 12, Quinta Ruban 12). 그 연수는 `ageConflict`가 아니고 근거에 `ageAccepted`를 남긴다. 브랜드 + 연수 단계(S2), 업주가 고른 상품 검사(17장 표 1행)와 LLM 층의 연수 거부도 같다.
- 둘 다 존재하고 값이 다르면 자동 확정하지 않는다. 후보는 지우지 않고 남기되 `ambiguous`로 두고 `ageConflict`를 기록한다. AI가 연수를 잘못 읽었을 때 운영자가 그 후보를 바로 고를 수 있게 하기 위해서다.

### 10.2 에디션

`Deanston Virgin Oak`와 `Deanston 12`는 같은 브랜드라도 다른 상품이다.

- 추출 에디션이 상품의 `edition_name`이나 그 상품의 별칭 안에 있으면 일치로 본다(`editionExact`). 카탈로그는 영어 에디션명을 쓰고 메뉴는 한글로 쓰는 경우가 있어 별칭까지 확인한다(예: Lasanta / 라산타).
- 에디션이 충돌하면 자동 확정하지 않는다. 후보는 남기되 `ambiguous`로 두고 `editionConflict`를 기록한다.
- 에디션이 추출값 쪽에만 있으면 확인할 수 없으므로 자동 확정하지 않는다(`editionOnlyInExtracted`).
- 에디션이 상품 쪽에만 있으면 충돌로 보지 않는다. 이름 전체 별칭이 정확히 일치했다면 에디션은 이미 이름 안에서 맞춰진 것이기 때문이다.

현재 에디션 전용 별칭 테이블은 없으므로 에디션의 다양한 표현은 전체 이름을 담는 `product_aliases`가 처리한다.

### 10.3 ABV

`abv`가 일치하면 보조 근거로 사용할 수 있지만 메뉴에 도수가 생략되는 경우가 많으므로 핵심 식별 키로 사용하지 않는다.

### 10.4 category

현재 기본값은 `whisky`다. 위스키 메뉴 처리 중에는 같은 카테고리의 상품을 우선 후보로 사용한다. `category`를 문자열 Enum 테이블 중 무엇으로 구현할지는 아직 미확정이다.

## 11 후보 점수 계산 및 순위 결정

> **현재 구현:** 이 장의 가중 종합 점수는 구현하지 않았다. 서버의 임베딩 유사도는 6장 "현재 구현"의 임베딩 후보 단계(I3-P40, 기본 꺼짐)에서만 쓰며, 규칙·LLM이 남긴 `unmatched` 줄에 `method = embedding` 후보를 붙이고 `ambiguous` 줄을 재정렬한다. evidence 키는 이 장의 이름(`embeddingSimilarity`)을 따른다.

8장의 별칭 조회와 9장의 브랜드 판별로 만든 후보에서 10장의 속성 충돌 검사를 통과한 상품들을 평가하고 순위를 정하는 단계다. `product_aliases.normalized_alias`가 정확히 하나의 상품과 일치하고 속성 충돌도 없을 때만 단일 후보로 처리하며, 이 계산을 생략한다.

후보마다 다음 값을 `0`부터 `1` 사이의 점수로 계산한다.

- 편집 거리 유사도: `버진옥`과 `버진오크`처럼 글자 추가·삭제·변경 횟수가 적을수록 높은 점수를 준다. OCR 오인식과 짧은 오타에 유용하다.
- 토큰 유사도: 이름을 단어 단위로 나눠 공통 단어가 얼마나 포함되는지 계산한다. 단어 순서가 다르거나 일부 단어가 추가·생략된 경우에 유용하다.
- 다국어 임베딩 유사도: 한글과 영문처럼 글자는 달라도 의미가 가까운 이름을 벡터로 비교한다. 의미가 비슷한 다른 상품에도 높은 값이 나올 수 있으므로 단독 확정 기준으로 사용하지 않는다.
- 구조화 속성 일치도: 브랜드, 연수, 에디션, 카테고리 등 AI 추출 속성과 후보 상품의 값을 비교한다. 10장에서 명백한 충돌은 이미 제거하고, 여기서는 남은 후보의 상대적 적합도를 계산한다.

각 점수에 가중치를 적용해 후보별 종합 점수를 만들고 높은 순서대로 정렬한다.

예시 가중치:

```text
브랜드 일치        0.30
연수 일치          0.25
에디션 일치        0.25
전체 이름 유사도   0.10
임베딩 유사도      0.10
```

가중치는 고정값이 아니라 평가 데이터로 조정한다. 종합 점수는 실제 동일 상품일 확률이 아니라 후보들의 상대적 순위를 정하기 위한 값이다. 동일 상품이 별칭, 속성, 문자열, 임베딩 등 여러 경로에서 발견되면 `product_id` 기준으로 하나의 후보로 병합하고 각 경로의 결과를 `evidence`에 합친다. 정확한 별칭 단일 일치가 아닌 경로에서 서로 다른 상품 후보가 2개 이상 남으면 점수 차이와 관계없이 12장의 LLM 후보 재정렬 대상으로 넘긴다. 후보별 결과는 상품당 한 행으로 `resolution_candidates`에 저장한다.

```text
rank 1
- product_id = Deanston Virgin Oak
- score      = 0.932100
- method     = embedding
- evidence   = {brandExact: true, ageExact: true, editionSimilarity: 0.94,
                nameSimilarity: 0.88, embeddingSimilarity: 0.91}

rank 2
- product_id = Deanston 12
- score      = 0.481200
- method     = embedding
- evidence   = {brandExact: true, ageExact: false, editionConflict: true,
                nameSimilarity: 0.61, embeddingSimilarity: 0.72}
```

`evidence`에는 후보 생성과 점수 계산에 실제 사용한 세부 신호를 저장한다. 모든 키를 항상 채우는 것은 아니며, 적용하지 않은 비교 항목은 생략하거나 `null`로 둔다. `method`는 신호 목록이 아니라 최종 순위를 결정한 대표 방법이다. 정확 별칭 단일 일치는 `alias`, LLM 없이 유사도 점수가 순위를 결정하면 `embedding`, LLM이 복수 후보를 재정렬하면 `llm`을 저장한다. BottleMap은 false merge를 누락보다 위험하게 취급하므로 확실하지 않으면 자동 병합하지 않는다.

## 12 LLM 후보 재정렬

> **현재 구현:** 이 장의 재정렬은 구현하지 않았다. 서버의 LLM 단계는 6장 "현재 구현"의 LLM 매칭 층(M3)이다.

`product_aliases.normalized_alias`가 정확히 하나의 상품과 일치한 경우를 제외하고, 유효 후보가 2개 이상이면 점수 차이와 관계없이 LLM을 사용한다. 백엔드는 전체 상품 DB 대신 규칙으로 좁힌 2~5개 후보만 전달한다. LLM은 후보 순위와 근거를 보조할 뿐 상품을 최종 확정하지 않으며, `판단 불가` 또는 `일치 후보 없음`도 반환할 수 있어야 한다.

```json
{
  "extracted": {
    "rawText": "딘스톤 버진오크 46.3",
    "productName": "딘스톤 버진오크",
    "brand": "딘스톤",
    "ageYears": null,
    "editionName": "버진오크",
    "abv": 46.3
  },
  "candidates": [
    {
      "productId": "product-001",
      "displayName": "Deanston Virgin Oak",
      "brand": "Deanston",
      "ageYears": null,
      "editionName": "Virgin Oak",
      "abv": 46.3
    },
    {
      "productId": "product-002",
      "displayName": "Deanston 12",
      "brand": "Deanston",
      "ageYears": 12,
      "editionName": null,
      "abv": 46.3
    }
  ],
  "rules": [
    "Do not choose a candidate with a conflicting age.",
    "Do not choose a candidate with a conflicting edition.",
    "Return null when evidence is insufficient.",
    "Return only a productId included in candidates."
  ]
}
```

LLM 응답:

```json
{
  "selectedProductId": "product-001",
  "confidence": 0.97,
  "reasonCode": "brand_edition_abv_match"
}
```

백엔드는 반환 ID가 요청 후보에 포함되는지, 상품이 활성 상태인지, 연수나 에디션 충돌이 없는지 다시 검사한다. 검증된 `confidence`와 `reasonCode`는 해당 후보의 `resolution_candidates.evidence`에 추가하고 LLM 재정렬 결과에 맞춰 순위를 갱신한다. 통과한 결과도 운영자에게 제시할 후보이며 자동 게시 결과가 아니다.

후보 재정렬용 모델과 프롬프트는 백엔드 코드 또는 배포 설정에서 버전 관리한다. 프로토타입 DB에는 호출별 모델·프롬프트·원본 응답을 별도 실행 행으로 저장하지 않고, 검수와 디버깅에 필요한 최종 순위·점수·`evidence`만 보관한다.

## 13 임시 diff 생성

백엔드는 각 상품 항목의 `resolution_candidates`에서 `candidate_rank = 1`인 상품을 `proposedProductId`로 계산하고 현재 메뉴판과의 `menu_import_changes` 초안을 만든다. `proposedProductId`는 DB 컬럼이 아니라 임시 diff와 통합 검수 응답에서만 사용하는 계산값이다. 이 시점에는 `extracted_items.selected_product_id`를 저장하거나 신규 카탈로그와 고객용 메뉴를 변경하지 않는다.

비교 대상은 두 묶음이다.

```text
새 메뉴 초안
- product 항목의 임시 상품 후보
- 하위 extracted_options의 가격과 용량

현재 게시 메뉴
- 현재 menu_board의 menu_board_entries
- 각 항목이 가리키는 bar_menu_items와 products
- 하위 menu_entry_options의 가격과 용량
```

백엔드는 상품 ID와 옵션 구성을 기준으로 변경 유형을 나눈다.

- `add`: 새 메뉴 초안에는 있지만 현재 메뉴판에는 없는 상품이다.
- `update`: 같은 상품이 현재 메뉴판에도 있지만 가격·용량·옵션 구성이 다르다. 옵션이 같고 표시명만 다르면 변경으로 보지 않으며 기존 표시명을 유지한다. AI가 같은 메뉴의 이름을 조금씩 다르게 읽어 불필요한 변경이 생기는 것을 막기 위해서다. `update`가 반영될 때는 표시명도 새 값으로 바뀐다. 단, 검수자가 메뉴판 이름(`correctedProductName`)을 직접 고쳐 보냈고 그 이름이 지금 메뉴판의 이름과 다르면, 옵션이 같아도 `update`로 반영해 그 이름으로 바꾼다. AI의 흔들림이 아니라 검수자의 결정이기 때문이다(API 명세 8.7).
- `remove`: 현재 메뉴판에는 있지만 전체 교체 초안에는 없는 상품이다. 일부 수정 모드에서는 사진에 없다는 이유만으로 제거하지 않는다.
- 변경 없음: 상품과 옵션 구성이 같으면 `menu_import_changes`를 만들지 않는다.

상품이 없는 줄과 항목은 상품 ID 대신 이름 키로 비교한다(API 명세 3.14.1, 8.10). 이름 키는 메뉴판 이름을 7장의 정규화 함수로 정규화한 값이다.

- 제안 상품이 없는 줄(`unmatched`, 또는 매칭하지 않은 `extracted_kind = other` 줄)은 상품 없이 게시하는 것으로 보고, 변경의 `after.kind`를 그 줄의 `extracted_kind`로 하여 추출한 상품명의 이름 키로 현재 메뉴판의 미연결 항목(`bar_menu_items.product_id IS NULL`)과 비교한다. 같은 이름 키의 항목이 있으면 `update`이거나 변경 없음이고, 없으면 `add`다.
- 현재 메뉴판의 미연결 항목은 이름 키가 같은 줄이 없으면 전체 교체 초안에서 `remove`다.
- 제안 상품 P가 있는 줄도, P가 현재 메뉴판에 없고 이름 키가 같은 미연결 항목 X가 있으면 X의 `update`로 비교한다. 미연결로 게시했던 위스키가 카탈로그에 등록된 뒤 같은 메뉴판을 다시 올린 경우다. `add`로 비교하면 일부 수정 모드에서 X와 P의 두 줄이 남는다. 반영할 때 그 줄을 상품에 연결해 게시하면 X를 그 상품에 연결하고(API 명세 3.14.1의 연결 바꾸기), X의 열린 확인은 API 명세 3.18.1의 확인 정리를 따른다(다른 사유가 있으면 `unlinked` 사유만 빼고, 없으면 `dismissed`).
- 이름 키가 같은 줄이 여럿이면 같은 상품의 여러 줄과 같은 규칙을 따른다(아래). 종류가 섞이면 하나라도 `whisky`인 묶음은 `whisky`다(API 명세 8.12).
- 이름 키를 만들 수 없는 줄(정규화한 값이 빈 값)은 비교하지 않고 `add`로 둔다. 검수자가 이름을 고치지 않고 상품 없이 게시하면 제출에서 거부된다(API 명세 8.7).

같은 상품을 제안받은 줄이 여럿이면(상품이 없으면 같은 이름 키) 메뉴 순서로 옵션을 합쳐 한 항목으로 비교하고 변경도 하나만 만든다(API 명세 8.12). 이름과 위치는 첫 줄의 것이고, 표기, 용량, 가격이 모두 같은 옵션은 하나만 남긴다. 변경 행의 `extracted_item_id`는 첫 줄이며, 검수 응답의 `extractedItemIds`는 같은 규칙으로 줄을 다시 묶어 계산한다. 첫 줄만 남기고 나머지 줄을 버리던 이전 규칙은 쓰지 않는다. 둘째 줄의 가격도 실제 판매 정보이기 때문이다.

변경 대상마다 `menu_import_changes` 행을 만들고 `menu_import_id`, `change_type`, 기존 항목인 `bar_menu_item_id`, 새 추출 항목인 `extracted_item_id`를 연결한다. 검수 전 `decision`은 `pending`이다. 백엔드는 가격과 용량의 변경 내용을 만들기 위해 연결된 `extracted_options`와 현재 `menu_entry_options`를 함께 조회하고, 그 결과를 14장의 통합 검수 응답에 포함한다. 프론트엔드는 응답받은 변경 내용을 통합 검수 화면에 표시한다.

과거 임시 diff 이력은 보존하지 않는다. 최종 확정 전에 후보·항목·옵션 변경으로 검수 데이터를 다시 만들면, 하나의 트랜잭션에서 해당 `menu_import_id`의 기존 `menu_import_changes`를 삭제하고 새 `pending` 행들로 교체한 뒤 `menu_imports.review_version`을 증가시킨다. 이전 화면의 `changeId`와 `reviewVersion`으로 제출된 요청은 거부한다.

임시 diff 생성이 끝나면 상태를 `ready_for_review`로 바꾼다. 이 단계의 diff는 운영자에게 보여 줄 예상 변경안일 뿐이며, `bar_menu_items`, `menu_boards`, `menu_board_entries`, `menu_entry_options`에는 아직 쓰지 않는다. `applied`가 된 작업의 최종 변경 행은 더 이상 교체하지 않는다.

```text
resolution_candidates[candidate_rank = 1].product_id
→ proposedProductId
→ bar_menu_items.product_id
→ menu_board_entries

extracted_options
→ menu_entry_options.source_extracted_option_id
```

검수자가 상품 없이 게시하면(API 명세 8.10의 `publish_without_product`) 17장의 반영에서 그 줄의 메뉴판 이름으로 이름 키를 계산해, 현재 메뉴판에 같은 이름 키의 미연결 항목이 있으면 그 행을 쓰고 없으면 `product_id = null`, `kind`는 제출값, `name_key`는 계산값인 새 `bar_menu_items` 행을 만든다. 메뉴판에서 빠진 예전 미연결 행은 다시 쓰지 않는다. 추출 항목의 `selected_product_id`, `selected_match_method`, `match_confidence`는 `null`로 둔다.

운영자가 기존 상품을 최종 선택하면 그 `productId`를 `extracted_items.selected_product_id`에 저장한다. 제안된 1순위를 그대로 승인하면 두 값이 같고, 다른 후보를 선택하면 `selected_product_id`는 `proposedProductId`와 달라진다. 1순위를 그대로 확정한 경우에는 그 후보의 `method`를 `selected_match_method`에 복사하고, 다른 후보 선택·직접 검색·신규 등록은 `manual`로 기록한다. 신규 상품을 선택하면 생성된 새 `products.id`를 저장하며, 비상품 또는 제외 항목은 두 필드를 모두 null로 유지한다. 실제 게시 반영은 17장에서 `selected_product_id`를 기준으로 수행한다.

예를 들어 `Deanston 12` 추출 항목에 두 개의 `extracted_options`가 있으면, 임시 diff에서는 하나의 상품 항목과 두 개의 게시 옵션이 만들어질 것으로 계산한다. 실제 반영은 17장에서 수행한다.

```text
menu_entry_options #1
- pour_ml                 = 15
- price_krw               = 8000
- source_extracted_option_id = option-001
```

```text
menu_entry_options #2
- pour_ml                 = 30
- price_krw               = 15000
- source_extracted_option_id = option-002
```

## 14 통합 최종 검수 응답

프론트엔드는 polling 또는 SSE로 처리 상태를 조회한다. 백엔드는 운영자의 중간 개입 없이 전체 항목 분류, 옵션 구조화, 상품 후보 생성, 최고 점수 후보를 이용한 임시 연결과 현재 메뉴판 대비 임시 diff 생성까지 마친 뒤 하나의 통합 검수 응답을 반환한다.

```http
GET /api/menu-imports/import-001
```

```json
{
  "menuImportId": "import-001",
  "status": "ready_for_review",
  "reviewVersion": 3,
  "images": [
    {
      "imageId": "image-001",
      "imageOrder": 1,
      "imageUrl": "https://cdn.example.com/signed/menu-image-001",
      "items": [
        {
          "extractedItemId": "item-007",
          "rawText": "딘스톤 12년 15ml 8.0 / 30ml 15.0",
          "extractedLineType": "product",
          "correctedLineType": null,
          "effectiveLineType": "product",
          "initialResolutionStatus": "exact_match",
          "extractedProductName": "딘스톤 12년",
          "extractedBrandName": "딘스톤",
          "extractedAgeYears": 12,
          "extractedEditionName": null,
          "extractedAbv": null,
          "extractionConfidence": 0.92,
          "proposedProductId": "product-deanston-12",
          "options": [
            {
              "extractedOptionId": "option-001",
              "optionOrder": 1,
              "extractedPourMl": 15,
              "extractedPriceKrw": 8000
            },
            {
              "extractedOptionId": "option-002",
              "optionOrder": 2,
              "extractedPourMl": 30,
              "extractedPriceKrw": 15000
            }
          ],
          "candidates": [
            {
              "productId": "product-deanston-12",
              "displayName": "Deanston 12",
              "brandName": "Deanston",
              "ageYears": 12,
              "editionName": null,
              "matchMethod": "alias",
              "score": 1.0,
              "evidence": {
                "aliasExact": true,
                "brandExact": true,
                "ageExact": true
              }
            }
          ]
        }
      ]
    }
  ],
  "proposedChanges": [
    {
      "changeId": "change-001",
      "changeType": "add",
      "extractedItemId": "item-007",
      "before": null,
      "after": {
        "productId": "product-deanston-12",
        "displayName": "Deanston 12",
        "options": [
          {
            "extractedOptionId": "option-001",
            "pourMl": 15,
            "priceKrw": 8000
          },
          {
            "extractedOptionId": "option-002",
            "pourMl": 30,
            "priceKrw": 15000
          }
        ]
      },
      "summary": "Deanston 12와 2개 가격 옵션 추가",
      "decision": "pending"
    }
  ]
}
```

`rawText`는 해당 추출 항목에 대응하는 OCR 원문 블록이다. 원본 사진은 `imageUrl`로 함께 제공해 프론트엔드가 OCR 원문과 이미지를 대조할 수 있게 한다. OCR 엔진의 전체 토큰, bounding box, 원본 응답까지 검수 화면에 필요하지 않다면 이 응답에 모두 포함하지 않고 별도 상세 API나 `extraction_runs.raw_output`에서 조회한다.

`candidates`는 해당 항목의 기존 상품 후보 전체이고 `evidence`는 후보별 점수와 순위의 근거다. 프론트엔드는 필요한 근거만 운영자에게 설명용으로 표시할 수 있다. `proposedProductId`는 후보 중 백엔드가 임시 diff 계산에 사용한 상품이며 운영자 확정값이 아니다.

`proposedChanges.before`와 `after`는 프론트엔드가 현재 메뉴와 제안 메뉴를 구조적으로 비교하기 위한 스냅샷이다.

```text
add
- before = null
- after  = 추가할 상품과 옵션

update
- before = 현재 게시 중인 상품과 옵션
- after  = 추출 및 임시 매칭으로 제안된 상품과 옵션

remove
- before = 현재 게시 중인 상품과 옵션
- after  = null
```

`summary`는 사람이 빠르게 읽기 위한 보조 문구이며 변경 판정이나 최종 반영의 기준으로 사용하지 않는다. 백엔드는 구조화된 `before`와 `after`를 기준으로 검증하고 17장에서 최종 diff를 다시 계산한다.

운영자는 한 화면에서 각 항목의 `extractedLineType`, `correctedLineType`, `effectiveLineType`, `initialResolutionStatus`, 상품명, 하위 가격·용량 옵션, 기존 상품 후보, 신규 브랜드·상품 생성 제안, 현재 메뉴판 대비 추가·수정·삭제 초안을 함께 확인한다. `extractedLineType`과 `initialResolutionStatus`는 시스템의 최초 판단이며 검수로 덮어쓰지 않는다. 상품 항목에서는 기존 상품 선택, 다른 후보 선택, 상품 검색, 상품명과 옵션 수정, 신규 상품 등록을 선택할 수 있다. 신규 상품을 등록할 때는 기존 `brandId`를 선택하거나 신규 브랜드의 대표 이름과 별칭을 직접 확정해야 한다. 비상품 항목은 유형을 확정하고, OCR 잡음이나 중복처럼 사용할 수 없는 항목은 제외한다.

이 화면에 표시되는 최고 점수 상품과 `proposedChanges`는 최종 데이터가 아니라 통합 검수를 돕기 위한 임시 제안이다. 검수 전에는 신규 `brands`, `products`, alias와 고객에게 노출되는 메뉴 데이터를 생성하거나 변경하지 않는다.

운영자는 모든 판단을 마친 뒤 한 번의 요청으로 제출한다.

```http
POST /api/menu-imports/import-001/review-and-apply
```

```json
{
  "reviewVersion": 3,
  "itemDecisions": [
    {
      "extractedItemId": "item-007",
      "finalLineType": "product",
      "action": "select_existing_product",
      "productId": "product-deanston-12",
      "correctedProductName": "딘스톤 12년",
      "options": [
        {
          "extractedOptionId": "option-001",
          "optionLabel": null,
          "pourMl": 15,
          "priceKrw": 8000
        },
        {
          "extractedOptionId": "option-002",
          "optionLabel": null,
          "pourMl": 30,
          "priceKrw": 15000
        }
      ]
    }
  ],
  "changeDecisions": [
    {
      "changeId": "change-001",
      "decision": "apply"
    }
  ]
}
```

`finalLineType`은 AI의 `extractedLineType`을 그대로 확정하거나 운영자가 교정한 최종 항목 역할이다. 최초 값과 같으면 `corrected_line_type = null`, 다르면 `corrected_line_type = finalLineType`으로 저장한다. `finalLineType = product`이면 `action`으로 기존 상품 선택 또는 신규 상품 생성을 함께 제출해야 한다. 비상품 유형이면 상품 연결 없이 유형만 확정하며, 판독 불가·OCR 잡음·중복 항목은 `rejected` 처리한다.

`reviewVersion`은 운영자가 본 임시 결과 이후 다른 처리로 후보나 메뉴가 바뀌었는지 확인하는 낙관적 잠금 값이다.

## 15 기존 상품으로 확정

기존 상품 선택은 14장의 통합 최종 요청에 포함한다. 백엔드는 상품 존재 여부, 활성 상태, 각 옵션의 가격과 용량 범위를 다시 검증한 뒤 최종 반영 트랜잭션에서 `extracted_items`와 `extracted_options`를 갱신한다.

브랜드·연수·에디션 충돌은 거부 사유가 아니다. AI가 연수나 에디션을 잘못 읽었을 때 운영자가 올바른 상품을 골라 바로잡을 수 있어야 하기 때문이다. 제출 전에 업주에게 확인을 묻지도 않는다. 대신 최종 반영 트랜잭션에서 백엔드가 고른 상품과 그 줄의 추출 연수와 에디션을 10장의 규칙으로 다시 비교하고, `ageConflict`, `editionConflict`, `editionOnlyInExtracted` 중 하나라도 해당하면 그 상품에 연결해 게시한 뒤 `menu_item_checks`(스키마 가이드 7.7)에 사유 `attribute_conflict`로 올린다. 후보에서 고른 상품과 검색에서 고른 상품 모두 같고, 제출한 사람이 operator여도 같다. 메뉴판 이름을 고친 줄은 추출값이 예전 이름에서 나온 값이므로 비교하지 않고 17장의 다시 매칭을 따른다(API 명세 8.7, 8.11).

```text
selected_product_id    = product-deanston-12
selected_match_method  = 1순위 그대로 확정하면 후보의 alias/embedding/llm, 그 외에는 manual
match_confidence       = 선택 상품이 후보에 있으면 해당 score, 직접 검색이면 null
review_status          = confirmed 또는 corrected
corrected_product_name = 필요한 경우 수정값
reviewed_at            = 현재 시각
```

검수 제출은 줄마다 최종 옵션 목록 전체(`options`)를 보낸다(API 명세 8.1). 추출 옵션을 가리키는 옵션(`extractedOptionId`)의 값이 추출값과 다르면 해당 `extracted_options` 행의 `corrected_option_label`, `corrected_price_krw`, `corrected_pour_ml`에 저장한다. 목록에서 빠진 추출 옵션은 게시하지 않고, `extractedOptionId`가 없는 옵션은 업주가 새로 더한 옵션으로 게시한다. 교정값 컬럼의 `null`은 "고치지 않음"이므로, 업주가 값을 `null`로 지운 것은 기록되지 않는다. 검수에서 옵션을 지웠는지, 더했는지도 따로 저장하지 않는다. 게시된 옵션 행은 다음 게시 때 다시 쓰이므로 이런 검수 결정은 나중에 추적할 수 없다.

AI 제안과 추출값을 그대로 승인하면 `confirmed`, 값을 수정하거나 다른 상품을 선택하면 `corrected`로 처리할 수 있다. `selected_match_method`는 운영자가 최종 확정했다는 사실 자체가 아니라 자동 1순위가 실제로 유지됐는지를 나타낸다. 따라서 모든 검수를 무조건 `manual`로 기록하지 않는다. 다른 후보를 선택하면 방법은 `manual`이지만 그 후보에 대해 시스템이 계산한 `score`는 `match_confidence`에 남긴다. 후보 목록에 없던 상품을 직접 검색하거나 신규 등록하면 대응 점수가 없으므로 null로 둔다.

### 15.1 확인된 별칭 등록

운영자가 확인한 정상적인 새 표기라면 최종 반영 트랜잭션에서 `product_aliases`에 추가할 수 있다.

```text
product_id       = product-deanston-12
alias_text       = 딘스톤 12년
normalized_alias = 딘스톤12
language_code    = ko
is_searchable    = true
created_at       = 현재 시각
```

단순 띄어쓰기 차이는 정규화로 처리하므로 별도 별칭이 필요하지 않을 수 있다. 명백한 OCR 오류는 기본적으로 별칭으로 등록하지 않는다. 반복되는 내부 OCR 표기를 반드시 보관해야 한다면 `is_searchable = false`를 검토할 수 있다.

### 15.2 검수에서 고른 상품의 확인 (I4-P18, API 명세 8.7)

업주가 검수에서 고른 상품이 줄과 맞지 않아 보이면 운영자 확인에 올린다. 비교는 `app/matching/pick_check.py`의 `check_pick(줄 이름, 줄 연수, 고른 상품)`이 한다. 후보와 관계없이 연수와 그 브랜드의 상품만 본다.

| 순서 | 판단 | 사유 |
|---|---|---|
| 1 | 줄 연수(`extracted_age_years`)와 상품 연수가 둘 다 있고 다르다 | `ageConflict` |
| 2 | 고른 상품과 같은 브랜드에서 연수가 맞는(같거나 한쪽이 없는) 상품들 중, 줄과의 임베딩 유사도가 고른 상품보다 `EDITION_MARGIN`(0.05) 넘게 높은 상품이 있다 | `editionNotClosest` |

- 임베딩은 임베딩 후보 단계와 같은 문자 n-gram TF-IDF와 같은 카탈로그 글(표시명과 별칭)을 쓴다. 이 단계가 꺼져 있어도 같은 인덱스를 따로 만들어 쓴다.
- 질의는 줄 이름, 어휘집(`vocab_ko_en.json`)으로 한글 위스키 용어를 영문으로 바꾼 이름, 그것의 한글을 로마자로 바꾼 글(`romanize.py`, 음운 변화 없는 로마자 표기)을 이어 붙인 것이다. 문자 n-gram은 한글과 영문 사이에 겹치는 조각이 없어서, 한글 줄이 영문 상품명과 글자 때문에 멀어지는 것을 줄이려는 것이다.
- 에디션을 글자로 비교하지 않는 이유: 메뉴의 에디션 표기("솔리스트 셰리 오크", "디스틸러리 12Y", "배치 4")는 카탈로그의 에디션명·별칭과 거의 같지 않다. 10장의 글자 비교를 쓰면 정답 상품을 고른 줄의 절반 가까이가 확인에 오른다.
- 측정(검수가 필요하고 정답 상품이 카탈로그에 있는 줄, 서버와 같은 인덱스): 정답을 고른 경우와 같은 브랜드의 다른 상품을 고른 경우를 모두 만들어 비교했다.

| 세트 | 줄 | 정답을 골랐는데 확인에 오름 | 다른 상품을 골랐을 때 잡음 |
|---|---|---|---|
| dev (service 카탈로그) | 184 | 9.8% (글자 비교 46.7%) | 89.5% (84.5%) |
| I3 (as-is 카탈로그) | 122 | 9.0% (34.4%) | 87.7% (76.0%) |

- 남는 확인은 대부분 이름만으로 갈리지 않는 줄이다("달모어 12Y 쉐리"와 달모어 12년의 셰리 계열 형제들, 릴리스 번호만 다른 "캐스크 스트랭스 배치 4"). 놓치는 경우는 고른 상품이 이름과 거의 같은 형제(에디션 없는 기본 상품 등)일 때다. 여유 0이면 두 비율이 각각 몇 포인트씩 오르고, 0.10이면 내린다.

## 16 신규 상품 등록

기존 후보가 없거나 모두 잘못된 상품이면 운영자가 통합 검수 화면에서 신규 상품 등록을 선택한다. 신규 상품 등록(`create_product`)은 operator만 할 수 있으며, 업주가 보내면 백엔드가 `OPERATOR_ONLY`로 거부한다(API 명세 8.1). 업주는 그런 줄을 상품 없이 게시하고, 운영자가 확인 목록에서 연결하거나 등록한다(API 명세 8.10, 3.18). 이때 상품 정보뿐 아니라 기존 브랜드 사용 또는 신규 브랜드 생성 중 하나를 운영자가 명시적으로 선택한다. 기존 브랜드라면 `brandId`를 제출하고, 신규 브랜드라면 `canonicalName`과 별칭을 제출한다. 검수 화면에서는 생성 예정 데이터만 보여주며 실제 카탈로그 행은 최종 제출 전까지 만들지 않는다.

최종 확정 단계는 AI로 브랜드를 다시 추론하지 않는다. 운영자가 제출한 브랜드 결정을 백엔드가 규칙과 DB 조회로 검증한다. 추출된 브랜드 표기가 기존 별칭에 없을 때 AI가 검수 전 후보를 추천할 수는 있지만, 최종 `brandId` 또는 신규 생성 여부는 운영자가 결정한다.

### 16.1 브랜드 및 상품 생성 직전 중복 검사

운영자가 통합 검수에서 신규 등록을 선택해도 백엔드는 최종 반영 트랜잭션 안에서 브랜드와 상품의 중복을 다시 검사한다. 임시 제안이 생성된 뒤 최종 제출되기 전까지 다른 요청이 같은 브랜드나 상품을 먼저 만들었을 수 있기 때문이다.

메뉴 항목 직접 추가(API 명세 3.14.3)에서 카탈로그에 없는 상품을 만들 때도 같은 요청 형식과 이 절의 중복 검사를 그대로 쓴다. 검수와 직접 추가 모두 만든 브랜드와 상품에 요청한 사용자(`created_by_user_id`)를 남긴다.

신규 브랜드를 요청한 경우 `canonicalName`과 제출된 모든 별칭을 같은 함수로 정규화해 `brand_aliases.normalized_alias`를 정확 조회한다. 동일 브랜드가 확인되면 아무것도 만들지 않고 `409 DUPLICATE_BRAND_FOUND`로 거부한다. 응답에는 기존 브랜드 정보가 담기며, 운영자가 기존 브랜드를 골라 다시 제출한다. 이름만 유사한 브랜드는 자동으로 동일 브랜드라 판단하지 않으며, 검수 화면에서 운영자가 기존 브랜드인지 신규 브랜드인지 결정한다.

상품 중복 판정 (현재 구현):

활성·비활성 상품을 모두 대상으로 다음 중 하나라도 해당하면 중복으로 보고, 아무것도 만들지 않고 `409 DUPLICATE_PRODUCT_FOUND`로 거부한다.

1. 제출한 `displayName`이나 별칭 중 하나를 정규화한 값이 기존 `product_aliases.normalized_alias`와 정확히 일치한다.
2. `brand_id`, `category`, `age_years`, 정규화한 `edition_name`이 모두 같은 상품이 있다.

`display_name`이 비슷한 상품을 찾는 유사도 비교는 하지 않는다. 1번 때문에, 구조화 속성(연수·에디션 등)이 다른 상품이라도 제출한 별칭이 기존 상품의 별칭과 겹치면 거부된다. 운영자는 기존 상품을 고르거나, 겹치는 별칭을 빼고 다시 제출한다. 이렇게 하면 하나의 별칭이 여러 상품을 가리키지 않아 이후 정확 일치 매칭이 단순해진다.

**잠재적 문제점**

- **애매한 표기가 한 상품으로 굳어질 수 있다.** 예: `맥캘란 12`가 Macallan 12 Sherry Oak의 별칭인 상태에서 Macallan 12 Double Cask를 새로 만들면, 운영자는 `맥캘란 12`를 빼야 생성할 수 있다. 이후 메뉴에 `맥캘란 12`만 적혀 있으면 실제로는 어느 쪽인지 알 수 없는데도 Sherry Oak로 `exact_match`가 되어 잘못된 자동 제안이 나온다. 이는 "잘못 합치는 것이 놓치는 것보다 나쁘다"는 매칭 원칙과 어긋날 수 있다.
- **스키마 설계와 방향이 다르다.** `product_aliases.normalized_alias`는 애매한 표기가 여러 상품의 후보가 되도록 일부러 전역 unique가 아니게 설계했는데, 신규 생성 단계에서는 별칭 공유를 막고 있다.
- **오류 의미가 실제와 다를 수 있다.** 다른 상품인데 별칭만 겹친 경우에도 `DUPLICATE_PRODUCT_FOUND`("같은 상품이 이미 등록되어 있습니다")가 반환되어 운영자가 혼란스러울 수 있다.
- **표기 차이로 같은 상품을 놓칠 수 있다.** 유사도 비교가 없으므로, 별칭도 겹치지 않고 연수·에디션 입력도 다르게 들어간 같은 상품은 중복으로 잡히지 않는다.

**검토 필요성**

현재 카탈로그 시드는 상품끼리 별칭이 겹치지 않으며, 운영 중 이 상황이 실제로 발생한 사례는 아직 없다. Iteration 2에서 Naver 기반 상품 기준 정책을 정할 때 다음을 함께 결정한다.

- 구조화 속성이 다른 상품끼리 별칭 공유를 허용할지(허용하면 해당 표기는 `ambiguous`로 운영자가 매번 선택)
- 별칭만 겹친 경우를 `DUPLICATE_PRODUCT_FOUND`와 구분되는 코드나 메시지로 알릴지
- 유사 이름 비교를 중복 검사에 추가할지

```json
{
  "code": "DUPLICATE_PRODUCT_FOUND",
  "existingProduct": {
    "productId": "product-existing",
    "displayName": "Deanston Virgin Oak",
    "brandName": "Deanston",
    "category": "whisky",
    "ageYears": null,
    "editionName": "Virgin Oak",
    "isActive": true
  }
}
```

여러 상품이 걸리면 활성 상품을 먼저 돌려준다. 비활성 상품은 대부분 잘못 만들어져 정리된 중복이고 실제 상품은 따로 활성 상태로 있으므로, 비활성 상품이 먼저 나오면 운영자나 업주가 고를 수 있는 상품이 있는데도 막히기 때문이다. 지금 구현은 상품명 순으로 첫 번째를 돌려주며, 메뉴 직접 편집을 구현할 때 고친다(API 명세 9.5). `isActive = false`인 상품은 고를 수 없으므로 다시 제출하지 않고 상품 검색으로 안내한다.

기존 행을 조용히 연결하지 않는 이유는 운영자가 의도하지 않은 상품(예: 이름은 같지만 비활성화된 상품)에 연결되는 것을 막기 위해서다. 거부되면 작업은 `ready_for_review`를 유지하고, 운영자가 응답의 기존 브랜드·상품을 확인해 선택한 뒤 다시 제출한다. 전체 응답 형식은 API 명세 9.5를 따른다. 예외로, 같은 제출 안에서 두 줄이 같은 신규 상품을 만들거나 신규 브랜드 하나에 상품 여러 개를 만들면 한 행을 함께 쓴다. 운영자가 아직 존재하지 않는 행을 고를 방법이 없기 때문이다.

### 16.2 기존 브랜드 사용

`brand_aliases.normalized_alias` 조회로 브랜드가 확인되면 기존 `brand_id`를 사용한다.

```json
{
  "extractedItemId": "item-007",
  "action": "create_product",
  "brand": {
    "type": "existing",
    "brandId": "brand-deanston"
  },
  "product": {
    "category": "whisky",
    "displayName": "Deanston Virgin Oak",
    "ageYears": null,
    "editionName": "Virgin Oak",
    "abv": 46.3
  },
  "aliases": [
    {
      "aliasText": "딘스톤 버진 오크",
      "languageCode": "ko",
      "isSearchable": true
    },
    {
      "aliasText": "Deanston Virgin Oak",
      "languageCode": "en",
      "isSearchable": true
    }
  ]
}
```

백엔드는 14장의 통합 최종 요청을 받은 뒤 하나의 반영 트랜잭션에서 `products`, `product_aliases`, `extracted_items`, `extracted_options`를 갱신한다.

```text
products
- category                       = whisky
- display_name                   = Deanston Virgin Oak
- brand_id                       = brand-deanston
- age_years                      = null
- edition_name                   = Virgin Oak
- abv                            = 46.30
- is_active                      = true
- created_from_extracted_item_id = item-007
- created_at                     = 현재 시각
- updated_at                     = 현재 시각
```

`created_from_extracted_item_id`는 최초 상품 생성을 촉발한 추출 상품 항목만 가리킨다. 이후 다른 메뉴에서 같은 상품이 발견돼도 변경하지 않는다.

### 16.3 신규 브랜드와 상품 동시 생성

브랜드도 존재하지 않으면 다음과 같이 요청할 수 있다.

```json
{
  "extractedItemId": "item-007",
  "action": "create_product",
  "brand": {
    "type": "new",
    "canonicalName": "New Distillery",
    "aliases": [
      {
        "aliasText": "뉴 디스틸러리",
        "languageCode": "ko"
      },
      {
        "aliasText": "New Distillery",
        "languageCode": "en"
      }
    ]
  },
  "product": {
    "category": "whisky",
    "displayName": "New Distillery 12",
    "ageYears": 12,
    "editionName": null,
    "abv": 46.0
  },
  "aliases": [
    {
      "aliasText": "뉴 디스틸러리 12년",
      "languageCode": "ko",
      "isSearchable": true
    },
    {
      "aliasText": "New Distillery 12YO",
      "languageCode": "en",
      "isSearchable": true
    }
  ]
}
```

백엔드 트랜잭션 순서:

1. 브랜드와 브랜드 별칭 중복 재검사
2. `brands` 생성
3. `brand_aliases` 생성
4. 상품 중복 후보 재검사
5. `products` 생성
6. `product_aliases` 생성
7. `extracted_items.selected_product_id`를 새 상품과 연결
8. 검수 상태와 시각 저장

`brands.canonical_name`은 운영자가 확인한 기준 브랜드명이다. `brand_aliases.alias_text`는 실제 한글 영문 표기를 보존하고 `normalized_alias`는 백엔드가 자동 생성한다.

## 17 최종 diff 재계산과 원자적 반영

통합 최종 요청을 받은 백엔드는 AI를 호출하지 않고 운영자가 명시적으로 제출한 항목 유형, `productId`, 브랜드 결정, 상품 정보와 옵션을 규칙으로 검증한다. 다음 작업 전체는 하나의 `SERIALIZABLE` 트랜잭션 경계에서 수행한다. 신규 브랜드·상품 생성 부분만 별도 재시도하지 않는 이유는 최초 중복 조회와 diff 계산 결과까지 모두 오래된 상태일 수 있기 때문이다.

```text
1. bars 행 잠금(FOR UPDATE), 그다음 menu_import 잠금, 상태와 reviewVersion 검증
2. 검수 데이터를 만든 뒤 현재 메뉴판이 바뀌었는지 검사
3. 모든 finalLineType과 추출값 교정 검증
4. 기존 상품 선택 검증, 이름을 고친 줄의 다시 매칭(API 명세 8.11), 상품 없이 게시하는 줄의 이름 키 계산
5. 신규 브랜드·상품 중복 재검사와 필요한 행 생성
6. extracted_items와 extracted_options 최종 갱신
7. 확정된 결과를 기준으로 최종 변경 계산
8. 현재 메뉴판에 변경 적용(품절과 할인 이어 받기), menu_boards.version 증가
9. menu_import_changes 결정과 review_confirmed_at 저장
10. menu_imports.status = applied 및 completed_at 저장, 검수 초안(review_draft) 지우기
```

서로 다른 업장의 최종 확정 요청이 같은 신규 브랜드나 상품을 동시에 등록하면 양쪽 모두 최초 중복 조회에서 `없음`을 볼 수 있다. `SERIALIZABLE` 격리 수준에서는 DB가 두 트랜잭션을 순서대로 실행한 것과 같은 결과를 만들 수 없는 경우 하나를 직렬화 충돌로 중단한다. 백엔드는 중단된 트랜잭션을 완전히 롤백하고 다음처럼 처음부터 다시 실행한다.

```text
최대 3회 반복:
    SERIALIZABLE 트랜잭션 시작
    1~10단계를 모두 다시 실행

    커밋 성공:
        적용 결과 반환

    serialization failure:
        전체 롤백
        짧은 임의 지연 후 재시도

    그 밖의 오류:
        재시도하지 않고 오류 반환

3회 모두 serialization failure:
    잠시 후 다시 제출하도록 충돌 오류 반환
```

재시도에서 앞선 요청이 만든 브랜드나 상품이 중복 재검사에서 조회되면 새 행을 만들지 않고 `409 DUPLICATE_*_FOUND`로 거부해, 운영자가 그 기존 항목을 고르게 한다. `menu_import.status`, `reviewVersion`, 운영자 결정도 매번 다시 검증하며, 이미 `applied`된 작업은 다시 적용하지 않는다. AI 호출, 객체 저장소 업로드, 알림 전송처럼 DB 롤백으로 되돌릴 수 없는 외부 작업은 이 트랜잭션 안에서 실행하지 않는다. 적용 후 이벤트의 신뢰성 있는 전달이 필요해지면 별도의 outbox 패턴을 검토한다.

운영자의 결정은 최종이다. 다른 후보를 고르거나 가격을 고쳐서 최종 변경이 임시 diff와 달라져도 그대로 반영한다.

7단계의 최종 변경도 같은 상품의 줄을 합쳐 계산한다(API 명세 8.12). 같은 `productId`로 제출한 줄끼리 표기와 용량이 같은 옵션의 가격이 다르면 3단계에서 `OPTION_PRICE_CONFLICT`로 거부한다. 다시 매칭 때문에 같은 상품이 된 줄의 가격 충돌은 거부하지 않고, 이름을 고치지 않은 줄의 가격을 쓴 뒤 `price_conflict`로 운영자 확인에 올린다. 상품 없는 위스키 줄이 같은 이름 키로 합쳐져 생긴 충돌도 거부하지 않고 메뉴 순서가 앞선 줄의 가격을 쓰며 `price_conflict`를 더한다. 이름 키는 서버만 계산하므로 업주가 미리 알 수 없기 때문이다. 위스키가 아닌 메뉴(`kind = other`)는 운영자 확인에 올리지 않으므로, 같은 이름 키로 합쳐진 줄의 충돌도 `OPTION_PRICE_CONFLICT`로 거부해 업주가 고르게 한다.

4단계의 다시 매칭은 업주가 메뉴판 이름을 고친 위스키 줄(`correctedProductName`의 정규화값이 추출한 상품명의 정규화값과 다름)에만 한다. 처리 단계와 같은 규칙 매처를 고친 이름 하나로 실행하고, LLM 층과 임베딩 후보 단계는 쓰지 않는다. 결과가 제출한 상품과 같으면 그대로, 다른 상품 하나로 확정되면 그 상품으로 바꾸고, 확정되지 않으면 상품 없는 위스키로 게시한다. 바뀌거나 풀린 줄은 `menu_item_checks`(스키마 가이드 7.7)에 올린다. 그 줄이 임시 diff에서 현재 메뉴판의 항목과 비교되었다면, 다시 매칭으로 달라진 새 항목이 그 항목의 자리를 대신하고 그 항목은 `remove` 변경 없이도 메뉴판에서 빠진다. 업주가 고친 카드 하나가 메뉴판의 두 줄로 남지 않게 하기 위해서다. 이 경우와, 미연결 항목과 비교된 줄을 상품에 연결해 그 줄이 상품의 항목으로 옮겨 가는 경우(13장, API 명세 3.14.1)를 빼면 현재 메뉴판의 항목은 운영자가 `apply`한 `remove`로만 빠진다. 다만 검수 데이터를 만든 뒤 현재 메뉴판이 바뀌었으면(다른 작업이 먼저 게시된 경우 등) 운영자는 오래된 메뉴판을 보고 결정한 것이므로 반영하지 않는다. 이때 백엔드는 임시 diff를 다시 만들고 `review_version`을 올린 뒤 `REVIEW_OUTDATED`를 반환하며, 작업은 `ready_for_review` 상태를 유지한다.

8단계에서 품절과 할인은 다음처럼 이어진다. 품절은 `bar_menu_items.sold_out_at`에 있어 메뉴판에 남는 항목에서는 그대로이고, `remove`로 빠진 항목은 `null`로 되돌린다. 할인은 옵션 행에 있어 옵션을 새로 쓰면 사라지므로, 표기, 용량, 정가가 모두 같은 새 옵션에 옮긴다. 정가가 바뀌거나 옵션이 없어지면 할인을 버린다. 검수 제출에는 할인 필드가 없어 검수에서 새 할인을 정하지 않는다. 새 할인은 반영 뒤 직접 편집(API 명세 3.14.4)으로만 정한다. 품절 표시와 판매 정보 확인(API 명세 3.14.8, 3.14.9)은 검수 중에도 받지만 메뉴판 내용을 바꾸지 않으므로, 2단계의 "메뉴판이 바뀌었는지" 검사에서 변경으로 보지 않는다.

메뉴 직접 편집(API 명세 3.14)은 업장에 미완료 등록 작업이 있으면 받지 않는다. 업장당 미완료 작업도 하나뿐이므로, 검수 데이터를 만든 뒤 반영하기 전까지 메뉴판이 바뀌는 일은 없다. 위의 재검사는 안전장치로 남긴다. 직접 편집은 작업이 `applied`, `failed`, `canceled`가 된 뒤에만 가능하며, `menu_boards.version`으로 서로의 변경을 덮어쓰지 않게 한다. 직접 편집도 등록 작업을 만들 때처럼 `bars` 행을 `FOR UPDATE`로 잠근 뒤 미완료 작업을 확인한다. 그래야 확인한 직후에 등록 작업이 생겨 검수 중에 메뉴판이 바뀌는 일이 없다.

메뉴판이나 메뉴 항목에 영향을 주는 요청은 모두 같은 `bars` 행을 먼저 잠그고 차례로 처리한다(API 명세 3.14.1). 등록 작업 생성, 검수 반영(1단계), 직접 편집, 품절 표시, 판매 정보 확인이 여기에 든다. 그래서 검수가 항목을 내리는 동안 들어온 품절 표시는 반영이 끝난 뒤 항목이 없음을 보고 거부되고, 반영으로 버전이 오른 뒤 들어온 판매 정보 확인은 버전이 달라 거부된다. 잠그는 순서는 항상 `bars` 다음 `menu_imports`로 같게 해 교착을 막는다.

검수 확정과 메뉴판 반영은 같은 트랜잭션 안에서 완료되므로 중간 `approved` 상태는 두지 않는다. 성공하면 `ready_for_review`에서 `applied`로 바로 전환되고, 어느 단계에서든 실패하면 상태 변경과 메뉴판 변경이 함께 롤백된다.

## 18 브랜드 상품 별칭 필드 결정 기준

### 18.1 brands

| 필드 | 결정 주체 | 결정 방식 |
|---|---|---|
| `id` | 백엔드 | 신규 브랜드 생성 시 UUID 생성 |
| `canonical_name` | 운영자 확인 후 백엔드 저장 | 시스템이 기준으로 사용할 브랜드명 |
| `created_at` | 백엔드 | 생성 시각 |
| `updated_at` | 백엔드 | 생성 및 수정 시각 |

### 18.2 brand_aliases

| 필드 | 결정 주체 | 결정 방식 |
|---|---|---|
| `id` | 백엔드 | UUID 생성 |
| `brand_id` | 백엔드 | 선택하거나 새로 만든 브랜드 ID |
| `alias_text` | 운영자 확인 | 실제 브랜드 표기 원문 |
| `normalized_alias` | 백엔드 | 공통 정규화 함수로 자동 생성 |
| `language_code` | 백엔드 제안 또는 운영자 선택 | `ko`, `en` 등 |
| `created_at` | 백엔드 | 생성 시각 |

### 18.3 products

| 필드 | 결정 주체 | 결정 방식 |
|---|---|---|
| `id` | 백엔드 | UUID 생성 |
| `category` | 백엔드 기본값 및 운영자 확인 | 현재 기본 `whisky` |
| `display_name` | 운영자 확인 | 서비스 대표 상품명 |
| `brand_id` | 매칭 결과 및 운영자 확인 | 기존 또는 신규 브랜드 |
| `age_years` | AI 제안 및 운영자 확인 | 연수 없으면 null |
| `edition_name` | AI 제안 및 운영자 확인 | 에디션 없으면 null |
| `abv` | AI 제안 및 운영자 확인 | 메뉴에 없으면 null |
| `is_active` | 백엔드 | 신규 생성 시 true |
| `created_from_extracted_item_id` | 백엔드 | 상품 생성을 촉발한 최초 추출 항목 |
| `created_at` | 백엔드 | 생성 시각 |
| `updated_at` | 백엔드 | 생성 및 수정 시각 |

### 18.4 product_aliases

| 필드 | 결정 주체 | 결정 방식 |
|---|---|---|
| `id` | 백엔드 | UUID 생성 |
| `product_id` | 백엔드 | 연결된 상품 ID |
| `alias_text` | 운영자 확인 | 실제 한글 영문 전체 상품명 |
| `normalized_alias` | 백엔드 | 정규화 함수로 자동 생성 |
| `language_code` | 백엔드 제안 또는 운영자 선택 | `ko`, `en` 등 |
| `is_searchable` | 운영 정책 | 고객 검색에 사용할지 결정 |
| `created_at` | 백엔드 | 생성 시각 |

### 18.5 extracted_items

| 필드 | 채워지는 시점 |
|---|---|
| `raw_text` | AI 추출 직후 |
| `extracted_line_type` | AI가 1차 분류한 값을 저장하며 검수 후에도 변경하지 않음 |
| `corrected_line_type` | 운영자가 최초 역할을 바꾼 경우에만 저장, 그대로 승인하면 null |
| `extracted_product_name` | AI 추출 직후 |
| `extracted_brand_name` | AI가 브랜드 표기를 추출한 경우. 추출이 세 칸(브랜드·연수·에디션)을 모두 비웠고 최초 매칭이 `exact_match`가 아닌 상품 줄은, 최초 후보 생성 때 서버가 `extracted_product_name`에서 읽은 값으로 채운다(I4-P18, 아래 참고) |
| `extracted_age_years` | AI가 연수를 추출한 경우, NAS 또는 미인식이면 null. 위와 같은 줄은 서버가 이름에서 읽은 연수 |
| `extracted_edition_name` | AI가 에디션 표기를 추출한 경우. 위와 같은 줄은 서버가 이름에서 읽은 에디션(어휘집이 모두 옮길 수 있으면 영문) |
| `extracted_abv` | AI가 도수를 추출한 경우 |
| `extraction_confidence` | AI 추출 직후 |
| `initial_resolution_status` | 최초 후보 생성 완료 시 `exact_match`, `ambiguous`, `unmatched` 중 하나를 저장하고 검수 후에도 변경하지 않음. `exact_match`를 확정한 규칙은 후보 `evidence.rule`에 남음. 매칭 미실행 항목은 null |
| `selected_product_id` | 운영자가 기존 또는 신규 상품을 확정한 후 |
| `selected_match_method` | 1순위 제안 확정이면 후보 `method` 복사, 다른 선택·검색·신규 등록이면 `manual` |
| `match_confidence` | 최종 선택 상품이 후보에 있으면 해당 `score` 복사, 직접 검색·신규 등록·비상품이면 null |
| `review_status` | 초기 `pending`, 검수 후 변경 |
| `corrected_product_name` | 운영자가 상품명을 수정한 경우 |
| `reviewed_at` | 검수 완료 시 |

이름에서 읽은 값(I4-P18): 지금 추출(하이브리드 프롬프트)은 브랜드·연수·에디션을 따로 내지 않으므로 세 칸이 비어 있다. 확정되지 않은 상품 줄은 검수에서 새 상품 등록으로 갈 수 있어, 서버가 규칙 매칭과 같은 방식으로 줄 이름을 읽어 세 칸을 채운다(`app/matching/product_draft.py`). 카탈로그 브랜드로 시작하는 이름이면 그 브랜드 표기, 단위가 붙은 연수(또는 브랜드 바로 뒤의 8 이상 숫자), 나머지가 에디션이다. 추출이 한 칸이라도 채운 줄, `exact_match` 줄, 두 상품이 한 줄에 적힌 줄(`evidence.multiProduct`)은 건드리지 않는다. 이 값은 모델이 읽은 값이 아니라 이름을 규칙으로 나눈 값이므로 틀릴 수 있고, 매칭 결과(`initial_resolution_status`, 후보)에는 쓰이지 않는다. 검수 응답의 `extractedBrandName`·`extractedAgeYears`·`extractedEditionName`과 `newProductDraft`가 이 칸을 그대로 보여 준다. API 명세 8.7의 운영자 확인은 이렇게 채운 연수를 추출 연수로 쓴다(15.2).

### 18.6 extracted_options

| 필드 | 채워지는 시점 |
|---|---|
| `extracted_item_id` | 부모 추출 상품 항목 저장 직후 |
| `option_order` | AI가 반환한 원본 표시 순서에 따라 저장 |
| `extracted_option_label` | AI 추출 직후, 값이 없으면 null |
| `extracted_price_krw` | AI 추출 직후 |
| `extracted_pour_ml` | AI 추출 직후 |
| `corrected_option_label` | 운영자가 옵션명을 수정한 경우 |
| `corrected_price_krw` | 운영자가 가격을 수정한 경우 |
| `corrected_pour_ml` | 운영자가 용량을 수정한 경우 |

