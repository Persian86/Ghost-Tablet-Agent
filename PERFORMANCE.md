# Stage 1: adaptive animation

Visible resting Ghost uses a 50 ms visual delay; sleeping or Battery Saver idle uses 100 ms. Active conversation stays at the existing 33 ms cadence. Flight/tricks use 33 ms normally or 66 ms in Battery Saver. Android power status is cached for five seconds. These delays schedule visual frames only and do not alter audio playback or its mouth-shape clock.

Fallback faces and weather now share a single cancellable redraw callback, stopped when hidden/detached/unfocused and restarted on return. Weather uses 50 ms normally and 100 ms in Battery Saver. Existing 3D activity-background handling stays intact. No new permissions, server changes, microphone changes or emergency behaviour are introduced.

Validation: focused Kotlin compilation of actual avatar/UI/renderer changes passed against Android API35 and the existing audio/avatar harness. 42 phone and 22 tablet unit tests passed, including new animation-budget checks. Full APK builds, physical lifecycle/GPU/Battery Saver tests and battery/CPU measurements remain outstanding. Check Settings/return, screen off/on, app switching, avatar fallback, idle flight and active lip sync on your devices.
