# NexScope

A root memory editor for arm64 Android, with a floating in-game panel.

- Package: `dev.rhineix.nexscope`
- minSdk 26 · targetSdk 36 · arm64-v8a only
- Requires root (the native helper runs via `su`) and the
  "display over other apps" permission for the floating panel.

## Features

- Process picker and attach over root
- Exact, unknown, group, AoB and text search
  (i8/i16/i32/i64/f32/f64, XOR and fuzzy options), parallel scan with
  cancel; partial results stay usable
- Refine by changed / unchanged / increased / decreased / exact
- Live result values, write with undo, freeze, batch write/freeze all
  results, pointer scan and multi-level pointer chains (depth 2-4,
  module-backed chains saved and re-resolved after restart), go to
  address, hex view around an address
- Saved entries with labels and module+offset references that re-resolve
  after the game restarts, JSON export/share/import
- Floating bubble + panel (Search / Saved / Script / Quick), theme and
  size options, bubble position remembered
- Script console with named saved scripts, per-game search sessions,
  auto-reattach when the game returns, settings export/import

## Architecture

Kotlin + Jetpack Compose UI, plus an original C++ root helper
(`helper/nexscope_helper.cpp`) bundled as an asset and run from
`/data/local/tmp`. Memory access uses `process_vm_readv/writev`
with a `/proc/<pid>/mem` fallback; regions come from `/proc/<pid>/maps`.

## Build

Requirements: JDK 17, Android SDK platform 37, build-tools 37.0.0,
NDK 28.2.13676358.

```sh
./gradlew assembleRelease
```

The APK lands in `app/build/outputs/apk/release/`. Without a local
`private/` signing keystore (git-ignored) the release APK is unsigned;
CI signs it when the repository signing secrets are configured.

Pushing a version tag (`vX.Y.Z`) builds the APK in GitHub Actions and
publishes it as a GitHub Release.
