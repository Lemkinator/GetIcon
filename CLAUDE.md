# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working
with code in this repository.

## Commands

All commands run from the repo root on Windows (PowerShell or Git Bash):

```powershell
./gradlew assembleDebug          # build debug APK
./gradlew assembleRelease        # release APK, debug key; real release: -PreleaseSigning or RELEASE_STORE_FILE
./gradlew installDebug           # Install on every connected device, or on ANDROID_SERIAL
```

Unit tests live under `app/src/test/java/de/lemke/geticon/` (ViewModels, use cases, settings,
Roborazzi screenshot tests, Konsist architecture tests). Debug-only assertions live in `app/src/testDebug`. Instrumented tests
(`MainActivityTest`, `IconActivityTest`) live under `app/src/androidTest/java/de/lemke/geticon/`
— CI runs them on a Gradle Managed Device.

The GMD device (`pixel9Api35`: Pixel 9 / API 35 / aosp / x86_64) comes from the common-utils build plugin and is
shared by `:app` instrumented tests and `:benchmarks` baseline profile generation.

The shared build configuration is the common-utils build plugin (`io.github.lemkinator.android-root`, `android-app`
and `android-benchmarks`), at the `common-utils` version of the catalog. The module scripts hold what differs per app:
identity, locales, test runner and dependencies. They can override plugin values such as the coverage floor.

### Baseline Profile & Benchmarks

The baseline profile is generated automatically as part of every `assembleRelease` — no manual step
and nothing committed to git (the `android-app` plugin turns on automatic generation for the `release` variant).
PR CI passes `-Pandroidx.baselineprofile.skipgeneration` so a PR's `assembleRelease` never boots the
GMD; the release workflow and a weekly smoke test (`baseline-profile.yml`) don't, so they always
generate fresh. `./gradlew :app:generateBaselineProfile` still works standalone as a local diagnostic
(same GMD device) — run it in the background,
not a foreground shell with a short timeout; it takes ~9-10 minutes:

```powershell
./gradlew :app:generateBaselineProfile `
  -Pandroid.testoptions.manageddevices.emulator.gpu=swangle
```

On emulators with Vulkan 1.1, `BaselineProfileGenerator` sets `debug.hwui.renderer=skiavk`. Under
GLES, the emulator's SwiftShader translator crashes on the app list's hardware layers. Gradle then
reports only `Test failed with status -1`.

Run macrobenchmarks manually on a **connected physical device**, never the GMD (the library flags an
emulator as an `EMULATOR` error condition) — never in CI, only after touching the startup path or a
benchmarked journey. Set `ANDROID_SERIAL` to a test phone: the run uses the
application ID of the installed release app.

```powershell
./gradlew :benchmarks:connectedBenchmarkReleaseAndroidTest
```

Read the delta between `startupBaselineProfile` and `startupNoCompilation` (same device, so noise
cancels) — that delta is what the profile is worth. Don't chase absolute ms, don't gate on them,
don't store history.

## README

If a change makes a statement in `README.md` wrong or adds a main feature, update the README in the same branch.

## Release Notes

`release-notes/<versionName>/whatsnew-<language>` (`en-US`, `de-DE`, `es-ES`; UTF-8, up to 500 characters) is the Play "What's new"
text of that version. A missing or blank `en-US` or `de-DE` file gets the default "Automated Upload" text.

## Private Dependencies (Required for Build)

Two private GitHub Maven repos are used:

- `https://maven.pkg.github.com/tribalfs/oneui-design`
- `https://maven.pkg.github.com/lemkinator/common-utils`

The access token needs the `read:packages` scope. Create it at https://github.com/settings/tokens/new.

Provide credentials via **one** of these (checked in order):

1. `~/.gradle/gradle.properties`: `ghUsername=...` / `ghAccessToken=...`
2. Env vars: `GH_USERNAME` / `GH_ACCESS_TOKEN`

## Architecture

Single-module (`:app`) Android app — extracts and exports app icons.
Layered architecture (data/domain/ui) with ViewModels per activity:

