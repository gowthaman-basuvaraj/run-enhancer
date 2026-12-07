package com.gowthaman.steady

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * No jargon in anything the user can read.
 *
 * The whole vocabulary is walk, easy, steady, fast, all out, and pickup. The user left a
 * couch-to-10K app and should not need a running forum to read this one, so the words below
 * never reach a screen -- not in a session title, not in a gate message, not in the CLI's
 * help.
 *
 * This is a product rule, and product rules that are not tests do not survive six months.
 * It scans string literals only: a comment or a KDoc may say "interval" when explaining why
 * the plan deliberately does not.
 */
class VocabularyTest {

    private val banned = listOf(
        "interval", "tempo", "threshold", "fartlek", "vo2", "lactate",
        "zone 2", "zone two", "lt1", "lt2", "aerobic capacity", "heart rate reserve",
    )

    /** Everything a person could read: the shared engine, and the desktop command surface. */
    private val sources: List<File>
        get() {
            val root = Fixtures.repoFile("settings.gradle.kts").parentFile
            return listOf(
                File(root, "core/src/commonMain/kotlin"),
                File(root, "ui/src/commonMain/kotlin"),
                File(root, "ui/src/androidMain/kotlin"),
                File(root, "cli/src/main/kotlin"),
            ).filter { it.isDirectory }
                .flatMap { it.walkTopDown().filter { f -> f.isFile && f.extension == "kt" } }
        }

    /** Double-quoted literals, which is close enough: nothing else reaches a screen. */
    private val literal = Regex("\"([^\"\\\\\\n]|\\\\.)*\"")

    @Test
    fun `no user-visible string uses running jargon`() {
        val offences = ArrayList<String>()
        sources.forEach { file ->
            file.readLines().forEachIndexed { i, line ->
                val code = line.trim()
                if (code.startsWith("//") || code.startsWith("*") || code.startsWith("/*")) return@forEachIndexed
                literal.findAll(line).forEach { match ->
                    val text = match.value.lowercase()
                    banned.forEach { word ->
                        if (text.contains(word)) {
                            offences.add("${file.name}:${i + 1} says \"$word\": $code")
                        }
                    }
                }
            }
        }
        assertTrue(
            "Jargon reached a user-visible string:\n  " + offences.joinToString("\n  "),
            offences.isEmpty(),
        )
    }

    @Test
    fun `every plan file is written in the same five words`() {
        val dir = Fixtures.repoFile(Fixtures.PLAN_PATH).parentFile
        val offences = dir.listFiles { f -> f.name.endsWith(".plan.json") }!!.flatMap { file ->
            val text = file.readText().lowercase()
            banned.filter { text.contains(it) }.map { "${file.name} uses \"$it\"" }
        }
        assertTrue(offences.joinToString("; "), offences.isEmpty())
    }

    @Test
    fun `the scan is actually looking at something`() {
        // A guard on the guard: a wrong path would make every assertion above vacuous.
        assertTrue("found no sources to scan", sources.size > 8)
    }
}
