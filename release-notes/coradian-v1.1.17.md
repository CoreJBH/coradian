# Coradian v1.1.17

**The AI can now suggest how to tidy your notes, and you decide what happens. This version has
not been tried on a phone or with a real model yet.**

## What changed

**1. Tidy notes** (`Tidy.kt`, `Tidier.kt`, `TidyScreen.kt`)

- Open it from the menu or the sidebar, or type "tidy my notes" in the chat.
- The AI looks at the notes that have no real title, no folder or no tags, one at a time, and
  suggests what is missing. Titles, folders and tags you already gave are left alone.
- Notes that say nearly the same are found by comparing their text. Picking such a group links
  the notes to each other.

**2. Only what you pick changes** (`TidyPlan.kt`)

- Nothing is picked beforehand, and no note is ever deleted.
- `[[Links]]` follow a note that gets a new name or folder, and notes keep their dates.
- A new folder is suggested only when at least two notes would go into it.

**3. One button takes it back** (`VaultTidy.kt`)

- The last tidying can be undone, also after the app was closed, until you tidy again.
- A note you edited in between keeps your text and stays as it is.

**4. Suggestions while charging** (`TidyJob.kt`)

- While the phone charges and lies unused, the app looks through the notes ahead of time. It
  stops when the phone gets warm and never changes a note.
- **This is on after the update.** Turn it off with `Look while charging` on the same screen.
- It needs no new permission, and nothing leaves the phone.

**5. Links by path or file name** open their note when tapped, as the graph always showed them.

**6. Version**

`versionCode 19`, `versionName 1.1.17`. Installs over v1.1.16. Your notes, settings and the
models you downloaded stay.

## Honest limits

- **Not tried on a phone.** Unit tests, lint and the release build pass on GitHub. How good the
  suggestions of the 2B model are, how long a note takes and how warm the phone gets are not
  known yet.
- Suggestions can be wrong. Read them before you pick them.
- A question in the chat stops the look through the notes. It goes on from there when you start
  it again.
- Moving a note by hand still leaves links that name its old path behind.
