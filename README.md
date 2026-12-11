# Majic Reader

this app is VIBE CODED.  I made this for ME but am sharing it for anyone who needs or wants it. If you have a vendetta against a vibe coded abs, simply don't use it.

This is a TTS app that uses your own phones TTS to read what's on your screen.  If you don't want to send all your data to Google or some mega corporation. Or you have a de-google phone that doesn't use Google Assistant and you still want to read everything on your phone. This is the purpose of this app. It includes an automatic language detection (you must have a multilingual TTS already installed on your phone for this work) I paired mine with Sherpa TTS and translated and it works great! It offers you to select any button of your choice to read everything on your screen or you can just select specific text you want it to read. This is great if you just don't want to read long sentences, if you have eye problems and are vision impaired,  or if your driving or preoccupied but have something important you want to read but don't want to take your eyes off of the road.

-------------------------------------------------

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
The included `build-apk.sh`

```
aapt2 compile / link res -> base.apk
javac -source 8 -target 8 -classpath android.jar java/**/*.java
d8 -> classes.dex
zip into apk, zipalign, apksigner sign
```

Output: `build/app.apk`.

## Install 
Just download the APK from. releases,  
Enable "Install unknown apps" for your file manager / adb, then install the APK and enable
the accessibility service in Settings > Accessibility > Majic Reader.

download also available on Appteka 
