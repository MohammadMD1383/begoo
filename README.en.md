# Begoo

Voice typing for Android in Persian and English, **completely offline**. A small icon floats beside text fields: tap it, speak, and your words are typed right there, in Telegram, a browser, a notes app or anywhere else. *Begoo* (بگو) is Persian for "say it".

[فارسی](README.md)

<p align="center">
  <img src="docs/images/home-en.png" width="24%" alt="Home screen">
  <img src="docs/images/history-en.png" width="24%" alt="History">
  <img src="docs/images/settings-en.png" width="24%" alt="Settings">
  <img src="docs/images/updates-en.png" width="24%" alt="Updates">
</p>

## What it does

- **Offline, without limits.** The phone's own processor does the recognition. Your voice and text are not sent anywhere.
- **Works in any app.** Words appear in the text field as you speak. One tap takes them all back.
- **Accurate.** The [Shenava Rizeh](https://huggingface.co/Reza2kn) model on the [tinyasr](https://github.com/dkaraush/tinyasr) engine, with automatic punctuation.
- **Voice commands.** "New line" and "new paragraph"; "comma" and "question mark" too, if you turn that on.
- **Dictionary and shortcuts.** Teach it names and terms, or say a short phrase to type a long text.
- **Notes and history.** Find, copy and share earlier text. History stays on the phone and can be turned off.
- **Keeps itself current.** New versions of the model and engine are found, tested and installed automatically. Nothing else uses the internet, and you can turn it off.

## Install

You need Android 8 or later.

1. From this repository's Releases page, download and install the `arm64-v8a` file. If it does not install, take `universal`.
2. Open the app and allow the microphone and accessibility.
3. If the accessibility switch is greyed out, open **App info**, tap ⋮ and choose **Allow restricted settings**. Android 13 and later do this to apps from outside the Play Store.

## Use

| To | Do this |
| --- | --- |
| Start | Tap the floating icon |
| Finish | Tap the icon again, or stay silent for a few seconds |
| Talk only while you press | Hold the icon |
| Move the icon | Drag it |
| Take the text back | Tap "Undo" beside the icon, or drop the icon on ✕ while speaking |
| Hide the icon | Drop it on ✕ |
| Change the language | Tap "فا" or "EN" beside the icon while speaking |

## Build from source

You need JDK 21 and the Android SDK. The engine and model are in this repository.

```sh
./gradlew :app:assembleDebug
```

See [docs/RELEASING.md](docs/RELEASING.md) for releases and the signing key, [docs/TESTING.md](docs/TESTING.md) for testing, and [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for how it works.

## Licence

Begoo is free software under the [GNU GPL, version 3 or later](LICENSE), as its engine and model require. [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) lists the work of others in it.
