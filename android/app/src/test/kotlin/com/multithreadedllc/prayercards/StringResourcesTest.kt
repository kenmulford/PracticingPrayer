package com.multithreadedllc.prayercards

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class StringResourcesTest {
    @Test
    fun noValueNamesAnIosThingOrSaysRequest() {
        val values = values()
        assertTrue("strings.xml holds no value", values.isNotEmpty())

        val offenders = values.filter { (_, text) -> banned.any { it.containsMatchIn(text) } }

        assertEquals(emptyList<Pair<String, String>>(), offenders)
    }

    /** Every `<string>` and `<plurals>` item of the source file, as name to text. */
    private fun values(): List<Pair<String, String>> {
        val document = DocumentBuilderFactory.newInstance()
            .newDocumentBuilder()
            .parse(File("src/main/res/values/strings.xml"))
        return listOf("string", "item").flatMap { tag ->
            val nodes = document.getElementsByTagName(tag)
            (0 until nodes.length).map { index ->
                val element = nodes.item(index) as Element
                val named = if (tag == "item") element.parentNode as Element else element
                named.getAttribute("name") to element.textContent
            }
        }
    }

    private val banned = listOf(
        Regex("""iphone|ipad|face id|passcode|checkmark|\brequests?\b""", RegexOption.IGNORE_CASE),
        // Capitalised only, because "focused time in prayer" is ordinary English.
        Regex("""\bFocus\b"""),
    )
}
