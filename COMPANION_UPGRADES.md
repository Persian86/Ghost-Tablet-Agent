# Ghost companion upgrades

Build and validate in stages, tablet first, then carry completed behavior to the
desktop and phone. Presence-based room routing and custom firmware stay paused.

## Stage 1 — natural attention and useful visual responses

Implemented on the tablet:

- Quiet listening nods, a single acknowledgement after a final transcript and
  smoothly eased attention turns towards a relevant response card. These run on
  Ghost's existing render clock. Flight, authored tricks and lip-sync take priority.
- A weather, timers/alarms or calendar card beside Ghost on wide landscape
  screens; a smaller card below on narrow screens, with scrollable details.
- Cards follow the final user transcript. They display server snapshots, not
  invented results. Timers update from the household events and count down while
  the card is visible. Offline snapshots are labelled. No request triggers a home
  device action, camera, recording, or navigation away from the conversation.
- Close dismisses the card. A new conversation or unrelated request clears it.
  No card is saved to disk and timers stop repainting while hidden.

Stage 1 does not claim direct pupil targeting: its attention cue uses the existing
body/head turn controls. Physical tablet motion, layout and conversation checks
are still needed after installing the APK.

## Following stages

2. Carry validated character/context behavior to phone and desktop; calm the
   ambient, conversation and activity layouts while keeping the frosted design.
3. Improve measured conversation turn-taking, interruption and follow-up control
   using actual tool results and explicit device identities.
4. Connect "play here" voice requests to the tablet's embedded Marquee player;
   verify sign-in, playback, fullscreen and conversation resume on hardware.
5. Strengthen visible connection recovery and device-action confirmation.
6. Add an opt-in daily briefing and a private household inbox, with announcement
   controls and clear acknowledgement/dismissal behavior.
7. Assess offline essentials through Home Assistant and add tablet-care guidance
   plus adaptive idle rendering. Test local capabilities before claiming offline
   availability; battery charge limits remain under Android/Samsung control.

These following stages are planned, not completed by Stage 1.
