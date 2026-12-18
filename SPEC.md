# ClipVault — Implementation Spec (v1)

Personal-sideload Android clipboard vault. Kotlin, Jetpack Compose, Material 3, Hilt, Room+SQLCipher, DataStore.
minSdk 26, targetSdk 36, compileSdk 36, JVM toolchain 17. **No network permission.** Never compiled in the authoring sandbox (no network) — see §10.

Rules for implementers: use only the class/function names and signatures given here (other tasks code against them in parallel). Edit only the files your task owns (§9). If you need something from another task that is missing, write against the signature in this spec anyway; do not create the file.

---
## 1. Layout (single Gradle module `:app`, package `com.clipvault`, applicationId `com.clipvault`)

```
settings.gradle.kts            root project "ClipVault", include(":app"), google()/mavenCentral() repos
build.gradle.kts               plugins { alias(...) apply false } for all plugins in catalog
gradle.properties              android.useAndroidX=true, kotlin.code.style=official, org.gradle.jvmargs=-Xmx4g
gradle/libs.versions.toml      version catalog (§2)
gradle/wrapper/gradle-wrapper.properties   distributionUrl gradle-8.13-bin (wrapper jar NOT generated; see README)
.gitignore                     standard Android (build/, .gradle/, local.properties, *.jks, keystore.properties)
README.md                      build/install/setup docs
app/build.gradle.kts           android{} config, deps, ksp, hilt, compose; release signed with keystore.properties if present else debug key
app/proguard-rules.pro         -keep class net.zetetic.** { *; }  -keep class net.zetetic.database.** { *; }
app/src/main/AndroidManifest.xml
app/src/main/java/com/clipvault/
  ClipVaultApp.kt              @HiltAndroidApp; System.loadLibrary("sqlcipher"); pruneScheduler.start(); screenOffLocker.start()
  MainActivity.kt              FragmentActivity host; FLAG_SECURE; enableEdgeToEdge; onUserInteraction→authManager.touch(); reads clipboard on window focus; sets content to ClipVaultRoot
  di/AppModule.kt              Clock binding, @ApplicationScope CoroutineScope (SupervisorJob+Default), @IoDispatcher, qualifier annotations
  di/DataModule.kt             provides ClipVaultDatabase (SQLCipher), ClipDao, DataStore<Preferences>; binds ClipRepository, SettingsRepository
  domain/Clock.kt              interface Clock { fun now(): Long; fun elapsedRealtime(): Long } + SystemClockImpl
  domain/Clip.kt               domain model + SaveResult
  domain/ClipType.kt           enum ClipType { TEXT, URL, EMAIL, PHONE, OTP }
  domain/ClipTypeDetector.kt   pure-Kotlin regex detection (no android.util.Patterns → JVM-testable)
  domain/ContentHasher.kt      sha256Hex(content: String): String (UTF-8, lowercase hex)
  domain/Masking.kt            preview(content, type, masked): String
  util/PermissionChecks.kt     isAccessibilityServiceEnabled(ctx), canDrawOverlays(ctx), isDeviceSecure(ctx), notificationsGranted(ctx)
  data/db/ClipEntity.kt        Room entity
  data/db/ClipDao.kt           abstract class DAO incl. @Transaction saveAndPrune
  data/db/Converters.kt        ClipType <-> String
  data/db/ClipVaultDatabase.kt @Database(entities=[ClipEntity], version=1, exportSchema=false)
  data/security/DbKeyManager.kt Keystore-wrapped random 32-byte passphrase
  data/settings/AppSettings.kt settings data class + defaults/bounds
  data/settings/SettingsRepository.kt  interface + SettingsRepositoryImpl (Preferences DataStore "settings")
  data/repo/ClipRepository.kt  interface
  data/repo/ClipRepositoryImpl.kt implementation (hash, detect, escape LIKE, call DAO)
  data/repo/PruneScheduler.kt  re-prunes on settings change + every 15 min while process alive
  data/clipboard/ClipboardWriter.kt copy text back to clipboard (label "ClipVault")
  auth/AuthState.kt            sealed AuthState
  auth/AuthManager.kt          state machine + inactivity timer (pure; no Context)
  auth/BiometricAuthenticator.kt builds PromptInfo per API level, runs BiometricPrompt on a FragmentActivity
  auth/AuthActivity.kt         transparent FragmentActivity used by overlay/tile to authenticate
  auth/ScreenOffLocker.kt      registers ACTION_SCREEN_OFF receiver → authManager.lock()
  capture/ClipCaptureAccessibilityService.kt  receives events, tracks foreground pkg, triggers reads
  capture/CopySignalDetector.kt pure logic: EventSnapshot → CopySignal?
  capture/ClipboardReader.kt   focus-trick read via 1x1 focusable window; direct read on API<29
  capture/ClipReaderActivity.kt transparent fallback activity that reads on focus then finishes
  capture/ClipFilter.kt        pure filter (enabled, own pkg, blocklist, sensitive, blank, size)
  capture/CaptureCoordinator.kt @Singleton: debounce, filter, repo.save; public ingest API
  overlay/OverlayService.kt    foreground service (specialUse) owning bubble + panel windows
  overlay/OverlayLifecycleOwner.kt Lifecycle/ViewModelStore/SavedStateRegistry owner for WM-hosted ComposeView
  overlay/OverlayWindows.kt    builds LayoutParams, add/update/remove bubble & panel, OverlayRootView (back/outside handling)
  overlay/BubbleContent.kt     bubble composable (drag, tap, long-press)
  overlay/PanelContent.kt      compact panel composable (search, list, copy/pin)
  overlay/OverlayPanelController.kt state holder for panel (query, clips, actions)
  overlay/OverlayNotification.kt channel "overlay" + ongoing notification with Stop/Open actions
  tile/ClipVaultTileService.kt QS tile: toggle bubble
  ui/ClipVaultRoot.kt          lock gate + NavHost wrapper (top-level composable used by MainActivity)
  ui/theme/Color.kt, Type.kt, Shape.kt, Theme.kt   ClipVaultTheme (dynamic color 31+, expressive shapes/motion)
  ui/navigation/Routes.kt      string routes: "setup", "history", "settings", "blocklist"
  ui/navigation/ClipVaultNavHost.kt NavHost wiring
  ui/lock/LockScreen.kt        lock UI with Unlock button (calls BiometricAuthenticator)
  ui/history/HistoryScreen.kt, HistoryViewModel.kt, ClipCard.kt
  ui/settings/SettingsScreen.kt, SettingsViewModel.kt
  ui/blocklist/BlocklistScreen.kt, BlocklistViewModel.kt
  ui/setup/SetupScreen.kt, SetupViewModel.kt
app/src/main/res/
  values/strings.xml (T2 core) strings_ui.xml (T6) strings_auth.xml (T5) strings_capture.xml (T4) strings_overlay.xml (T7) strings_tile.xml (T8)
  values/themes.xml            Theme.ClipVault (Material NoActionBar parent: android:Theme.Material.Light.NoActionBar), Theme.ClipVault.Transparent
  values/colors.xml            ic_launcher_background only (T8)
  xml/accessibility_service_config.xml, xml/data_extraction_rules.xml, xml/backup_rules.xml
  drawable/ic_launcher_foreground.xml, ic_tile.xml, ic_bubble.xml, ic_notification.xml
  mipmap-anydpi-v26/ic_launcher.xml, ic_launcher_round.xml
app/src/test/java/com/clipvault/...      JVM tests (T9)
app/src/androidTest/java/com/clipvault/... instrumented tests (T9)
```

