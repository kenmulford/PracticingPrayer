package com.multithreadedllc.prayercards

import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.xpath.XPathFactory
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

    @Test
    fun everyCountIsGroupedAsTheLocaleGroupsIt() {
        val placeholders = values()
            // The PIN's digits are a position among six, never a count that reaches a separator.
            .filter { (name, _) -> name != "pin_digits_entered" }
            .flatMap { (name, text) -> wholeNumber.findAll(text).map { name to it } }
        assertTrue("strings.xml holds no %d", placeholders.isNotEmpty())

        val ungrouped = placeholders
            .filter { (_, match) -> ',' !in match.groupValues[1] }
            .map { (name, match) -> name to match.value }

        assertEquals(emptyList<Pair<String, String>>(), ungrouped)

        val timesSince = otherText("times_since")
        assertEquals(
            "1,200 times since Nov 22, 2026",
            String.format(Locale.US, timesSince, 1200, "Nov 22, 2026"),
        )
        assertEquals(
            "1.200 times since Nov 22, 2026",
            String.format(Locale.GERMANY, timesSince, 1200, "Nov 22, 2026"),
        )
    }

    private fun otherText(plurals: String): String = XPathFactory.newInstance()
        .newXPath()
        .evaluate("/resources/plurals[@name='$plurals']/item[@quantity='other']", document())

    private fun document() = DocumentBuilderFactory.newInstance()
        .newDocumentBuilder()
        .parse(File("src/main/res/values/strings.xml"))

    /** Every `<string>` and `<plurals>` item of the source file, as name to text. */
    private fun values(): List<Pair<String, String>> {
        val document = document()
        return listOf("string", "item").flatMap { tag ->
            val nodes = document.getElementsByTagName(tag)
            (0 until nodes.length).map { index ->
                val element = nodes.item(index) as Element
                val named = if (tag == "item") element.parentNode as Element else element
                named.getAttribute("name") to element.textContent
            }
        }
    }

    /** A `d` placeholder, with its flags as the group. */
    private val wholeNumber = Regex("""%(?:\d+\$)?([-#+ 0,(<]*)\d*d""")

    private val banned = listOf(
        Regex("""iphone|ipad|face id|passcode|checkmark|\brequests?\b""", RegexOption.IGNORE_CASE),
        // Capitalised only, because "focused time in prayer" is ordinary English.
        Regex("""\bFocus\b"""),
    )
}
