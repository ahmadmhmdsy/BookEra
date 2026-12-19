---
name: finish-task
description: Close a BookEra task after its checks pass: review, update status in the blueprint, commit, and report.
argument-hint: "<task-id>"
disable-model-invocation: true
---

Finish task $ARGUMENTS.

1. Run `/verify` with `-Task $ARGUMENTS`; it must pass.
2. Ask the `reviewer` subagent to review the task; fix blocking findings, then re-run `/verify`.
3. Make sure every `[device]` item has evidence under `docs/evidence/$ARGUMENTS/` and the user has
   confirmed the `[human]` items (ask if not).
4. In `docs/blueprint/tasks.md` set `status: done` and `done-in: claude-code` for the task (and
   the parent task when all its parts are done).
5. Commit: `git add -A` then `git commit -m "$ARGUMENTS: <one-line summary>"`. Don't push.
6. Report: what changed, check results (PASS/FAIL/SKIPPED/BLOCKED), and the next task from
   `docs/blueprint/route.md`.
