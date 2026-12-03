# Klavia

Open-source, 100% offline Android keyboard (IME) built with **Jetpack Compose** and **Material 3 Expressive** (Direction B — *"Soft Capsules"*).

- **Zero network access:** `android.permission.INTERNET` is absent from the manifest and verified in CI on every build.
- **Material 3 Expressive (`material3:1.5.0`):** `MaterialExpressiveTheme`, `MotionScheme.expressive()` spring physics, shape morphing on press/toggles, Google Sans Bold typography, Dynamic Color (Android 12+), 4 tonal palettes (Sage, Terracotta, Violet, Ocean), **Custom Accent Theme Editor** (any color via swatches or Hue slider), **AMOLED Pure Black** dark mode, configurable **key corner shapes** (*Capsules 28dp* / *Rounded 16dp* / *Compact 10dp*), and a `MaterialShapes.SoftBurst` Incognito hat-and-glasses badge.
- **Configurable Suggestion Strip:** Independent controls to toggle primary suggestion expansion vs. 3 balanced slots, toggle primary highlight color, and customize the exact highlight accent with live preview and automatic contrast text.
- **One-Handed & Wide-Screen Split Layouts:** Left/Right one-handed mode with instant side-dock Flip/Expand controls and 1-tap Master Menu toggle, plus automatic or forced split keyboard layout with dual spacebars for tablets and foldables (`>= 600dp`).
- **6 Built-In Layouts & Offline Dictionary Import:** Russian (`ЙЦУКЕН`), English (`QWERTY`), Ukrainian (`ЙЦУКЕН`), German (`QWERTZ`), French (`AZERTY`), and Spanish (`QWERTY`), plus 100% offline local dictionary import via Android Storage Access Framework (`.kdict`, AOSP/HeliBoard `.combined`, and plain `.txt` wordlists).
- **Offline Spatial T9 & SHARK² Glide Typing:** 75,000 Russian + 60,000 English words and 40,000+ CSR-indexed bigrams per language; AOSP LatinIME-inspired 2D touch-coordinate `(x, y)` proximity scoring, bigram context seeding, missed-space splitting (`приветкак` → `привет как`, `howare` → `how are`), slang/abbreviation/laughter protection, session-only reject memory, and SHARK² continuous swipe decoding.
- **Inline Math Suggestions:** Typing expressions like `50*50`, `50/50`, `(12+8)*3`, `200-15%` surfaces exact results (`2500`, `= 2500`) right in the suggestion bar.
- **Android 17 Noto 3D Emoji for All Android Versions:** All 1,721 official Unicode 18.0 emojis packed into a memory-mapped WebP asset (`noto3d.kemo`) rendered in Google's Android 17 3D style on API 26+, with 2 tabs (*Recents* + *All*) and smooth fixed-height GPU panel transitions.
- **Daily-driver features:** 3×4 Numpad & Phone grids, contextual Email/URI keys, spacebar cursor swipe, Backspace word-delete swipe, Clipboard history with pinning, Android 11+ Inline Autofill (Bitwarden/KeePassDX/SMS OTP), automatic Incognito mode for login & password fields, and Direct Boot (`directBootAware="true"`).

## Modules
- `:core-model` — layouts (RU/EN/UK/DE/FR/ES + split mode), settings, inline math evaluator, and `InputPolicyResolver`
- `:dict-compiler` — deterministic `.kdict` binary compiler + vendored open corpora
- `:engine` — pure-Kotlin CSR `.kdict` reader, 2D spatial T9 engine, and SHARK² glide decoder
- `:app` — `KlaviaInputMethodService`, M3E Compose UI, Android 17 Noto 3D Emoji pack, offline SAF dictionary importer, Direct Boot storage, Inline Autofill, and `SettingsActivity`

## Build & Install

No Android NDK is required — the entire engine is pure Kotlin.

```bash
./gradlew test lintDebug assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```

### Release Signing (Optional)

By default, `assembleRelease` falls back to the local debug keystore for convenient development builds. For signed public releases, either create an untracked `keystore.properties` in the repository root:

```properties
storeFile=/path/to/klavia-release.jks
storePassword=your-store-password
keyAlias=klavia
keyPassword=your-key-password
```

or pass the equivalent environment variables (`KLAVIA_KEYSTORE_PATH`, `KLAVIA_KEYSTORE_PASSWORD`, `KLAVIA_KEY_ALIAS`, `KLAVIA_KEY_PASSWORD`).

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md) and [CHANGELOG.md](CHANGELOG.md).

## Acknowledgments & Licenses

Klavia is licensed under the **Apache License 2.0** — see [LICENSE](LICENSE) and [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md) for full attribution of **AOSP LatinIME** (Apache-2.0), **Leipzig Corpora Collection / Helium314 `aosp-dictionaries`** (CC BY 4.0), **SymSpell** (MIT), **Google Sans** (OFL-1.1), and **Google Noto 3D Emoji** (OFL-1.1 / Apache-2.0).
