---
name: next-task
description: Find BookEra's next task from the blueprint, create its task file if missing, and show a plan. Use when the user says "next task", "continue", or names a task id to start.
argument-hint: "[task-id]"
---

Start the next BookEra task (or task $ARGUMENTS if given).

1. Read `docs/blueprint/route.md` (v1.0 order) and `docs/blueprint/tasks.md`. The next task is
   the first one in route order whose `status` isn't `done`. If one is `doing`, continue it.
2. If `docs/tasks/<id>-*.md` doesn't exist, create it from `docs/tasks/_TEMPLATE.md`, copying the
   blueprint task's goal, requirements and acceptance verbatim. Split `size: L` tasks with their
   `split:` hint into parts (T13a, T13b, ...), add the parts to tasks.md, and work on the first.
   Turn acceptance items into exact `.\scripts\verify.ps1` / `.\scripts\device.ps1` steps.
3. If the task says a decision is needed first (e.g. T14's EPUB approach), ask the user before planning.
4. Set the task's `status: doing` in tasks.md.
5. Read `docs/blueprint/architecture.md` and `contracts.md`, then present a short plan: files to
   create/change, tests to add, device checks. Wait for the user's OK before editing code.
