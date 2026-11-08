# Speech shapes, conversation reactions and phone idle flight

## Speech animation on phone and tablet

The live voice player now analyzes 20ms PCM windows and uses AudioTrack's playback
head to select the mouth opening/width. Queued audio does not animate the mouth
before playback starts. Spectral energy gives rounded/wider vowel-like shapes;
silence closes it. This is audio-driven approximation, not phoneme recognition
or a guarantee of desktop-identical articulation.

Playback packets and schedules are reset on interruption. Short writes, partial
windows, stop/release and unsigned playback-head wrap are handled. Voice format,
server protocol, voice selection and transcript handling are unchanged. The face
continues its speaking pose until buffered audio actually finishes, even if the
server already announced turn completion. Other speech paths without this live
audio driver retain the existing level fallback.

## Conversation reactions

Ghost briefly tilts with curiosity when listening begins, looks upward while
thinking, makes small gaze movements and gives a gentle nod after a spoken reply.
These are automatic state reactions; no extra buttons or model/service calls are
needed. Existing idle tricks, seasonal outfits and flying scenes are retained.

## Phone idle flight

Phone Settings → **Ghost companion**:

- **Flying idle scene while charging** (off by default) lets the main Ghost screen
  stay awake while plugged in and enter a flying idle scene.
- **Start idle flight after** chooses 1, 2, 5 or 10 minutes.
- **Preview flying Ghost** opens the scene immediately without enabling it.

The phone must be on the main Ghost screen, focused, charging and not in a voice
conversation, typed-chat thinking state or camera mode for automatic entry.
Touch, voice, camera activity, notifications routed through the announcement bus,
unplugging, a screen change or backgrounding dismisses it. The dashboard/chat view
is restored; the wake tap does not press a button underneath. Preview on battery
does not override the system's display timeout.

This is in-app animation, not a cross-app overlay or Android system screensaver.
No new permission is added. Tablet idle flight keeps its existing controls.

## Validation

Focused Kotlin/API-35 checks compile the actual avatar, speech driver and live
session sources. Server/capability collaborators and resource IDs are placeholders
for that compile check; the phone idle-controller methods are also compiled in an
Activity harness. This is not a full Gradle/APK build.

JVM tests cover silence and spectral shapes, partial windows, queue/playback
alignment, chunk continuity, interruption cleanup, playback-head wrap, old-session
ownership, reaction timing and phone idle policy, alongside existing geometry and
animation tests. Run `./gradlew testDebugUnitTest assembleDebug` in the normal
project environment before installing.

Physical-device checks remain necessary: speech timing on speaker/Bluetooth,
barge-in, long responses, stop/restart, reaction appearance, phone charging and
unplug behaviour, preview/wake, settings/camera/security dialogs and power use.
Hardware output latency can still differ from AudioTrack's reported position.

