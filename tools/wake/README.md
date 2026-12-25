# How well "Hey Ghost" is heard

318 computer-made clips of "Hey Ghost" (109 British, Australian, American and other accents, and 100 American voices), played
through made-up rooms, plus 25 minutes of other speech: 260 sentences chosen to sound like "Hey Ghost" and 240 ordinary ones.

| Setting | Close | About 2 m, echo | About 4 m, more echo | Woken by a sound-alike | Woken by ordinary speech |
|---|---|---|---|---|---|
| Before (4 guesses, boost 3, threshold .1) | 85% | 48% | 5% | 11 of 260 | 0 of 240 |
| Low (10 guesses, boost 1, threshold .1) | 91% | 59% | 11% | 12 | 0 |
| Balanced (10, 1.5, .1) | 90% | 70% | 17% | 21 | 0 |
| High (16, 1.5, .07) | 92% | 80% | 35% | 33 | 0 |

Loudness alone hardly matters; echo does. `voices.py` makes the clips (sherpa-onnx 1.12 with the vctk and libritts_r Piper voices)
and `rooms.py` plays them to the listener. Real rooms and microphones differ, so use this to compare settings, not as a promise.
