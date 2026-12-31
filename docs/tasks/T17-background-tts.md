# T17 — Background TTS service (Media3)

- blueprint: docs/blueprint/tasks.md#t17
- depends: T11
- size: M
- loop-safe: no

Status 2026-12-27: code, automatic checks, device checks and real-book TTS/language-switch evidence done (T23c); the [human] Arabic voice listening check is open.

## Goal
Read-aloud continues with the screen off, with notification and lock-screen controls.

## Requirements
- Media3 MediaSessionService with a player wrapping TextToSpeech; foregroundServiceType="mediaPlayback" + permissions; notification and lock-screen controls; audio focus.
- Swap the SpeechController implementation only.

## Design
- The `SpeechController` contract and the reader/read-aloud UI stay unchanged. `DefaultSpeechController`
  remains the TTS engine facade (segmentation, voices, audio focus, noisy receiver, sleep timer,
  rate/pitch and the rich `sessionState` flow the reader already observes).
- `SpeechMediaSessionPlayer` is a Media3 `SimpleBasePlayer` that wraps that engine: it mirrors the
  current unit's sentences into a Media3 playlist, maps play/pause/stop/next/previous to the
  controller, publishes book/chapter metadata for the notification and holds a partial wake lock
  while speaking. It does not request audio focus itself: `DefaultSpeechController`'s
  `AndroidAudioFocusController` already owns the single `USAGE_MEDIA` / `CONTENT_TYPE_SPEECH`
  focus request, so media buttons, calls and other apps keep their existing ducking/pause behaviour.
- `SpeechMediaSessionService` is a `MediaSessionService` with `foregroundServiceType="mediaPlayback"`.
  Media3 promotes it to the foreground while the player is playing and owns the media-style
  notification, channel, lock-screen controls and `MediaSession` for external controllers. The
  service stops itself after the engine session ends (or after the task is removed while paused) by
  releasing the session first and then the player, so the internal notification controller and any
  external controllers unbind before `stopSelf()`.
- A one-method `SpeechSessionHost` is injected into `DefaultSpeechController`; the production host
  starts the service from `beginPlaybackAtIndex` (first play, resume, sentence/unit advance) and
  does nothing in tests or when another host is injected. The controller keeps calling the host on
  every (re)start; the host skips the start while `SpeechMediaSessionService.isRunning` is true
  (unless the service is tearing down). Each `startService` schedules an `onStartCommand` that must
  run on the main thread within the foreground-service timeout, so redundant starts are both
  needless and an ANR risk on a starved device.
- Notification dismissal is wired by Media3 itself: the default media notification is posted with
  `setOngoing(false)` and a delete intent, and the delete intent dispatches `COMMAND_STOP` to the
  session; the player maps its `handleStop` to `controller.stop()`. The reader's Stop button calls
  the same `controller.stop()`. The service then observes the session ending, releases the session
  before the player, removes the foreground notification and stops itself. `onTaskRemoved` keeps
  playback while the task is swiped away only when speaking; paused/stopped playback is cleaned up.
- On Android 13+ the shade's media player card is a SystemUI media control rather than a dismissible
  notification: swiping it only hides the card, while the notification record, foreground service and
  session remain (playback continues when playing, and the card returns on a state change). Media3 still
  registers the delete intent for a real notification dismissal; the emulator UI has no dismiss action
  to invoke it, so the shared teardown path is verified through Stop and the media-button STOP command.
