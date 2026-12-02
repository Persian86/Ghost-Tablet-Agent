package com.adam.ghosttablet

import android.os.SystemClock

/**
 * Ghost's moods on top of his usual expressions: a laugh, heart eyes, a wink, and sleepy eyes
 * late at night. Set from what's said in conversation; read by GhostFace every frame.
 */
internal object GhostMood {
    @Volatile private var mood = ""
    @Volatile private var until = 0L

    private val LAUGH = Regex("""(?i)\b(ha ?ha+|haha\w*|hehe+|lol|that's hilarious|so funny|cracking me up)\b|😂|🤣|😆""")
    private val LOVE = Regex("""(?i)\b(i love (this|that|it|you|this song|that song)|love this song|aww+|so (cute|sweet|adorable))\b|❤|😍|🥰""")
    private val WINK = Regex("""(?i)\b(just between us|our (little )?secret|nice one|you got it|cheeky|wink)\b|😉""")

    fun show(m: String, ms: Long, now: Long = SystemClock.elapsedRealtime()) { mood = m; until = now + ms }

    /** What was said (by Ghost or to Ghost): laughing, loving or winking words set the mood for a moment. */
    fun fromWords(text: String, now: Long = SystemClock.elapsedRealtime()) {
        when {
            LAUGH.containsMatchIn(text) -> show("laugh", 2600, now)
            LOVE.containsMatchIn(text) -> show("love", 3200, now)
            WINK.containsMatchIn(text) -> show("wink", 1000, now)
        }
    }

    /** The mood to show now: a recent one from conversation, else sleepy late at night while idle. */
    fun current(now: Long, hour: Int, state: String): String {
        if (now < until) return mood
        val late = hour >= 22 || hour < 6
        return if (late && state in setOf("idle", "ready")) "sleepy" else ""
    }
}
