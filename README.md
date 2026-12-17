# PicPop

A layered photo and design editor for Android 10 and up by **pixelkarma**. Start with a blank canvas or photo, then add text, shapes, image masks, patterns and effects.

[Download the latest APK](https://github.com/pixelkarma/picpop/releases/latest) · [License](LICENSE.md)

## Build

Use JDK 17 and Android SDK 35 with Build Tools 35.0.0. Run `./gradlew :app:assembleDebug` or open the project in Android Studio.

## Publish a release

Install GitHub CLI and run `gh auth login` once. Set `JAVA_HOME` and `ANDROID_HOME` if needed. The root `VERSION` file sets the Android version name, version code and GitHub release tag.

Run `./deploy.sh --bump-only` once per new version to increment `VERSION` (for example, `0.31` to `0.32`). Commit it with your changes on `main`.

Run `./deploy.sh --dry-run` to preview the version and destination. Run `./deploy.sh` to test, build, sign, push main and publish the APK with generated notes under a tag such as `v0.29`.

**Back up your signing directory securely.** The script uses `.picpop-release/` if present in the checkout, otherwise `~/.android/picpop-release/`. It contains the private key and password needed to sign updates. Keep both out of Git.
