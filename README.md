# FileDeck

A fast, local-only file manager for Android 8.0+ (API 26–36). Material 3, dynamic colour, light and dark themes,
English and Hindi. **FileDeck has no internet permission**: nothing you browse, search or clean ever leaves the device.

## Features

- **Home** — per-volume storage meter (used/free), nine categories (Recents, Downloads, Images, Videos, Audio,
  Documents, Archives, Large files, Browse storage) with *estimated* counts and sizes, favourites, recent folders.
- **Browse** — breadcrumbs, natural-order sort (name / date / size / type, ascending or descending), folders first,
  hidden files, list or grid (persisted), per-folder scroll memory, long-press multi-select with select-all and invert,
  contextual bottom action bar, details sheet (size, dates, MIME, path, SHA-256 on demand), open-with via
  `FileProvider`, share, rename, new folder / file, copy, move, paste, delete to Trash, permanent delete.
  Two-pane layout (list + preview/details) on screens ≥ 600 dp wide.
- **Operation engine** — every copy / move / delete / extract / compress is journaled in Room before it starts and
  runs in a `dataSync` foreground service with a progress notification you can cancel. Per-item results, retry of
  failed items only, explicit partial-failure summaries ("17 of 19 moved; 2 failed: …"), conflict resolution
  (skip / replace / keep both, optionally for all), copy → verify → delete for moves, progress throttled to ≤ 10/s in
  the UI and ≤ 1/s in the notification, Android 15 time-limit handling and resume after process death.
- **Trash** — deleted items are renamed into a hidden `.FileDeckTrash` folder on the same volume (instant) and purged
  automatically after 30 days (configurable 7–90). Restore, delete forever (typed confirmation), empty.
- **Search** — instant filename search over a Room FTS4 index built in the background by WorkManager, with substring
  matching and type / size / date filters. When the index is empty, results stream from a live, cancellable walk.
- **Storage** — estimated category breakdown chart, large files (configurable threshold), empty-folder suggestions,
  and a user-initiated duplicate finder (size bucket → head/tail hash → SHA-256) that discloses its CPU/battery cost,
  caches hashes for incremental re-runs and never deletes anything by itself.
- **Archives** — browse inside zip / jar / 7z / tar / tar.gz / tar.bz2 without extracting, extract here or to a chosen
  folder, create zip from a selection. Every entry path is normalised and rejected if it escapes the target
  directory; a decompression-bomb guard aborts at 100:1 expansion or when the output would exceed free space.
- **Viewers** — image viewer with pinch-to-zoom and double-tap, text viewer for files up to 2 MB; other types are
  handed to the system "Open with" sheet.
- **Settings** — theme (system / light / dark), dynamic colour, default view, hidden files, folders first, Trash
  retention, large-file threshold, rebuild or clear the search index, permission status, privacy statement, licences.
- **Intents** — opens folders from other apps via `ACTION_VIEW` with `resource/folder` or `inode/directory`.

## Permissions and why