## 2. Version catalog (`gradle/libs.versions.toml`) — all "verify latest" before release

| key | version | notes |
|---|---|---|
| agp | 8.11.1 | needs Gradle 8.13; compileSdk 36 needs AGP ≥ 8.9.1 |
| kotlin | 2.2.0 | plugins: kotlin-android, kotlin-compose (compose compiler) |
| ksp | 2.2.0-2.0.2 | must match kotlin |
| composeBom | 2025.09.00 | verify; must include material3 ≥ 1.4.0 |
| activityCompose | 1.10.1 | |
| coreKtx | 1.16.0 | |
| lifecycle | 2.9.2 | runtime-ktx, runtime-compose, viewmodel-compose, service |
| savedstate | 1.3.1 | savedstate-ktx |
| fragment | 1.8.8 | fragment-ktx (BiometricPrompt host) |
| navigationCompose | 2.9.3 | string routes, no serialization plugin |
| hilt | 2.57 | hilt-android, hilt-compiler (ksp), plugin com.google.dagger.hilt.android |
| hiltNavigationCompose | 1.2.0 | hiltViewModel() |
| room | 2.7.2 | runtime, ktx, compiler (ksp), testing |
| sqlite | 2.5.2 | androidx.sqlite:sqlite-ktx |
| sqlcipher | 4.9.0 | net.zetetic:sqlcipher-android (verify latest 4.x) |
| datastore | 1.1.7 | datastore-preferences |
| biometric | 1.1.0 | stable; 1.2.0-alphaXX not required |
| coroutines | 1.10.2 | core, android, test |
| junit | 4.13.2 | |
| turbine | 1.2.1 | app.cash.turbine |
| androidxTestExt | 1.2.1 | ext-junit; runner 1.6.2; core 1.6.1 |

app/build.gradle.kts: `namespace = "com.clipvault"`, `buildFeatures { compose = true; buildConfig = true }`, `kotlin { jvmToolchain(17) }`, debug `applicationIdSuffix = ".debug"` is NOT used (keeps a11y/keystore identity simple). release: `isMinifyEnabled = true`, `proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")`. `testOptions.unitTests.isReturnDefaultValues = true`.

**Material 3 Expressive policy:** do NOT call `@ExperimentalMaterial3ExpressiveApi` symbols (`MaterialExpressiveTheme`, `MotionScheme.expressive()`, `LoadingIndicator`…) because their availability varies per release and code is uncompiled. Achieve the expressive look via Shape.kt (large rounded/asymmetric corners: extraSmall 8, small 12, medium 20, large 28, extraLarge 36 dp), bold Type.kt (display/headline weight SemiBold, title Medium), spring animations (`spring(dampingRatio=0.6f, stiffness=Spring.StiffnessMediumLow)`), and `MaterialTheme(colorScheme = dynamic or fallback)`. Leave `// TODO(expressive)` in Theme.kt where MaterialExpressiveTheme can be swapped in.

