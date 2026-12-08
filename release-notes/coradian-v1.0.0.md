# Coradian v1.0.0

**A fully offline Markdown vault for Android.**

Notes are plain `.md` files in the app's private storage. There is no account, no
sync, no network permission — the file on your phone is the source of truth.

## What is in this release

- **Local vault** — create, edit, rename and delete real Markdown files; search by
  title and content; filter by tag. Four linked sample notes are seeded once.
- **Markdown + `[[WikiLinks]]`** — edit and preview, with tappable `[[links]]`
  (including creating a missing note from the link) and `#tag` chips.
- **Backlinks** — every note lists what links to it, plus its unresolved and outgoing
  links. Renaming a note rewrites inbound links.
- **Graph view** — a deterministic force-directed constellation of notes and links:
  drag to pan, pinch to zoom, tap a node to open it.
- **Export / import / share** — the vault as a `.zip` via the share sheet, a single
  note as `.md`, and import of `.zip`/`.md` via the system file picker (path-traversal
  and size limits enforced).
- **Cyan cyberpunk UI** — deep black surfaces, neon cyan, monospace metadata, grid
  backdrop, custom constellation splash. English only.

## Offline by construction

No `android.permission.INTERNET`. No networking code or dependency, no analytics, no
Play Services, and system backup/device-transfer of the vault is disabled.

## Build facts

| | |
|---|---|
| Package | `com.corejbh.coradian` |
| Version | 1.0.0 (versionCode 1) |
| Min / target SDK | 26 / 36 |
| APK | `coradian-v1.0.0.apk` |
| Size | 1,337,225 bytes |
| SHA-256 | `e90f5b85a3c2da19e0735442ffc7aa7f6f45a7f1e244692876c53605647b58e4` |
| Signature | APK Signature Scheme v2, RSA 4096, `CN=Coradian` |
| Unit tests | 55 passed, 0 failed |
| Lint | 0 errors (full `:app:lintDebug`) |

## Install

Download the APK below and open it on an Android 8.0+ device.

The vault is yours to move: export it as a ZIP at any time from the vault menu, and
import it on another device.
