# FastIOS Keyboard

Ultra-fast, ultra-low-RAM, 100% offline Android keyboard (IME) with **iOS-inspired themes**, **Fast Theme mode**, and **Gboard US layout**.

## Features
- **Bilingual ID + EN Word Bank (`mmap` binary dictionary)**: Zero-heap-copy `FKB1` binary dictionary (`app/src/main/assets/dict_id_en.bin`) with sub-millisecond prefix & bigram predictions. Expandable by dropping `.txt` wordlists into `scripts/extra_words/` and running `python3 scripts/build_dict.py`.
- **Self-Learning**: Learns your frequently typed words and word pairs locally in SQLite WAL + small in-memory cache.
- **Zero Autocorrect & Zero Auto-Capital**: Never mutates what you type; suggestions are tap-to-insert only.
- **Gboard-Style Theme System + iOS Look + Fast Theme**:
  - **iOS Light / iOS Dark** (subtle shadows + floating key popup)
  - **Fast Dark / Fast Light** (100% flat, zero shadows, zero popups, `RGB_565` cached Canvas bitmap for minimal RAM/CPU/GPU)
  - Solid colors, gradients, **Custom Gallery Photo** with brightness slider, and **Key Borders ON/OFF**.
- **Pinned & Large Clipboard Manager**: Stores up to 500 unpinned history items + unlimited pinned items, search, and privacy filtering (`EXTRA_IS_SENSITIVE` on Android 13+).
- **Offline Bilingual Emoji Search (ID + EN)**.
- **Power Gestures**:
  - **Spacebar Cursor Control** (drag left/right on Spacebar)
  - **Swipe Backspace** (drag left from Backspace to delete words + 1-tap **Undo**)
  - **Text Shortcuts** (`;salam`, `;alamat`, `@@`, etc.)
  - **5-Level Keyboard Height** (no one-handed mode)
  - **1-File Local JSON Backup & Restore** (learned words, pinned clipboard, shortcuts, theme).

## Build APK Locally
```bash
python3 scripts/build_dict.py
gradle :app:assembleRelease
```
Output APK: `app/build/outputs/apk/release/app-release.apk`

## GitHub Actions Release (APK Only)
Push a tag (e.g. `git tag v1.0.0 && git push origin v1.0.0`) or trigger **Build & Release APK** manually from the Actions tab.
