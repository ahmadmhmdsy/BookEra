# Evidence

One folder per task (`T06a/`). Saved by `scripts\device.ps1` and by the agent:

- `*.png` — screenshots (`-Screenshot`)
- `*.xml` — UI tree dumps (`-UiDump`)
- `logcat-*.txt` — errors since launch (`-Logcat`)
- `verify-*.txt` — tail of `scripts\verify.ps1` output

The user reviews `[human]` items from here. Screenshots may be git-ignored if the repo should
stay small (see .gitignore).