| Permission | Why |
|---|---|
| `MANAGE_EXTERNAL_STORAGE` (Android 11+) | Core purpose is file management: browsing every folder, moving files between apps' public folders, extracting archives, emptying Trash. Requested through the system settings page after an explanation screen. |
| `READ_EXTERNAL_STORAGE` (≤ Android 12) / `WRITE_EXTERNAL_STORAGE` (≤ Android 10) | Legacy equivalents on older Android versions. |
| `READ_MEDIA_IMAGES` / `READ_MEDIA_VIDEO` / `READ_MEDIA_AUDIO` / `READ_MEDIA_VISUAL_USER_SELECTED` (Android 13+) | Media category views in the limited mode when All files access is declined. |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC` | Long copy / move / extract operations run in a `dataSync` foreground service so Android does not kill them. |
| `POST_NOTIFICATIONS` (Android 13+) | Progress and completion notifications for those operations. Optional. |
| `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED` | Added by WorkManager so the index and Trash-purge jobs can run and be rescheduled after a reboot. |

If All files access is declined, FileDeck keeps working in a limited mode: media categories (via MediaStore) and
the app's private storage, with a banner offering to grant access.

## Privacy statement

**This app has no internet permission.** The merged manifest explicitly removes `android.permission.INTERNET`
(`tools:node="remove"`) so no library can reintroduce it. There are no analytics, advertising, crash-reporting or
remote-configuration SDKs. All state — the filename index, operation journal, Trash records, favourites, recents,
duplicate-scan cache and settings — lives in the app's private Room database and DataStore on the device and is
excluded from cloud backup.

## Build

Requirements: JDK 17, Android SDK with platform 36 and build-tools 36.0.0. Gradle 8.14.3 is provided by the wrapper.

```
set JAVA_HOME=C:\Program Files\Microsoft\jdk-17.0.20.8-hotspot
gradlew.bat assembleDebug
gradlew.bat testDebugUnitTest lintDebug
gradlew.bat assembleRelease        # signed with keystore/release.jks via keystore.properties (not committed)
```

Toolchain: AGP 8.13.1 · Kotlin 2.3.20 · KSP 2.3.12 · Hilt 2.57.2 · Room 2.8.5 · Compose BOM 2026.01.01 ·
material3-adaptive 1.2.0 · WorkManager 2.11.1 · DataStore 1.2.0 · Coil 3.4.0 · Apache Commons Compress 1.28.0 ·
XZ for Java 1.10 (`org.tukaani:xz`, the LZMA/LZMA2 codec Commons Compress needs for 7z).

The release build uses R8 full mode with resource shrinking. The signed APK and its SHA-256 are in `release/`.

See `docs/ARCHITECTURE.md` for the module layout and data flow, and `CHANGELOG.md` for release notes.

## Screens

No device was available to capture screenshots in this build environment; this is what each screen shows.

- **Onboarding** — three pages: what FileDeck is (local-only, no internet permission), why it asks for *All files
  access* and what the limited mode offers if you decline, then the system permission pages. On Android 13+ the
  notification permission is asked once, at the first long operation.
- **Home** — top app bar with search and settings; a storage meter per volume (internal, SD card, USB) with used/free
  and a percentage; a grid of nine category tiles (Recents, Downloads, Images, Videos, Audio, Documents, Archives,
  Large files, Browse storage) each with an *estimated* count and size; favourites and recent folders as chips.
- **Browse** — breadcrumb bar, sort/view menu (name, date, size, type; list or grid), folders first, hidden files;
  rows show icon or thumbnail, name, size and date. Long-press enters multi-select with a bottom action bar (copy,
  move, delete, share, compress, more). The details sheet lists size, dates, MIME type, path and an on-demand SHA-256.
  On screens ≥ 600 dp wide the list sits beside a preview/details pane.
- **Operations** — every copy, move, delete, extract and compress as a card with per-item progress, a cancel button,
  retry for failed items and an explicit summary ("17 of 19 moved; 2 failed: …"). The same progress appears in the
  foreground-service notification. When a destination file already exists a dialog offers Skip / Keep both / Replace
  with an "apply to all" checkbox; the three actions wrap onto two lines at large font sizes.
- **Trash** — items with their original path and the date they will be purged (30 days by default); restore, delete
  forever (typed confirmation) and empty.
- **Search** — a text field with instant results from the filename index, type / size / date filter chips, and a
  "live search" fallback with a progress indicator when the index is still building.
- **Storage** — a breakdown bar of categories, the large-files list with a threshold control, empty-folder
  suggestions, and the duplicate finder (cost disclosure first, then groups with "keep this one").
- **Archive** — the contents of a zip / jar / 7z / tar / tar.gz / tar.bz2 as a browsable tree without extracting,
  with Extract here / Extract to… and a preview for text entries.
- **Viewers** — a pinch-to-zoom image viewer and a monospace text viewer (files up to 2 MB); everything else opens the
  system "Open with" sheet.
- **Settings** — theme, dynamic colour, default view, hidden files, folders first, Trash retention, large-file
  threshold, rebuild/clear index, permission status, privacy statement and licences.

## Licence notices

Apache Commons Compress, Coil, AndroidX / Jetpack Compose and Kotlin are used under the Apache License 2.0.
XZ for Java (`org.tukaani:xz`) is in the public domain (0BSD from 1.10).

## Still needs a phone (v1.0.2)

Fixed by code in this release: review item 7's conflict-dialog buttons now wrap (`FlowRow`), and the 7z path is
exercised end-to-end by unit tests against real LZMA2/LZMA/BZip2/copy archives (item 8, archive half). The rest of
`docs/REVIEW-v1.0.1.md` §"Needs a device test" can only be observed on hardware: foreground-service timeouts on
API 34/35, the permission flows per API level, removable SD-card trash and cross-volume moves, MediaStore bundle
queries on API 26–29 OEM providers, the release build at runtime (R8 full mode; the LZMA2 codec is confirmed present
in the release `classes.dex`), index rebuild on 100k+ files, TalkBack order and 200 % font scale on the remaining
screens, HEIC/video thumbnails, real-world tar.gz and Zip64 archives > 4 GB.

## Licence

Meera Ventures' own code is under the MIT License (see LICENSE). Libraries it uses keep their own licences.
