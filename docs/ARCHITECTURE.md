# Hoshi Android Current Architecture

Date: 2026-08-03

This document describes the current architecture that exists in the Android
repo. It is not a future plan and should not track task status. Long-lived
refactor goals belong in `docs/ARCHITECTURE_REFACTORING.md`.

## App Shape

- The app is a single Android application module under `app`.
- UI is Jetpack Compose + Material 3.
- Navigation uses Navigation3 typed route keys, `AppShell`, and `NavDisplay`.
  Top-level Books, Dictionary, Statistics, and Settings tabs each own an
  independent Nav3 back stack with its own saveable entry state and per-entry
  ViewModel stores. The shared main navigation chrome is owned by a Nav3 scene
  decorator around top-level root scenes, while Reader and Settings detail
  routes remain full-screen outside that shell.
- Production dependency injection is Hilt-backed. `HoshiApplication` owns the
  app component through `@HiltAndroidApp`, and Android entry points receive
  dependencies from the Hilt graph.
- Compose still receives a Hilt-created `HoshiUiDependencies` through
  `LocalHoshiUiDependencies` as a lazy temporary bridge for app-wide
  dependencies that have not yet moved behind screen ViewModels. The bridge
  does not build the object graph manually and resolves each dependency from
  Hilt only when the current UI path reads it.
- Many screens use Hilt-backed ViewModels with immutable UI state exposed through
  `StateFlow`.
- Settings and small persisted preferences are stored behind DataStore-backed
  repositories.
- Profiles are Hilt-backed app-wide state. `ProfileRepository` stores profile
  metadata under app-specific files, exposes active profile state through
  `StateFlow`, and controls the effective content language for Reader,
  Dictionary search, Process Text lookup, Anki settings, and dictionary lookup
  sessions. Profile metadata mutations are main-safe suspend APIs backed by the
  injected IO dispatcher. Creating a profile copies existing profile-owned files
  from the current global active profile.

## Storage And Data

- Book storage is rooted in app-specific files and remains compatible with the
  iOS sidecar JSON layout.
- EPUB import enters through Android Storage Access Framework and copies content
  into app-specific storage.
- Current book folders store the packed EPUB as `<folder>/<folder>.epub` and
  persist the filename in `BookMetadata.epub`. Sidecar JSON and cached covers
  remain beside the EPUB; parser and reader paths extract packed EPUBs only into
  controlled app cache/temp directories when they need the EPUB tree.
- Bookshelf and Statistics cover rendering uses one process-wide Coil loader.
  `BookCoverThumbnailStore` owns a versioned, source-fingerprinted 256/512/768 px
  WebP derivative cache under the app cache directory. Original-cover thumbnail
  generation is single-flight and serialized; Coil owns measured-size requests,
  small-thumbnail decode concurrency, lifecycle cancellation, and memory reuse.
  New local and remote imports prewarm the 768 px derivative, while existing
  books backfill lazily. Transient derivative-generation or cache failures use
  the original cover through Coil, and malformed or decoder-rejected
  derivatives invalidate only their size bucket before the next request
  rebuilds them.
- Book metadata, bookmarks, highlights, reading statistics, and Sasayaki data
  are persisted through book sidecar repositories and models.
- The Statistics dashboard aggregates local book `statistics.json` sidecars
  through a Hilt-backed repository and exposes dashboard state through a
  Hilt-backed ViewModel. Reader tracking and the dashboard share an adjusted
  local-date provider driven by the global minute-level statistics reset time.
- Book metadata sidecars may include a forced profile id and parsed EPUB
  language. Reader opening resolves the effective profile from forced profile,
  then EPUB language primary profile, then the global active profile.
- Dictionary import, lookup, media, style extraction, and deinflection behavior
  are owned by `third_party/hoshidicts-kotlin-bridge`.
- `DictionaryLookupQueryService` owns the active native lookup session. Rebuilds
  construct a new native query session for the active profile's dictionary
  language before swapping it into service; lookup, style, and dictionary-media
  reads use the currently published session and return empty results when no
  session is ready.
- Dictionary data directories remain global under `Dictionaries/`, while each
  profile owns `dictionary_config.json` and `dictionary_settings.json` under
  `Profiles/<profileId>/`.
- Dictionary `.hoshi` backups keep the legacy root archive shape for iOS/older
  Android compatibility and include profile-scoped dictionary metadata under the
  reserved `.hoshi-profiles/` payload. The root `config.json` projects the
  default Japanese profile for single-profile restore targets; newer Android
  restores merge the profile index and profile dictionary config/settings while
  preserving profile-owned Anki and Reader settings that are outside the
  dictionary payload.
