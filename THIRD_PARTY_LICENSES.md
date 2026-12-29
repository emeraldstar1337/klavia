# Third-Party Licenses & Data Provenance

## T9 / Prediction Engine Architecture & Attribution
- **Android Open Source Project (AOSP) LatinIME**
  - Source: `https://android.googlesource.com/platform/packages/inputmethods/LatinIME/`
  - License: Apache License 2.0
  - Usage: Klavia's pure-Kotlin `:engine` adapts spatial 2D touch-coordinate proximity weighting (`ProximityInfo`-inspired), missed-space word splitting, and base RU/EN dictionaries from AOSP LatinIME.
- **SymSpell (`wolfgarbe/SymSpell`)**
  - Source: `https://github.com/wolfgarbe/SymSpell`
  - License: MIT License
  - Usage: SymSpell delete-1 candidate retrieval technique and English bigram frequency data (`frequency_bigramdictionary_en_243_342.txt`).

## Built-in Language Corpora (`dict-compiler/corpora/`)
- **Android Open Source Project (AOSP) LatinIME Dictionaries** (`ru_wordlist.combined.gz`, `en_US_wordlist.combined.gz`)
  - Source: `https://android.googlesource.com/platform/packages/inputmethods/LatinIME/+/refs/heads/main/dictionaries/`
  - License: Apache License 2.0
- **Leipzig Corpora Collection / Helium314 `aosp-dictionaries`** (`main_ru__experimental.combined`, `main_en_US__experimental.combined`)
  - Source: `https://codeberg.org/Helium314/aosp-dictionaries` (derived from `https://wortschatz.uni-leipzig.de/en/download/`)
  - License: Creative Commons Attribution 4.0 International (CC BY 4.0)
  - Usage: Expanded RU/EN vocabulary and 40,000+ next-word bigram pairs compiled into flat CSR binary `.kdict` assets at build time.
- **SymSpell English Bigrams** (`frequency_bigramdictionary_en_243_342.txt`)
  - Source: `https://github.com/wolfgarbe/SymSpell`
  - License: MIT License
- **FrequencyWords (`hermitdave/FrequencyWords` OpenSubtitles 2018 RU/EN)**
  - Source: `https://github.com/hermitdave/FrequencyWords`
  - License: MIT License
  - Usage: Conversational frequency recalibration for spoken RU/EN words so everyday chat vocabulary ranks ahead of formal encyclopedic terms.
- **eyo-kernel (`e2yo/eyo-kernel`)**
  - Source: `https://github.com/e2yo/eyo-kernel`
  - License: MIT License
  - Usage: Safe vs. ambiguous Russian `е`/`ё` wordform classification (`safe.txt` / `not_safe.txt`) during corpus compilation.

## Fonts & Emoji Artwork
- **Google Sans** (`app/src/main/res/font/google_sans.ttf`)
  - Source: `https://github.com/google/fonts/tree/main/ofl/googlesans`
  - License: SIL Open Font License 1.1 (OFL-1.1)
  - Usage: Subsetted for Latin, Cyrillic, Currency, Punctuation, and Math glyphs.
- **Google Noto 3D Emoji (Android 17 / Unicode 18.0)** (`app/src/main/assets/emojis/noto3d.kemo`)
  - Source: `https://github.com/googlefonts/noto-emoji` (`3D/fonts/Noto-3D-watch.ttf`) & `https://github.com/googlefonts/emoji-metadata` (`emoji_18_0_ordering.json`)
  - License: SIL Open Font License 1.1 (OFL-1.1) for font artwork; Apache License 2.0 for emoji ordering metadata.
  - Usage: 1,721 official Unicode 18.0 emojis compiled into a memory-mapped WebP asset pack for consistent Android 17 3D rendering on API 26+.

## Libraries
- **AndroidX / Jetpack Compose / Material 3 / Room / DataStore / Autofill** — Apache License 2.0
- **Kotlin Standard Library & Coroutines** — Apache License 2.0
