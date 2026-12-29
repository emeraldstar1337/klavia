# Changelog

All notable changes to **Klavia** are documented in this file.

## [1.0.6] - 2026-12-29

### Improved
- **Next-Gen Offline T9 Engine & Valid-Word Protection:**
  - Expanded built-in Russian dictionary from 75,000 to **226,657** morphological & conversational wordforms (AOSP LatinIME Apache-2.0 + OpenSubtitles conversational recalibration + modern Russian vocabulary) and English from 60,000 to **160,083** wordforms, eliminating false autocorrects on everyday Russian words and inflections (`рисуешь`, `жестами`, `клаве`, `скинул`, `залил`, `понимаю`, `позвоню`, `попробую`, `думаешь`, `пойдём`).
  - Replaced the 36k-capped `delete1Index` HashMap with a compact zero-object flat-array **WordTrie** + AOSP-style Spatial Beam Search across **100%** of the dictionary, supporting 1–2 adjacent proximity slips (`приынт → привет`), omissions, insertions, and transpositions in `< 3 ms`.
  - Added layered valid-word protection: exact-match hard lock (verbatim stays in slot #0), asymmetric Russian `е`/`ё` traversal (explicit `ё` is never downgraded to `е`, minimal pairs like `все`/`всё` and `берет`/`берёт` are never hijacked), far-key substitution blocker, Russian inflection-ending shield, and mid-sentence proper-noun guard.
  - Added privacy-respecting on-device personal dictionary & persistent rejection memory in Credential-Encrypted Room (AOSP quarantine for 1-off words, instant trust on Backspace revert or verbatim tap, strict Direct Boot & Incognito/Password isolation, plus a one-tap "Очистить личный словарь" button in Settings).
- **Next-Gen Key-to-Path Monotonic Viterbi Gesture/Glide Typing:**
  - Replaced rigid fixed-index `N = 24` SHARK² point matching with a zero-allocation **Key-to-Path Monotonic Viterbi (`K_k / E_k`)** decoder operating in true isotropic physical 2D keyboard coordinates (fixing the 13.4× vertical aspect-ratio distortion that previously missed vertical neighbors on dense 11-column Russian ЙЦУКЕН layouts).
  - Expanded glide vocabulary from 15,000 to **120,000** deduplicated skeletons, added landing-drift & lift-off hook trimming, continuous soft turning-angle + deceleration intent scoring `I(p_t)` (separating intentional corners from pass-through keys), soft endpoint slack, and dedicated short-word chord geometry.
  - Upgraded `KeyboardTouchOverlay` to use live measured key bounds, 120Hz/240Hz `change.historical` touch samples + timestamps, AOSP time-decaying physical-dp tap-vs-glide gating, multi-touch rollover lock, and `ACTION_UP` short-swipe tap rescue.

## [1.0.5] - 2026-12-17

### Fixed
- **Large clipboard text no longer truncates at 4,000 chars:** Raised the quick-paste suggestion chip cap from 4,000 to 500,000 chars and SQLite clipboard history per-item cap to 200,000 chars (safely below Android's 2 MB `CursorWindow` limit), added multi-item `ClipData` text assembly, chunked large pastes in surrogate-pair-safe 16,384-char batches inside `beginBatchEdit`/`endBatchEdit` (preventing Binder `TransactionTooLargeException`), and bounded clipboard previews to 180–240 chars so huge clips never stall UI frames while still pasting the entire text on tap.
- **No more swallowed Spacebar or Numpad digits during fast two-thumb typing:** Added `KeyVisualRole.SPACE` and `KeyVisualRole.NUMPAD_DIGIT` to multi-touch rollover commit handling in `KeyboardTouchOverlay` and cancelled pending long-press timers if a finger drifts far off a non-letter key.
- **Complete 1-tap Backspace deletion of complex emojis:** Upgraded `lastGraphemeLength` and expanded lookback from 8 to 24 UTF-16 code units so ZWJ families (`👨‍👩‍👧‍👦`), regional flag pairs (`🇷🇺` next to `🇺🇸`), keycaps (`1️⃣`), rainbow/tag flags (`🏳️‍🌈`, `🏴󠁧󠁢󠁥󠁮󠁧󠁿`), skin tones, and combining marks delete cleanly in one tap without leaving broken fragments.
- **Auto-capitalization restores cleanly after backspacing to start of sentence:** Recomputed `ShiftState` when backspacing the last character of a composing word, undoing a glided word, or deleting words via Backspace swipe.

## [1.0.4] - 2026-12-07

### Fixed
- **Enter / Search / Go button in browser & search bars:** Fixed `ImeActionType.GO` mistakenly sending `IME_ACTION_NEXT` instead of `EditorInfo.IME_ACTION_GO` (breaking Chrome, Firefox, Yandex, and Edge address/search bars), honored custom `EditorInfo.actionId`, added virtual `KEYCODE_ENTER` fallback when `SEARCH`/`GO`/`SEND` returns `false`, and upgraded all soft key events (`ENTER`, `DEL`, `DPAD_LEFT`/`RIGHT`) to use proper `SystemClock.uptimeMillis()`, `KeyCharacterMap.VIRTUAL_KEYBOARD`, and `FLAG_SOFT_KEYBOARD | FLAG_KEEP_TOUCH_MODE`.
- **Auto-cap & suggestion cleanup on Enter newline, Clipboard paste & Emoji:** Pressing Enter in multiline editors now re-triggers auto-capitalization for the new line; pasting text or tapping an emoji clears stale suggestions and updates Shift state; attached-stem suggestion taps verify text before cursor before deleting.
- **No false-positive inline math on dates & phone numbers:** Stopped `CalculatorEvaluator` from firing math chips on ISO dates (`2026-12-07`), slashed dates (`07/12/2026`), phone numbers (`8-999-123-45-67`, `+7-916-555-35-35`), and zero-padded codes (`04-05`), while keeping explicit `=` expressions (`100-20-30=`) and decimals (`0.5+0.5`) working.
- **Glide crash fix on dictionary import/replacement:** Invalidated `Shark2GlideDecoder`'s cached template index whenever the underlying `StaticDictionary` instance changes (preventing `ArrayIndexOutOfBoundsException` when switching to a smaller custom dictionary), cleaned up orphan `.kdict.tmp` files on import failure, and reduced dictionary re-sync delay to 2 s.
- **Settings color slider & UI polish:** Stopped `CustomColorPickerBlock`'s hue slider from writing DataStore 60 times/sec mid-drag (now persists cleanly in `onValueChangeFinished`), exempted `IME_ACTION_GO` and search-hint bars from login/Incognito misclassification, and hid the Clipboard panel's "Очистить" button in Incognito mode.

## [1.0.3] - 2026-12-06

### Fixed
- **Settings surviving phone reboots (Direct Boot DE storage):** Replaced the `preferencesDataStore` delegate (which unwrapped `DeviceProtectedStorageContext` back to Credential-Encrypted storage and reset AMOLED / Auto-Capitalize after reboots) with a process-wide `PreferenceDataStoreFactory` stored directly in Device-Encrypted storage, with automatic one-time migration from legacy v1.0.2 settings and immediate Shift reconciliation when Auto-Capitalize loads or toggles.
- **No more keyboard freezes requiring Force Stop:** Fixed stuck touch-pointer state after cancelled gestures, Back edge swipes, or system IME dialogs; disposed superseded `ComposeView` compositions on repeated `onCreateInputView()`; added a Compose Compiler stability config for `:core-model` and `:engine` so keystrokes no longer recompose all 35 keys; eliminated per-focus Room DB churn; and added `onTrimMemory` emoji cache trimming.
- **No more double-capitalized second letters (`ЕСли`):** Resolved letter casing from the authoritative live `ShiftState` inside `KlaviaInputController` and guarded against stale async `onUpdateSelection(0, 0, -1, -1)` events right after typing the first capital letter.
- **Fast hold-to-delete on Backspace:** Replaced the flat 65ms repeat loop (which ran 7 Binder IPCs + full T9 per character) with an accelerating lightweight repeat curve (`42ms` → `24ms` → whole-word deletion at `85ms`) and a single reconciliation pass on finger lift.
- **Full display of long words in suggestions:** Replaced rigid equal-width suggestion slots with an adaptive, horizontally scrollable strip and length-aware typography so long Russian and English words are never truncated to `перез…`.

## [1.0.2] - 2026-12-04

### Fixed
- Removed redundant superscript hints (`¹–⁰`) from digit keys on the Number Row, `?123`, and Numpad while keeping all superscripts, subscripts, and Unicode fractions on long-press.

## [1.0.1] - 2026-12-04

### Added
- **Expanded long-press symbols everywhere:** Holding digits `0–9` (on the Number Row, `?123`, and Numpad) now inserts superscripts (`⁰¹²³⁴⁵⁶⁷⁸⁹`), subscripts (`₀₁₂₃₄₅₆₇₈₉`), Unicode fractions (`½ ⅓ ⅔ ¼ ¾ ⅕ ⅖ ⅗ ⅘ ⅙ ⅚ ⅐ ⅛ ⅜ ⅝ ⅞ ⅑ ⅒`), `∞`, `°`, `∅`, `‰`, `‱`, and `№`.
- **Rich math, logic, arrows, Greek, currency & typography alternates:** Expanded `?123`, `=\<`, and letter/punctuation long-press menus with `± ∓ ≠ ≈ ≡ ≤ ≥ ∛ ∜ ∫ ∑ ∏ ∂ ∇ ∀ ∃ ∈ ∉ ⊂ ⊆`, superscript/subscript operators (`⁺ ₊ ⁻ ₋ ⁼ ₌ ⁽ ₍ ⁾ ₎ ⁿ ₙ`), fraction slash (`⁄`), arrows (`← → ↑ ↓ ↔ ↕ ⇒ ⇔`), Greek letters (`α β γ θ λ μ σ φ ω Ω Σ Π Φ Ψ Δ`), currencies (`₽ $ € £ ₴ ₸ ¥ ₿ ₺ ₩ ₹`), temperatures/geometry (`℃ ℉ ∠ ⊥ ∥ ⌀`), checkmarks/shapes (`✓ ✔ ✗ ✘ ★ ☆ ♥ ♦ ♠ ♣`), and typography (`— – « » „ “ ” … № § ¶ ′ ″`).
- **Adaptive 2-row long-press popup grid:** Keys with 8+ alternates open a compact 2-row floating selector with smooth 2D thumb tracking, edge-aware horizontal direction, and auto-widening cells for multi-character domain shortcuts.

## [1.0.0] - 2026-12-04

First stable public release of **Klavia** — an open-source (Apache-2.0), 100% offline Material 3 Expressive Android keyboard.

### Highlights
- **Zero network permissions:** `android.permission.INTERNET` is absent from the manifest and verified in CI on every build.
- **Bitwarden & Android 11+ Inline Autofill polish:** Supplies 6 explicit presentation specs so password managers return both matching logins and the vault picker button, pins `isPinned` vault chips in a dedicated fixed slot, bounds chip widths cleanly to the center strip (preventing flat edge clipping), aligns chips vertically, and adds clean title/subtitle spacing.
- **Clipboard paste chip in suggestion bar:** Freshly copied text surfaces automatically as a 1-tap pill with dismiss button and masked `••••••••` preview for sensitive clips.
- **Offline Spatial T9 & SHARK² Glide Typing:** 75k RU + 60k EN words and 40k+ CSR bigrams per language, 2D touch-coordinate proximity scoring, bigram context seeding, missed-space splitting, slang protection, inline math suggestions (`50*50`), and reliable suggestions across Google Search, Gemini, and Chrome address bars.
- **Expressive customization & ergonomics:** Custom accent theme editor, Dynamic Color, pure AMOLED black, selectable key corner shapes, configurable primary suggestion expand/highlight/color, one-handed mode (with hand-holding-phone icon), split layout for wide screens, 6 layouts (RU, EN, UK, DE, FR, ES) + offline SAF dictionary import, Android 17 Noto 3D Emoji pack (1,721 emojis on API 26+), and M3 Expressive adaptive & Material You monochrome launcher icon.

## [2.0.0-alpha02] - 2026-12-04

### Added
- **Clipboard paste chip in suggestion bar:** Freshly copied text automatically surfaces as a 1-tap Material 3 Expressive pill in the top bar (with `×` dismiss, focus-time pickup, and masked `••••••••` preview for Android 13+ sensitive clips without saving to history).
- **Material 3 Expressive launcher icon:** Redesigned adaptive icon featuring a layered 2.5D M3E `Cookie4Sided` / `Clover4Leaf` emblem with a sculpted `K·` monogram and a dedicated negative-space monochrome silhouette for Android 13+ Material You themed icons.
- **Hand-holding-phone icon for One-Handed mode:** Replaced the plain phone glyph with a custom rounded hand-and-phone vector in the Master Menu and Settings.

### Fixed
- **Suggestions disappearing in Google Search, Gemini & Chrome address bars:** Kept T9 suggestions active on letter fields with `TYPE_TEXT_FLAG_NO_SUGGESTIONS` or `TYPE_TEXT_VARIATION_URI`, avoided misclassifying search fields as login inputs, and prevented inline autocomplete ghost text after the cursor from aborting active composing.
- **Bitwarden / Android 11+ Inline Autofill visibility:** Forwarded `uiExtras`, added single-icon chip styling and generous presentation spec bounds, prevented `onStartInput(restarting = true)` and key taps from wiping live autofill views, enabled `setZOrderedOnTop(true)` + `isFillViewport = true`, and moved `InlineAutofillStrip` outside `AnimatedContent` while avoiding `InlineContentView` detach/re-attach on recomposition.

## [2.0.0-alpha01] - 2026-12-03

### Added
- **One-handed & split keyboard layouts:** Left/Right one-handed mode with side-dock Flip & Expand controls and a 1-tap toggle in the Master Menu, plus automatic (`>= 600dp`) and manual split keyboard mode with dual spacebars.
- **Custom Theme Editor, AMOLED Black & key corner shapes:** Custom accent color picker (swatches + Hue slider generating a full Material 3 Expressive tonal scheme), pure `#000000` AMOLED dark mode, and selectable key corner geometry (*Capsules 28dp* / *Rounded 16dp* / *Compact 10dp*).
- **Configurable primary suggestion strip:** Independent settings to enable/disable primary suggestion expansion (defaults to 3 balanced slots), enable/disable primary highlight color, and pick a custom highlight color with automatic WCAG contrast text and live preview.
- **4 new built-in layouts + offline dictionary import:** Ukrainian (`ЙЦУКЕН`), German (`QWERTZ`), French (`AZERTY`), and Spanish (`QWERTY`), plus 100% offline local dictionary import via Android SAF supporting `.kdict`, AOSP/HeliBoard `.combined`, and plain `.txt` wordlists.
- **GitHub & F-Droid release readiness:** Optional production release signing (`keystore.properties` / `KLAVIA_KEYSTORE_*`), GitHub Actions CI with automated zero-`INTERNET`-permission verification, Fastlane metadata (`en-US`, `ru-RU`), and `CONTRIBUTING.md`.

### Fixed
- **Cursor jump bug when editing mid-message:** Overrode `InputMethodService.onUpdateSelection` and added a stale-composing verification guard so tapping earlier in a message inserts text strictly at the cursor position instead of jumping back to the end.
- **T9 prediction refinements:** Seeded candidates from the preceding word's bigram transitions, tightened confidence-margin filtering for borderline high-edit-cost typos, and added standalone English `i` → `I` auto-capitalization.

## [1.0.0-alpha07] - 2026-12-02

### Fixed
- Restored subtle top-dome secondary symbol hints on capsule keys, including explicit `ё`/`Ё` on Russian `е`.

## [1.0.0-alpha06] - 2026-12-02

### Fixed
- Fixed Emoji and Clipboard panel taps being blocked by parent touch interception by gating `KeyboardGridWithGestures` directly.

## [1.0.0-alpha05] - 2026-12-02

### Added
- AOSP LatinIME-inspired 2D finger touch-coordinate `(x, y)` spatial proximity scoring.
- Expanded offline dictionaries to 74,967 Russian + 59,979 English words and 40,000+ CSR-indexed bigrams per language.
- Missed-space word splitting (`приветкак` → `привет как`, `howare` → `how are`).

## [1.0.0-alpha04] - 2026-12-02

### Added
- Modern Russian (+370) and English (+139) chat slang/abbreviation protection, aspect-aware physical key distances, expressive/laughter guards, and session-only autocorrect reject memory.

### Changed
- Removed standalone Calculator panel from the Master Menu while keeping inline math evaluation in the suggestion bar.

## [1.0.0-alpha03] - 2026-12-02

### Added
- Inline math evaluation in the suggestion bar (`50*50`, `200-15%`, `(12+8)*3`).
- All 1,721 Unicode 18.0 emojis rendered in Android 17 Noto 3D style via a memory-mapped WebP asset pack (`noto3d.kemo`) on API 26+.
- Fixed-height GPU-only overlay panel transitions.

## [1.0.0-alpha02] - 2026-12-02

### Added
- Bundled Google Sans Bold typography, refined Material 3 Expressive capsule metrics, 2-tab Emoji panel (*Recents* + *All*), and automatic Incognito mode on login/password fields.

## [1.0.0-alpha01] - 2026-12-01

### Added
- Initial offline Material 3 Expressive Android IME with RU/EN layouts, SHARK² glide typing, Clipboard history, Direct Boot storage, and Inline Autofill.
