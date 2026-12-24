# Changelog

All notable changes to **Yohaku** (formerly **Yomu**) are documented in this file.

## [1.2.0] - 2026-12-20

### Changed
- **Renamed app from Yomu to Yohaku** across launcher name (`strings.xml`), project name (`settings.gradle.kts`), Android theme (`Theme.Yohaku`), and Compose theme (`YohakuTheme`).
  - Kept the internal `applicationId` (`com.example.yomu`), Room database name, and SharedPreferences names unchanged so existing installations upgrade in place without losing library entries, reading progress, settings, or offline downloads.
- **Version bumped** to `1.2.0` (`versionCode = 5`).

### Added
- **Notification Controls in Settings** (`NOTIFICATIONS` section):
  - **New Release Notifications** toggle (enabled by default; notifies once when new chapters are released).
  - **Unread Release Reminders** toggle (disabled by default; periodically reminds you about unviewed new chapters until you open the manga).
  - **Reminder Frequency** dropdown (`Every 2 hours`, `Every 4 hours`, `Every 8 hours`, `Every 12 hours`, `Daily`, `Every 3 days`, `Weekly`).
- **Notification State Tracking**: Added `NotificationStateStore` to track unviewed new chapter URLs and reminder timestamps per manga, clearing pending reminders and dismissing notifications automatically when opening a manga's details or reader.
- **Hold Down on Chapter to Mark Read / Unread**: Added long-press support (`combinedClickable`) on chapters in the details screen with haptic feedback and snackbar confirmation, backed by `ChapterDao.setChapterRead`.
- **Selectable / Copyable Text in Details**: Wrapped manga title, alternative title, author, rating/metadata, source label, and synopsis in `SelectionContainer` so text can be highlighted and copied via long-press.
- **Empty Chapter Fallback Screen**: Added a fallback UI in the reader when a chapter has no readable pages, with **Go back** and **Next chapter** actions instead of a blank black screen.
- **Reader Retry & Prefetch**: Added a centered **Retry** button on page load failures and automatic prefetching of the next page.

### Fixed
- **Notification Spam**: Normalized `mangaUrl` to the parent/composite URL during background updates in `ChapterUpdateWorker` and checked split sub-source URLs so already-fetched chapters are no longer re-detected as new on every sync.
- **MangaDex Dark / Unloaded Pages**:
  - Disabled hardware bitmaps for reader decoding, constrained Coil decode size to `2048×4096`, and clamped bitmaps to `<= 4096px` per axis to prevent GPU texture size limits from rendering oversized PNGs as black screens.
  - Cancelled overlapping page-load coroutines, increased OkHttp timeouts (`20s` connect / `30s` read), added automatic fallback to `uploads.mangadex.org` (port `443`) on errors/IO failures, and added `data-saver` fallback URLs for both reading and offline downloads.
- **MangaDex Missing Thumbnails**:
  - Switched MangaDex API, Coil, reader, and downloader requests to send `User-Agent: Yohaku/1.2 (Android)` and `Referer: https://mangadex.org/` instead of bare `Mozilla/5.0`.
  - Updated MangaDex cover URLs to request `.512.jpg` thumbnails with automatic fallback to the original un-resized cover URL on HTTP `404`.
- **WeebCentral 404 & Duplicate Logo Pages** (e.g., *Villainess Level 99* Ch. 22.1):
  - Restricted chapter link parsing to `a[href*=/chapters/]`, checked HTTP status codes (`200..299`), removed the overly broad `img[src*=/images/]` fallback that matched header/footer logos, and filtered out `header`/`nav`/`footer` elements and `/static/`, `brand`, `logo`, `avatar`, `icon`, and `404` URLs/alt texts.
- **Browse Random Manga with Both Sources Enabled**:
  - Fixed `MangaDexSource.getRandomManga()` (removed `hasAvailableChapters` and `availableTranslatedLanguage[]` parameters rejected by `/manga/random`) by picking a random offset from filtered `/manga` results with fallback to `/manga/random` using only supported parameters.
  - Added adult-content retry filtering in `WeebcentralSource.getRandomManga()`.
  - Updated `CompositeSource.getRandomManga()` to fall back across active sources and merge matching entries from both sources.
  - Moved random manga error feedback to a `SnackbarHost` in `BrowseScreen` so transient failures do not wipe out loaded Browse results.

## [1.1.0]

### Added
- **Title Language Selector**: Added an English / Romaji dropdown in Settings with separate `englishTitle` and `romajiTitle` fields stored in Room (database v4 migration) and reactive updates across Browse, Library, and Details.
- **18+ Content Toggle**: Added a Settings toggle applied across MangaDex and WeebCentral searches and related series.
- **Alternative Titles & Related Series**: Displayed alternative titles under the main title and added a horizontal `Related Series` section above the chapter list in Details.
- **Mark as Read**: Added a bulk "Mark as read" option in the Details overflow menu.

### Changed
- **Cross-Source Merging**: Improved duplicate manga merging in `CompositeSource` to match normalized keys across `title`, `englishTitle`, `romajiTitle`, and `altTitles`, and combined tags, alternative titles, and related series.
- **Version bumped** to `1.1.0` (`versionCode = 4`).

### Fixed
- **Empty & Doujinshi Filtering**: Applied `hasAvailableChapters=true` and excluded Doujinshi entries from MangaDex queries.
- **Relative Date Grammar**: Fixed singular/plural formatting for relative chapter timestamps (e.g., `1 week ago` instead of `1 weeks ago`).