- **`data/`** — `UserSettings`: a common-utils `SettingsRepository` subclass,
  SharedPreferences-backed (icon size, shape, colors); `IconRenderer`: loads an app
  label and the icons of an app as an `AppIcon`, and names the shapes this phone offers. `AppIcon` reports its sources
  (`IconSource`: original, the current entry of the app list, home screen, round and the alternatives a user can choose in the app; the
  first one is the default, the sharp icon of the tapped entry, and a batch takes only that one), its looks (`IconLook`) and up to which size it is sharp, and draws a
  preview for the screen or a render at the export size in an `IconStyle`, off the main thread and one at a time.
  Each source is an `IconArtwork`: `LayeredArtwork` for a background and a foreground, `FlatArtwork` for an icon without
  layers, which it puts on a white ground. `IconOutlines` holds the shapes as paths.
  `OriginalIconLoader` reads the icons of the app and of its launcher entries, switched off ones too, from the manifest and loads
  them at the highest density. `IconTones` holds the rule for "Color":
  themed layer, else a plain one-color foreground, else contrast to the ground, else brightness. `IconLooks` picks the other
  marks worth a choice (row "Style"); `ApkImporter`: creates the cache
  file, opens the picked document, parses the copied APK and checks for or deletes a cached APK; `PackageLookup`:
  lists the installed launcher apps and looks a package up by name; `IconArchives`: writes several icons into one zip file
- **`domain/`** — thin use cases: `GenerateIconUseCase`, `ProcessApkUseCase`, `GetInstalledAppsUseCase`,
  `GetApplicationInfoUseCase`, `DrawBatchIconUseCase`. `ExportIconsUseCase` exports the icons of several apps, one export at a
  time in the process. `UserSettings.unfinishedExport` names its document while it runs, so the next start deletes the
  document of an export whose process died. `domain/model/` holds
  the value types the data layer shares (`IconStyle` with `IconShape` and `IconLook`, `IconSource`).
- **`ui/`** — three activities: `MainActivity` / `MainViewModel`
  (app picker + APK import) with `AppSelectionBinder` / `AppSelectionViewModel` (selection of several apps),
  `BatchPreviewActivity` / `BatchPreviewViewModel` (preview + export of the selected apps; it draws only the icons on the
  screen, one at a time), `IconActivity` / `IconViewModel` (icon preview + export). Both layouts of the icon page include
  `view_icon_picture.xml` and `view_icon_panel.xml`; `IconPanelBinder` shows an `IconPanelState` in the panel and reports to an
  `IconPanelListener`, on the preview page too. `StyleRowBinder` adds the row "Style", which only the icon page has, and `SourceAdapter` fills the row of icons below the picture. `ui/widget/` holds the views of the panel (`PictureChoiceRow`, `SizeSeekBar`, `PanelCard`). `SizeScale` maps the
  slider positions to sizes. `ui/widget/AppPickerStrategy`
  is named as text in `activity_main.xml` (`app:strategy`).
- **`App.kt`** — `@HiltAndroidApp` entry point; injects `settings: SettingsRepository`
  and in `onCreate()` calls `settings.applyDarkMode()` and sets up the common-utils About and Settings screens
  (`settingsPreferences` lists the preference XMLs), so a process restored on either screen still has them
- **`di/`** — Hilt modules. `SettingsModule.kt` holds `SettingsProvideModule`
  (`@Provides @Singleton` builds the single `UserSettings` instance) and
  `SettingsBindModule` (`@Binds` redirects `SettingsRepository`-typed requests
  to that instance). `PackageLookupModule` binds `PackageLookup` to
  `DefaultPackageLookup`; `ClockModule` provides the `Clock` of the home background; `AppCoroutinesModule` includes the common-utils `CommonUtilsCoroutinesModule` (dispatcher and application-scope
  qualifiers); `BitmapExporterModule` provides `DefaultBitmapExporter`, which writes
  the icon to a public directory, a picked document, the clipboard cache or the share cache

