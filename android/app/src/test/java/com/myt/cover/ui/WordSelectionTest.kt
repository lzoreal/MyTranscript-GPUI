package com.myt.cover.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 选词口径纯逻辑：连字符、撇号、标点回退、空白/无字母。 */
class WordSelectionTest {
    @Test
    fun keeps_inner_apostrophe_and_hyphen_in_one_word() {
        val text = "A well-known author doesn't stop."
        assertEquals("well-known", WordSelection.wordAt(text, text.indexOf("known")))
        assertEquals("well-known", WordSelection.wordAt(text, text.indexOf("-")))
        assertEquals("doesn't", WordSelection.wordAt(text, text.indexOf("n't")))
        val range = WordSelection.rangeAt(text, text.indexOf("well"))!!
        assertEquals("well-known", text.substring(range.first, range.last + 1))
        // 词尾句号/连字符不吞进词面
        assertEquals("stop", WordSelection.wordAt(text, text.indexOf(".")))
        assertEquals("well-known", WordSelection.wordAt("-well-known-", 2))
    }

    @Test
    fun falls_back_to_previous_letter_on_punctuation_and_handles_empty() {
        val text = "The plates are shifting, don't they?"
        assertEquals("plates", WordSelection.wordAt(text, text.indexOf("es")))
        assertEquals("shifting", WordSelection.wordAt(text, text.indexOf(",")))
        assertEquals("they", WordSelection.wordAt(text, text.indexOf("?")))
        assertEquals("plates", WordSelection.wordAt("plates.x", 6))
        assertEquals("they", WordSelection.wordAt(text, 999))
        assertEquals("The", WordSelection.wordAt(text, -5))
        assertNull(WordSelection.wordAt("", 0))
        assertNull(WordSelection.wordAt(" — 123 ?", 3))
        assertNull(WordSelection.rangeAt(" — 123 ?", 3))
    }

    @Test
    fun words_in_enumerates_lookup_candidates() {
        assertEquals(
            listOf("The", "well-known", "don't-stop", "plates"),
            WordSelection.wordsIn("The well-known don't-stop plates."),
        )
        assertEquals(emptyList<String>(), WordSelection.wordsIn(" — 123 ? "))
    }
}