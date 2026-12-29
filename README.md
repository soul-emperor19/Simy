# Simy

An Android study planner with focus sessions, a stopwatch, flashcards, progress tracking and optional Firebase sync.

[Download the latest Simy.apk](https://github.com/soul-emperor19/Simy/releases/latest/download/Simy.apk) · [Release history](https://github.com/soul-emperor19/Simy/releases) · [Build status](https://github.com/soul-emperor19/Simy/actions/workflows/release.yml)

## Updates

Install the APK on Android 8 or later. Users of 1.4 and earlier need the first GitHub-enabled update once. Simy checks GitHub on launch or resume and offers newer releases. Settings → Check for updates runs a manual check. Android asks for confirmation before installing an APK.

## Publishing

Push app changes to main. The workflow also supports Run workflow from main. The next version is calculated from GitHub release tags. The first release is v1.5 (Android version code 6), then v1.6 (7), and so on. Keep published tags and releases intact. The website can link directly to the permanent download URL above. No per-release URL changes are needed.

The workflow runs on standard Ubuntu runners. Signing and Firebase configuration are repository secrets. Only trusted maintainers should have write access. Review all changes to builds and workflows before merging. Never publish keystores, local.properties, Google service configuration or credentials. Releases use the existing personal signing certificate for Android upgrade compatibility.

## Local development

Use JDK 21 and Android SDK 36. Run ./gradlew assembleDebug -Ppersonal. The Firebase configuration is optional for local guest builds. To test cloud features use your own Firebase project, google-services.json and local SIMY_ADMIN_EMAIL configuration. The official update checker targets soul-emperor19/Simy. Forks need their own update source, application ID, Firebase setup and signing configuration.
