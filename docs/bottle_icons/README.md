# Bottle illustrations

One small flat bottle per catalog brand, for the product rows in the customer app (product choice, results) and the owner screens. The Android app already draws four of them by hand in `ui/customer/CustomerP18BottleSvg.kt` (Glenfiddich, Laphroaig, The Balvenie, The Macallan); those four are the same drawings as here, colour for colour. This folder holds the whole set so the screens can use every brand.

| Path | What it is |
|---|---|
| `svg/<key>.svg` | Source drawing, `viewBox="0 0 40 64"` |
| `../../android/app/src/main/res/drawable/bm_bottle_<key>.xml` | The same drawing as an Android vector drawable, 40x64 dp |
| `brands.json` | Brand list (178): `key`, `brandId`, `canonicalName`, `drawable`, `svg`, `confidence` |
| `preview.html` | Every bottle at 60x96, 40x64 and 24x38 on the card colour (no script, open the file) |

## Coverage

- 178 bottles:
  - 148 for the brands in `ai/catalog/catalog_v2_service.json` (`catalog_v2_7_service`);
  - 30 for the brands in `ai/catalog/catalog_v2_service_i3_additions.json`, which were loaded into the deployed database on 2026-11-16.
- `brandId` and `canonicalName` are the catalog values. All 178 ids were checked against the deployed database's `brands.id` on 2026-11-30.
- The deployed database had 179 brands that day. The one without a bottle is "하우스", created during a menu review, with no active product. Draw the neutral fallback for any brand not in `brands.json`, including brands created by later reviews.

## Picking the bottle in the app

- Look up the bottle by brand. The search response (`matchedProducts[]`) and the popular-products response carry `brandName`, which equals `canonicalName` here; responses that carry `brandId` can use it directly.
- Use the drawable with `painterResource(R.drawable.bm_bottle_<key>)` or `ImageVector.vectorResource(...)`. Keep the 40:64 ratio (24x38 dp for small rows, 40x64 dp for large rows).
- The bottle is decoration: set `contentDescription = null`, because the product name next to it already says what it is. Do not tint it.

## Drawing rules

The set follows one brief, so new brands should too:
- Root `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 40 64" width="40" height="64">`. The bottle stands on y = 61.5, centred on x = 20, inside x 2..38 and y >= 1.5. Straight front view.
- Only `path`, `rect`, `circle` and `ellipse`, each with one solid `fill="#RRGGBB"`. No gradients, opacity, strokes, text or other elements (a vector drawable cannot draw them).
- Nothing darker than `#3A332E`, so the bottle stays visible on `#211E1B` and `#302B27`.
- No text, letters, numbers, logos, crests, animals or emblems, and no copied label artwork. A bottle is recognised by its shape and colours only.

`confidence` says how closely a drawing follows the real bottle: `reference` (the 9 style references), `high` (checked against photos or sources), `medium` (shape and colours from sources) and `low` (a plausible bottle in the brand's colours). The counts are 9, 52, 110 and 7. The 30 brands added on 2026-11-30 were drawn from retailer product photos (The Whisky Exchange, Dailyshot) where one was found; Legacy and Smoky Scot had none and stay `low`.

## Changing or adding a bottle

1. Edit or add `svg/<key>.svg` (`<key>` is the catalog brand key).
2. Regenerate its drawable with the same conversion (rect, circle and ellipse become paths; fills stay as they are), and add or update the row in `brands.json`.
3. Check it at 24x38 and 40x64 in `preview.html` on both dark surfaces.
