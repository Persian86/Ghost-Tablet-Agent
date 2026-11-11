# Hand-free rich Ghost avatar

Ports the desktop expressive development preview style to the existing native Android GLES renderer. No separate hands or sleeves are added. The rounded dome, blush, audio-aligned speech and existing seasonal effects remain. White sculpted eyes with dark moving pupils, blinking surface eyelids and soft raised brows match the desktop preview (DESK-TOP-AI PR #23). The drapes are shorter and rounder with deeper folds, softer fill lighting, broad billowing and stronger trailing fabric. No Blender asset or extra rendering dependency is needed on Android.

## Appearance and movement

- Slightly translucent, softly self-lit sheet with a stronger alpha fade at the hem; the existing indexed mesh is a single surface, with outward cloth culling to avoid doubled transparent surfaces.
- Independent critically damped head/drape/fabric controls. The face and head accessories use the same head pivot as the cloth shader. Flight banking/pitch drive trailing fabric; it settles after stopping rather than snapping. Optional wisp motion uses that trailing response.
- Surface eyelids hide the pupils as well as the whites. Variable blinking with occasional double blinks and stronger travel-leading gaze.
- Procedural smile, rounded o, frown, grin, kiss and open startled contours. Eye joy, curiosity, worry and surprise follow the existing clips through frame-rate-independent springs; voice interruption eases them back out. During speech, real playback opening and SIGNED width take priority. Audio processing and playback clocks are unchanged; there is no baked talking loop.
- Hand-free giggle, think, cheer, kiss, fall/get-up and complete vanish/reappear actions, alongside the existing cloth wave, twirl/bounce/peek/wiggle. Automatic vanish is limited to existing idle flight, never chosen during a stationary conversation. Listening/speaking/thinking/sleeping/remembrance gates and smooth interruption remain.

In an idle flight fade, the existing screensaver path continues, so Ghost reappears farther along that path. This does not move the entire app, relocate the clock or add desktop-style arbitrary window teleporting. A recreated surface resets transient actions before proving its first visible frame, preventing a mid-fade context recreation from leaving a blank avatar. The existing loading/fallback verification and lifecycle stops are retained.

Appearance options are stored separately on each device; this change aligns the design and behaviour, and does not add cloud preference syncing. Tiny software fallback icons retain the classic face. This is a realtime interpretation of the reference, not cinematic lighting or physical cloth simulation.

## Controls

Long-press the main conversation avatar (or the phone Home avatar) to choose Classic/seasonal accent, rose pink, soft mint or glow-in-the-dark green. The same menu toggles the trailing wisp, translucent sheet, sunglasses and bow tie, and selects automatic seasonal accessories or a manual hat. Manual hats override the existing seasonal accessory slot; automatic is the default. These per-app choices persist locally. Existing dress-up disabling still takes priority.

Idle-screen tap-to-wake is unchanged: no long-press handler is attached globally to every GhostFace. Tiny legacy canvas icons and the software fallback keep their simpler classic rendering; these richer materials apply to the native 3D avatar.

Visible, awake idle avatars use the existing 33 ms movement budget for smoother motion. Power-saving, sleeping, hidden/background and detached-view rules remain in effect. This increases visible idle rendering from the prior 50 ms cadence when power saving is off; sustained power/GPU usage needs device measurement.

## Validation and rollout limits

The real renderer, motion, mesh, face, TextureView/EGL surface, style menu and existing speech/playback source compile against Android 35 in a targeted check. Legacy painter, Season and UI constants were stubbed for that compile; the complete Activity/app and full Gradle APK were not built. The only Activity edits add a long-press listener to existing main avatars.

JVM tests include the existing mesh, expressions, reactions, speech/playback and flight tests plus new hand-free clip envelopes, interrupted vanish recovery, surface recreation visibility, travel lag/settling and 30/120 Hz consistency checks, plus face-spring timing, conversation cancellation and face reset after context recreation. The exact GLES 2 shader strings compile/link in a local Android-emulator ANGLE graphics library on Windows. Pbuffer pixel checks show distinct mouth contours, signed speech widths, a fully transparent vanished mouth/eye, blink occlusion and reopening, pupil gaze movement, and lower alpha at the hem than the crown. This is local graphics validation, not a physical Android device test.

Install the development builds on actual devices and check the main/conversation avatar, idle screensaver and wake gesture, first-frame loading, rotation/context recreation, permission/voice flows and seasonal overlays. The packaged APKs, physical phone/tablet graphics drivers, actual audio conversation, long-press UI behaviour and sustained battery use remain untested here. No server, security, messaging, voice training or emergency settings are changed.

