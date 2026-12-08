<p align="center">
  <img src="docs/icon.png" width="120" alt="Coradian: two cyan cards, one behind the other, on a near-black field">
</p>

<h1 align="center">Coradian</h1>

<p align="center"><b>An offline Markdown vault for Android. Your notes are files, and the files are yours.</b><br>
No account, no sync, no network permission — a local <code>.md</code> vault with <code>[[WikiLinks]]</code>, backlinks, tags and a live graph.</p>

<p align="center">
  <img alt="Release v1.0.0" src="https://img.shields.io/badge/release-v1.0.0-00E5FF?style=flat-square">
  <img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-3ddc84?style=flat-square">
  <img alt="Kotlin 2.0.21" src="https://img.shields.io/badge/Kotlin-2.0.21-7f52ff?style=flat-square">
  <img alt="Jetpack Compose" src="https://img.shields.io/badge/UI-Jetpack%20Compose-4285f4?style=flat-square">
  <img alt="No internet permission" src="https://img.shields.io/badge/network-none-05080F?style=flat-square">
  <img alt="MIT License" src="https://img.shields.io/badge/license-MIT-00E5FF?style=flat-square">
</p>

```
coradian://vault
──────────────────────────────────────────────
  04 NOTES · 07 LINKS · 03 TAGS       ● OFFLINE
  SEARCH TITLE OR CONTENT
  #all  #bitcoin  #cypherpunk  #markdown  #offline

  ▌ Welcome to Coradian                  ↗2 ↘1
    Coradian is a fully offline Markdown vault…
    08 DEC 2026 · 1.2 KB          #welcome

  ▌ Cypherpunk Manifesto                ↗2 ↘1
    Privacy is not a feature to be requested…
    08 DEC 2026 · 986 B           #privacy

  ▌ Bitcoin Research                    ↗2 ↘1
    A reading trail, kept as a thinking tool…
    08 DEC 2026 · 1.1 KB          #research

                                  [ GRAPH ]  [ + ]
```

## What it is

Coradian is a notes app that never learned how to talk to a network. Every note is a
real Markdown file in the app's private vault, and every feature is built on top of
those files: search, tags, backlinks, the graph, export, import.

- **Local `.md` vault** — create, edit, rename and delete notes; each is a file under
  `filesDir/vault/`. Four sample notes are seeded once on first launch and never
  again after that.
- **Markdown and `[[WikiLinks]]`** — headings, lists, task lists, quotes, fenced code,
  bold/italic/strike, links, `[[Note]]`, `[[Note|shown]]` and `#tags`, split into an
  edit mode and a clean preview.
- **Backlinks** — every note shows which notes point at it and what they link to.
- **Graph** — a deterministic force-directed constellation of all notes and links,
  drawn on a Compose Canvas. Drag to pan, pinch to zoom, tap a node to open the note.
- **Export, import, share** — the whole vault as a `.zip` through the share sheet, a
  single note as `.md`, and import of `.zip`/`.md` through the system file picker.
- **Cyan cyberpunk UI** — near-black surfaces, one neon accent, monospace metadata and
  a grid under everything. English only.

## Offline by construction

The app declares no `android.permission.INTERNET` — there is no line to remove, because
there is nothing that needs one:

- no networking code and no networking dependency;
- no accounts, sign-in, analytics, crash reporting or ads;
- no Google Play Services;
- `allowBackup=false` plus Android 12+ data-extraction rules, so the system does not
  copy the vault off the device either.

What leaves the phone is only what you hand to the share sheet: a note, or a ZIP you
asked for.

## The vault is a folder

```
filesDir/
└── vault/
    ├── Welcome to Coradian.md
    ├── Cypherpunk Manifesto.md
    ├── Bitcoin Research.md
    └── Markdown Syntax.md
```

Renaming a note renames its file, updates its heading and rewrites `[[links]]` to the
old title across the vault, so the graph keeps its edges. Deleting a note deletes the
file. There is no database that could disagree with the folder.

## Build

Requirements: JDK 17, Android SDK 36 (compileSdk/targetSdk 36, minSdk 26).

```bash
./gradlew :app:assembleRelease
```

Release signing is fail-closed: the build stops rather than produce an unsigned
artifact or one signed with the debug key. Provide `keystore/keystore.properties`
(`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) or the environment variables
`CORADIAN_KEYSTORE_FILE`, `CORADIAN_KEYSTORE_PASSWORD`, `CORADIAN_KEY_ALIAS`,
`CORADIAN_KEY_PASSWORD`. A builder that signs the artifact itself can pass
`-Pcoradian.unsignedRelease=true`.

## Tests

```bash
./gradlew testDebugUnitTest :app:lintDebug
```

55 JVM unit tests cover the Markdown parser and inline runs, `[[WikiLink]]` and `#tag`
extraction, the backlink/graph index, the force layout, vault file CRUD (including the
rename link rewrite), and the ZIP export/import round trip with path-traversal
rejection. Lint reports 0 errors.

## Install

Download `coradian-v1.0.0.apk` from [Releases](../../releases) and install it on an
Android 8.0+ device. The APK is signed with the Coradian release key
(`CN=Coradian`, RSA 4096, APK Signature Scheme v2).

## Privacy

Notes are stored in the app's private storage and are readable only by this app. There
is no telemetry and no remote backup. Export the vault whenever you want a copy you
hold; import it again on any device running Coradian.

## Credits

Designed and built by 전병헌 ([@CoreJBH](https://github.com/CoreJBH)), with
**Gilbert (Pickle)** as the AI pair-programmer for the code, tests and this release.

## License

MIT — see [LICENSE](LICENSE).
