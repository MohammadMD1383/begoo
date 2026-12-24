# Third-party notices

Begoo is licensed under the GNU General Public License, version 3 or later (see `LICENSE`). It contains the following work of others.

| Component | Where | Author | Licence |
| --- | --- | --- | --- |
| [tinyasr](https://github.com/dkaraush/tinyasr), speech recognition engine | `engine/tinyasr`, compiled into `engine/prebuilt` | dkaraush | GPL-3.0-or-later |
| [Shenava Rizeh](https://huggingface.co/Reza2kn), speech model for Persian and English | `app/src/main/assets/model/shenava-rizeh-*.tzf` | Reza Sayar (Reza2kn) | GPL-3.0-or-later |
| [Silero VAD](https://github.com/snakers4/silero-vad), voice detection model | `app/src/main/assets/model/silero_vad.onnx` | Silero Team | MIT, `licenses/Silero-VAD-MIT.txt` |
| [Vazirmatn](https://github.com/rastikerdar/vazirmatn), typeface | `app/src/main/res/font/vazirmatn.ttf` | Saber Rastikerdar and contributors | OFL-1.1, `licenses/Vazirmatn-OFL.txt` |
| [Lucide](https://lucide.dev), icons | `app/src/main/res/drawable` | Lucide contributors, Cole Bemis (Feather) | ISC and MIT, `licenses/Lucide-ISC.txt` |

The recording the app tests updates with, `app/src/main/assets/selftest/fa.wav`, is synthetic speech made with a CC0 [Piper](https://github.com/OHF-Voice/piper1-gpl) voice ("amir").

The app also uses AndroidX, Jetpack Compose, Kotlin and kotlinx.coroutines (Apache License 2.0), which Gradle downloads when it builds.

Because the engine and the model are under the GPL, any app that includes them, this one included, has to be distributed under the GPL with its source code.
