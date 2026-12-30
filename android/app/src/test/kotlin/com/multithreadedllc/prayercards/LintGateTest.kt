package com.multithreadedllc.prayercards

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Gradle runs these tests in the module folder, android/app.
class LintGateTest {
    private val script = File("../scripts/unit-tests.sh")
    private val buildFiles = listOf(File("build.gradle.kts"), File("../prayerkit/build.gradle.kts"))

    // The words of the one line that calls Gradle, which holds every task the script runs.
    private fun gradleCall(): List<String> =
        script.readLines()
            .single { "gradlew" in it && !it.trimStart().startsWith("#") }
            .split(Regex("\\s+"))

    @Test
    fun theScriptRunsLintForBothModules() {
        val call = gradleCall()
        for (task in listOf(":prayerkit:lint", ":app:lintDebug")) assertTrue(task, task in call)
    }

    @Test
    fun neitherModuleLetsALintErrorPass() {
        for (file in buildFiles) {
            val code = file.readLines().joinToString("\n") { it.substringBefore("//") }
            val hides = Regex("""\bbaseline\s*=|abortOnError""", RegexOption.IGNORE_CASE)
            assertFalse(file.path, hides.containsMatchIn(code))
        }
    }
}