DI is Hilt throughout. Async via coroutines (`viewModelScope.launch`, `suspend`).
ViewBinding enabled. ViewModels expose state only: activities collect each `StateFlow` via
`collectState`. A one-off result (toast, finish, launch) is a sealed state such as `BitmapExport`,
`IconExit`, `AppLookup`, `ApkImport` or `IconsExport`. The activity acts on it and reports it through `on…Handled()`.
`ArchitectureTest` runs the common-utils `assertArchitecture`, which bans `Channel`/`SharedFlow` in ViewModel files.

**Multi-activity (not single-activity).** OneUI (sesl-androidx) is activity-oriented;
single-activity + Navigation Component was tried and reverted (buggy menu, leaky
fragment transitions needing reflection, OneUI screens authored as activities).
`MainActivity` (app picker), `IconActivity` and `BatchPreviewActivity` (preview/export of one or several icons) are separate
activities; navigation between them uses the platform default activity transitions
(`singleLaunchActivity`).

**First run** uses the common-utils onboarding flow: `onboardIfNeeded(...)` is the first
call in `MainActivity.onCreate` (before inflating UI) and launches OOBE as a task-root
activity when needed (predictive back = app exit; no Main leak on first start). GetIcon
uses OOBE only. The baseline-profile (`nonMinifiedRelease`) build sets
`BuildConfig.FIRST_RUN_SKIPPABLE = true`, so the benchmark passes `EXTRA_SKIP_ONBOARDING`
to bypass OOBE and measure Main + Icon only; production `release` keeps it `false`.

## Key Patterns

**External libraries dominate UI logic.** Many helpers
(`singleLaunchActivity`, `toast`, `exportBitmap`)
live in `io.github.lemkinator:common-utils-app`, which brings `common-utils-android` with it
(imported as `de.lemke.commonutils`). When changing behavior, inspect
call sites in `MainActivity.kt` / `IconActivity.kt` first.

