package com.myt.cover.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DictionaryLookupTest {
    @Test
    fun parsesPhoneticAndMeanings() {
        val raw = """[{"word":"this","phonetic":"/ðɪs/","meanings":[
            {"partOfSpeech":"pronoun","definitions":[{"definition":"The thing, item, etc. being indicated."},{"definition":"A second definition."}]},
            {"partOfSpeech":"determiner","definitions":[{"definition":"Being the item being indicated."}]}]}]"""
        val out = DictionaryLookup.parse(raw)
        assertTrue(out!!.startsWith("/ðɪs/\n"))
        assertTrue(out.contains("pronoun. The thing, item, etc. being indicated.; A second definition."))
        assertTrue(out.contains("determiner. Being the item being indicated."))
    }

    @Test
    fun keepsUpToFourSensesLikeWindows() {
        val meanings = (1..5).joinToString(",") {
            """{"partOfSpeech":"pos$it","definitions":[{"definition":"def$it"}]}"""
        }
        val out = DictionaryLookup.parse("""[{"word":"x","meanings":[$meanings]}]""")
        assertTrue(out!!.contains("pos4. def4"))
        assertTrue(!out.contains("pos5"))
    }

    @Test
    fun fallsBackToPhoneticsArrayAndRejectsEmpty() {
        val raw = """[{"word":"this","phonetics":[{"text":""},{"text":"/ðɪs/"}],"meanings":[{"partOfSpeech":"pronoun","definitions":[{"definition":"This one."}]}]}]"""
        assertEquals("/ðɪs/\npronoun. This one.", DictionaryLookup.parse(raw))
        assertNull(DictionaryLookup.parse("[]"))
        assertNull(DictionaryLookup.parse("not json"))
    }
}