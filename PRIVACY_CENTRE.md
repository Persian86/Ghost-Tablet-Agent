# Stage 2: Privacy Centre

Open **Settings → Privacy → Privacy Centre**. This is one place to review the
controls Ghost already uses; it creates no duplicate privacy preference store and
adds no permission, capture, telemetry or server endpoint.

## Phone and tablet

- See Android microphone/camera permission separately from feature preferences and
  open Android app settings to grant or revoke access. Permission granted is not a
  claim that the hardware is currently recording.
- Change hands-free wake-word and household-voice recognition preferences. Turning
  hands-free off does not end an existing conversation. End conversation/camera is
  a separate deliberate action; hands-free can resume if it remains enabled.
- Phone: change the existing incoming-message announcements preference, see
  notification access and open its Android management screen. The existing
  ask-before-reading rule is displayed, not weakened. No response means no reading.
- Tablet: control hub camera presence detection and face recognition. These use the
  existing HubPrefs values and take effect on returning to the hub. A Settings PIN
  protects entry as before; the shared hub and hands-free are not locked by it.
- Turn voice matching off without implying deletion. Existing face/voice profiles
  and conversation data are reviewed on the paired Ghost Server dashboard with
  normal owner sign-in. Deleting a person there also removes their recognition
  profiles. Backups retain their own retention policy.
- Dashboard links strip URL credentials, private paths, query strings and fragments;
  device pairing keys are not put in browser URLs. Connection status describes
  configured HTTP/HTTPS and certificate pinning, not a live connectivity test.
- Status refresh stops while the page loses focus or detaches. Returning from Android
  permission settings refreshes the existing page. Back returns to Settings.

## Desktop

The modal dark Privacy Centre uses existing mute, wake-word and push-to-talk actions.
The wake-word switch is unavailable until its existing setup is ready. It shows the
camera preview state and can close that preview, without claiming to prevent future
capture requests. Windows microphone/camera permission links open operating-system
settings. Memory, AI-provider and plugin links open the existing Ghost panels.
No hardware permission or data-erasure promise is inferred from an app switch.

## Validation

- Desktop: real Qt controls and actual MainWindow integration tested. Canonical
  toggle refresh, camera-preview stop, permission targets, modal navigation and
  refresh timer cleanup passed. Screenshot reviewed at a narrow window size.
- Android: focused Kotlin compilation passed for the real SettingsPage, Ui object,
  privacy screen, ServerApi, voice preferences and exact newly added MainActivity
  methods, using Android API35/AndroidX. Unrelated service/camera/lock dependencies
  were substituted for this check. Four URL/transport tests passed per app.
- Full APK builds, physical Android navigation/permission/focus behaviour, live
  microphone/camera/provider sessions and Windows permission-page launch were not
  tested. Existing Stage 1 rendering code and consent/security engines are unchanged.

This stage does not introduce emergency monitoring, automatic alerts, new household
access levels or authentication through speaker/face matches.