## 3. Manifest

Permissions:
- `SYSTEM_ALERT_WINDOW` — draw bubble/panel over other apps (TYPE_APPLICATION_OVERLAY); also grants background-activity-start exemption for AuthActivity while bubble visible.
- `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` — keep OverlayService alive (Android 14 requires typed FGS).
- `POST_NOTIFICATIONS` — FGS notification visible on 33+ (service still runs if denied).
- `USE_BIOMETRIC` — BiometricPrompt.
- NO `INTERNET`, NO `QUERY_ALL_PACKAGES` (use `<queries><intent><action MAIN/><category LAUNCHER/></intent></queries>` for blocklist app list).

`<application android:name=".ClipVaultApp" android:allowBackup="false" android:fullBackupContent="@xml/backup_rules" android:dataExtractionRules="@xml/data_extraction_rules" android:theme="@style/Theme.ClipVault" android:icon/roundIcon=@mipmap/ic_launcher[_round] android:label="@string/app_name">` (backup rules exclude everything — key is device-bound anyway).

Components:
- `.MainActivity` exported, LAUNCHER intent-filter + `android.service.quicksettings.action.QS_TILE_PREFERENCES` intent-filter (tile long-press opens app); `windowSoftInputMode="adjustResize"`, `launchMode="singleTask"`.
- `.auth.AuthActivity` exported=false, theme Transparent, `excludeFromRecents="true"`, `taskAffinity=""`, `launchMode="singleTask"`, NO `noHistory` (device-credential screen would kill it).
- `.capture.ClipReaderActivity` exported=false, theme Transparent, excludeFromRecents, taskAffinity="", `noHistory="true"`, `windowSoftInputMode="stateUnchanged"`.
- `.capture.ClipCaptureAccessibilityService` exported=true, `permission="android.permission.BIND_ACCESSIBILITY_SERVICE"`, intent-filter `android.accessibilityservice.AccessibilityService`, meta-data `android.accessibilityservice` → `@xml/accessibility_service_config`. Needed: only way to learn a copy happened in other apps and to get focus-capable overlay windows (TYPE_ACCESSIBILITY_OVERLAY).
- `.overlay.OverlayService` exported=false, `foregroundServiceType="specialUse"`, child `<property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" android:value="floating_clipboard_bubble"/>`.
- `.tile.ClipVaultTileService` exported=true, `permission="android.permission.BIND_QUICK_SETTINGS_TILE"`, icon `@drawable/ic_tile`, label `@string/tile_label`, intent-filter `android.service.quicksettings.action.QS_TILE`, meta-data `android.service.quicksettings.TOGGLEABLE_TILE`=true.

Themes: `Theme.ClipVault.Transparent` parent `android:Theme.Translucent.NoTitleBar` with `windowIsTranslucent=true`, `windowBackground=@android:color/transparent`, `windowNoTitle`, `windowAnimationStyle=@null`, `backgroundDimEnabled=false`.

`accessibility_service_config.xml`:
```xml
<accessibility-service xmlns:android="http://schemas.android.com/apk/res/android"
  android:description="@string/a11y_description"
  android:accessibilityEventTypes="typeViewClicked|typeViewLongClicked|typeViewTextSelectionChanged|typeWindowStateChanged|typeAnnouncement"
  android:accessibilityFeedbackType="feedbackGeneric"
  android:accessibilityFlags="flagReportViewIds|flagRetrieveInteractiveWindows|flagIncludeNotImportantViews"
  android:canRetrieveWindowContent="true"
  android:notificationTimeout="100"
  android:isAccessibilityTool="false" />
```

## 4. Data layer

