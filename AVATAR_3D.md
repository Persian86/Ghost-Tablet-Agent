# Native 3D Ghost companion

The main Ghost avatar now renders an original rounded cloth character with an
OpenGL ES 2 mesh: dome, flowing side drapes, scalloped hem, glossy oval eyes,
blush and smile. Geometry follows the desktop Blender generator's proportions;
the renderer uses Android GLES directly rather than Qt, a WebView or a new engine.
There is no runtime model download or new production dependency.

## Behaviour

- Layered float/breathing motion, fabric ripples, smooth blinks and state posing.
- Automatic greeting wave, then occasional idle waves, twirls, somersaults and
  happy bounces (30–55 seconds apart). New tricks wait during listening, speech,
  thinking and sleep. Anzac suppresses tricks.
- Existing `Bus.Event.Level` and voice states still drive the face. Speaking
  mouth opening follows the real level; the old independent mouth oscillator is
  removed. This is level-driven animation, not desktop-style phoneme visemes.
- Existing `Season` data drives 3D witch/Santa/party hats, bunny ears, winter
  beanie, sunglasses, bow tie and themed badges. Birthdays remain server-managed.
  Hats turn with Ghost, and framing makes room for them. White cloth receives a
  restrained theme tint; eyes stay dark.
- Existing `SeasonParticles`, greetings, theme-off and effects-off settings are
  retained. Particle effects are not duplicated inside the 3D renderer.

This is an **in-app avatar**, not an overlay roaming across other Android apps.
It needs no draw-over-other-apps permission. The existing screens and controls
continue to instantiate `GhostFace` with the same state/level/rings/dressUp API.
Tiny views (under 120dp on either axis) use the original lightweight Canvas
renderer. Shader initialization failures also return to that renderer.

Rendering is requested at about 30fps while visible. Activity pause, hidden
views and detachment stop frame requests and pause the GL surface. EGL resources
are recreated when its context is lost. Rendering work stays off the UI thread;
the GUI hands it an immutable state/theme snapshot.

## Build and checks

### Rendering visibility correction

The hub's companion strip now measures its content height. The initial change
enlarged Ghost to 144dp but left its parent fixed at 88dp, clipping the view.
Photo-frame and night-clock overlays intentionally cover the hub and companion;
tap the tablet to return to the active dashboard before checking the avatar.

The 3D renderer now targets a transparent `TextureView` with an owned EGL worker.
Unlike the previous `SurfaceView`, it participates in the normal Android view
composition instead of relying on a hole through the hub's full-screen Canvas layers.
The Canvas fallback stays visible until EGL setup, shader creation and the first
buffer swap succeed. Recreating a texture restores the fallback while waiting.
EGL errors return to the fallback, and destroyed textures are released only after
the worker has stopped using them. Hidden/background views request no frames.

The updated view/EGL code compiles against API 35 for both packages, and the five
geometry/motion tests still pass per package. This fixes identified composition
and first-frame weaknesses, but the user's blank-view symptom has not been
reproduced on hardware. Verify on the affected tablet after rebuilding.

With the repository's normal Android Studio/SDK setup:

```sh
./gradlew testDebugUnitTest assembleDebug
```

`GhostAnimationTest` checks indexed mesh validity, outward-facing cloth normals,
completed greetings, neutral end poses, voice/sleep/Anzac gating and long pauses.

Verified in this change: production avatar, existing `GhostUi` and `Season`
sources compile together against Android API 35 with Kotlin 1.9.24/JDK 17;
five JVM geometry/motion tests pass. Both app packages were compiled separately.
Both production shader stages also pass GLSL ES 1.00 cross-stage validation with
`glslangValidator`; run `python tools/check_avatar_shaders.py` to repeat that
check when the validator is on PATH (or pass its path as the first argument).
That focused check uses resource-ID placeholders only for compilation; it is
not a full Gradle/APK build.

Not verified: full APK assembly, installation, GPU shader output, SurfaceView
composition with dialogs/camera, screen rotation/resume on hardware, live voice
timing, theme delivery and battery/performance on physical phones/tablets. A
device check is needed before release. In particular, verify that settings and
camera UI draw above the avatar and that it stops rendering in the background.

Mobile and tablet contain the same renderer/motion/mesh/view implementation in
their own Kotlin packages so each repository builds independently.

