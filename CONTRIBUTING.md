# Contributing to Klavia

Thank you for your interest in contributing to **Klavia**!

## Core Principles

1. **100% Offline & Private:** Klavia must **never** request `android.permission.INTERNET` or any network permission. CI checks the compiled APK permissions on every pull request and fails if a network permission appears.
2. **No NDK Required:** All dictionary lookup, spatial T9 scoring, and SHARK² glide decoding live in pure Kotlin (`:engine`) so anyone with JDK 17 + Android SDK can build and test quickly.
3. **Open-Source Attribution:** Any borrowed algorithms, dictionaries, fonts, or artwork must be Apache-2.0 compatible and recorded in [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md).

## Development Setup

- **JDK:** 17
- **Android SDK:** Compile SDK 37, Build Tools 36.0.0+
- **No external services or API keys needed.**

### Useful Gradle Commands

```bash
# Run all JVM unit tests across :core-model, :dict-compiler, :engine, and :app
./gradlew test --console=plain

# Run Android Lint
./gradlew lintDebug --console=plain

# Compile dictionaries and build a minified release APK
./gradlew assembleRelease --console=plain
```

### Offline Dictionaries

Built-in corpora live under `dict-compiler/corpora/` and are compiled deterministically into `.kdict` binary assets during builds by the `compileDictionaries` Gradle task. Users can also import `.kdict`, AOSP/HeliBoard `.combined`, or plain `.txt` frequency lists directly on-device via Settings without rebuilding the app.

### Release Signing

Never commit keystores or `keystore.properties` (both are gitignored). For local signed release testing, create `keystore.properties` in the project root with `storeFile`, `storePassword`, `keyAlias`, and `keyPassword`, or export `KLAVIA_KEYSTORE_PATH`, `KLAVIA_KEYSTORE_PASSWORD`, `KLAVIA_KEY_ALIAS`, and `KLAVIA_KEY_PASSWORD`.

## Pull Request Checklist

- All unit tests pass (`./gradlew test`).
- Android Lint passes with 0 errors (`./gradlew lintDebug`).
- New features or bug fixes include targeted unit tests.
- `aapt2 dump permissions` confirms zero network permissions.
