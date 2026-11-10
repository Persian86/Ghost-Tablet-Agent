# Optional voice recognition

Install the matching GHOST-SERVER voice-enrolment update first. See [server setup, retention and validation](https://github.com/Persian86/GHOST-SERVER/blob/feature/household-voice-enrolment/VOICE_ID.md).

Settings → Voice → Learn or re-record a voice records four prompted phrases for an existing Visual ID person with owner approval. On tablet the optional prompt also follows face enrolment. Setup speaks each phrase, then records six seconds when you tap Record. Skip is available. Permission refusal and interrupted uploads are retryable.

Recognition is off by default. Completing setup enables it on this device. The Recognise household voices switch controls it. Short samples go only to your Ghost Server while voice conversations are active; matching saves voice embeddings rather than recordings. This personalises who Ghost is talking to; it does not train speech-to-text, change Ghost's voice, authenticate anyone or approve private messages. Unknown speakers stay unknown.

Focused recording-screen/API and live-session Kotlin compilation passed. Existing regression tests passed (39 phone, 19 tablet); full APK and physical device microphone/TTS/household recognition testing remain outstanding.
