# Desktop-style acting and swoop

The native avatar now uses the desktop 7.6-second skeptical notice, anticipation,
startled recoil, curved S-swoop, banking, stretch/compression and settling beats.
GhostActing.kt ports the exact authored Hermite keys from desktop Acting.js.
Position units convert by 100; timing, angles and curve-velocity fabric inputs
remain the same. The head offset is shared by the cloth shader and face/hat
transform. Presence fades and signed playback mouth control retain priority.

The action joins occasional automatic idle clips after the initial greeting wave.
To try it immediately, long-press the main avatar and choose **Ghost swoop &
surprise** while Ghost is idle. The request crosses to the renderer through an
atomic one-shot flag. Busy or unavailable avatars show a brief explanation;
new requests are consumed only on a render frame and checked again against the
current state/season. Hiding/detaching the view clears queued requests; graphics
context recreation resets the queue, clip and face. Existing idle-flight paths,
dashboard geometry and tap-to-wake remain unchanged. Motion is local to the
avatar scene and composes with its existing flight banking.

Native targeted compilation and JVM tests cover the curve bounds, stationary
endpoints/key positions, continuous velocities, coordinated face/fabric, full
completion, voice/sleep interruption, context reset and existing speech/flight.
Exact GLES 2 shaders compile/link in the local Windows emulator ANGLE library;
pixel tests cover mouth contours, signed width, fading hem, blinking, gaze,
skeptical lids and complete vanish. This is not an installed-device validation.

The full Gradle APK/Activity build, physical phone/tablet drivers, manual menu and
idle screensaver behaviour, live voice playback and sustained battery/GPU use
remain untested for this port. Targeted compilation uses the real renderer,
face/surface and speech code, with legacy painter/theme/UI constants stubbed.
No server, emergency, security, microphone or audio pipeline source is changed.