- Reader Appearance settings are stored per active/effective profile in
  `Profiles/<profileId>/reader_settings.json`; Reader Behavior and statistics
  sync settings remain global DataStore settings.
- Statistics dashboard target settings are global DataStore settings behind a
  repository.
- Profile-scoped Reader Appearance, Dictionary, and Anki settings JSON reads and
  writes use injected IO dispatchers and repository-owned serialization locks.
- Frequency and pitch dictionaries are type-specific and are not treated as term
  fallback dictionaries.
- Dictionary storage/config mutations share a Hilt singleton mutation
  coordinator. Dictionary UI, manual updates, imports, and WorkManager automatic
  updates observe the same in-process busy/progress state and completed-change
  version; operational dictionary settings such as update interval, last update,
  and low-memory import remain in DataStore.

## Reader

- Reader rendering and lookup remain WebView-based to preserve iOS-aligned
  visible behavior.
- Reader layout modes are WebView-backed assets for paginated, continuous, and
  VN reading. Kotlin selects the asset, injects typed settings, and keeps
  persisted progress as chapter progress mapped to whole-book character count.
- Reader `bookinfo.json` sidecars persist whole-book/spine character counts plus
  optional iOS-compatible TOC fragment offsets and a first-appearance raster
  image inventory. Contents rows, chapter progress, and chapter time remaining
  derive from one Kotlin-owned TOC range model; Gallery thumbnails and the
  fullscreen viewer reuse the existing safe EPUB resource path.
- Reader text semantics live in `reader-text-semantics.js` and are consumed by
  paginated, continuous, and VN assets for normalization, matchable character
  counting, raw character counting, and matchable-character checks.
- Paginated and continuous share live DOM ruby/text normalization through
  `reader-dom-text.js`; the mode assets keep thin public wrapper methods so
  existing reader commands and tests continue to call the same surface.
- Reader image setup semantics live in `reader-media-semantics.js` and are
  consumed by paginated, continuous, and VN assets for SVG image aspect-ratio
  correction, large image block marking, blur wrappers, native image tap
  bridging, and scoped setup. Paginated and continuous apply it to the chapter
  document and wait for image load/failure before restore; VN applies it to the
  current rendered screen without blocking screen rendering on image load.
- VN reading uses VN-specific reader-web runtime primitives for chapter content
  streams and rendered range mapping. `reader-vn-content-stream.js` owns source
  text/raw offsets, matchable offsets, ruby-aware text entries, structural IDs,
  and standalone media units. `reader-vn-range-map.js` maps VN rendered screens
  back to raw highlight ranges, matchable Sasayaki ranges, and source positions.
  `reader-vn-selection-projection.js` maps current-screen selection hits into
  the source stream for lookup text, complete sentence context, and normalized
  offsets, then projects semantic ranges back to the visible clone for popup
  anchors and underlines. VN keeps its mode-specific block/sentence boundaries,
  reveal behavior, cross-screen Sasayaki merge, viewport fitting, and
  current-screen rendering.
- Paginated and continuous production page/scroll runtime paths remain
  unchanged and are not wired to VN content stream instances or the VN range-map
  module.
- Reader fixes compare against the iOS `ReaderWebView` and matching JS/CSS
  before adding Android-specific behavior.
- Reader resource loading must stay on the repository's safe loading path and
  must not broaden file URL access.
- Durable reader JavaScript and CSS live under
  `app/src/main/assets/hoshi-web`; Kotlin owns typed commands, escaped
  parameters, asset loading, dynamic configuration fill-in, and WebView bridge
  invocation.
- Reader and lookup popup text selection use shared selection plumbing. Language
  utilities live in language-named assets such as `language-ja.js`, while
  selection scan policies live in `selection-ja.js` and `selection-en.js`;
  Kotlin loads the utility plus policy selected from `ContentLanguageProfile`,
  and the Japanese policy owns `scanNonJapaneseText` filtering. Shared selection
  accepts an optional semantic projection; paginated, continuous, and popup use
  the identity live-DOM path, while VN supplies its source/clone projection and
  fails closed when a clone hit cannot be mapped.
- Reader, Dictionary search, and Process Text lookup popups render through the
  shared `reader-popup-host.js` iframe stack and `ReaderLookupPopupWebBridge`.
  Kotlin owns popup payloads, resource handling, and native service bridges for
  audio, dictionary media, Anki, and external links; do not reintroduce Android
  native overlay popup fallback paths for these flows.
