# Third-Party Licenses & Data Provenance

## Built-in Language Corpora (`dict-compiler/corpora/`)
- **Android Open Source Project (AOSP) LatinIME Dictionaries** (`ru_wordlist.combined.gz`, `en_US_wordlist.combined.gz`)
  - Source: `https://android.googlesource.com/platform/packages/inputmethods/LatinIME/+/refs/heads/main/dictionaries/`
  - License: Apache License 2.0
  - Usage: Normalized and pruned into plain-text UTF-8 corpora (`ru_corpus.txt`, `en_corpus.txt`) and compiled reproducibly at build time by `:dict-compiler` into binary `.kdict` assets.

## Fonts
- **Google Sans** (`app/src/main/res/font/google_sans.ttf`)
  - Source: `https://github.com/google/fonts/tree/main/ofl/googlesans`
  - License: SIL Open Font License 1.1 (OFL-1.1)
  - Usage: Subsetted for Latin, Cyrillic, Currency, Punctuation, and Math glyphs.

## Libraries
- **AndroidX / Jetpack Compose / Material 3 / Room / DataStore / Autofill** — Apache License 2.0
- **Kotlin Standard Library & Coroutines** — Apache License 2.0
- **Unicode Emoji Dataset** — Unicode License v3 (bundled offline category subset)