```kotlin
@Entity(tableName = "clips", indices = [Index(value = ["contentHash"], unique = true), Index(value = ["pinned", "lastCopiedAt"])])
data class ClipEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val content: String, val contentHash: String, val type: ClipType,
  val sourcePackage: String?, val createdAt: Long, val lastCopiedAt: Long, val pinned: Boolean = false)

data class Clip(val id: Long, val content: String, val type: ClipType, val sourcePackage: String?,
                val createdAt: Long, val lastCopiedAt: Long, val pinned: Boolean)
sealed interface SaveResult { data class Inserted(val id: Long): SaveResult; data class Moved(val id: Long): SaveResult
  data object SkippedBlank: SaveResult; data object SkippedTooLarge: SaveResult }   // MAX_CONTENT_CHARS = 100_000

@Dao abstract class ClipDao {
  @Query("SELECT * FROM clips ORDER BY pinned DESC, lastCopiedAt DESC, id DESC") abstract fun observeAll(): Flow<List<ClipEntity>>
  @Query("SELECT * FROM clips WHERE content LIKE '%' || :escaped || '%' ESCAPE '\\' ORDER BY pinned DESC, lastCopiedAt DESC, id DESC")
  abstract fun search(escaped: String): Flow<List<ClipEntity>>
  @Query("SELECT * FROM clips WHERE id = :id") abstract suspend fun getById(id: Long): ClipEntity?
  @Query("SELECT * FROM clips WHERE contentHash = :hash LIMIT 1") abstract suspend fun findByHash(hash: String): ClipEntity?
  @Insert(onConflict = OnConflictStrategy.ABORT) abstract suspend fun insert(e: ClipEntity): Long
  @Query("UPDATE clips SET lastCopiedAt = :ts, sourcePackage = COALESCE(:pkg, sourcePackage) WHERE id = :id") abstract suspend fun touch(id: Long, ts: Long, pkg: String?)
  @Query("UPDATE clips SET pinned = :pinned WHERE id = :id") abstract suspend fun setPinned(id: Long, pinned: Boolean)
  @Query("DELETE FROM clips WHERE id = :id") abstract suspend fun delete(id: Long)
  @Query("DELETE FROM clips WHERE pinned = 0") abstract suspend fun clearUnpinned(): Int
  @Query("DELETE FROM clips") abstract suspend fun clearAll()
  @Query("DELETE FROM clips WHERE pinned = 0 AND lastCopiedAt < :cutoff") abstract suspend fun deleteUnpinnedOlderThan(cutoff: Long): Int
  @Query("DELETE FROM clips WHERE pinned = 0 AND id NOT IN (SELECT id FROM clips WHERE pinned = 0 ORDER BY lastCopiedAt DESC, id DESC LIMIT :cap)")
  abstract suspend fun trimUnpinnedTo(cap: Int): Int
  @Transaction open suspend fun saveAndPrune(candidate: ClipEntity, cap: Int, expiryCutoff: Long?): Pair<Long, Boolean> // (id, wasExisting)
  @Transaction open suspend fun prune(cap: Int, expiryCutoff: Long?)
}

interface ClipRepository {
  fun observeClips(query: String = ""): Flow<List<Clip>>
  suspend fun save(content: String, sourcePackage: String?): SaveResult
  suspend fun get(id: Long): Clip?
  suspend fun setPinned(id: Long, pinned: Boolean)
  suspend fun delete(id: Long)
  suspend fun clearUnpinned()
  suspend fun clearAll()
  suspend fun prune()
}

data class AppSettings(val captureEnabled: Boolean = true, val maxItems: Int = 50 /*10..500*/, val expiryHours: Int = 0 /*0=off*/,
  val lockTimeoutSec: Int = 30 /*15,30,60,120,300*/, val maskPreviews: Boolean = true, val aggressiveDetection: Boolean = false,
  val bubbleEnabled: Boolean = true, val bubbleX: Int = 0, val bubbleY: Int = 300, val blocklist: Set<String> = emptySet(),
  val setupDismissed: Boolean = false)
interface SettingsRepository { val settings: Flow<AppSettings>; suspend fun current(): AppSettings
  suspend fun update(transform: (AppSettings) -> AppSettings) }   // impl clamps maxItems to 10..500
```

