package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test

class GeminiModelTest {
    @Test fun only_newer_voices_need_tools_that_ask_to_be_waited_for() {
        for (m in listOf("gemini-3.8-live", "models/gemini-3.8-live", "gemini-3.8-live-extended-thinking", "gemini-3.10-live", "gemini-4-live")) assertTrue(m, GeminiModel.waitsNot(m))
        for (m in listOf("gemini-3.1-flash-live-preview", "models/gemini-2.5-flash-native-audio-preview-12-2025", "gemini-3.8-flash", "", "test")) assertFalse(m, GeminiModel.waitsNot(m))
    }
}
