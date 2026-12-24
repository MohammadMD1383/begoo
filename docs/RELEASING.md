# Releasing Begoo

## Once: the signing key

Android only installs an update that is signed with the same key as the app it replaces, and Begoo only trusts an engine or model list signed with that key too. **If you lose the key, installed copies can never be updated again.** Keep a backup outside the repository.

Run `scripts/setup-signing.sh`. It asks for a password and makes `~/android-keys/androidDev.begoo.jks`, or uses that file if it exists. To keep the key elsewhere, set `BEGOO_KEYSTORE` to its path. The password is not saved, so keep it in a password manager.

GitHub needs the key as four repository secrets. With the [GitHub CLI](https://cli.github.com) signed in, `scripts/setup-signing.sh` sets them for you. By hand, under **Settings → Secrets and variables → Actions → New repository secret**:

| Secret | Value |
| --- | --- |
| `SIGNING_KEYSTORE_BASE64` | output of `base64 -w0 ~/android-keys/androidDev.begoo.jks` (macOS: `base64 -i` and the path) |
| `SIGNING_STORE_PASSWORD` | the key's password |
| `SIGNING_KEY_ALIAS` | `begoo` |
| `SIGNING_KEY_PASSWORD` | the same password |

Then check two settings:

- The repository is **public**. Phones download engine updates from its releases without signing in, and the GPL asks for the source to be available anyway.
- **Settings → Actions → General → Workflow permissions** is set to **Read and write**, if GitHub restricts it.

## A new version of the app

1. In `app/build.gradle.kts`, raise `versionCode` by one and set `versionName`. Add the changes to `CHANGELOG.md`.
2. Commit, then tag and push:

   ```sh
   git tag v1.0.1
   git push origin main v1.0.1
   ```

The **Release** workflow tests, builds and signs the APKs, publishes them as a GitHub release, and tells installed apps about it. The app shows a notice with a link; Android does not let an app replace itself silently.

## New engines and models

These need nothing from you. The **Engine and model updates** workflow runs every day:

1. It compares `engine/tinyasr` with tinyasr's repository, and the bundled model with the newest `Shenava-Rizeh-v*` on Hugging Face.
2. It builds a new engine for the three processor types, and checks on a real sentence that the engine and model still understand speech.
3. It commits what passed, signs the list and publishes it as the release called `components`.

Installed apps look there and on Hugging Face (weekly unless changed in the app), download what is newer, test it in a separate process, and only then switch to it. If the new part later crashes, they go back to the one inside the APK.

You can start the workflow by hand from the **Actions** tab. It should run once right after you add the secrets, so that the `components` release exists. GitHub pauses scheduled workflows in repositories without any activity for 60 days, and emails you before it does.

This trusts tinyasr's author: what they push reaches users once it passes the check. To review first, remove the `schedule` lines from `.github/workflows/updates.yml` and start the workflow yourself after reading their changes.

If a new tinyasr changes its C interface, the build fails, GitHub emails you, and nothing is published. Adapt `engine/bridge/begoo_bridge.c`. If you change a function between the bridge and Kotlin, raise `BRIDGE_ABI` in both `begoo_bridge.c` and `NativeEngine.kt`; older apps then skip that engine until they are updated.

## Which repository the app asks

Builds on GitHub use their own repository. Builds on your computer use the `origin` remote. To fix it to one address, set `begoo.repo=owner/name` in `gradle.properties`. Without any of these, the app still gets new models from Hugging Face, but no engines.

## Building a release on your computer

```sh
./gradlew :app:assembleRelease
```

The APKs are in `app/build/outputs/apk/release`. They are signed with your computer's debug key: fine for trying out, not for handing out. To sign them with the real key, put a `signing.properties` next to `README.md`. Git ignores it, but it holds the password in plain text, so delete it afterwards:

```properties
storeFile=/home/you/android-keys/androidDev.begoo.jks
storePassword=...
keyAlias=begoo
keyPassword=...
```
