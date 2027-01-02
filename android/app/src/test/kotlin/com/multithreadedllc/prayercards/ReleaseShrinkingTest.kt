package com.multithreadedllc.prayercards

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Gradle runs these tests in the module folder, android/app.
class ReleaseShrinkingTest {
    private val buildFile = File("build.gradle.kts")
    private val properties = File("../gradle.properties")
    private val keepRules = File("src/release/keepRules/rules.keep")

    private fun code(file: File, comment: String): List<String> =
        file.readLines().map { it.substringBefore(comment).trim() }.filter { it.isNotEmpty() }

    @Test
    fun theReleaseBuildRunsR8() {
        val optimized = Regex("""release\s*\{[^}]*optimization\s*\{\s*enable\s*=\s*true""")
        assertTrue(optimized.containsMatchIn(code(buildFile, "//").joinToString("\n")))
    }

    @Test
    fun r8StaysInFullMode() {
        val compatibility = Regex("""android\.enableR8\.fullMode\s*=\s*false""")
        assertFalse(code(properties, "#").any(compatibility::containsMatchIn))
    }

    // Names and line numbers stay readable in a diagnostic log entry, which holds a class and a stack.
    @Test
    fun theKeepRulesLeaveNamesAndLineNumbers() {
        val rules = code(keepRules, "#")
        for (rule in listOf("-dontobfuscate", "-keepattributes SourceFile,LineNumberTable")) {
            assertTrue(rule, rule in rules)
        }
    }
}
