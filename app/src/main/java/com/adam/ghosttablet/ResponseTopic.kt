package com.adam.ghosttablet

/** Final user transcripts choose a read-only card, never execute a device action. */
internal object ResponseTopic {
    enum class Topic { WEATHER, TIMERS, CALENDAR }
    fun from(text:String):Topic? {
        val words=text.lowercase(java.util.Locale.ROOT).replace('’','\'').replace(Regex("[^a-z0-9']+")," ").trim()
        if(words.isEmpty() || Regex("\\b(don't|dont|do not|never)\\s+(show|open|display)\\b").containsMatchIn(words))return null
        val tokens=words.split(' ').toSet()
        // Multiple subjects are ambiguous: keep the current panel rather than guessing.
        val matches=buildList {
            if(tokens.any {it in setOf("weather","forecast","temperature","raining","rain","sunny","cloudy")})add(Topic.WEATHER)
            if(tokens.any {it in setOf("timer","timers","countdown","alarm","alarms","reminder","reminders")})add(Topic.TIMERS)
            if(tokens.any {it in setOf("calendar","agenda","appointments","appointment")})add(Topic.CALENDAR)
        }
        return matches.singleOrNull()
    }
}
