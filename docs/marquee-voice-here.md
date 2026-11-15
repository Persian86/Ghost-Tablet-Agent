# Marquee voice on this tablet

Update Marquee and Ghost Server first, then install this tablet APK. Open the tablet's Marquee page once and sign in with your normal Marquee profile. The assistant app key stays on Ghost Server; it is never sent to the tablet WebView.

Say “play Bluey here”, “continue watching on this tablet”, “pause here”, or “resume here”. Ghost prepares the embedded player while keeping its conversation page visible. After a confirmed request, Ghost returns to Marquee when the conversation ends. You can say End if Ghost keeps listening. Playback is queued until then; a queued response does not prove the video has decoded or started.

Only the foreground tablet hub supports this handoff. Offline players, old Marquee versions, missing sign-in and unavailable targets return an error without selecting another TV. Named TV commands keep their existing behavior. An admin Marquee app key still uses the watching profile's library visibility and screen-time limits for playback here.

The browser supplies both its screen identity and current connection identity. Marquee checks both before dispatch, and the tablet confirms an actual receipt before allowing release. Commands stay in memory, require confirmation and expire after two minutes. The latest accepted command replaces an earlier one; controls which could accidentally affect an old film are rejected while a new film is queued. Ordinary conversations still pause and resume existing media.

End or Gemini cancellation cancels incomplete tool requests. Completed, confirmed requests can start when the conversation ends. Manual navigation or backgrounding discards the embedded document and pending commands. Reopening the app never replays them. Requests are not automatically retried after uncertain delivery.

Validation: local Kotlin compilation of the actual voice session and hub integration, navigation/cancellation unit tests, Node player/target/profile tests, and Python server handoff tests. GitHub checks build the complete APK and run the complete server suite. Physical tablet playback, media decoding, sign-in cookies, Gemini end-of-turn timing and Bluetooth audio require a device check.

Device check: sign in, request a known title here, verify the TV stays unchanged, verify video begins after Ghost finishes, interrupt a pending request, leave the page during preparation, test sign-out and an offline Marquee server, and confirm an ordinary weather conversation resumes the previously playing film.