- Screens that draw their own text in a WebView and load `reader-popup-host.js`
  into it (manga OCR text, Watch subtitles) share `LookupPopupHost`
  (`rememberLookupPopupHost` + `LookupPopupHostLayers`): popup stack state, the
  popup iframe document and resource handler, and replies to popup bridge
  messages. Screen-specific behaviour enters through its inputs (root popup
  orientation, selection transform, AI request hooks); do not copy the popup
  wiring into a new screen.
- Lookup popup CSS `zoom` coordinate conversion and scrolling are owned by
  `popup.js` through `hoshiPopupGeometry`. Popup term alignment, reduced-motion
  viewport scrolling, history/reset positions, tap selection coordinates, and
  selection bridge rect scaling use that shared visual-coordinate boundary
  instead of mixing unscaled layout offsets with scaled scroll coordinates.
- Lookup opens from a single tap on reader text. Long press is reserved for
  native selection/highlight flows.
- Double tap on reader text (paginated and continuous modes only, not VN)
  shows a "Sentence Breakdown" confirm step for the surrounding sentence
  instead of opening the dictionary popup; the AI request only fires once
  that button is tapped, so an accidental double-tap never spends an API
  call. Native double-tap buffering lives in `ReaderTapDispatcher`
  (`SwipePageTouchListener.kt`), shared by `SwipePageTouchListener` (gated by
  a `doubleTapEnabled` constructor flag, on only for `ReaderViewMode.Paginated`)
  and `ContinuousScrollTouchListener`; it delays single-tap dispatch by
  `READER_DOUBLE_TAP_TIMEOUT_MS` (180ms — deliberately shorter than Android's
  ~400ms `ViewConfiguration.getDoubleTapTimeout()` default, which made every
  single tap feel sluggish) to detect a following tap at roughly the same
  position. The JS side reuses `hoshiSelection.selectText`'s existing
  word/sentence scan unchanged, just with a trailing `sentenceOnly` flag
  threaded through to the posted selection payload as `isSentenceOnly`; no
  separate JS sentence-scanning path exists for double tap.
- `hoshiSelection.getSentenceContext`'s forward/backward terminator scan is
  bracket-depth aware: a closing bracket increments depth scanning backward
  (decremented by its opening match), and vice versa scanning forward, and a
  `。！？` delimiter only ends the sentence at depth zero. This keeps a
  sentence-final mark still inside an unclosed quote (e.g. the ？ inside
  「…？」の) from splitting the sentence early.
- The reader lookup popup has an "Explain Word" button (`popup.js`
  button-slot kind `'ai'`, gated by `window.aiLookupEnabled`, set only by the
  Reader's call to `LookupPopupHtml.renderIframeDocument` — Dictionary tab and
  Process Text popups render the same JS without it) that posts an `askAi`
  bridge message carrying `{ word }` in its body, where `word` is the clicked
  entry's resolved `matched` (falling back to `expression`) from
  `window.lookupEntries[entryIndex]` — not the raw
  `hoshiSelection.selectText` scan span (`ReaderSelectionData.text`), which
  reads far more than the actual dictionary word since it exists for
  deinflection matching, not display. Sentence context still comes from the
  popup's already-captured `ReaderSelectionData.sentence` (correct as-is; only
  the word needed the entry-specific source). Kotlin calls
  `AiRepository.askWordNuance(message.word, selection.sentence)`; double tap
  calls
  `AiRepository.askSentenceBreakdown` after its confirm step. Both hit the
  Anthropic Messages API via `HttpURLConnection` (`AiClient`, `AiTransport`
  Hilt-provided for test seams), `AiSettingsRepository`-backed base URL/model/
  API key under Settings > AI Lookup. `AiLookupViewModel` models the flow as
  `AiLookupState` (`Hidden` / `Confirm` / `Loading` / `Success` / `Error`) over
  an `AiLookupRequest` (`WordNuance` or `SentenceBreakdown`), rendered through
  `AiLookupOverlay`, a plain Compose overlay in `ReaderWebView` state (not a
  native popup replacing the JS/iframe dictionary popup) — the sentence is
  shown with the looked-up word bolded for `WordNuance` requests, and the
  response text scrolls internally (with a drawn scrollbar thumb) inside a
  dialog height-capped at 85% of the screen. The two system prompts default to
  fixed, bundled assets — `app/src/main/assets/ai-prompts/word_nuance.md` and
  `sentence_breakdown.md` — sent via the Anthropic API's `system` parameter;
  `AiSettings.wordNuancePromptOverride`/`sentenceBreakdownPromptOverride`
  (DataStore-backed, edited under Settings > AI Lookup) take precedence over
  the bundled asset text whenever non-blank.
