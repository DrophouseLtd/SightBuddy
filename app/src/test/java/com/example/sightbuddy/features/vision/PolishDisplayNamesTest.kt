package com.example.sightbuddy.features.vision

import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class PolishDisplayNamesTest {
    private fun inLanguage(tag: String, block: () -> Unit) {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag(tag))
            block()
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test fun polishNamesDoNotChangeEnglishFinnishOrUnknownIdentifiers() {
        inLanguage("pl") {
            assertEquals("kubek", CocoNames.displayName("cup"))
            assertEquals("mysz komputerowa", CocoNames.displayName("mouse"))
            assertEquals("unknown-detector-label", CocoNames.displayName("unknown-detector-label"))
            assertEquals("cup", CocoNames.spokenForms()["kubek"])
            assertEquals("person", CocoNames.spokenForms()["osobę"])
            assertEquals("mouse", CocoNames.spokenForms()["mysz komputerowa"])
            assertFalse(CocoNames.spokenForms().containsKey("mysz"))
        }
        inLanguage("en") {
            assertEquals("cup", CocoNames.displayName("cup"))
            assertTrue(CocoNames.spokenForms().isEmpty())
        }
        inLanguage("fi") {
            assertEquals("kuppi", CocoNames.displayName("cup"))
            assertEquals("cup", CocoNames.spokenForms()["kuppi"])
        }
    }

    @Test fun allExistingDetectorNamesHavePolishDisplayWords() {
        val field = CocoFinnish::class.java.getDeclaredField("NAMES")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val originalNames = field.get(CocoFinnish) as Map<String, String>
        assertEquals(80, originalNames.size)
        val polishField = CocoPolish::class.java.getDeclaredField("names")
        polishField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val polishNames = polishField.get(CocoPolish) as Map<String, String>
        assertEquals(originalNames.keys, polishNames.keys)
        val unchangedPolishWords = setOf("frisbee", "hot dog", "pizza", "zebra", "laptop")
        inLanguage("pl") {
            for (id in originalNames.keys) {
                val display = CocoNames.displayName(id)
                assertTrue(id, display.isNotBlank())
                if (id !in unchangedPolishWords) assertNotEquals(id, id, display)
            }
        }
    }
}
