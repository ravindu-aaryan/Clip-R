T2 scaffold: build setup notes

The Gradle wrapper jar and gradlew/gradlew.bat scripts were not generated because
this environment has no network access. The wrapper properties point at Gradle 8.13.

To finish the setup, do one of the following:
  - Open the project folder in Android Studio (it creates the wrapper), or
  - Run `gradle wrapper --gradle-version 8.13` from the project root with a local Gradle install.

Nothing in this scaffold has been compiled yet. Versions in gradle/libs.versions.toml
come from SPEC.md section 2 and should be checked against the latest releases before
the first build.

Files in this scaffold reference classes and resources owned by other tasks
(for example ClipCaptureAccessibilityService, OverlayService, ClipVaultTileService,
PruneScheduler, ScreenOffLocker, @mipmap/ic_launcher, @drawable/ic_tile,
@xml/accessibility_service_config). The build will fail until those tasks are merged.
