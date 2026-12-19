---
name: install-launch
description: Install the current BookEra debug APK on the running emulator or phone and launch it, then check logcat for crashes.
disable-model-invocation: true
---

1. `adb devices` must list exactly one `device`. If none: stop and ask the user to start the
   emulator (they can run `.\scripts\run-app.ps1 -Avd Nawa_Phone`). Never start one yourself.
2. `powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\device.ps1 -Install -Launch`
   (build first with `/verify` if `app\build\outputs\apk\debug\app-debug.apk` is missing or old).
3. `powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\device.ps1 -Logcat -Screenshot -Name launch -Task misc`
4. Report: installed package, launch result, crash lines if any, screenshot path.