- The reader no longer pauses speech when its Activity stops (screen off, Home):
  `ReaderViewModel.onBackgroundStop()` still saves progress but leaves read-aloud to the foreground
  service. An earlier T17 run showed the screen-off failure was this lifecycle pause (TTS was stopped
  on the Activity's `ON_STOP`), not audio hardening; a regression test pins the new behaviour.
- Sentence media items are marked dynamic on purpose: a spoken sentence has no seekable duration and
  the content position is always 0, so Media3's elapsed-time chronometer would otherwise reset on
  every play/pause/chapter change. The notification shows the book title and chapter instead.
- Only one production media service is declared. The T11 spike's debug-only
  `DebugMediaPlaybackService` is kept as-is and is not used by read-aloud.

## Dependencies
- `androidx.media3:media3-session:1.11.0` and `androidx.media3:media3-common:1.11.0` (Apache 2.0,
  GPLv3-compatible). Media3 is already on the runtime classpath at 1.11.0 through Readium 3.4.0 and
  is already listed in T35's library inventory; T17 explicitly requires a Media3
  `MediaSessionService`, so these are declared directly to pin the version we compile against
  instead of relying on Readium's transitive graph. No new third-party artifact is introduced.
- Permissions: `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK` and `POST_NOTIFICATIONS`
  were already declared for the T11 spike; add `WAKE_LOCK` for screen-off playback. Media-session
  notifications are exempt from the runtime POST_NOTIFICATIONS permission, so no permission prompt
  is added.

## Files likely touched
- `gradle/libs.versions.toml`, `app/build.gradle.kts`
- `app/src/main/AndroidManifest.xml`
- `app/src/main/java/app/bookera/data/speech/SpeechSessionHost.kt` (new)
- `app/src/main/java/app/bookera/data/speech/SpeechMediaSessionPlayer.kt` (new)
- `app/src/main/java/app/bookera/data/speech/SpeechMediaSessionService.kt` (new)
- `app/src/main/java/app/bookera/data/speech/DefaultSpeechController.kt`
- `app/src/main/java/app/bookera/di/AppContainer.kt`
- `app/src/main/java/app/bookera/ui/screens/reader/ReaderSpeechBridge.kt`
- `app/src/main/java/app/bookera/ui/screens/reader/ReaderViewModel.kt` (no pause on Activity stop)
- `app/src/test/java/app/bookera/data/speech/SpeechControllerAndReaderTtsTest.kt` (ON_STOP regression)
- `app/src/main/res/drawable/ic_notification_read_aloud.xml` (new)
- `app/src/main/res/values/strings.xml`, `app/src/main/res/values-ar/strings.xml`
- `app/src/test/java/app/bookera/data/speech/SpeechMediaSessionTest.kt` (new)

## Tests to add
- `SpeechMediaSessionTest`: player mirrors an active engine session into a READY Media3 playlist with
  sentence UIDs, book/chapter metadata and advertised commands; play/pause/stop map to the engine;
  next/previous map to sentence/unit navigation; wake lock is held only while speaking; session end
  clears the playlist to IDLE; titles flow through `startReadingUnit`; session host starts the
  production service and skips the start while it is already active; the manifest declares the
  media service and permissions. The existing reader TTS test covers the Activity-stop regression.

## Do not touch
- `core/contracts/` (SpeechController and SpeechState stay as frozen)
- T14/Readium reader code, T11 speech UI and strings (apart from the new notification strings)
- `DebugMediaPlaybackService` and its debug manifest entry
- T13a/T13b/T21a untracked evidence

## Acceptance
- [auto] `.\scripts\verify.ps1 -Tests "*Speech*"` exits 0, then full `.\scripts\verify.ps1` exits 0.
- [device] `.\scripts\device.ps1 -Install -Launch`; open a TXT/own-reader book in the reader, start
  Read aloud, turn the screen off with the power key, confirm speech continues (audio focus, session
  still playing / notification still up) and the sentence position advances; turn the screen on and
  pause/resume from the notification and lock-screen controls; confirm the engine and notification
  stop together when Stop is pressed or the notification is dismissed.
- [human] Arabic voice reads with correct language switching.

## Notes for the agent
- Media3 1.11.0 is already the transitive version; keep the direct version in sync with Readium for
  future updates.
- `MediaSessionService` only promotes itself to the foreground while a connected player is playing;
  the session host start from the reader UI is a plain `startService` (the app is in the foreground).
  The hosting guard means only the first play and a restart after the service has begun tearing down
  call `startService`. The service still returns `START_NOT_STICKY`; if the process dies there is
  nothing useful to resume (TTS state is in memory).
- Do not call `stopSelf()` before releasing the `MediaSession`: the internal notification controller
  and external lock-screen/Bluetooth controllers keep the service bound, so the service would not be
  destroyed and could not restart cleanly. Release the session first, then the player.
- Keep the service's state collection on `Dispatchers.Main` (not `Main.immediate`) so a Media3
  controller command that calls into the engine cannot re-enter player/session teardown inside the
  command callback.
- For the emulator device check, read-aloud is available in the own reader (TXT/own-EPUB), not in
  the Readium route.
- Save device evidence under `docs/evidence/T17/`; the emulator cannot be listened to, so infer
  playback from the session/notification state and sentence progress, and leave the actual Arabic
  voice check for the user.

## Results (2026-12-26)
- [auto] PASS: focused `.scriptserify.ps1 -Tests "*Speech*" -NoLint` —
  `docs/evidence/T17/verify-20261226-145315.txt`: contracts-check OK, assembleDebug OK, 24 tests
  (11 new in `SpeechMediaSessionTest`), 0 failures, 0 skipped. Full `.scriptserify.ps1` —
  `docs/evidence/T17/verify-20261226-150055.txt`: contracts-check OK, assembleDebug OK, 294 tests,
  0 failures, 1 allowlisted skip; lint 0 errors, 107 warnings (T14b baseline: 283 tests, 1 skip,
  95 warnings; 11 new tests). The existing reader TTS test now also asserts that `onBackgroundStop()`
  leaves read-aloud playing and stops nothing.
- [device] PASS (2026-12-26, `emulator-5554` Small_Phone, Android 16, debug build;
  `docs/evidence/T17/device-notes.txt`): the user allowed the emulator for device checks. Own-reader
  `english` TXT, read aloud started from the reader.
  - Baseline: session PLAYING, `SpeechMediaSessionService` foreground (id 4301, types 0x2), media
    notification, `BookEra:readAloud` wake lock and audio focus held. Evidence:
    `t17-reader-playing-154619.png`, `t17-playing-154619.txt`.
  - Screen off: with the power key the wakefulness went Awake -> Asleep while the session stayed PLAYING
    and the active item advanced 4 -> 5 -> 7 -> 8 across chapters over 28 s; wake lock, audio focus and
    foreground service stayed. After waking, the reader was again topResumedActivity. Evidence:
    `t17-screen-off-154654.txt`, `t17-screen-on-154654.png`.
  - Notification pause/resume: Pause set the session PAUSED, released the wake lock and emptied the
    audio focus stack while the foreground service/notification stayed; Play returned to PLAYING,
    re-acquired the wake lock and requested focus. Evidence:
    `t17-notification-playing-154836.png`, `t17-notification-paused-154836.png`,
    `t17-notification-resumed-154836.png`, `t17-notification-controls-154836.txt`.
  - Lock screen: with the keyguard temporarily enabled, the media card showed Pause while playing;
    tapping Pause made the session PAUSED (keyguard still showing, no focus/wake lock) and tapping Play
    on the keyguard returned to PLAYING (wake lock ACQ, focus app.bookera). Evidence:
    `t17-lock-screen-playing-155801.png`, `t17-lock-screen-paused-160139.png`,
    `t17-lock-screen-pause-160139.txt`, `t17-lock-screen-resumed-160313.png`,
    `t17-lock-screen-resume-160313.txt`. (The keyguard requests a 10 s user-activity timeout on this
    AVD, so controls were tapped right after waking; an earlier missed tap at 16:01:59 was repeated.)
  - Stop: Stop from the reader mini-player removed the media session, service, notification, wake lock
    and audio focus while the reader stayed foreground; a second stop from the paused mini-player at
    16:10 confirmed the same clean state. Evidence: `t17-stop-before-155140.png`,
    `t17-stopped-155140.png`, `t17-stop-155140.txt`.
  - Notification dismissal: on Android 16, swiping the shade's media card left only hides the card; the
    `NotificationRecord` (id 4301), foreground service and session remain, and the paused card's UI
    tree has no Dismiss action (`t17-notification-swipe-160930.txt`, `t17-card-before-swipe-160930.png`,
    `t17-card-swiped-160930.png`, `t17-shade-reopened-160930.png`, `t17-media-card-ui-1606.xml`).
    Media3's delete intent is registered on the notification and a real dismissal sends
    `KEYCODE_MEDIA_STOP`, which takes the same session-stop -> `controller.stop()` path verified via
    Stop; the emulator UI has no way to invoke that intent. Recorded as an Android 13+ media-control
    platform limitation rather than an app defect.
  - Emulator health: the guest framework hit a `system_server` Watchdog crash loop around 15:15; qemu
    stayed up. The agent recovered the guest by temporarily denying the AVD's `tmpAdbCmds` folder to
    qemu's GMS poller (icacls deny ACE) and rebooting the guest with `adb reboot`, then restored the
    ACL at 16:10 (inherited ACLs verified). No app code change was needed and app data/library were
    preserved. `emulator-5554` was left running.
- Automated coverage: `SpeechMediaSessionTest` (11; player mirrors the engine session into a READY
  Media3 playlist, sentence UIDs, book/chapter metadata, advertised commands, play/pause/stop,
  previous/next, wake lock only while speaking, session end clears to IDLE, titles, session-host start
  guard, manifest declarations). The reader TTS test covers the Activity-stop regression.
- Device test state: read-aloud stopped; reader foreground on `english` Chapter 18, page 2 of 3 (7 %);
  keyguard re-disabled (`locksettings get-disabled` true) and unlocked; no BookEra session, service,
  notification, wake lock or focus remained; library/app data untouched.
- [human] open: Arabic voice reads with correct language switching. The agent cannot judge spoken
  audio; T17 stays `doing` until this check, with all code, automatic and device items done.

## Real-book TTS evidence (2026-12-27, T23c QA)
- Real Arabic text (Tribute TXT, chapter «ورحل مايكل هارت.. قديس الكتاب الرقمي!»): Arabic voice
  `ar-xa-x-arz-local`, locale `ar`, synthesis `ara-` → `ar-xa-x-arz-seanet-embedded`, audio focus
  `USAGE_MEDIA/CONTENT_TYPE_SPEECH`, foreground `SpeechMediaSessionService`, media session PLAYING
  with book/chapter metadata, mini-player **AR** chip, clean stop (session and service removed).
- Bilingual FB2: English chapter → Arabic chapter in one session; logcat `en-US` → `ar`,
  mini-player chip **EN** → **AR**, clean stop.
- Limitation: the emulator cannot be listened to; voice quality and pronunciation still need the
  user's `[human]` check. Details and files: `docs/evidence/T23/arabic-qa.md` (`t23c-tts-*`).