Pruning algorithm (`saveAndPrune`, one transaction): (1) `existing = findByHash(hash)`; (2) if existing → `touch(existing.id, now, pkg)` (moves to top; pinned state kept) else `insert(candidate)`; (3) if `expiryCutoff != null` → `deleteUnpinnedOlderThan(cutoff)` where cutoff = now − expiryHours·3_600_000; (4) `trimUnpinnedTo(cap)`. Pinned rows are never deleted by pruning and don't count toward cap. The just-saved row has lastCopiedAt=now so survives. `prune()` = steps 3–4; called by PruneScheduler on start, on `settings.map{maxItems to expiryHours}.distinctUntilChanged()`, and every 15 min (only does work if expiry on).
Repository `save`: blank → SkippedBlank; `length > 100_000` → SkippedTooLarge; hash = `ContentHasher.sha256Hex(content)` (exact content, untrimmed); type = `ClipTypeDetector.detect(content)`; settings via `settingsRepository.current()`. Search: escape `\`→`\\`, `%`→`\%`, `_`→`\_`; blank query → observeAll. All DB work on @IoDispatcher.

ClipTypeDetector (on `content.trim()`, first match wins): OTP `^\d{4,8}$` after removing single spaces/dashes between digit groups (`^\d{3,4}[ -]\d{3,4}$` too); URL `^(https?://|www\.)\S+$` (case-insens.) or `^[a-z0-9-]+(\.[a-z0-9-]+)+(/\S*)?$`; EMAIL `^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}$`; PHONE `^\+?[\d\s().-]{7,20}$` with 7–15 digits; else TEXT. Multi-line content is always TEXT.
Masking.preview: unmasked → first 200 chars, newlines→" ⏎ ". Masked → OTP `"••••••"`; others `content.take(2) + "•".repeat(6) + " (${content.length} chars)"`.

DbKeyManager: Keystore alias `clipvault_db_kek`, AES-256/GCM/NoPadding, purposes ENCRYPT|DECRYPT, `setUserAuthenticationRequired(false)` (capture must write while app locked; the auth gate is UI-level — documented trade-off). Passphrase = 32 bytes `SecureRandom`; stored at `noBackupFilesDir/db_key.enc` as `[ivLen:1][iv][ciphertext+tag]`. `fun getOrCreatePassphrase(): ByteArray` (synchronized). If decrypt fails (key invalidated / file corrupt): delete DB files (`context.deleteDatabase("clipvault.db")`) + regenerate, set `keyResetHappened=true` (exposed for Setup notice).
DataModule DB: `Room.databaseBuilder(ctx, ClipVaultDatabase::class.java, "clipvault.db").openHelperFactory(SupportOpenHelperFactory(passphrase)).build()` (import `net.zetetic.database.sqlcipher.SupportOpenHelperFactory`; requires `System.loadLibrary("sqlcipher")` already done in ClipVaultApp.onCreate). No destructive migration fallback needed at v1.
ClipboardWriter: `fun copy(text: String, sensitive: Boolean)` → `ClipData.newPlainText("ClipVault", text)`; if sensitive && API ≥ 33 set `description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }`. Callers then call `repository.save(text, null)` to move it to top. Constant `ClipboardWriter.LABEL = "ClipVault"`.

## 5. Auth state machine

```kotlin
sealed interface AuthState { data object Locked: AuthState; data object Authenticating: AuthState
  data class Unlocked(val expiresAtElapsed: Long): AuthState }
@Singleton class AuthManager @Inject constructor(private val clock: Clock, @ApplicationScope private val scope: CoroutineScope,
                                                  private val settings: SettingsRepository) {
  val state: StateFlow<AuthState>
  fun isUnlocked(): Boolean
  fun beginAuthentication(): Boolean   // Locked→Authenticating, true; otherwise false (no-op)
  fun onAuthSucceeded()                // →Unlocked(now+timeout), (re)start timer
  fun onAuthFailed()                   // Authenticating→Locked (cancel, error, lockout, activity destroyed)
  fun touch()                          // if Unlocked: extend expiresAt, restart timer
  fun lock()                           // any→Locked, cancel timer
}
```
Transitions: Locked —begin→ Authenticating —success→ Unlocked —(timeout | lock() | screen off)→ Locked; Authenticating —fail/cancel→ Locked; Authenticating guard: auto-Locked after 120 s. Timer = single `Job` in `scope`: `delay(expiresAt − clock.elapsedRealtime())` then `lock()`. Timeout ms = `settings.current().lockTimeoutSec*1000` read at success/touch (cache latest value by collecting settings in init). Process start = Locked (state never persisted).
Touch sources: MainActivity.onUserInteraction(); overlay panel root `Modifier.pointerInput(Unit){ awaitPointerEventScope{ while(true){ awaitPointerEvent(PointerEventPass.Initial); authManager.touch() } } }` and on text change.
BiometricAuthenticator: `fun authenticate(activity: FragmentActivity, onSuccess: () -> Unit, onFailure: (code: Int, msg: CharSequence) -> Unit)`. Authenticators: API ≥ 30 `BIOMETRIC_STRONG or DEVICE_CREDENTIAL`; API 28–29 `BIOMETRIC_WEAK or DEVICE_CREDENTIAL` (STRONG|DC unsupported there); API 26–27 `BIOMETRIC_STRONG or DEVICE_CREDENTIAL`. Never set negative button (illegal with DEVICE_CREDENTIAL). Pre-check `BiometricManager.from(ctx).canAuthenticate(auth)`; if not SUCCESS and `!isDeviceSecure` → onFailure(NO_SECURE_LOCK) with message "Set a screen lock to use ClipVault" (fail closed). `onAuthenticationFailed` (bad finger) is NOT terminal — ignore; only onAuthenticationError/Succeeded are terminal.
Overlay → AuthActivity flow: bubble tap → if `isUnlocked()` show panel; else `if (authManager.beginAuthentication()) context.startActivity(AuthActivity.intent(context))` where intent flags = `NEW_TASK | NO_ANIMATION | EXCLUDE_FROM_RECENTS`. AuthActivity.onCreate: FLAG_SECURE; if `savedInstanceState == null` → `window.decorView.post { authenticator.authenticate(this, ok, fail) }`; ok → `authManager.onAuthSucceeded(); finish()`; fail → `authManager.onAuthFailed(); finish()`. onDestroy: if `isFinishing && state is Authenticating` → onAuthFailed(). Result returns via the shared singleton StateFlow (same process): OverlayService collects `state`, and on transition to Unlocked *with a pending panel request flag* shows the panel; on Locked hides panel. `overridePendingTransition(0,0)` (<34) / `overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE,0,0)` (≥34) on finish.
Main app: ClipVaultRoot shows LockScreen when state != Unlocked (NavHost not composed → no data leaks); LockScreen Unlock button calls beginAuthentication + BiometricAuthenticator directly with MainActivity (auto-trigger once on ON_RESUME when Locked).

## 6. Capture flow

Public API (`@Singleton class CaptureCoordinator`):
```kotlin
enum class CaptureTrigger { SIGNAL, MANUAL, APP_FOCUS, LISTENER }
sealed interface CaptureOutcome { data class Saved(val result: SaveResult): CaptureOutcome; data class Skipped(val reason: String): CaptureOutcome; data object ReadFailed: CaptureOutcome }
suspend fun ingest(clip: ClipData?, sourcePackage: String?, trigger: CaptureTrigger): CaptureOutcome
fun onCopySignal(service: AccessibilityService, signal: CopySignal)   // debounced, launches read
val lastForegroundPackage: StateFlow<String?>; fun setForegroundPackage(pkg: String?)
val failureCount: StateFlow<Int>
```
`ClipboardReader`: `suspend fun read(context: Context, windowType: Int, timeoutMs: Long = 600): ClipData?` (API<29 → direct `ClipboardManager.primaryClip`). `CopySignalDetector`: `data class EventSnapshot(eventType: Int, packageName: String?, className: String?, text: List<String>, contentDescription: String?, fromIndex: Int, toIndex: Int, timeMs: Long)`; `enum class SignalStrength { STRONG, WEAK }; data class CopySignal(strength, packageName: String?)`; `class CopySignalDetector(copyLabels: Set<String>) { fun classify(e: EventSnapshot): CopySignal? }` (stateful only for selection tracking).

Sequence:
1. Service `onServiceConnected`: on API<29 register `OnPrimaryClipChangedListener` → ingest(trigger=LISTENER) directly (no restrictions); on all APIs start OverlayService if `bubbleEnabled && canDrawOverlays` (try/catch `ForegroundServiceStartNotAllowedException`/`IllegalStateException`).
2. `onAccessibilityEvent`: build EventSnapshot (copy fields immediately; never keep the event). TYPE_WINDOW_STATE_CHANGED from non-systemui/non-own/non-IME packages → `setForegroundPackage`.
3. Classify. STRONG: (a) VIEW_CLICKED/LONG_CLICKED where text/contentDescription equals (case-insens.) a label in `copyLabels` = {`context.getString(android.R.string.copy)`, "Copy", "Copy link", "Copy text", "Copy link address"}; (b) WINDOW_STATE_CHANGED from `com.android.systemui` whose className contains "clipboard" (Android 13+ clipboard overlay); (c) TYPE_ANNOUNCEMENT text contains "copied". WEAK (only if `aggressiveDetection`): a non-empty selection (from≠to) collapses within 3 s in same package.
4. Debounce 300 ms (coalesce bursts); WEAK reads rate-limited to 1 per 2 s. Source package = signal pkg unless systemui → `lastForegroundPackage`.
5. Read (API 29+): ClipboardReader adds a 1×1 px view with LayoutParams(type = TYPE_ACCESSIBILITY_OVERLAY from service context, flags = `FLAG_NOT_TOUCH_MODAL | FLAG_LAYOUT_NO_LIMITS | FLAG_ALT_FOCUSABLE_IM`, NOT FLAG_NOT_FOCUSABLE, format TRANSLUCENT, alpha 0). Custom View overrides `onWindowFocusChanged(true)` → read `primaryClip` → resume continuation → remove view in `finally`. On timeout → fallback: start ClipReaderActivity (NEW_TASK|NO_ANIMATION|EXCLUDE_FROM_RECENTS|MULTIPLE_TASK); it reads in `onWindowFocusChanged(true)`, calls `coordinator.ingest(..., SIGNAL)` via Hilt EntryPoint, finishes with no animation. Both fail → `failureCount++`, return ReadFailed (UI shows "tap/long-press bubble to capture").
6. ingest: `clip == null || itemCount == 0` → Skipped; `description.label == ClipboardWriter.LABEL` → Skipped("self"); `text = getItemAt(0).text?.toString()` (null → Skipped("non-text"); never `coerceToText` on URIs). ClipFilter.evaluate(text, isSensitive, sourcePackage, settings, ownPackage) where `isSensitive = description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true` (same key as EXTRA_IS_SENSITIVE; read by string on all APIs since some apps set it pre-33). Rules in order: !captureEnabled, own package, blocklist contains pkg, sensitive, blank, >100k chars → Skipped(reason). Else `repository.save(text, pkg)`.
7. Other triggers: MainActivity `onWindowFocusChanged(true)` → ingest(APP_FOCUS, pkg=null); panel window focus → ingest(MANUAL); bubble long-press → `ClipboardReader.read(ctx, TYPE_APPLICATION_OVERLAY)` → ingest(MANUAL) (fallback C; works without accessibility).

Pitfalls (put in README too): Android 10+ only focused app/IME may read clipboard → focus trick; focusing our window can hide the IME/selection toolbar of the source app (brief flicker). Android 12+ shows "ClipVault pasted from your clipboard" toast on every read — unavoidable, hence strong-signal-only default. Android 13+: system clipboard overlay (good signal); clipboard sensitive flag; **Restricted settings**: sideloaded apps can't enable the accessibility service until App info → ⋮ → "Allow restricted settings" (Android 15 stricter: may need installing via a session-based installer/file manager). Android 14: typed FGS required; `TileService.startActivityAndCollapse(Intent)` throws → use PendingIntent overload (≥34). Android 15: background activity/FGS start from SAW exemption only while an overlay window is visible. Android 16 (API 36): edge-to-edge enforced, predictive back; Advanced Protection Mode may disable non-`isAccessibilityTool` services. OEM battery killers (Xiaomi/Samsung/Oppo) may kill the service → Setup links to battery-optimization settings. Some apps copy via APIs without any a11y-visible UI (e.g. share-sheet "Copy" in another process, keyboards' clipboards) → missed; manual capture covers it.

