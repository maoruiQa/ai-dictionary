package dev.aidict.dict

import dev.aidict.model.Entry
import dev.aidict.model.Sense
import kotlin.test.Test
import kotlin.test.assertEquals

class GlossTermsTest {
    private fun terms(vararg glosses: String) =
        LookupEngine.shortGlossTerms(Entry(headword = "gehen", lang = "de", glossLang = "en", senses = listOf(Sense(glosses.toList()))))
            .map { it.first }

    @Test
    fun commasInsideParenthesesDoNotSplit() {
        assertEquals(listOf("take off"), terms("to take off (aeroplane, train)"))
        assertEquals(listOf("function"), terms("to function (of a machine, a device)"))
        assertEquals(listOf("go", "walk"), terms("to go, to walk"))
        assertEquals(listOf("房子", "住宅"), LookupEngine.shortGlossTerms(
            Entry(headword = "Haus", lang = "de", glossLang = "zh", senses = listOf(Sense(listOf("房子（建筑，楼房）；住宅"))))).map { it.first })
    }
}
