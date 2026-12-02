# Third-Party Licenses & Data Provenance

## Built-in Language Corpora (`dict-compiler/corpora/`)
- **Android Open Source Project (AOSP) LatinIME Dictionaries** (`ru_wordlist.combined.gz`, `en_US_wordlist.combined.gz`)
  - Source: `https://android.googlesource.com/platform/packages/inputmethods/LatinIME/+/refs/heads/main/dictionaries/`
  - License: Apache License 2.0
  - Usage: Normalized and pruned into plain-text UTF-8 corpora (`ru_corpus.txt`, `en_corpus.txt`) and compiled reproducibly at build time by `:dict-compiler` into binary `.kdict` assets.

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
