# Majic Reader

Android screen reader built with plain Java and the Android framework (no Gradle/AndroidX).

## Features
- Reads the foreground app's screen aloud with your chosen shortcut (volume keys or nav-bar button long-press).
- Automatically skips status bar/clock/notifications and non-text labels (e.g. "contact photo").
- Floating "Read aloud" button for selected text (works in apps that use custom text menus, e.g. Flutter apps).
- Floating "Stop" button while speaking.
- Uses the phone's TTS engine (e.g. SherpaTTS); switches to another installed engine (Translator) for non-English text.
- Speech speed control and auto language detection.
- Standard `ACTION_PROCESS_TEXT` handler ("Read aloud" in text selection menus where supported).

## Layout
```
AndroidManifest.xml
app.properties                  versionCode / versionName / minSdk
java/com/buddyapps/readaloud/   MainActivity, ReadAloudService, ReadTextActivity, Prefs
res/values/strings.xml
res/xml/accessibility_service_config.xml
res/drawable/ic_launcher.xml
```

## Build
Requires JDK 17, Android SDK build-tools (aapt2, d8, apksigner) and android.jar (API 36).
The included `build-apk.sh` from the Buddy android-app skill builds an APK:

```
aapt2 compile / link res -> base.apk
javac -source 8 -target 8 -classpath android.jar java/**/*.java
d8 -> classes.dex
zip into apk, zipalign, apksigner sign
```

Output: `build/app.apk`.

## Install
Enable "Install unknown apps" for your file manager / adb, then install the APK and enable
the accessibility service in Settings > Accessibility > Majic Reader.
