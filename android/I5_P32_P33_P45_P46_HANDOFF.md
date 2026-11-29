# I5-P32/P33/P45/P46 Android handoff

Approved source: the interactive HTML reviewed in this chat on 2026-11-29, with the final P33 text below. The HTML's fixture names, counts and prices are not production data. Changes build on `main` at `c0c1416d`; backend, AI, owner-web and shared API specification files are outside this Android PR.

## Implemented Android behavior

- **P32**: the registration phone screen's Next button opens the existing Material bottom-sheet style with “전화번호를 공개할까요?”, “승인 후 매장 정보에서 바꿀 수 있어요.”, left “나중에”, right “동의”. The choice is part of the registration draft. Changing a linked or directly entered number invalidates consent; restoring an unanswered Review checkpoint returns to the phone step. The approved bar's actual `OwnerInfoHtmlV4Screen` has `전화번호` and a right-aligned `공개` checkbox. Saving, Back/discard and process-state restoration reuse the existing editor flow. Mock storage keeps a private number while customer preview omits it.
- **P33**: keep the existing title **새로운 위스키 안내** and replace its body with **BottleMap에 처음 등록되는 위스키가 있어요. 운영자가 확인한 후에 검색돼요.** For live publication, display it only after this import's acknowledged `result.unlinkedWhisky > 0`. An unknown/lost response does not manufacture a count or a new-whisky notice. Mock reviews retain their explicit fixture decision fallback.
- **P45**: P18 query/product lookups send the existing `includeSoldOut=true`, decode `soldOut`, and keep selling bars ahead of sold-out bars under all existing sorts. Each sold-out result has a badge; there is no extra sold-out section explanation. List/map selection remains usable. Customer menu mapping and owner customer-preview keep sold-out entries, order, price, options and discounts. Rows use the existing owner gray bottle/text and outlined badge, with no customer mutation actions.
- **P46**: the existing ViewModel launches bar-name and whisky requests as one structured operation. Either failure uses the existing whole-search error/retry. Product-ID follow-ups do not issue a bar-name request. Query candidates survive product/detail navigation, and new queries clear stale bar candidates. A unique exact whisky skips selection only when there are no bar candidates. A unique exact bar opens detail only when there are no whisky candidates, once per saved route to prevent a Back loop. Other results use the existing candidate rows, with separate sections when both kinds are present. Empty results use the approved combined-search copy.

## Backend integration gaps — do not call these complete

### P32: private bar number versus fallback-contact consent

The newly merged API 3.7 field `ownerContactPhonePublic` controls **only the owner's fallback contact** when `bars.phone` is absent. It does not make a non-null bar phone private. The approved checkbox controls the entered **bar phone itself** and preserves that number while private. These are different policies.

Until Haeul Yang (backend) and Hojin Nam (Android) align the contract:

- Full preserve/private/reopen behavior is **Mock only**, represented by the internal `phonePublic` property; it is never serialized as an invented server field.
- Live registration with “나중에” or an unanswered consent cannot submit a bar phone as public. It stops before any write with an explicit server-integration error. It does **not** report a successful application. Explicitly consenting to publish the number uses existing request fields. Fallback contact consent is sent only when the consented number equals the contact number.
- A live request to preserve a nonempty bar number while making it private stops before any write, keeps the form draft, and does **not** report success. Editing an already-public number remains supported. Explicitly clearing the number and withdrawing public visibility uses the existing `phone=null` and `ownerContactPhonePublic=false` semantics; the checkbox never implicitly deletes it.
- Backend needs a reviewed way to retain a private bar number, return its current visibility to the current owner, and enforce visibility in all public phone responses. Permission, revocation and old-client behavior need backend tests and shared spec updates in the backend follow-up.

This restriction is intentional: do not replace it with local-only masking of a number that the public API still exposes, require consent while describing it as optional, or acknowledge a fake save. The Draft PR is not release-ready for P32 until this dependency is resolved.

### P45: customer menu excludes sold-out entries today

API 3.9 still filters sold-out items for guests/customers. Android now retains and styles any returned `soldOut` item, and Mock/customer-preview supports the full cases. Live guest all-sold-out/mixed menu QA remains blocked until backend returns these entries under an agreed contract. Do not request owner credentials for a guest or reconstruct hidden items from unrelated cached data. P45 search works with the already merged P34 contract.

### P33: other client wording

Owner-web and shared specification text need Haeul's separate follow-up for the same approved sentence. This PR does not change files outside Android to make that claim.

## Verification and review scope

Run from the repository root:

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:compileDebugAndroidTestKotlin
```

New JVM coverage checks atomic two-request success/failure, retry, cancellation, query replacement, product follow-up, exact-bar routing, sold-out ordering and menu mapping, actual Retrofit `includeSoldOut` encoding/decoding without network access, consent invalidation and private-phone mock persistence/live guards. Compose test sources cover consent choices, the actual management editor checkbox, and retained read-only sold-out menus. Existing tests asserting sold-out exclusion were replaced by stronger status/price/persistence assertions because P45 changes that behavior; tests were not removed or skipped.

Galaxy S23 user report: 14 of the original 16 checklist items passed; items 10 and 11 were unverified. Items 3/5 confirmed only the temporary live guard, not completed phone visibility integration. Follow-up corrections equalize consent buttons to the secondary 48dp minimum and move sold-out badges inline with names. These corrections need device re-verification. Connected Compose execution is not claimed from source compilation. The browser-only QA checklist is [qa/i5-owner-search.html](qa/i5-owner-search.html), with individual outcomes and a single result-copy action. The file records no app credentials or actual phone numbers.

Risk areas for human review: privacy, FE/BE contract consumption, customer search navigation and owner permission/error behavior. No PR merge or auto-merge is authorized. The shared schedule was read; its status mutation was denied by automatic approval review and no time/date fields were changed.

## Galaxy S23 follow-up

The user requested equal consent button sizes and name-adjacent sold-out badges. Both are implemented without changing data contracts. See [the Korean backend coordination note](I5_P32_P45_BACKEND_COORDINATION.md) for a concrete explanation of the phone visibility flag and guest sold-out menu response gaps, and [the focused retest checklist](qa/i5-owner-search-retest.html). The phrase “private phone storage unsupported” meant that bar-phone visibility has no server field; it did not mean a new number storage system is required.

Previous-head CI follow-up: Android CI passed, but Owner Compose UI CI failed two tests. The single newly added catalog item still produces one preview item (the prior count edit was incorrect), and the business-verification regression must explicitly accept the new phone consent sheet before submission. Both test flows were corrected without deleting/skipping tests or weakening their business assertions. New Compose assertions measure both consent buttons at 48dp and check sold-out badge/name alignment; local source compilation and remote execution are reported separately.
