# Figure detail — Module breakdown

> Status: **Approved 2026-12-01**. Final authority: `docs/RequirementsOutline.md` §3.2.

## 1. Capabilities
- A visitor opens a large right-side pane with a person's full record by clicking a card or a
  left-list entry.
- A visitor sees where the information and image come from (Wikipedia/Wikidata links, image author
  and license).
- A visitor sees that adding/editing exists but is locked.

## 2. Screens
- **Detail pane** (right, ~40% width on desktop; full screen ≤ 768 px), close button (×) and Esc.
- Content order: image (large) + attribution line; name; other names / birth name; kind label
  (Nguyên thủ / Danh nhân) and title; life years with precision; reign (rulers); dynasty / period;
  hometown; detailed text (Markdown, sanitized); sources (Wikipedia, Wikidata).
- **Locked controls:** "Sửa" and "Thêm danh nhân" buttons, disabled, tooltip "Tính năng đang tạm khóa".
- **States:** loading (skeleton), error ("Không tải được thông tin" + "Thử lại"), not found
  ("Không tìm thấy danh nhân").
- Focus moves into the pane when it opens and back to the card when it closes.

## 3. Flows
1. Click card → pane opens immediately with the card data, then fills the detail from
   `GET /api/figures/{id}` (browser-cached by dataset version).
2. Clicking another card replaces the content; the pane stays open.
3. Close via ×, Esc, or (mobile) back gesture/button of the overlay.

## 4. Fixed business rules
- Years shown with their precision (same formatting rules as `Timeline.md` §4). An **estimated** birth
  year is shown as `Năm sinh ước tính: khoảng 1367 (dùng để xếp trên dòng thời gian)`, never as a fact.
- Detail text is rendered from Markdown and sanitized (no script, no inline event handlers).
- Every image shows `Ảnh: <author>, <license>, Wikimedia Commons` linking to the file page.
- **Locked editing:** every write endpoint for figures (`create`, `update`, `updateImage`, `delete`,
  image upload) returns **403** with `{"error":"feature_locked"}` for every user, logged in or not.

## 5. Data contract
`GET /api/figures/{id}` → `FigureDTO` = `CardDTO` + `birthName, otherNames, dynasty, period, category,
hometown, detailMd, imageUrl, imageAuthor, imageLicense, imageSourceUrl, wikiUrl, wikidataId,
birthYearEstimated`. Unknown id → 404. Non-numeric id → 400.

## 6. Upgrades and limits
- When editing is unlocked in the future it must go through moderation and bump the dataset version.

## 7. Acceptance criteria
| Code | Scenario | Expected |
|---|---|---|
| FD-01 | Click a figure card | Pane opens with that person's full record |
| FD-02 | Click a left-list entry | Pane opens for that person |
| FD-03 | Click another card while open | Content replaced, pane stays open |
| FD-04 | Esc / × | Pane closes; focus returns to the card |
| FD-05 | Ruler record | Reign years, title, dynasty shown |
| FD-06 | Person with estimated birth year | Estimate labeled as estimate, not as a fact |
| FD-07 | Detail text contains `<script>` or `onerror=` | Not executed; rendered inert |
| FD-08 | Record with image | Attribution line with author, license, link |
| FD-09 | `GET /api/figures/999999` / `abc` | 404 / 400 |
| FD-10 | Any figure write endpoint, logged in or not | 403 `feature_locked`; database unchanged |
| FD-11 | "Sửa" button | Disabled with tooltip "Tính năng đang tạm khóa" |
| FD-12 | Detail request fails | Error + "Thử lại"; card data stays visible |

## 8. Handover
- Servlet + DAO tests, test proving every write endpoint is locked (FD-10), JS sanitization test
  (FD-07), Playwright check of FD-01/FD-04 locally.
