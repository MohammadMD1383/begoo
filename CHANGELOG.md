# Changelog

## 1.0.2

- Keep the accessibility service running in the foreground (`specialUse`) so closing Begoo from Recents does not kill or break voice typing
- Guard overlay window updates, Android 14+ broadcast receiver registration, and accessibility IPC callbacks against crashes across reconnects and app closes

## 1.0.1

- Fix crash when switching dictation language from the floating panel
- Keep the floating panel steady across a language switch without flickering
- Show the typing setup prompt if the accessibility service is stopped or malfunctioning

## 1.0.0

First release.

- Offline dictation in Persian and English with Shenava Rizeh 1.6 and tinyasr
- Floating icon that types into the text fields of any app
- Notes, history, personal dictionary and shortcuts
- Spoken commands and punctuation
- Automatic updates of the speech engine and model
