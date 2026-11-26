# Live Chat Android

Native Java/XML Android client using the existing TCP server on port 5000. It
shares the Desktop binary protocol, including `MEDIA_CHUNK` transfers with
64 KiB chunks and a 100 MiB file limit. Text, images, files, general audio, and
WAV voice messages are supported without storage permissions; selected content
is read through Android's document picker and stored in app-private storage.

Open this `android/` directory in Android Studio or build it from Windows:

```bat
gradlew.bat assembleDebug
```

Run unit tests with:

```bat
gradlew.bat testDebugUnitTest
```

Start the existing Java server on the computer before connecting. For an
emulator, use `10.0.2.2` as the server host. On a Redmi phone, use the computer's
LAN IPv4 address and ensure the phone and computer are on the same network and
TCP port 5000 is allowed through the computer's firewall. Open Live Chat on
Android and Desktop with different usernames, then try the image, file, audio,
and microphone actions in the conversation.

The Gradle build copies the existing Desktop avatars from `../src/main/resources/images/avatars` into `app/src/main/res/drawable` before resource processing.