## 7. Overlay lifecycle

OverlayService (@AndroidEntryPoint, extends `LifecycleService`): onCreate → `OverlayNotification.ensureChannel`; `startForeground(ID, notif, if (API≥34) FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)` via `ServiceCompat.startForeground`; if `!canDrawOverlays` → stopSelf. Adds bubble window; collects `authManager.state` and settings (`bubbleEnabled=false` → stopSelf). Companion `val running = MutableStateFlow(false)` (true in onCreate, false in onDestroy) + `start(ctx)`/`stop(ctx)` helpers. Actions: `ACTION_STOP` (notification). onDestroy removes all windows (`removeViewImmediate` in try/catch), destroys owners.
OverlayLifecycleOwner:
```kotlin
class OverlayLifecycleOwner : LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {
  private val registry = LifecycleRegistry(this); private val ssrc = SavedStateRegistryController.create(this)
  override val lifecycle: Lifecycle get() = registry; override val viewModelStore = ViewModelStore()
  override val savedStateRegistry get() = ssrc.savedStateRegistry
  fun onCreate() { ssrc.performAttach(); ssrc.performRestore(null); registry.handleLifecycleEvent(ON_CREATE) }
  fun onResume() { registry.handleLifecycleEvent(ON_START); registry.handleLifecycleEvent(ON_RESUME) }
  fun onDestroy() { registry.currentState = Lifecycle.State.DESTROYED; viewModelStore.clear() }
  fun attachTo(view: View) { view.setViewTreeLifecycleOwner(this); view.setViewTreeViewModelStoreOwner(this); view.setViewTreeSavedStateRegistryOwner(this) }
}
```
Order per window: create owner → `onCreate()` → build `OverlayRootView(ctx)` (FrameLayout) containing `ComposeView` with `setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnLifecycleDestroyed(owner))` → `owner.attachTo(root)` (root, i.e. the view added to WM) → `windowManager.addView(root, lp)` → `owner.onResume()`. Removal: `removeViewImmediate(root)` → `owner.onDestroy()`. One owner per window (bubble, panel). No `hiltViewModel()` in overlay; use OverlayPanelController (plain class built by service with injected deps, scope = `owner.lifecycleScope`). Wrap content in `ClipVaultTheme`.
Bubble LayoutParams: WRAP_CONTENT, TYPE_APPLICATION_OVERLAY, `FLAG_NOT_FOCUSABLE | FLAG_LAYOUT_NO_LIMITS | FLAG_SECURE`, TRANSLUCENT, gravity TOP|START, x/y from settings. Drag in Compose `detectDragGestures` → update lp.x/y → `updateViewLayout`; on drag end snap to nearest screen edge and persist bubbleX/Y. Tap → open panel (auth flow §5); long-press → manual capture with haptic + small "Saved" badge.
Panel LayoutParams: width = min(360dp, screenWidth−32dp), height = 60% screen, TYPE_APPLICATION_OVERLAY, `FLAG_SECURE | FLAG_NOT_TOUCH_MODAL | FLAG_WATCH_OUTSIDE_TOUCH | FLAG_DIM_BEHIND` (dimAmount 0.3), focusable (search field + reading clipboard on focus), `softInputMode = SOFT_INPUT_ADJUST_RESIZE`, gravity CENTER. OverlayRootView: `ACTION_OUTSIDE` touch → close; `dispatchKeyEvent(KEYCODE_BACK up)` → close. Panel content: search field, list (pinned first) with type icon + masked preview, tap = `ClipboardWriter.copy` + repo.save + close panel; trailing pin toggle; "Open app" button → MainActivity. Close on Locked state.

