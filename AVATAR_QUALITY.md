# Ghost character quality pass

This update refines the existing character across desktop, mobile and tablet. It keeps the approved silhouette and hand-free default.

## Visual changes
- Blue/teal irises with a dark outer ring, restrained radial fibres, a darker pupil, two catchlights and gently shaded sclera. Eyelids still cover the entire iris/pupil when blinking.
- Blink closes faster and reopens more softly. Smaller continuous eye drift lets the existing held attention glances read more clearly.
- Subtle lower-fold shading, softer cloth roughness and a feathered translucent hem. Opaque mode still preserves a solid sheet edge.
- Bounded secondary fabric recoil follows changes in travel, then settles. Head and face retain their critically damped controls. There are no new canned speech mouth cycles.

## Timing and power
Android 3D frames now use Choreographer rather than a drifting delayed redraw. A phase-preserving cadence targets about 60 updates/second on 60/90/120Hz displays and avoids unnecessarily running at 120fps. The render worker still queues at most one frame. Battery saving retains slower conversation/motion rates; sleeping, compact icons and hidden views retain reduced or cancelled work.

These are targets, not measured device performance guarantees. Actual frame delivery depends on the GPU, resolution, thermal conditions and OS scheduling. Desktop uses its existing render clock; bounded secondary motion is checked from 15 to 120fps. The desktop sleeping clock now accepts the full 100ms rest interval instead of discarding half of it.

## Existing behavior
Playback still exclusively drives the mouth opening and signed viseme width. Existing attention, gestures, busy interruption, themes, accessories, quiet/calm modes, saved preferences, screensavers and mobile Settings-return handover remain in place. No voice, server, calling, microphone or permission behavior is changed. No new external assets or model downloads are required.

The canonical Android files remain in DESK-TOP-AI/shared/android-avatar. The generator now includes display-clock/cadence helpers; app receipts are regenerated, so each app still builds independently without fetching shared code.

## Verification and preview
- Actual Qt 3D rendering tested locally: model/state output, new iris pixels, blink occlusion/reopening, distinct mouth contours, signed speech widths, translucent hem, vanish, gesture interruption, hidden pause, fabric trailing and settling.
- Exact Android GLES shaders compiled/linked and exercised through a local ANGLE OpenGL ES context. Pixel checks cover mouth contours, signed widths, eye blink/gaze/vanish and alpha.
- Motion/cadence unit checks cover bounded recoil and settling at 15–120fps, asymmetric blink timing, 60fps cadence on 60/90/120Hz display clocks and sleep pacing.
- Both native Android avatar implementations compile against Android 35 locally with theme/constants stubbed. Full Android builds/unit tests, shader validation and the desktop package build run in GitHub CI.
- Installed Android devices, actual battery/thermal impact, high-refresh screen behavior and the complete installed desktop app still need local verification. Graphics tests use real local rendering, not live phone/tablet hardware.

From the desktop checkout, render a fixed-step review with:
`python tools/render_ghost_quality.py --output work/ghost-quality`

This renders the real scene to PNG/GIF for idle, travel, stop/settling and wave. The GIF is a 30fps review capture, not a device performance measurement. It does not connect to a server or open a microphone.

