# Ghost idle screensaver

The tablet hub now has an in-app idle scene: a large 3D Ghost drifts around with
its clock, automatic tricks and the current seasonal outfit/effects. No extra
server settings, Android overlay permission or model download is needed.

## Settings

Open the hub's Settings → Hub screen:

- **Ghost screensaver when idle**: enabled by default for this update.
- **Start Ghost screensaver after**: 1, 2 (default), 5 or 10 minutes.

Turning on **Photo frame when idle** selects the existing photo mode instead.
Turning on Ghost screensaver selects the animated mode instead. The current
screen-on policy is preserved: by default the hub keeps the screen on while
charging. This is not an Android system DreamService and does not keep another
app or a switched-off display awake.

## Behaviour

- The hub checks inactivity every 10 seconds using a monotonic clock.
- The screensaver starts only when no voice session, night mode, announcement,
  timer ring or photo frame is active.
- A tap dismisses it without pressing a dashboard button underneath. Voice
  activity, a presence greeting, announcements and timer rings also restore the
  dashboard. Existing night-clock mode takes priority.
- The underlying dashboard avatar and particles are hidden while the scene is
  active, so duplicate renderers do not animate behind it. Pausing the activity
  stops the idle scene and its movement callback.
- Clock and hint drift with Ghost, rather than remaining fixed on the screen.
- A pending photo download rechecks the chosen mode and activity before showing
  its photo layer.

## Validation and device check

New screensaver/view code compiles against Android API 35 with the existing 3D
avatar and seasonal code. Four JVM idle-policy tests and the five existing
geometry/animation tests pass. No full Gradle/APK build or physical-device run
was performed for this change; hub/settings integration and native presentation
still require verification.

Build with `./gradlew testDebugUnitTest assembleDebug`, then install the updated
APK. In Settings choose a one-minute delay and leave the daytime dashboard idle
with no voice conversation. Check that Ghost appears within about 70 seconds,
drifts/tricks animate, a tap returns without activating a button, voice and timer
events wake it, photo mode remains available, and the night clock takes priority.



## Flying motion update

The idle companion now follows continuous wide swoops with climbing/diving and
changing speed, rather than a slow two-axis drift. Bank, pitch and yaw follow
the path's analytic velocity; a gentle scale change suggests approaching and
receding. The 3D character and accessories turn together while the clock and hint
remain upright. The path stays inside the existing screen margins and does not
change wake, night-mode, seasonal or conversation behaviour.

Three JVM flight tests check 20 minutes of bounds and scale, broad screen
coverage in both directions, and continuity without position/pose jumps. The
updated view/renderer sources compile against Android API 35. Native timing,
framing and appearance still need a check on the tablet after rebuilding.

