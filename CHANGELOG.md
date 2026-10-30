# Changelog

## 1.0.2 — 2026-10-30

Bug-fix release (versionCode 3). One dependency added, no new permissions, no network code.

- **7z archives work.** `ArchiveReader` and `ArchiveExtractor` use Commons Compress's `SevenZFile`, whose LZMA/LZMA2
  decoder lives in the *optional* `org.tukaani:xz` artefact that was not on the classpath, so opening any real 7z
  file would have thrown `NoClassDefFoundError` at runtime (the ProGuard `-dontwarn org.tukaani.xz.**` hid the gap).
  Added `org.tukaani:xz:1.10` (the version Commons Compress 1.28.0 declares). New `SevenZTests` write LZMA2, LZMA,
  BZip2 and copy-method 7z archives with the same library and list, extract, preview and traversal-guard them through
  the app's own classes; the LZMA2 codec is verified present in the release `classes.dex`.
- Conflict dialog: Skip / Keep both / Replace now wrap onto a second line at large font scales instead of being
  clipped (review item 7).
- README: "Screenshots: coming soon" replaced with a description of every screen; "Still needs a phone" section lists
  the device-only items from the v1.0.1 review.
- Tests: 57 unit tests (was 51).
- Release: `release/FileDeck-v1.0.2.apk` + `.sha256`, signed with the same `FileManager` key (installs as an update).

## 1.0.1 — 2026-10-23

Bug-fix release from an independent code review (see `docs/REVIEW-v1.0.1.md`). No new features, no dependency changes.

- Trash: records whose SD card is currently unmounted are no longer deleted by reconcile/restore, so their buckets are not purged as orphans when the card returns (data loss).
- Extract: "Extract to…" honours the conflict policy instead of silently overwriting existing files; default is keep-both (`file (1).txt`).
- Search index: re-indexing now deletes-then-inserts rows instead of `INSERT OR REPLACE`, so the FTS shadow table no longer accumulates stale docids on every rebuild.
- Operations: a decompression-bomb abort or a failed zip creation marks the remaining items failed (reported "Failed"/"Completed with errors" instead of "Cancelled"); a failed compress no longer re-runs once per selected item.
- Operations: the journal write on cancellation runs under `NonCancellable`, so a cancelled item no longer stays `RUNNING` forever.
- Operations: the foreground service catches journal/database failures instead of crashing, and stops itself if `startForeground` is refused instead of risking `ForegroundServiceDidNotStartInTimeException`.
- Operations: cancelling a conflict-paused job dismisses its dialog; answering a stale dialog can no longer resurrect a cancelled job.
- Operations: jobs paused by the Android 15 dataSync time limit resume automatically when the app is next opened.
- Operations: a completed extraction that skipped unsafe entries now shows that note in the summary.
- Permissions: on Android 11–12L the onboarding offers `READ_EXTERNAL_STORAGE` so the limited (media-only) mode is reachable when All files access is declined; Android 14+ requests include `READ_MEDIA_VISUAL_USER_SELECTED`.
- Browse: Back no longer loops forever at `/` when browsing a non-volume path (e.g. a favourite under app storage).
- Search: FTS matches are restricted to the file name (searching "Camera" no longer returns every file under DCIM/Camera); query building is unit-tested against `"`, `*`, `-`, `:` and FTS keywords.
- Search: typing no longer flashes "No matches" during the debounce window.
- Categories: duplicate MediaStore rows for one path are de-duplicated (they produced duplicate `LazyColumn` keys).
- Archive bomb guard: an unmeasurable free-space value (StatFs failure) falls back to the hard cap instead of a 0-byte cap.
- Duplicate finder: 0-byte files are never reported as duplicates.
- Settings: a corrupt preferences file is replaced with defaults instead of crash-looping at the splash screen.
- Notifications: the `POST_NOTIFICATIONS` prompt is shown once, not on every launch.
- Text viewer: files over 2 MB hand off to another app immediately (previously waited ~4 s on a snackbar); file size is read off the main thread.
- Compress: dotfiles no longer default to an archive named `.zip`.
- Dark theme: category icon tints use lighter tones for ≥3:1 contrast on dark surfaces.
- Accessibility: Settings switches are a single toggleable target for TalkBack.
- Hindi: "Extract to…" no longer reads the same as "Extract here"; "Dismiss" no longer reads as "Delete".

## 1.0.0 — 2026-10-23

First release.

- Onboarding with scope-specific explanation of All files access; graceful limited mode (media categories and
  app-private storage) when access is declined.
- Home: per-volume storage meter, nine categories (Recents, Downloads, Images, Videos, Audio, Documents, Archives,
  Large files, Browse storage) with estimated counts, favourites and recent folders.
- Browse: breadcrumbs, natural-order sort (name/date/size/type, ascending/descending), folders-first and hidden-file
  toggles, persisted list/grid view, per-folder scroll memory, multi-select with select-all/invert, contextual
  bottom action bar, file details sheet with on-demand SHA-256, open-with, share, rename, new folder/file.
- Operation engine: Room-persisted queue with per-item results, retry of failed items, partial-failure summaries,
  conflict resolution (skip / replace / keep both, optionally for all), copy-verify-delete moves, throttled progress,
  `dataSync` foreground service with cancel from the notification and Android 15 time-limit handling.
- Trash with 30-day (configurable) auto-purge, restore and permanent delete with typed confirmation.
- Search: instant filename search over a Room FTS4 index (built in the background), substring matching, type/size/date
  filters and a live fallback walk when the index is empty.
- Storage: estimated category breakdown chart, large files, empty folders, and a user-initiated duplicate finder
  with cost disclosure, incremental hash cache and "keep this one" resolution.
- Archives: browse zip/jar/7z/tar/tar.gz/tar.bz2 read-only, extract here or to a chosen folder with path-traversal
  and decompression-bomb guards, create zip from a selection.
- Viewers: pinch-to-zoom image viewer and text viewer for files up to 2 MB; everything else hands off to the system.
- Settings: theme, dynamic colour, default view, hidden files, trash retention, large-file threshold, index management,
  permission status, privacy statement.
- English and Hindi.
