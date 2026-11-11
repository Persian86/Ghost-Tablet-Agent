# Face and fabric refinement

The expressive avatar now has a shallow fabric rim around each eye and less
projecting sclera, a softer scalloped hem, and a gentle curled edge during flight.
The silhouette and topology stay compatible with existing headwear and movement.

Idle mouths interpolate width, height, curvature, offset, grin and kiss controls
through a single continuous contour. Speaking keeps the existing direct signed
playback opening/width branch: no expression easing is applied to speech input.
All parts retain the shared presence fade. Hands remain off by default.

The desktop uses 180 ms property animations between expression targets; Android
uses elapsed-time exponential easing of the same six controls, reset on graphics
context recreation. The two renderers use the same contour equations. The soft
eye rim approximates an inset socket; no physical facial rig or cloth simulation
has been added.

Validation: Blender model rebuilt; actual Windows Qt GPU preview, mouth/hem/fade,
eye blink/reopening and real menu checks passed. Android targeted compilation
and motion/geometry/speech/flight tests plus exact GLES shader and pixel checks
passed. Full packaged apps, minimum supported Qt, live audio playback, physical
phone/tablet graphics and sustained battery use remain untested for this pass.
No installed device is updated automatically.
