# Klavia

Open-source, 100% offline Android keyboard (IME) built with **Jetpack Compose** and **Material 3 Expressive** (Direction B — *"Soft Capsules"*).

- **Zero network access:** `android.permission.INTERNET` is absent from the manifest.
- **Material 3 Expressive (`material3:1.5.0`):** `MaterialExpressiveTheme`, `MotionScheme.expressive()` spring physics (`fast.spatial`, `default.spatial`, `fast.effects`, `default.effects`), shape morphing on press and toggles, emphasized typography, Dynamic Color (Android 12+) + 4 tonal palettes (Sage, Terracotta, Violet, Ocean), and a `MaterialShapes.SoftBurst` Incognito hero emblem.
- **Offline T9 & SHARK² Glide Typing:** 65,000 Russian + 55,000 English words and bigrams reproducibly compiled from Apache-2.0 AOSP LatinIME corpora (`:dict-compiler`) into compact `.kdict` assets; proximity-weighted autocorrect with `е/ё` handling, local user learning, offensive-word filtering, and continuous swipe decoding.
- **Daily-driver features:** RU (ЙЦУКЕН) & EN (QWERTY), 3×4 Numpad & Phone grids, contextual Email/URI keys, spacebar cursor swipe, Backspace word-delete swipe with 1-tap restore, Emoji picker, Clipboard history with pinning, Android 11+ Inline Autofill (Bitwarden/KeePassDX/SMS OTP), Incognito read+write isolation, and Direct Boot (`directBootAware="true"`).

## Modules
- `:core-model` — layouts, settings, and 3-state `InputPolicyResolver`
- `:dict-compiler` — deterministic `.kdict` binary compiler + vendored Apache-2.0 text corpora
- `:engine` — pure-Kotlin `.kdict` reader, proximity T9 suggestion engine, and SHARK² glide decoder
- `:app` — `KlaviaInputMethodService`, M3E Compose UI, Direct Boot storage, Inline Autofill, and `SettingsActivity`

## Build & Install
```bash
./gradlew test lintDebug assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## License
Apache License 2.0 — see [LICENSE](LICENSE) and [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md).
