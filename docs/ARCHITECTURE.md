# How Begoo works

```
 floating icon ─┐                                        :engine process
 note screen  ──┼─ Dictation ── AudioCapture ──────► EngineService ── libbegoo_engine.so ── tinyasr
 quick tile   ──┘      │                                   │              model + voice detection
                       │◄──────── words, partial words ────┘
                 TextPolisher (commands, punctuation, digits, shortcuts)
                       │
                  FieldWriter ── the text field of any app
```

**`engine/`** The recognizer runs in a process of its own (`:engine`). If native code crashes, the app stays up, restarts the engine and replays the audio. A new engine takes effect by restarting that process. After a while without dictation it is closed, so it takes no memory.

**`dictation/`** `Dictation` is one session: it opens the microphone at once, buffers until the model is loaded, and passes finished and unfinished words on. `TextPolisher` turns them into text.

**`typing/`** `BegooAccessibilityService` knows which text field has the focus. On Android 13 and later it types through the input connection accessibility services get, as a keyboard would; before that it replaces the field's text. `FieldWriter` works out the smallest edit from what is there to what should be there, spaces included, and can take it back. Password fields are never read or typed into. If a field takes no text, the words go to the clipboard.

**`overlay/`** The icon, the chip beside it and the notices are plain Views, not Compose: they are up all day, and this keeps them small and quick.

**`update/`** `Updater` checks two sources: the model author's page on Hugging Face, and the project's own signed release (see `RELEASING.md`). A download is checked against its SHA-256, then has to transcribe a test sentence in a third process (`:probe`) before it is used. The engine and model inside the APK always stay as a fallback.

**`ui/`** The app itself, in Compose: setup, notes, history, dictionary, settings, updates.

## Privacy

Network code exists only in `update/`. Speech is held in memory while it is transcribed and never written to storage. History is stored on the phone only, is left out of backups, and can be turned off.

## Native library

`scripts/build-engine.sh` compiles tinyasr (Rust) and `engine/bridge/begoo_bridge.c` into one library per processor type, `engine/prebuilt/<abi>/libbegoo_engine.so`. These are committed, so building the app needs only a JDK and the Android SDK. `engine/UPSTREAM.json` says which tinyasr commit they come from.
