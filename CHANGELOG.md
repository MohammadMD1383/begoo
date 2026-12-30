# Changelog

## 1.0.5

- Restore the floating icon after Android drops its window or rejects a layout update
- Keep voice typing available after engine warm-up failures and accessibility reconnects

## 1.0.4

- Fix the placeholder of an empty field, such as "Message" in Telegram, being typed in front of the dictation on Android 12 and older

## 1.0.3

- Type straight into the text field, without the panel that covered the screen while speaking. The floating icon shows that Begoo is listening; tap it again to finish
- Switch the language, and undo, with a small button beside the icon
- Drop the icon on ✕ while speaking to throw the text away
- No "Typed" message any more when dictation finishes. The remaining notices can be swiped away or closed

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
