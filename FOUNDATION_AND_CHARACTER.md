# Ghost foundation and character improvements

## Behaviour and controls

Ghost's movement temperament is Playful, Calm or Quiet. Preferences persist
locally; switching modes eases the movement energy rather than snapping it.
Quiet suppresses automatic tricks, while explicit gestures remain available.
Calm chooses smaller actions with longer gaps. Selection excludes the last three
gestures in the current character instance. Recent actions and cooldowns survive
desktop view hiding; this is not a cloud personality/identity service.

Attention shifts let the eyes lead the head. Listening centres the gaze, and
small nods follow a pause after activity in the existing microphone level feed,
with a cooldown. Silence alone does not trigger a nod. Flight keeps the gaze
focused through the existing travel controls instead of adding idle glances.
Speaking still owns mouth opening and signed width directly. No new sensors,
transcript sentiment analysis, voice change or identity permissions are added.

Desktop: right-click the roaming avatar > Character appearance > Movement
temperament. The same saved settings apply to HUD/widget/roaming views. Settings
are validated on load; bad values/files fall back to defaults. Quiet uses a
slower idle update loop; sleeping uses ten updates per second.

Android: long-press the main avatar > Movement temperament. A read-only build
label is in that menu. Quiet idle and power-saving movement use lower animation
budgets. Appearance/season preferences are cached between updates and invalidated
when a menu choice changes. Tablet screensaver movement honours the same power
budget. Its existing optional presence callback can request a greeting wave,
without speaking or interrupting a conversation.

## Reliability and source maintenance

Android keeps a visible fallback while retrying graphics after 2, 5 and 15
seconds. After three retries it keeps the fallback rather than looping. A
briefly visible frame does not reset the budget; sustained visibility does.
Queued actions are still dropped on hide/detach and context recreation.

Eight common Android avatar classes now have canonical templates in
DESK-TOP-AI/shared/android-avatar. The standalone app files are generated copies;
there is no network fetch in a Gradle build. Update the templates and run:

```
python tools/sync_android_avatar.py --mobile /checkout/mobile --tablet /checkout/tablet
python tools/sync_android_avatar.py --mobile /checkout/mobile --tablet /checkout/tablet --check
```

Each app records template hashes in avatar-source.json. Its
`python tools/check_avatar_source.py` detects independent edits. This is explicit
shared-source generation, not a linked Gradle library or automatic cloud sync.
Platform-specific lifecycle/UI adapters remain in their own app projects.

## Builds and release signing

Desktop shows version 0.2.0 and a source revision in its title and roaming menu.
`tools/stamp_build.py` stores CI's revision in the packaged asset directory.
Android shows version/revision in the character menu. CI supplies the revision
and a monotonic minute-based build code; local builds use the same convention,
and -Pghost.versionCode / -Pghost.revision can override it.

Development APKs retain debug signing. Release APKs no longer silently use the
debug key. Supply a private keystore using these external build inputs:

```
GHOST_KEYSTORE=/private/path/ghost-release.jks
GHOST_KEYSTORE_PASSWORD=...
GHOST_KEY_ALIAS=...
GHOST_KEY_PASSWORD=...
```

The keystore path may also use -Pghost.keystore. Do not commit credentials.
Existing debug-signed installations should continue using development builds;
a different signing key is not an in-place update for an existing installation.
No release key is generated, read or uploaded by these changes.

New GitHub checks run shared-source validation, Android unit tests/full debug
APK builds, desktop behaviour/preferences checks and a full PyInstaller package.
They upload development artifacts, not releases or automatic device updates.

## Validation and limits

Local checks include actual Windows Qt renders/interruption/signed mouth,
behaviour timing and preference persistence; targeted Android source compilation,
83 JVM tests and exact GLES shader/pixel checks; shared generation/divergence
checks; and the server suite (120 passed, one skipped). Targeted Android checks
use real renderer/Face/surface/speech files, with legacy painter/theme/UI/build
constants stubbed. Full app builds belong to the new CI checks and must pass
before rollout. They have not been substituted by targeted compilation.

Installed phone/tablet graphics recovery, presence greeting, manual settings,
live audio, packaged desktop operation and sustained battery/GPU measurements
remain device checks. No installed app, running server or release signing has
been changed automatically.