- The reader lookup popup, Dictionary tab, and Process Text popups share one
  unconditional "Export" button (`popup.js` button-slot kind `'export'`) that
  posts an `exportWord` bridge message carrying `{ word }` (same
  entry-`matched`-over-raw-selection sourcing as `askAi`, see above). All
  three handle it by combining `message.word` with the popup's
  `ReaderSelectionData.sentence` and calling `Context.shareWordExport`, which
  serializes `{word, sentence}` — nothing else, no book metadata, no
  timestamp — through Android's `ACTION_SEND` share sheet
  (`features/export/WordExport.kt`), so the destination (Drive, email,
  clipboard, any installed app) is picked per export rather than configured
  once. This is independent of both the highlight system and the
  AI settings/API key.

## Integrations

- Current-book cover publishing is an opt-in global platform integration backed
  by DataStore. After a Reader route finishes loading, a Hilt-backed publisher
  reuses the extracted book cover and renders it once onto a screen-sized PNG
  using the persisted Fit, Fill, or Stretch mode. The publisher independently
  updates the Android lock-screen wallpaper and/or a persisted Storage Access
  Framework document URI. On compatible iReader firmware, a third target
  atomically copies the rendered PNG into `/data/zhangyue/logo/book` under a
  unique name and explicitly notifies iReader SystemUI’s `BOOK` screen-saver
  backend.
  The target only publishes while the system `wallpaper_lock_screen_info`
  setting selects type `2`; it does not write that system setting or impersonate
  the built-in reader provider. Publishing failures do not block Reader
  loading, and the integration does not request broad storage access.
- Anki work stays behind the Anki backend/repository boundary.
- Anki settings are stored per active profile in
  `Profiles/<profileId>/anki_config.json`. Schema version 2 owns one to three
  stable-ID `AnkiCardFormat` values, each with its own icon, deck, note type,
  field mappings, and tags; legacy single-format JSON is migrated and persisted
  as one default format. Popup mining, per-format duplicate checks, and opening
  existing notes all carry the stable format ID through the reader bridge and
  still go through the Anki repository/backend boundary. AnkiConnect opens
  notes with `guiBrowse`; AnkiDroid uses its browser deep link.
- Google Drive sync uses Android/Google OAuth and Drive APIs through the
  repository/sync boundary. The Drive data source owns paginated folder listing,
  grouped sync-file discovery, bookdata upload/download, trash, cache clearing,
  and network preflight; Books keeps remote-only Google Drive books as
  `RemoteBookEntry` models rather than local `BookEntry` placeholders.
- Audio playback uses Media3/ExoPlayer with controller/repository boundaries.
- Sasayaki accepts MP3, M4B, and Ogg Opus audiobook sources. One repository
  inspection returns format, metadata, chapters, and static duration for
  seekable sources before playback starts. M4B inspection reads MP4 metadata, `moov/udta/chpl`, and
  `mvhd`; Opus inspection reads OpusTags and derives duration from the final
  Ogg granule position after pre-skip without invoking Android's platform
  metadata reader. MP3 keeps the platform metadata/duration path and has no
  app-level chapter parser. A provider that exposes only a non-seekable stream
  may leave static duration or container-only metadata unknown until playback
  preparation. Displayed artist normalization remains `ARTIST`, then
  `ALBUMARTIST`, then `AUTHOR`.
