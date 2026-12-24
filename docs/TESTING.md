# Testing Begoo

```sh
./gradlew :app:testDebugUnitTest      # logic, and a screenshot of every screen in app/build/screenshots
./gradlew :app:lintDebug
python3 scripts/check_engine.py       # the engine and model on a real sentence, on this computer (needs Rust)
```

`check_engine.py` also takes a recording of your own: 16 kHz mono PCM16 WAV, its language, and the expected words.

```sh
ffmpeg -i note.m4a -ar 16000 -ac 1 -c:a pcm_s16le note.wav
python3 scripts/check_engine.py note.wav fa "متنی که گفته شد"
```

## On an emulator

An emulator usually has no working microphone, so debug builds can dictate from a file instead. The release build has no such code.

```sh
adb install -g app/build/outputs/apk/debug/app-x86_64-debug.apk
adb shell settings put secure enabled_accessibility_services app.begoo/app.begoo.typing.BegooAccessibilityService
adb push note.wav /data/local/tmp/feed.wav
adb shell run-as app.begoo cp /data/local/tmp/feed.wav files/feed.wav
```

Tap a text field, then the floating icon: Begoo hears the file at normal speed, followed by silence. Remove `files/feed.wav` to use the microphone again. Use an emulator with hardware acceleration: without it, the engine needs minutes for a sentence.

## On a phone, before a release

- Dictate in Telegram, WhatsApp, Chrome, a notes app and a search field: words appear as you speak, and the cursor stays after them.
- Dictate into the middle of existing text, and over a selection. Tap **Undo**.
- While dictating, drop the icon on the X: the text is taken back and the icon stays.
- Dictate with no text field focused: the "Copied" notice can be swiped away or closed.
- Tap a password field: the icon does not appear.
- Drag the icon to the other edge, then onto the X. Turn it back on from the app or the quick settings tile.
- Take a call or play music while dictating.
- Turn on flight mode and dictate. Everything has to work except the update check.
