# Long Ghost sheet — live renderer integration

The default avatar now uses the approved Ghost Sheet 2.3 Pearl Detail silhouette: a rounded dome, a single continuous sheet, longitudinal folds and a scalloped open hem. The draped portion is 2.45 units long; the dome remains 0.94 units high. Small pointed cloth arms flow directly from the sheet, with a soft lower thumb fold. Existing waves, listening, thinking, surprise, joy and rest drive their motion; separate mitten props remain disabled.

The desktop GLB contains the exact 27,649 resting cloth vertices of the reviewed model. `tools/ghost_sheet.py` is the deterministic profile and `tools/build_ghost_model.py` rebuilds the GLB and Blender source. Android samples the same profile at 64 by 128 intervals, keeping 16-bit indices and its existing GLES 2 renderer.

The face is adapted to the live renderers: larger sapphire irises, higher and wider-set eyes, brows, a friendly open smile, a shaded lip edge and blush painted into the cloth. Eyelids cover the pupils instead of compressing whole eyes. Signed width and opening still come directly from audio playback; visual expressions do not invent speech timing. The face and cloth share the new head pivot. Native apps use their existing live gestures and movement controllers, not the Blender demo's canned speech animation.

Hem waves now travel around the folds with differing phase lag. Existing acceleration recoil and stop settling remain connected. The opaque dome and single outward surface avoid triangle-sorting bands from unsorted translucent reverse faces; the lower hem retains soft translucency. Palette colours, translucent/opaque mode, quiet/sleep budgets, conversation interruption, seasonal hats, glasses, bow ties, widgets, roaming and screensavers keep their existing controls. Accessories and framing are adjusted for the higher head and longer body.

The Blender author's ray-traced thin-film material is not imported verbatim. Qt and GLES use matching lightweight pearl, blush and hem shading. The live face also differs in topology from the offline authoring face so that existing eyelids and audio controls can be preserved.

## Checks

- `python tools/test_ghost_sheet.py`: shipped geometry matches the approved profile, correct proportions, no duplicate baked face or speech timeline.
- Existing real-Qt checks cover GLB loading, all states, visible pixels, eyelid occlusion/reopening, signed viseme widths, morph interpolation, distinct mouth contours, hem transparency and complete vanish.
- Existing motion/attention/gesture tests retain their interruption, resting and stop-settling checks.
- `python tools/test_ghost_sheet_framing.py`: 144 GPU-rendered poses across HUD, compact widget, narrow and wide layouts, with and without Santa's hat, including flips/falls, stay inside the viewport.
- Android renderers and speech/playback adapters compile against Android 35 locally. Motion/speech unit tests and exact GLES shaders are checked locally; complete app builds run through each repository's CI.

The isolated renderer tests do not verify the complete installed Windows app, physical phones/tablets, battery impact or every theme on every GPU. These still need installed-device verification. Voice, microphone, server, privacy, emergency and notification behaviour are outside this change.

## Pearl detail pass

Broader cloth-arm roots and a gentler thumb fold soften the shoulder transition without increasing mesh density. A view-dependent pink/blue pearl sheen, quieter blush, softer cloth highlights and subtle eye corneal bounce add depth. The irises have a collarette ring and a soft lid contact shadow; mouth interiors have shaded depth and rounded tongue shading. Speech contours, timing, blink masks, frame scheduling and gesture controllers are unchanged. Qt uses its existing material pipeline; GLES retains its single-pass renderer and adds no textures, lights or draw calls. These refinements still require installed-device visual/performance verification.
