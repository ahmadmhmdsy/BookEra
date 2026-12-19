---
name: device-check
description: Run the [device] acceptance checks of a BookEra task on the emulator, save evidence, and list the [human] checks for the user.
argument-hint: "<task-id>"
disable-model-invocation: true
---

Run the device checks for task $ARGUMENTS.

1. Open `docs/tasks/$ARGUMENTS-*.md` and list its `[device]` and `[human]` items.
2. Confirm one device with `adb devices`; install the latest build (`device.ps1 -Install -Launch`).
3. For each `[device]` item run its steps with `.\scripts\device.ps1` (`-UiDump`, `-Screenshot`,
   `-Locale ar`, `-Logcat`, `-OpenUri`), always with `-Task $ARGUMENTS -Name <short-name>`.
   Read the UI dump XML to confirm texts, ids and layout direction; screenshots are evidence,
   the UI dump and logcat decide.
4. Tick items that pass in the task file; for failures write what you saw and the likely cause.
5. Report a table: item → PASS/FAIL/BLOCKED → evidence file. Then list the `[human]` items for
   the user to check (e.g. typing Arabic with the emulator keyboard, voice quality).
