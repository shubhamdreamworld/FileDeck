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
material3-adaptive 1.2.0 · WorkManager 2.11.1 · DataStore 1.2.0 · Coil 3.4.0 · Apache Commons Compress 1.28.0.

The release build uses R8 full mode with resource shrinking. The signed APK and its SHA-256 are in `release/`.

See `docs/ARCHITECTURE.md` for the module layout and data flow, and `CHANGELOG.md` for release notes.

## Screenshots

_Coming soon._

## Licence notices

Apache Commons Compress, Coil, AndroidX / Jetpack Compose and Kotlin are used under the Apache License 2.0.
