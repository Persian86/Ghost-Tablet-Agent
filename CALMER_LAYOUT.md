# Section 2: calmer tablet presentation

The frosted Home dashboard and animated weather remain in place. **Settings →
Companion → Calmer Home** (on by default) removes floating seasonal decorations
over Home; hats/outfits and the weather animation are unchanged. Turn it off to
restore those decorations. Cameras, the floor plan and Marquee keep their full
activity views.

The Ghost conversation now uses a small status heading and an unobstructed stage.
The repeated app masthead disappears on this page, while swipe-down navigation
and the End conversation button remain available. Manual Gestures is shown while
idle rather than occupying space during a conversation.

Response cards adapt to the space left after controls and captions are measured:

- Wide landscape puts a bounded-width supporting card beside Ghost.
- Tall/narrow space puts the card below Ghost.
- Short windows use a compact card with **Details** and **Close**. Details opens
  a readable snapshot; its timer values do not tick inside the dialog.
- Closing or disabling cards restores their stage space to the same attached
  avatar. There is no renderer replacement or legacy-character transition.

Blank captions take no space. Current captions use a quiet background and fewer
visible lines on short or large-font displays. Tap them to read the full current
user/assistant text. The existing captions switch still hides them entirely.

Validation covers the dimension policy across small, landscape, portrait and
large-font windows; prior navigation/attention regressions; integration compilation
and the complete Android CI build. Physical Samsung tablet checks remain needed:
rotation/window resizing, maximum font size, compact Details/Close, caption reading,
End, top-edge navigation, and returning from cameras/floor plan/Marquee. This change
does not alter voice startup, playback, microphone permissions or server actions.