## 8. UI & navigation

Root: `ClipVaultRoot(authManager)` → if not Unlocked: LockScreen; else `ClipVaultNavHost`. Start destination: "setup" if (!a11yEnabled || !canDrawOverlays) && !setupDismissed, else "history".
- **Setup**: checklist cards with status + action: Accessibility (opens `Settings.ACTION_ACCESSIBILITY_SETTINGS`; restricted-settings instructions), Overlay (`ACTION_MANAGE_OVERLAY_PERMISSION` with package URI), Notifications (runtime request 33+), Screen lock present, Battery optimization (`ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS`), key-reset notice if happened. Re-check on ON_RESUME. "Continue" → history (sets setupDismissed).
- **History** (home): top bar (Settings icon), search field, type FilterChips (All/URL/Email/Phone/OTP/Text), list of `ClipCard` (type icon, preview masked per setting, relative time, source app label, pin indicator); tap = copy + Snackbar; overflow menu: Pin/Unpin, Reveal (per-item, session only), Delete. No share action (avoids exfiltration). Empty state explains setup. Bubble toggle in top bar.
- **Settings**: capture toggle, max items slider (10–500, step 10), expiry (Off/1/6/24/72/168 h), lock timeout (15/30/60/120/300 s), mask previews, aggressive detection, bubble enabled, Blocklist →, Clear unpinned, Clear all (AlertDialog confirm), version.
- **Blocklist**: installed launcher apps (PackageManager `queryIntentActivities` MAIN/LAUNCHER) with search + checkboxes; blocked first.
Dialogs/sheets keep default `SecureFlagPolicy.Inherit` (never Off). MainActivity also `setRecentsScreenshotEnabled(false)` on 33+.

