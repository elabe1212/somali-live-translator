# Somali Live Translator — Android MVP foundation

This is an Android Studio starter project for a system-wide floating translation bubble.

## Current foundation
- Android app shell (Kotlin)
- Overlay permission flow and floating `SO` bubble
- User-approved MediaProjection session
- Android playback-audio capture for compatible apps (Android 10 / API 29+)
- Foreground notification during capture
- Explicit stop action

## Important: this is not yet a complete translator
The captured PCM audio is currently measured locally and discarded. It is **not** yet sent to speech recognition, translated, or spoken aloud. The next engineering milestone is the streaming AI pipeline and Somali TTS playback.

## Build
1. Open this folder in Android Studio (Giraffe or newer; recent version recommended).
2. Allow Gradle to sync and install the Android SDK Platform 35 if prompted.
3. Run on a physical Android 10+ device.
4. In the app, enable the floating bubble permission.
5. Start capture and approve Android's screen/audio capture prompt.
6. Test with a media app that permits playback capture.

## Android limitations
- Playback capture is subject to Android's audio playback capture policy. The source app must allow capture; some apps disable it.
- This uses MediaProjection consent and must be initiated by the user. It does not silently monitor other apps.
- This initial scaffold does not yet request runtime microphone permission, even though `RECORD_AUDIO` is declared; add the runtime permission flow before adding microphone fallback.
- Android 14+ applies stricter MediaProjection session rules. A fresh user consent flow is required for each new projection session.
- The bubble currently stops capture when tapped; start capture from the main app. A later iteration should add a proper bubble panel with start/pause/stop and volume controls.
- No audio is stored by this scaffold.

## Next milestone
Implement a low-latency backend:
1. WebSocket receives 16 kHz mono PCM chunks.
2. Streaming ASR detects language and produces partial transcripts.
3. Translation produces natural Somali in short segments.
4. Somali-capable neural TTS streams generated audio back.
5. Android queues translated audio with timestamps and offers original-audio ducking/muting.

Do not ship to production until permissions, privacy disclosures, app compatibility, latency, and Somali speech quality have been tested.
