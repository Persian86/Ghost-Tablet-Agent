# Section 3: tablet conversation flow

## Behavior

- Speaking/listening status follows queued, writing and hardware-buffered audio.
  The server finishing its generation does not mean the speaker has finished.
  Repeated playback samples do not flood the UI with duplicate state events.
- An interruption invalidates the old audio epoch, clears the queue, flushes the
  speaker/mouth driver and returns to listening. Old writers cannot decrement a
  new turn's pending packet count. Audio in an interrupted server packet is skipped.
- Gemini tool-call cancellations prevent queued calls from starting and suppress
  late responses. End blocks further dispatch. A running external request may have
  already produced an effect; this does not claim to undo such actions or retry
  them automatically. Duplicate call IDs cannot repeat an action in this session.
- Interrupting or cancelling a goodbye prevents its delayed hang-up from ending
  the resumed conversation. The visible End control still stops immediately.
- Startup checks microphone/speaker initialization and reports a usable failure.
  Ending before audio acquisition leaves other apps' audio routing alone. Partial
  acquisition and normal End restore only the route owned by this session.
- UI state, levels and transcript events recheck ownership when delivered. Old
  sessions cannot replace a new conversation's display. Transcript snapshots are
  taken once under a lock; a failed transcript save cannot crash the voice session.
- Mic transmission uses 40 ms PCM blocks rather than 100 ms, without changing
  capture rate, output rate, voice, echo cancellation or playback-driven visemes.
  Idle and goodbye deadlines use monotonic time. Audible playback counts as activity.
- The device instruction correctly identifies a shared tablet and asks the model
  to resolve follow-ups from established successful tool results, asking when
  ambiguous. This is guidance, not deterministic resolution of every spoken phrase.

These changes do not add a new cloud provider, replay tool calls on reconnect,
alter message-reading permissions or claim an action succeeded from a transcript.
Automatic Gemini voice activity detection remains in control of spoken barge-in.

## Validation

Local JVM tests cover queue/write epochs, actual playback bookkeeping, cancellation,
duplicate IDs, route acquisition/release, transcript snapshots, UI state and existing
startup deadlines. The actual LiveSession and playback adapters compile against
Android APIs with unrelated services/settings/identity adapters substituted locally.
The full Android CI build also packages the complete app.

Physical tablet/Gemini checks remain required: first Talk, End while connecting,
End while speaking, interrupt a long answer, interrupt a goodbye, then Talk again.
Check speaker/Bluetooth routing, model tool cancellation and the absence of repeated
device actions. Hardware microphone quality and end-to-end latency are not measured
by the JVM tests, and this build does not claim those checks have happened.

Protocol reference: https://ai.google.dev/api/live (server interruption, turn completion,
and toolCallCancellation).
