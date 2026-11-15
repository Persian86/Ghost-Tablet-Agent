# Ghost as the tablet's main interface

Ghost Hub can be selected as Android's Home app. This keeps Samsung Android,
the lock screen, system updates and other installed apps. It does not provision
a device owner, enable kiosk restrictions, unlock the bootloader or reset data.

## Set up

1. Install the development APK as an update using the same signing identity as
   your installed Ghost build. Open Ghost and complete pairing if needed.
2. Swipe down to open the page buttons, then open Settings → Ghost Home.
3. Tap **Use Ghost as Home** and select **Ghost Hub** in Android's prompt.
   If the prompt is unavailable, Ghost opens Android's Home-app settings.
4. Return to Ghost Settings to see the actual current Home-app status. Cancelling
   Android's prompt leaves your current choice unchanged.

Pressing Home brings back the dashboard; an active Ghost conversation stays
visible. Back closes the page buttons or returns to the dashboard. Back at the
dashboard stays in Ghost while Ghost is the default Home app.

Android launches its selected Home app after normal startup/unlock. Ghost does
not force an activity over the lock screen at boot or bypass the device PIN.
Existing microphone permissions and Android background restrictions still apply.

## Other apps and recovery

Swipe down → **Apps & tablet controls** opens installed apps, Android settings,
or the Home-app chooser. Press Home to return from another app. These controls
are also available on the pairing screen, so losing pairing cannot trap the user.

To restore Samsung's home screen, choose **Change Home app / return to One UI
Home**, then select **One UI Home**. Android's own Settings → Apps → Choose
default apps → Home app is another recovery route; wording varies by version.

Ghost's existing settings PIN still protects its settings categories. Tablet
controls deliberately remain accessible: this is a shared Home interface, not a
security boundary or a locked kiosk.

## Validation

Unit tests cover Home navigation across all pages, active-conversation handling
and clearing a previous media return destination. The full Android build checks
the role and settings APIs and packages the APK.

Physical SM-X620 checks still required: grant/cancel the Home role, press Home
from another app and each Ghost page, try Back, reboot/unlock, rotate the tablet,
confirm voice and media behavior, then switch back to One UI Home. No claim of
physical-device validation is made by the build alone.