## 9. Task file ownership (no file in two tasks)

- **T2 scaffold**: settings.gradle.kts, build.gradle.kts, gradle.properties, gradle/libs.versions.toml, gradle/wrapper/gradle-wrapper.properties, .gitignore, app/build.gradle.kts, app/proguard-rules.pro, AndroidManifest.xml, ClipVaultApp.kt, di/AppModule.kt, domain/Clock.kt, util/PermissionChecks.kt, res/values/strings.xml (app_name, a11y_description, tile_label), res/values/themes.xml, res/xml/data_extraction_rules.xml, res/xml/backup_rules.xml.
- **T3 data**: di/DataModule.kt, domain/Clip.kt, domain/ClipType.kt, domain/ClipTypeDetector.kt, domain/ContentHasher.kt, domain/Masking.kt, data/** (db/*, security/*, settings/*, repo/*, clipboard/*).
- **T5 auth**: auth/** (AuthState, AuthManager, BiometricAuthenticator, AuthActivity, ScreenOffLocker), res/values/strings_auth.xml.
- **T6 UI+theme**: MainActivity.kt, ui/** (ClipVaultRoot, theme/*, navigation/*, lock/*, history/*, settings/*, blocklist/*, setup/*), res/values/strings_ui.xml.
- **T4 capture**: capture/** (service, CopySignalDetector, ClipboardReader, ClipReaderActivity, ClipFilter, CaptureCoordinator), res/values/strings_capture.xml.
- **T7 overlay**: overlay/**, res/values/strings_overlay.xml.
- **T8 tile/resources**: tile/ClipVaultTileService.kt, res/xml/accessibility_service_config.xml, res/drawable/*, res/mipmap-anydpi-v26/*, res/values/colors.xml, res/values/strings_tile.xml.
- **T9 tests**: app/src/test/**, app/src/androidTest/** (test deps already in T2's catalog/build file; T9 requests changes via report, does not edit them).
- **T10 docs**: README.md only.
Cross-task calls allowed only via signatures in §4–§7. Tile behavior (T8): `onStartListening` → `qsTile.state = if (OverlayService.running.value) STATE_ACTIVE else STATE_INACTIVE`; `onClick` → toggle: stop, or `try { OverlayService.start(this) } catch (e: Exception) { open MainActivity via startActivityAndCollapse(PendingIntent) (≥34) / Intent (<34) }`; if `!canDrawOverlays` open MainActivity. Also flips `bubbleEnabled` via SettingsRepository (Hilt-injected).

## 10. Test plan & risks

JVM (T9, JUnit4 + coroutines-test + Turbine, fakes not mocks): ClipTypeDetectorTest (each type, multi-line, edge OTP "123 456", 3/9 digits = TEXT); ContentHasherTest (known SHA-256 vector of "abc"); MaskingTest; ClipFilterTest (each skip reason, order); CopySignalDetectorTest (copy click, systemui clipboard window, announcement, weak selection only when enabled); AuthManagerTest (FakeClock + StandardTestDispatcher scope + FakeSettingsRepository: begin/succeed/fail, double begin false, touch extends, timeout locks after advanceTimeBy, lock cancels timer, Authenticating guard). Pruning/dedup SQL is tested instrumented (below), not with a fake DAO.
Instrumented (androidTest): ClipDaoTest with `Room.inMemoryDatabaseBuilder` (plain SQLite): dedup moves to top, cap trims oldest unpinned, pinned exempt, expiry cutoff, LIKE escaping; DbKeyManagerTest (round-trip, same passphrase twice); SqlCipherOpenTest (DB opens with key, file header is not "SQLite format 3").
Manual matrix: API 26, 29, 33, 34, 36 emulators/devices — enable a11y (restricted settings), copy in Chrome/Messages/Keep, verify capture + toast, sensitive (password manager) skipped, blocklisted app skipped, bubble auth with fingerprint and PIN fallback, timeout relock, screenshot blocked, QS tile toggle, reboot (a11y restarts bubble).

Known risks: (1) **Not compiled in sandbox** — expect minor API/import fixes; versions in §2 must be verified (`./gradlew dependencyUpdates` or Android Studio). (2) Gradle wrapper jar absent — run `gradle wrapper --gradle-version 8.13` or open in Android Studio. (3) Focus trick is undocumented behavior; may break on future Android/OEM builds; the read toast on 12+ is user-visible each capture. (4) Copy-signal heuristics miss some apps and are English/localized-label dependent. (5) DB key not auth-bound (needed for background capture) → protects against offline extraction/backup, not against a rooted live device. (6) FGS start from a11y service/tile may be refused on 15+ when no overlay is visible → fallback opens the app. (7) Material 3 Expressive APIs intentionally avoided (experimental). (8) Accessibility-based capture would violate Play policy — acceptable only because this is personal sideload.
