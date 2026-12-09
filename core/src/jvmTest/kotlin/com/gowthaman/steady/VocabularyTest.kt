package com.gowthaman.steady

import com.gowthaman.steady.data.Parsed
import com.gowthaman.steady.data.Plan
import com.gowthaman.steady.data.PlanFile
import com.gowthaman.steady.data.PlanJson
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
        val offences = dir.listFiles { f -> PlanFile.isPlanDocument(f.name) }!!.flatMap { file ->
            val text = file.readText().lowercase()
            banned.filter { text.contains(it) }.map { "${file.name} uses \"$it\"" }
        }
        assertTrue(offences.joinToString("; "), offences.isEmpty())
    }

    /**
     * A plan that uses a word has to say what the word means.
     *
     * The five efforts are the whole vocabulary, which only works if every plan carries its
     * own definitions: the breath test for how to hit it, and the purpose for why it is
     * there. Settings and `steady paces --why` render exactly these, so a zone with either
     * one missing becomes a blank line in front of somebody who went looking for help.
     */
    @Test
    fun `every plan explains every effort it uses`() {
        val offences = ArrayList<String>()
        publishedPlans().forEach { (name, plan) ->
            plan.anchor.zones.forEach { zone ->
                val breath = zone.breathTest?.trim().orEmpty()
                val purpose = zone.purpose?.trim().orEmpty()
                if (breath.isEmpty()) offences.add("$name/${zone.key} has no breath test")
                if (purpose.isEmpty()) {
                    offences.add("$name/${zone.key} does not say what it is for")
                } else {
                    // A sentence, not a label repeated back: "Easy -- easy running" helps
                    // nobody, and is what gets typed when a field has to be filled in.
                    if (!purpose.endsWith(".")) offences.add("$name/${zone.key} is not a sentence")
                    if (purpose.length < 25) offences.add("$name/${zone.key} says too little")
                    if (purpose.equals(zone.label, ignoreCase = true)) {
                        offences.add("$name/${zone.key} only repeats its own label")
                    }
                }
            }
        }
        assertTrue(offences.joinToString("; "), offences.isEmpty())
    }

    /**
     * The vocabulary card has to use the word the sessions use.
     *
     * This failed for months on the one word it mattered for. A session reads "Pickups", and
     * Settings listed that effort as "Quick and relaxed" -- a perfectly good description of
     * it, and not the word anybody was looking up. Somebody who wondered what a pickup was
     * went to the one screen that explains the vocabulary and did not find it.
     *
     * So: a zone's label contains the word it is keyed by. Then the thing on the session
     * screen and the thing in the list of words are the same word.
     */
    @Test
    fun `every effort is labelled with the word the sessions use`() {
        val offences = ArrayList<String>()
        publishedPlans().forEach { (name, plan) ->
            plan.anchor.zones.forEach { zone ->
                if (!zone.label.lowercase().contains(zone.key.lowercase())) {
                    offences.add("$name: \"${zone.label}\" is the entry for \"${zone.key}\"")
                }
            }
        }
        assertTrue(offences.joinToString("; "), offences.isEmpty())
    }

    private fun publishedPlans(): List<Pair<String, Plan>> {
        val dir = Fixtures.repoFile(Fixtures.PLAN_PATH).parentFile
        return dir.listFiles { f -> PlanFile.isPlanDocument(f.name) }!!.sortedBy { it.name }
            .map { file ->
                when (val parsed = PlanJson.parse(file.readText())) {
                    is Parsed.Ok -> file.name to parsed.value
                    is Parsed.Failed -> throw AssertionError("${file.name}: ${parsed.problems}")
                }
            }
    }

    @Test
    fun `the scan is actually looking at something`() {
        // A guard on the guard: a wrong path would make every assertion above vacuous.
        assertTrue("found no sources to scan", sources.size > 8)
    }
}