- Sasayaki audiobook playback is owned by a Hilt-backed Media3
  `MediaSessionService`. The service `onCreate` lifecycle creates the active
  ExoPlayer and MediaSession, but Reader load paths do not connect to the
  service or restore media into the player. The first explicit audio control
  request connects to the `MediaSessionService`, restores the active audio
  source into the service player, and then runs the requested command so Reader
  restoration cannot leave a paused system media notification. The service
  runtime owns the active Sasayaki playback controller and active book id.
  Reader UI attaches/detaches
  cue sinks and sends explicit stop on reader exit; Android media controls and
  notification return actions route through the same service-owned session.
  Until Reader UI is fully MediaController-based, the runtime keeps one
  process-local controller connection after entering the MediaSessionService
  lifecycle, uses Sasayaki's foreground playback request state to distinguish
  user-paused task removal from ongoing background playback, clears the active
  service player before stopping paused playback on task removal, and otherwise
  follows Media3's ongoing-playback service semantics. Playback persistence
  uses the application scope with the
  injected IO dispatcher rather than Reader's Compose scope, and saves are
  serialized with latest-snapshot conflation.
  Background playback uses Android's `mediaPlayback` foreground-service path
  inside the Media3 `MediaSessionService`; Media3 owns foreground-service
  start/stop and Sasayaki does not call `startForegroundService()`,
  `startForeground()`, `stopForeground()`, `stopSelf()`, or `stopService()`
  directly for this lifecycle. Sasayaki customizes notification rendering
  through a Media3 `MediaNotification.Provider` using the service MediaSession
  token and Media3 player-command PendingIntents for transport controls, and
  the ExoPlayer uses local wake mode for long-running playback. Explicit
  Reader exit requests stop playback and clear the service player so a stopped
  session or notification cannot outlive the user-visible Reader playback
  session.
  If Android reports `ActivityManager.isBackgroundRestricted()` for the app,
  the platform treats background work as user-restricted; this can prevent
  media foreground-service startup after the Reader activity leaves the
  foreground, so the app must treat long-running background playback in that
  state as a device/user restriction rather than an in-process lifecycle
  guarantee.
- Watch mode is a Jellyfin client built on the Jellyfin Kotlin SDK: a
  DataStore-backed session (server URL, user, access token; never the
  password), browse and playback repositories, and a Media3 ExoPlayer owned by
  the player route's ViewModel. Playback info uses a device profile derived from
  hardware decoders, playback start/progress/stop are reported through one
  ordered queue in the application scope, and ExoPlayer text tracks stay
  disabled: Japanese subtitles are downloaded as SRT and drawn in a transparent
  WebView overlay (`hoshi-web/watch`) that uses the shared selection engine and
  `LookupPopupHost`.
- Watch downloads keep the original Jellyfin file for offline playback.
  `WatchDownloadStore` owns one folder per item in no-backup storage
  (`record.json`, the video, `subtitles/<index>.srt`, artwork) and exposes record and
  progress flows. `WatchDownloadManager` queues items and schedules one unique
  `WatchDownloadWorker` (unmetered network, foreground `dataSync`) that downloads
  the queue serially through `WatchDownloader`, which resumes the `.part` file with Range
  requests (`WatchFileDownloader`). A completed record makes
  `WatchPlaybackRepository.prepare` return a `file://` source without contacting
  Jellyfin, and `WatchSubtitleRepository` prefers the saved SRT; the player and the
  sentence-audio clipper read it through `DefaultDataSource`. Offline playback positions
  are saved in the record and sent by `WatchDownloadSync` after the next successful
  home load. Only direct-play media sources are downloaded, never transcodes.
- The Jellyfin device profile (`WatchDeviceProfile`) lists hardware video decoders only,
  except AV1: without AV1 hardware, Android's dav1d software decoder is offered up to
  1080p30. This decides both direct play and what can be downloaded.
- Update checks use WorkManager unique work, with worker dependencies supplied
  by Hilt's WorkManager integration.

## Native And Rust Build

The Android app currently has two native stacks:

- `app/src/main/cpp/CMakeLists.txt` builds the hoshidicts JNI bridge from the
  `third_party/hoshidicts-kotlin-bridge` submodule.
- `app/src/main/rust/hoshiepub` builds the Rust EPUB parser through UniFFI.

Current build wiring lives in `app/build.gradle.kts`:

- Registers generated UniFFI Kotlin output under
  `build/generated/source/uniffi/main/kotlin`.
- Registers generated Rust JNI libraries under debug and release `jniLibs`
  directories.
- Builds the Rust host library for JVM tests and UniFFI Kotlin generation.
- Runs UniFFI bindgen from the host Rust build.
- Builds Android Rust libraries with `cargo-ndk` for debug and release ABIs.
- Wires generated sources into Kotlin compilation and Rust host libraries into
  JVM tests.
- Uses JNA AAR for Android packaging and JNA jar for JVM unit tests.
- Uses Java 17 targets and KSP-backed Hilt code generation for the app graph.

Hard constraints:

- `app/src/main/rust/hoshiepub/uniffi.toml` must keep
  `[bindings.kotlin] android = true`.
- `cargo-ndk` should build library targets only and must not cross-compile
  UniFFI bindgen or other host binaries.

## Validation

Durable validation commands, emulator data-safety rules, test data, and manual
QA matrices live in `docs/VALIDATION.md`.
