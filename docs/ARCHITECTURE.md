# FileDeck architecture

FileDeck is a single-module (`:app`) Jetpack Compose application. Packages are organised by layer, then by feature.

```
com.biofield.filemanager
├── FileDeckApp.kt            Hilt application, WorkManager factory, Coil ImageLoader (local decoders only)
├── MainActivity.kt           Single activity, theme, nav host, intent handling, global conflict dialog
├── domain/                   Pure Kotlin, unit-tested: PathNormalizer, ArchiveBombGuard, ConflictNameGenerator,
│                             Formatters, MimeTypes/FileCategory, FileEntry, SortOrder/NaturalOrder, DuplicateGrouper
├── data/
│   ├── db/                   Room: entities, DAOs, FilesDatabase (FTS4 index, operation journal, trash, favourites,
│   │                         recents, hash cache, duplicate results)
│   ├── fs/LocalFileSystem    java.nio.file wrapper: streamed listing, copy (FileChannel), delete, rename, hash
│   ├── prefs/                Preferences DataStore (theme, view mode, sort, retention, thresholds)
│   └── repo/                 StorageRepository (volumes/StatFs), PermissionRepository, MediaStoreRepository,
│                             IndexRepository, SearchRepository, CleanRepository, TrashRepository, BookmarksRepository
├── archive/                  Commons Compress: ArchiveReader (list), ArchiveExtractor (safe extract), ArchiveCreator (zip)
├── ops/                      Operation engine: OperationRepository (enqueue + clipboard), OperationRunner,
│                             ProgressNotifier, FileOperationService (dataSync FGS)
├── work/                     WorkManager: TrashPurgeWorker, IndexWalkWorker, DuplicateScanWorker, WorkScheduler
├── di/                       Hilt modules (database, DAOs, WorkManager, application scope)
└── ui/
    ├── theme/                Material 3 theme, dynamic colour, Indic-friendly line heights, reduced-motion local
    ├── nav/                  Type-safe @Serializable routes, AppNavHost (NavigationBar / NavigationRail)
    ├── components/           FileRow, FileGridTile, FileThumbnail, BreadcrumbBar, EmptyState, StorageMeter, dialogs,
    │                         FolderPickerDialog
    ├── common/               FileActions (shared action implementations), FileListViewModel (selection + dialogs),
    │                         FileDialogsHost, SelectionBars, UiEvent handling
    ├── home/ browse/ category/ search/ storage/ trash/ operations/ viewer/ archive/ settings/ onboarding/
    │                         One ViewModel per screen exposing a StateFlow<State>; one-shot UiEvents via Channel
    └── util/IntentHelpers    FileProvider URIs, open-with, share, ACTION_VIEW directory parsing
```

## Data flow

1. **Listing.** `BrowseViewModel.navigate(path)` collects `LocalFileSystem.list()`, a cold flow that walks
   `Files.newDirectoryStream` on `Dispatchers.IO` and emits cumulative batches of 100 entries. The view model
   combines the raw list with preferences (sort, hidden, folders-first) and permission state into a single
   `BrowseState`. `LazyColumn` keys rows by path and uses `contentType`.
2. **Operations.** Every mutating action goes through `OperationRepository.enqueue*`, which writes an
   `OperationEntity` plus one `OperationItemEntity` per source *before* touching the file system, then starts
   `FileOperationService`. The service drains the queue sequentially with `OperationRunner`, which updates each
   item's state (`DONE/SKIPPED/FAILED(reason)`), throttles live progress to 10 updates/s (`OperationRunner.live`)
   and the notification to 1/s (`ProgressNotifier`). Moves are copy -> size verify -> delete source. Conflicts with
   policy `ASK` pause the operation and surface `OperationRunner.conflict`, which `MainActivity` renders as a dialog;
   the answer either applies to one item (`answerConflictOnce`) or the rest of the job (`resolveConflict`).
   On process death, `MainViewModel` restarts the service if the journal has unfinished operations.
3. **Trash.** `TrashRepository.moveToTrash` renames into `<volume>/.FileDeckTrash/<uuid>/` (instant) or copies into
   app-private storage when the volume is not writable. Records live in Room; `TrashPurgeWorker` runs daily.
4. **Index and search.** `IndexWalkWorker` (periodic, battery-not-low, plus on demand) walks every volume into
   `indexed_files` with an FTS4 (`unicode61`) shadow table. `SearchRepository` runs a prefix FTS query followed by a
   substring LIKE pass; when the index is empty it falls back to a live, cancellable walk that streams results.
5. **Clean.** `CleanRepository` derives category totals, large files and empty folders from the index (or MediaStore
   as a fallback). The duplicate finder (`DuplicateScanWorker`) is user-initiated: size bucket -> 64 KB head/tail
   hash -> full SHA-256, cached in `hash_cache`. Results are grouped by `DuplicateGrouper`; nothing is deleted
   automatically.
6. **Thumbnails.** Coil 3 with `VideoFrameDecoder`, memory cache 15% (8% low-RAM), 64 MB disk cache, requests sized
   to the composable so bitmaps are downsampled.

## Adding a feature

1. Put pure logic in `domain/` with a JUnit test in `app/src/test`.
2. Add persistence in `data/db` (bump `FilesDatabase.version`; schemas are exported to `app/schemas`).
3. Expose data through a repository in `data/repo`; keep all I/O on `Dispatchers.IO`.
4. If the feature mutates files, add an `OperationType` and a branch in `OperationRunner.run` so it inherits the
   journal, progress, notification and cancel behaviour for free.
5. Create `ui/<feature>/<Feature>Screen.kt` and `<Feature>ViewModel.kt`. Extend `FileListViewModel` when the screen
   lists files, so selection, context menu, dialogs and actions come from `FileDialogsHost`/`SelectionBottomBar`.
6. Add a `@Serializable` route in `ui/nav/Routes.kt` and a `composable<Route>` in `AppNavHost`.
7. Add strings to both `values/strings.xml` and `values-hi/strings.xml`; lint fails on missing translations.

## Constraints that shape the code

- **No network.** The manifest removes `INTERNET` with `tools:node="remove"`; no network library is on the classpath.
- **No main-thread I/O.** Repositories switch to `Dispatchers.IO`; Compose only observes `StateFlow`s.
- **Pinned toolchain.** AGP 8.13.1, Kotlin 2.3.20, Compose BOM 2026.01.01, compileSdk 36; Coil is pinned to 3.4.0
  because 3.5+ pulls Compose 1.11/1.12 which require compileSdk 37.
