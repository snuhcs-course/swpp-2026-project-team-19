# I5-P36/A6: drink icons and manual drink subcategories

P36 adds the approved 22dp outlined category icons to customer bar detail,
owner menu management and owner preview. Korean and API category aliases share
one icon resolver. Unknown/custom types always receive the generic bottle icon.
The neighbouring title provides the accessibility label.

A6 enables the existing other-alcohol subtype input in the live manual editor.
For example, directly adding an unlinked ale with type `맥주` creates a `맥주`
group in owner management and preview, with the beer icon. New other-alcohol
items require a type; existing legacy items without a type can still be edited.
The user-facing notice explicitly describes the device-only boundary.

## Existing behaviour and Backend boundary

- Mock manual products already support `otherAlcoholKind` and custom categories.
- The live API contract (3.9, 3.14.3, 3.14.4 and 5.4) only persists `whisky`/`other`
  for unlinked entries. The extractor also exposes that coarse kind, without an
  agreed detailed drink type. AI extraction and server DTOs are unchanged.
- A6 stores explicit manual choices as **Android-only presentation metadata** in
  `noBackupFilesDir/owner-menu-categories-v1.json`, partitioned by account,
  bar and acknowledged server menu-item ID. This is not a shared catalogue.
- Request fields, server `kind`, canonical IDs, prices and permissions are unchanged.
  No subtype fields are sent to the server. The store is applied to the owner's
  menu and preview, never to public customer responses.
- A failed HTTP write never saves a subtype. Successful writes use the server's
  returned item ID. Rename/stock changes and process restart preserve the choice.
  Authoritative menu reads/deletions/reset remove metadata for absent, linked or
  whisky rows. A local storage failure after HTTP success reports a warning,
  avoiding a misleading failed-menu-save message and duplicate resubmission.
- Clearing app data/reinstalling loses these labels. They are excluded from cloud
  backup by placement in `noBackupFilesDir`. Other devices and public customers
  continue to see the server's `기타 주류` grouping.

Backend follow-up belongs to **Haeul Yang**, with **Jinwoo Park** for extraction:
agree optional subtype storage and read/write/review contracts, whether types are
controlled or free text, customer-public grouping, and handling of imported rows.
This PR does not establish or implement that contract. Automatic photo subtype
classification is excluded, while explicit manual editing of existing other items
can assign a device-local type.

## Core files

- `ui/common/DrinkCategoryIcon.kt`, `res/drawable/ic_drink_*.xml`: shared vector family.
- `CustomerP18Detail.kt`, `OwnerManualMenuScreen.kt`, `OwnerPreviewV4Menu.kt`: category headers.
- `LocalMenuCategoryStore.kt`, `LiveOwnerScreenRepository.kt`: durable local classification.
- `OwnerMockViewModel.kt`: successful-save warnings.
- `DrinkCategoryIconTest`, `DrinkCategoryMenuComposeTest`, `LocalMenuCategoryIntegrationTest`:
  drawable rendering, alias/fallback, grouping/accordion and live-adapter persistence tests.

## Galaxy S23 QA

Open `android/qa/i5-p36-a6.html` for individual checkboxes, notes and **결과 복사**.
Device QA remains pending until the user supplies results. Do not clear app data.

```powershell
git fetch origin
git switch feature/i5-p36-drink-type-icons
git pull --ff-only
.\gradlew.bat :app:installDebug "-PBOTTLEMAP_API_BASE_URL=https://bottlemap.o-r.kr/"
```

Schedule P36 and additional task A6 remain `Started` while device QA/review is pending.
Work-time/date fields are not filled by the agent. The PR remains Draft and unmerged;
GitHub Actions completion is left to the user as requested.
