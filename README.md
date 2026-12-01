# Phone Finder

Yell a trigger phrase anywhere in the house and the phone plays a loud jingle,
even on silent.

## Install on a phone

1. On the phone, open
   **https://github.com/howardenrollengine/PhoneFinder/releases/latest/download/PhoneFinder.apk**
2. When Chrome asks, allow it to **install unknown apps**, then tap Install.
   (Play Protect may warn about an unrecognized app — choose "Install anyway".)
3. Open Phone Finder, set a phrase, tap **Start listening**, and allow the mic
   and notifications. Then tap **Allow background use**.

New versions install over the old one through the same link, with settings kept.

## How it works

- `ListenerService` is a microphone foreground service (persistent notification,
  green mic dot). It runs [Vosk](https://alphacephei.com/vosk/) fully offline with
  a grammar of just the trigger phrase plus `[unk]`, so nothing leaves the phone.
- On an end-of-utterance match it pauses the mic and `Jingle` plays a synthesized
  arpeggio on the **alarm** stream at max volume for 30 s (or until "Found it").
- The phrase is stored in SharedPreferences and can be changed live.

## Build

Open the folder in Android Studio and hit Run. The first build downloads the
~40 MB speech model into `app/src/main/assets/model-en-us/` (gitignored).

Release builds are signed with a key kept outside the repo. Set
`PHONEFINDER_KEYSTORE` and `PHONEFINDER_KEYSTORE_PASSWORD` in
`~/.gradle/gradle.properties`, then `./gradlew assembleRelease`. Without them the
release APK is unsigned.

## Setting it up on the phone

1. Install, open, tap **Start listening**, and allow microphone + notifications.
2. Tap **Allow background use** (battery optimization exemption).
3. Samsung: Settings → Apps → Phone Finder → Battery → **Unrestricted**.
4. Test from other rooms. The "Last heard" line shows what the recognizer
   picked up, which helps you tune the phrase.

## Known limits

- After a reboot or if Android kills it, she must open the app again; Android 14+
  doesn't allow a mic service to start itself from the background.
- Phrases should be 2–4 ordinary English words; words not in the model's
  vocabulary are silently dropped.
- Alarms play through Do Not Disturb unless DND is set to block alarms.
- While she's on a call, another app owns the mic and it can't listen.