**Resource aliasing** — code imports
`de.lemke.commonutils.R as commonutilsR` alongside the app's own `R`, and `de.lemke.commonutils.android.R as
commonutilsAndroidR` for the texts and colors of `common-utils-android` (R classes are non-transitive).
Be aware when touching resource IDs.

## Static Analysis

These tools run as part of `./gradlew build`:

- **Spotless** — enforces formatting via ktlint (sole ktlint driver;
  Detekt has no ktlint wrapper). Fix violations with
  `./gradlew spotlessApply`.
- **Detekt** — static analysis; config at `config/detekt/detekt.yml`.
  `autoCorrect = false` — fixes are manual. Run `./gradlew detektMain detektTest`: together they analyze every source set
  once with type resolution. `detekt { ignoredBuildTypes }` drops the variants that only repeat `release`, and the `release`
  tasks skip the source sets `debug` already analyzes. The plugin adds each component's compiled classes to the task's
  `libraries`, so generated view binding, `BuildConfig` and Hilt classes resolve.
  `check` depends on, and CI runs, `detektMain` and `detektTest`, not the plain `detekt` task, which has no
  type resolution, so rules that need it stay silent. The pre-commit hook runs plain `detekt` only, so type-aware rules run in
  `check`/CI. The hook does not replace `./gradlew detektMain detektTest`; run it before you push.
- **Lint** — `app/lint.xml` lists the approved Overdraw files.
- **Kover** — 100% INSTRUCTION + BRANCH coverage required, the default floor of the `android-app` plugin
  (`androidApp { coverageFloor }`).
  Verify: `./gradlew koverVerifyDebug`. CI strips zero-instruction `<line>` entries from the
  Kover XML (`.github/scripts/strip-zero-instruction-lines.py`) before the Codecov upload.
- **Konsist** — architecture rules in
  `app/src/test/java/de/lemke/geticon/ArchitectureTest.kt`. Enforces
  `data/domain/ui` layering. Runs as part of `./gradlew test`. `CodingConventionsTest.kt` also
  runs the common-utils testFixtures rules `assertClassBodyOrder()`, `assertNoCommonUtilsTypeExtensions()`,
  `assertNoMockedOwnTypes()`, `assertStorageCalls()` (a new storage call fails until it is listed, after a decision
  about the backup) and
  `assertHiltTestRuleConventions()` (every Hilt test declares `@get:Rule(order = 0) val hiltRule = HiltTestRule(this)`),
  and enforces the launch latch through `assertLaunchLatchConventions()`: it bans raw activity launches and result registration by name, and a
  `show`/`showNow` call whose receiver is not `Snackbar`, `Toast`, `PopupMenu` or `TipPopup`. Launch through
  `singleLaunchActivity`, `popOverOrStartActivity` or `registerForSingleLaunchResult`; wrap taps in the
  input helpers (`onSingleLaunchClick`, `singleLaunchMenuItem`, `onSingleLaunchItemSelected`,
  `singleLaunchSuspending`); show dialogs with `showOnce(tag)`. A drawer destination opens through `popOverOrStartActivity` (a pop-over when the device runs One UI and the launching activity's smallest width is at least 600dp, a plain start otherwise).

**Hung unit tests in CI** — the `local-tests` step "Run local tests" has a 12-minute step timeout. Robolectric
downloads the Android framework jars it needs into `~/.m2` on the first run on a machine, and on every CI run because CI has no
`~/.m2` cache. If a download stalls, the step fails at 12 minutes and a rerun retries it. The failure uploads still run; a job-level cancel skips them.

**Dependency analysis** — `./gradlew buildHealth` runs in the `check-formatting` CI job. It fails on unused
dependencies, incorrect configurations and unused annotation processors; other advice warns, except "used transitive
dependencies" (ignored: a version-less declaration of a transitive artifact protects nothing). The `android-root` plugin
configures one bundle, `leakcanary`: it names the primary and the two transitive
internals the report lists, and it silences the "debugRuntimeOnly" advice for the `debugImplementation` leakcanary line. Report: `build/reports/dependency-analysis/build-health-report.txt`.

**Pre-commit hook** — blocks commits with formatting violations. Opt in
once per clone:

```powershell
git config core.autocrlf input           # Windows: prevents CRLF violations
git config core.hooksPath .githooks
```

The hook runs `spotlessCheck detekt` (plain detekt, no type resolution, for a fast commit) and exits 1 with a
`./gradlew spotlessApply` reminder on failure. With `PRECOMMIT_GRADLE` set to the build-queue wrapper, exit 75 (wait limit ran out) or 76 (queue error)
means the check did not run and the hook exits with that same code: 75 prints a retry message, 76 prints that the queue
reported an error and that the `[build-queue]` line above names the cause. It also fails fast with a
targeted message if `core.autocrlf=true` is detected.

**After any change** — run the full local CI suite before declaring work done:

```powershell
./gradlew spotlessCheck detektMain detektTest buildHealth lintDebug testDebugUnitTest koverVerifyDebug koverHtmlReportDebug verifyRoborazziDebug assembleRelease "-Pandroidx.baselineprofile.skipgeneration" -x :benchmarks:pixel9Api35Setup
```

If instrumented code changes, also run `./gradlew connectedDebugAndroidTest` with `ANDROID_SERIAL` set to a test phone. Without it,
Gradle runs on every connected device. It uninstalls the debug app afterwards, data included. The managed-device tests
(`pixel9Api35DebugAndroidTest`) run in CI only.

If `spotlessCheck` fails, fix with `./gradlew spotlessApply` then re-run. Screenshot test failures (`verifyRoborazziDebug`) mean the code
change broke a visual — do not analyze screenshots, ask the user to verify the changes.

**ktlint rule overrides** — two rules disabled in `.editorconfig` to match
community practice (NowInAndroid, Pokedex both use the inline form):

- `ktlint_standard_annotation = disabled` — ktlint 1.7+ moves `@Inject`
  before `constructor` onto its own continuation line, doubly-indenting
  the class body (8 sp instead of 4 sp).
- `ktlint_standard_class-signature = disabled` — in ktlint 1.7+, both
  rules together enforce the split form; disabling only `annotation` is
  insufficient.

## Robolectric + JUnit 5

See the shared Robolectric/JUnit 5 policy in `A:\repo\android\CLAUDE.md`. Tests default to JUnit 5 (Kotest runs on the
JUnit 5 platform — see `ArchitectureTest.kt`); JUnit 4 + `junit-vintage-engine` is used only for tests that need
Robolectric. Those use `@RunWith(AndroidJUnit4::class)` from `androidx.test.ext.junit.runners`, which hands a local test
to Robolectric. There is no JUnit 5 bridge for Robolectric: `tech.apter.junit5.jupiter:robolectric-extension` isolates
state per class, not per method, which lets tests pollute each other. GetIcon's Robolectric surface (Hilt activities,
Roborazzi screenshots, Context-backed settings/use cases) is large, so most of the suite falls on the JUnit4 side.
Follow the rule per test (Kotest by default, JUnit4+Robolectric only when Robolectric is actually required); don't force
everything onto one runner.

## Test Doubles

Fakes over mocks. MockK only mocks static Android or library entry points that have no injectable seam:
`mockkStatic(DeviceInfo::class)` with `DeviceInfo.isOneUI()` in `MainActivityTest`, and
`AppCompatResources` in `DefaultIconRendererTest`. Both are unmocked in a `finally` or `@After`. Everything else runs
against a real object or a fake.

## Settings in Tests

Tests never mock settings: every test uses the real `UserSettings` over an isolated, empty
store, so defaults come from `UserSettings`'s own production delegates — no duplicated
default values, no manual reset helpers, no per-field mock stubs.

The only canonical way to get a fresh store in a test is `freshTestPreferences()` — published by
common-utils from `common-utils-app/src/testFixtures` (`testImplementation(testFixtures(libs.common.utils.app))` /
`androidTestImplementation(testFixtures(libs.common.utils.app))`). It returns a UUID-named
`SharedPreferences` file, fresh by construction — no manual `.edit().clear()`, no caller-supplied
names, no collision risk on a reused GMD device. Test code never calls `getSharedPreferences(...)`
or `PreferenceManager.getDefaultSharedPreferences(...)` directly.

- **`TestSettingsModule`** — `app/src/testFixtures/java/de/lemke/geticon/TestSettingsModule.kt`,
  visible to both `src/test` and `src/androidTest` automatically via AGP's testFixtures source
  set. `@TestInstallIn`-replaces `SettingsProvideModule` with
  `UserSettings(freshTestPreferences(context))`, so every `@HiltAndroidTest` gets a real, empty
  `UserSettings` automatically. `TestFixturesModuleInstallationTest` exists on both sides
  (`app/src/test/java/de/lemke/geticon/` and `app/src/androidTest/java/de/lemke/geticon/`) as a
  permanent regression guard: each asserts an injected settings write never lands in production
  `SharedPreferences`, so if Hilt's KSP aggregation ever silently drops this module for either
  consumer, that test turns red instead of failing silently.
- **`FakeSharedPreferences`** (published by common-utils from
  `common-utils-app/src/testFixtures/java/de/lemke/commonutils/data/FakeSharedPreferences.kt`) — a pure-JVM
  double used only by the one Kotest spec with no Context (`IconViewModelTest`); everywhere else
  Robolectric's real `SharedPreferences` (via the module above) or a Context-backed file
  (`UserSettingsTest` and `IconViewModelSaveTest`, using `freshTestPreferences()` directly) is used instead.
- **`bypassOobe()`** — also published by common-utils testFixtures
  (`de.lemke.commonutils.bypassOobe()`, a plain `SettingsRepository` extension), for any test
  that launches `MainActivity`. GetIcon has no settings-test code of its own left beyond
  `TestSettingsModule`, which names GetIcon's own `UserSettings`/`SettingsProvideModule` and
  can't move into common-utils.
  **Per-test, not structural** — each `@HiltAndroidTest` gets its own fresh, isolated
  `UserSettings` via `freshTestPreferences()` (a new UUID-named file).
  Any new androidTest that launches `MainActivity` must call
  `settings.bypassOobe()` itself (inject `SettingsRepository`, call it in `@Before`) —
  see `app/src/androidTest/java/de/lemke/geticon/ui/MainActivityTest.kt`. Forgetting it
  redirects the launch into OOBE and leaves the activity `DESTROYED` via `finishAfterTransition`.
