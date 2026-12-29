<div align="center">

<img src="docs/images/hero-banner.png" alt="Klavia: 100% offline Material 3 Expressive Android keyboard" width="100%" />

<br />

# Klavia

An open-source, 100% offline Android keyboard built with Jetpack Compose and Material 3 Expressive.

[![Release](https://img.shields.io/github/v/release/emeraldstar1337/klavia?style=flat-square&color=4C662B)](https://github.com/emeraldstar1337/klavia/releases/latest)
[![CI](https://img.shields.io/github/actions/workflow/status/emeraldstar1337/klavia/ci.yml?style=flat-square&label=CI)](https://github.com/emeraldstar1337/klavia/actions/workflows/ci.yml)
[![License](https://img.shields.io/badge/License-Apache--2.0-386663?style=flat-square)](LICENSE)
[![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-1F4E4B?style=flat-square)](app/build.gradle.kts)
[![Network Permissions](https://img.shields.io/badge/INTERNET%20permission-None-2E7D5B?style=flat-square)](app/src/main/AndroidManifest.xml)

[Download APK (v1.0.6)](https://github.com/emeraldstar1337/klavia/releases/latest) · [Changelog](CHANGELOG.md) · [Contributing](CONTRIBUTING.md) · [Third-party licenses](THIRD_PARTY_LICENSES.md)

</div>

---

## Screenshots

<p align="center">
  <img src="docs/images/showcase-themes.png" alt="Klavia Sage Light T9, AMOLED Black Inline Math, and Auto Incognito with Bitwarden Autofill" width="100%" />
</p>

<p align="center">
  <img src="docs/images/showcase-features.png" alt="Klavia Android 17 Noto 3D Emoji panel, One-Handed mode with clipboard paste chip, and Custom Theme Editor" width="100%" />
</p>

## Privacy guarantees

Klavia does not declare `android.permission.INTERNET`, `ACCESS_NETWORK_STATE`, or `ACCESS_WIFI_STATE`. GitHub Actions runs `aapt2 dump permissions` on the compiled APK during every pull request and fails the build if a network permission appears.

Password fields and sign-in fields switch the keyboard into Incognito mode automatically, turning on the hat-and-glasses `SoftBurst` badge and blocking clipboard history capture. Sensitive clipboard entries marked with `EXTRA_IS_SENSITIVE` on Android 13 or later appear masked as `••••••••` in the suggestion bar for 60 seconds and never write to disk. Direct Boot support (`directBootAware="true"`) stores keyboard settings in device-encrypted storage while isolating personal clipboard history behind user unlock.

## Features

| Area | What ships in Klavia 1.0.6 |
| --- | --- |
| Design and themes | Material 3 Expressive (`material3:1.5.0`) with `MotionScheme.expressive()` springs, Google Sans typography, Dynamic Color on Android 12+, four built-in palettes (Sage, Terracotta, Violet, Ocean), custom accent color editor (swatches and Hue slider), pure `#000000` AMOLED dark mode, three key corner styles (28 dp capsules, 16 dp rounded, 10 dp compact), and a Material You monochrome launcher icon. |
| Typing and prediction | Pure-Kotlin spatial T9 engine with 226,657 Russian words, 160,083 English words, and 40,000+ CSR-indexed bigrams per language; flat-array WordTrie Spatial Beam Search (supporting 1–2 adjacent proximity slips, omissions, insertions, and transpositions), physical 2D touch-coordinate scoring, missed-space splitting (`приветкак` -> `привет как`, `howare` -> `how are`), strict valid-word / Russian inflection / asymmetric `е`↔`ё` protection, privacy-isolated on-device personal dictionary & rejection memory, and Key-to-Path Monotonic Viterbi glide typing across 120,000 deduplicated skeletons. |
| Suggestion bar tools | Inline math evaluation for expressions like `50*50`, `200-15%`, and `(12+8)*3`; 1-tap clipboard paste chip for freshly copied text; Android 11+ inline autofill for Bitwarden, KeePassDX, Google Password Manager, and SMS OTP; independent toggles for primary suggestion expansion, highlight state, and custom highlight color. |
| Layouts and languages | Built-in Russian (ЙЦУКЕН), English (QWERTY), Ukrainian (ЙЦУКЕН), German (QWERTZ), French (AZERTY), and Spanish (QWERTY) layouts; 3x4 numpad and phone grids; contextual email and URI keys; offline local dictionary import via Android Storage Access Framework (`.kdict`, AOSP/HeliBoard `.combined`, and `.txt`). |
| Ergonomics and gestures | Left or right one-handed mode with a side dock to flip sides or expand back to full width; automatic (`>= 600 dp`) and manual split layout with dual spacebars; spacebar horizontal cursor swipe; Backspace swipe to delete whole words; adaptive 1-or-2-row long-press menus with superscripts (`⁰–⁹`), subscripts (`₀–₉`), Unicode fractions (`½`, `⅓`, `¾`, `⅛`), math/logic operators, arrows, Greek letters, currencies, and typography. |
| Emoji and clipboard | All 1,721 official Unicode 18.0 emojis rendered in Google's Android 17 Noto 3D style on Android 8+ from a memory-mapped WebP asset pack (`noto3d.kemo`); two-tab emoji picker (Recents and All); local clipboard history with pinning and retention controls. |

## Installation

1. Download `Klavia-1.0.6.apk` from the [latest GitHub release](https://github.com/emeraldstar1337/klavia/releases/latest) and install it on Android 8.0 (API 26) or newer.
2. Open **Klavia** from your app drawer.
3. Tap the system input settings button and turn on **Klavia**.
4. Switch your active keyboard to **Klavia** using the input method picker.

To display Bitwarden passwords directly in the top bar, open Bitwarden, go to **Settings > Autofill**, and turn on **Display autofill suggestions > Inline**.

## Architecture

No Android NDK is required; the entire prediction engine, binary dictionary reader, and swipe decoder run in Kotlin.

| Module | Responsibility |
| --- | --- |
| `:core-model` | Keyboard layouts (RU, EN, UK, DE, FR, ES, numpad, phone, split), settings data models, inline math evaluator, and `InputPolicyResolver`. |
| `:dict-compiler` | Deterministic `.kdict` binary compiler and vendored open-source RU/EN text corpora. |
| `:engine` | Zero-allocation CSR `.kdict` reader, 2D spatial T9 engine, and SHARK² glide decoder. |
| `:app` | `KlaviaInputMethodService`, Jetpack Compose M3 Expressive UI, memory-mapped Android 17 Noto 3D Emoji pack, offline SAF dictionary importer, Direct Boot storage, inline autofill bridge, and `SettingsActivity`. |

## Build from source

Prerequisites: JDK 17 and Android SDK (compileSdk 37, build-tools 36.0.0 or newer).

```bash
git clone https://github.com/emeraldstar1337/klavia.git
cd klavia

# Run unit tests, Android Lint, and build a minified release APK
./gradlew test lintDebug assembleRelease

# Install to a connected device
adb install -r app/build/outputs/apk/release/app-release.apk
```

### Release signing

Without signing credentials, `assembleRelease` falls back to the local debug keystore for development builds. For signed public releases, create an untracked `keystore.properties` file in the repository root:

```properties
storeFile=/path/to/klavia-release.jks
storePassword=your-store-password
keyAlias=klavia
keyPassword=your-key-password
```

You can pass the same four values through environment variables instead: `KLAVIA_KEYSTORE_PATH`, `KLAVIA_KEYSTORE_PASSWORD`, `KLAVIA_KEY_ALIAS`, and `KLAVIA_KEY_PASSWORD`.

## Acknowledgments and licenses

Klavia is licensed under the [Apache License 2.0](LICENSE). See [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md) for full attribution of AOSP LatinIME (Apache-2.0), Leipzig Corpora Collection and Helium314 `aosp-dictionaries` (CC BY 4.0), SymSpell (MIT), Google Sans (OFL-1.1), and Google Noto 3D Emoji (OFL-1.1 and Apache-2.0).
