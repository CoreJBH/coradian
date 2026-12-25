# Coradian v1.1.13

**Turning AI off, or picking another model, while an answer is being prepared no longer
closes the app. The agent adds text only to the note you named. Web lookups are off until
you turn them on.**

## What changed

**1. The model is freed only after the turn that uses it** (`ModelSlot.kt`, `coradian_llama.cpp`)

- `nativeFree` waited at most two seconds and then freed the context, even while the engine
  was still computing in it. A long question on a phone takes longer than that. Now the turn
  is told to stop and frees the model itself when it ends.
- A stop works in the middle of a prompt, not only after the current batch.

**2. `append_note` writes only to the named note** (`AgentTools.kt`)

- Without an exact match it used to take the best search hit, so text could land in another
  note. Now it writes nothing and tells the model to give the path. Reading a note still
  falls back to the best hit.

**3. `Web` starts off** (`SettingsStore.kt`)

- The model writes the search text itself, after reading the notes, so nothing can promise
  that no word of a note is in it. The settings screen says so in all three languages, and a
  query longer than 120 characters is refused.
- **If you never touched the switch, lookups are off after this update.** Turn them on again
  in Settings.

**4. Version**

`versionCode 15`, `versionName 1.1.13`. Installs over v1.1.12.

## Honest limits

- The crash was reproduced, and its fix checked, with the bundled llama.cpp and a small
  random model on a PC. It has not been watched on a phone.
