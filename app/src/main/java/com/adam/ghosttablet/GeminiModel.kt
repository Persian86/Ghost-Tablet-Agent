package com.adam.ghosttablet

/** What differs between the voice models. No Android in it, so it can be tested. */
internal object GeminiModel {
    /** Used only until Ghost Server has said which one to use. */
    const val LIVE = "gemini-3.8-live"
    private val NAME = Regex("""^(?:models/)?gemini-(\d+)(?:\.(\d+))?.*live""")

    /** From 3.8 on, Gemini talks on while a tool is still running unless the tool says it should wait. */
    fun waitsNot(model: String): Boolean {
        val m = NAME.find(model) ?: return false
        val major = m.groupValues[1].toInt()
        return major > 3 || major == 3 && (m.groupValues[2].toIntOrNull() ?: 0) >= 8
    }
}
