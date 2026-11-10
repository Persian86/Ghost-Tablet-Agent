# Stage 3: expressions and fluid reactions

The desktop and Android 3D character now blends its listening smile and eye width,
looks slightly upward while thinking, and gives a gentle nod with a brief warmer
smile/blush after a spoken reply. Sleeping reduces the floating motion. Reactions
are driven by Ghost's existing conversation states, not inferred user emotions.

Automatic idle gestures include a playful peek/lean and a cloth/body wiggle alongside
the existing wave, twirl, flip and bounce. The first idle greeting remains a wave;
subsequent idle choices include the two new gestures. No new controls are required.
Existing holiday accessories and Remembrance/Anzac restrictions remain in place.

When listening, speaking, thinking or sleeping begins, an ongoing trick blends out
over about 400 ms and the next idle trick is delayed. New tricks cannot begin during
those states. This avoids a mid-conversation full-body flip. Hidden desktop scenes
still reset their gesture state.

Speaking mouth opening and signed width remain the existing playback-aligned values.
The new smile applies only to the non-speaking face. The Stage 1 frame-budget and
background lifecycle controls and Stage 2 Privacy Centre are unchanged. Changes are
limited to the 3D character; legacy/tiny canvas fallback expressions are unchanged.

## Validation

- Android: updated motion/renderer compiled in the existing audio/avatar harness;
  47 phone and 27 tablet tests passed. New checks cover expression easing and settling,
  bounded peek/wiggle poses, interrupted flips, and busy/Anzac gates. Existing mesh,
  playback, mouth, privacy and greeting checks remain green.
- Desktop: real Qt Quick 3D model/state/viseme/framebuffer smoke test passed. New real
  QML checks passed for peek/wiggle, overlap and busy gates, interruption, reply smile
  settling, unchanged mouth values and hidden reset. Rendered result inspected.
  The trick regression also checks natural completion of all six gestures with
  bounded condition waits, so graphics-startup delays cannot race a fixed deadline.
- Full APK builds, physical Android GPU/animation behaviour, interactive Windows
  desktop roaming and performance/battery measurements remain untested. Existing
  backend, voice selection, microphone, server and privacy policies are untouched.

After installing, check an idle greeting, occasional new gestures, a voice reply,
talking during a trick, sleep/wake, roaming, Battery Saver, and holiday outfits.
