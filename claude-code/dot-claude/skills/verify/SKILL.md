---
name: verify
description: Run BookEra's automatic checks (contract guard, debug build, unit tests) and report PASS/FAIL with the failing lines. Use after code changes and before finishing a task.
argument-hint: "[test-filter] [task-id]"
---

Run the automatic checks.

1. Command (PowerShell, from the repo root):
   `powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\verify.ps1 [-Tests "<filter>"] [-Task <id>]`
   Use the first argument of "$ARGUMENTS" as the test filter if it contains `*`, and any `T..`
   argument as the task id (saves the output under docs/evidence/<id>/).
2. The first build can take several minutes; run it in the background if your tools allow and
   wait for `VERIFY: PASSED` or `VERIFY: FAILED`.
3. Report: PASS/FAIL per step (contracts-check, assembleDebug, unit tests), test count, and for
   failures the first compiler/test error with file:line. Don't start fixing until you've shown it,
   unless the user asked you to fix as you go.
