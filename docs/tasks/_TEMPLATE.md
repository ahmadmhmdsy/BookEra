# T{{ID}} — {{TITLE}}

- blueprint: docs/blueprint/tasks.md#t{{id}}
- depends: {{...}}
- size: {{S|M}}
- loop-safe: {{yes|no}}

## Goal
{{one or two sentences}}

## Requirements
{{copied verbatim from the blueprint task}}

## Files likely touched
- {{app/src/main/java/.../ui/reader/ReaderScreen.kt}}

## Tests to add
- {{ReflowPaginatorTest: charOffset ↔ page round-trip; RTL paragraph direction}}

## Do not touch
- core/contracts/
- {{unrelated screens / build files}}

## Acceptance
- [auto] `.\scripts\verify.ps1 -Tests "{{*Paginator*}}"` exits 0
- [device] `.\scripts\device.ps1 -Install -Launch`; {{steps}}; `-UiDump -Name {{name}} -Task T{{ID}}` shows {{expected}}
- [device] `.\scripts\device.ps1 -Screenshot -Name {{name}} -Task T{{ID}}`
- [human] {{visual/language check for the user}}

## Notes for the agent
{{spike first? known pitfalls?}}
