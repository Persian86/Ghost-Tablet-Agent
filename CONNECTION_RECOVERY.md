# Stage 4: connection recovery

This stage improves the device's persistent **Ghost Server link**. AI voice sessions
have a separate connection and are not automatically restarted or replayed. Remote
commands and messages are not queued for automatic replay after a failure.

## Android

- One connection owner manages the socket and retry job. Restart invalidates the old
  attempt, cancels its socket/job and ignores stale open/message/close callbacks.
- The existing default-network callback requests an immediate restart on a network
  handoff or availability change. Only the server link is replaced, not LiveSession.
- Failed setup, including synchronous TLS-discovery failures, stays in the recovery
  loop. Malformed incoming messages do not kill the socket callback thread.
- Retries use bounded exponential delay with jitter (roughly 1, 2, 4, 8, 16, 30 seconds).
  Briefly opening and failing does not reset backoff; a connection that lasts at least
  15 seconds does. Owner approval still waits 30 seconds; revocation stops retrying
  and follows the existing re-pair flow.
- A dedicated link client bounds TCP connect to 3 seconds and the HTTP handshake read
  to 8 seconds. It is rebuilt with existing TLS/certificate settings. Long-running
  chat/tool clients keep their existing timeouts. TLS discovery and certificate
  verification remain in place before connecting, so discovery can add startup time.
- Existing connection indicators remain; retry status now includes the next delay and
  suggests checking Wi-Fi/server. Shutdown cancels connection work and the owned socket.

## Desktop

- Re-pair/reconnect requests wake a backoff or unpaired wait and close an existing socket.
  Stop does the same and marks the loop stopped through its owning event loop.
- WebSocket open/close timeouts are bounded at 8/2 seconds. TLS-discovery errors are
  caught by the retry loop rather than terminating it; stop is checked again after
  discovery/handshake. A currently pending handshake remains subject to its timeout.
- Retry jitter and stable-connection reset prevent repeated short-lived connections
  from retrying forever at the minimum delay. Invalid JSON/non-object messages are
  skipped without breaking an otherwise usable connection.

## Validation

- Six virtual-time JVM recovery tests passed per app (12 total), including network
  handoff/stale callbacks, cancelled setup, synchronous setup failures, approval and
  revocation, flapping versus stable links, malformed messages and duplicate closes.
- Focused Kotlin compilation passed for the new connection owner, actual ServerApi,
  and exact changed service connection wiring. Unrelated Android service/capability
  dependencies were substituted. The test-only coroutines dependency is pinned to
  the app's existing 1.8.1 coroutine version.
- Nine desktop tests passed, including a real localhost WebSocket hello/shutdown,
  thread-safe stop/re-pair wakeup, TLS-discovery failure, malformed messages, approval,
  revocation, backoff and stopping during discovery. No household server was contacted.
- Full APK builds, physical Wi-Fi/mobile-network handoffs, NAS outages, live pinned-TLS
  deployment and startup-time measurements remain untested. This stage does not claim
  an overall app-launch speedup or recovery of an interrupted AI-provider voice stream.

After installing, check starting with NAS off, bringing it online, switching networks,
brief Wi-Fi loss during a conversation, waiting-for-approval, server revocation and
closing/unpairing while a retry is pending. Existing privacy, recognition, animation
budgets, selected voice and playback-aligned lip sync are not changed by this stage.
