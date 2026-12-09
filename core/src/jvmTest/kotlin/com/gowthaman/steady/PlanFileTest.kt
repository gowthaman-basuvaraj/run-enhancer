package com.gowthaman.steady

import com.gowthaman.steady.data.PlanFile
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The file type, held together across the places that have to agree about it.
 *
 * A plan is JSON with a name of its own, so that tapping one opens Steady instead of a text
 * viewer. That promise is made in Kotlin ([PlanFile]), in the Android manifest's intent
 * filters, and in the files this repository publishes, and nothing but a test keeps the
 * three in step. The failure it exists to prevent is silent and remote: the extension gets
 * edited in one place, every build still passes, and a plan stops opening on somebody's
 * phone months later.
 *
 * Reading XML with string matching is crude, and it is the right crudeness here: the point
 * is that the literal string in the manifest is the literal string in [PlanFile].
 */
class PlanFileTest {

    private val manifest = Fixtures.repoFile("app/src/main/AndroidManifest.xml").readText()

    private val patterns: List<String>
        get() = Regex("""pathPattern="([^"]*)"""").findAll(manifest)
            .map { it.groupValues[1] }.toList()

    @Test
    fun `the manifest opens the extension this app publishes`() {
        assertTrue(
            "the manifest does not match ${PlanFile.EXTENSION}",
            manifest.contains(PlanFile.EXTENSION),
        )
    }

    /** A plan saved before the type had a name has to go on working. People keep files. */
    @Test
    fun `the manifest still opens the extension plans used to have`() {
        assertTrue(
            "the manifest no longer matches ${PlanFile.LEGACY_EXTENSION}",
            patterns.any { it.endsWith("plan${BACKSLASH}${BACKSLASH}.json") },
        )
        assertTrue(PlanFile.isPlanDocument("sub6-10k.plan.json"))
        assertTrue(PlanFile.isPlanDocument("sub6-10k.steadyplan"))
        assertTrue(!PlanFile.isPlanDocument("run-slot-2027-01.csv"))
        assertTrue(!PlanFile.isPlanDocument("notes.json"))
    }

    /**
     * Every backslash in a pattern is written twice.
     *
     * A manifest is a resource file, so aapt2 reads escape sequences in attribute values
     * before the string ever reaches the matcher: a lone backslash is eaten and the dot
     * behind it goes back to meaning "any character". Written singly the app builds,
     * installs, and quietly matches names it was never meant to.
     *
     * Checked by counting rather than by a regular expression, because a test about
     * backslashes written in backslashes is a test nobody can read.
     */
    @Test
    fun `the escapes in the patterns survive the resource compiler`() {
        assertTrue("no pathPattern in the manifest", patterns.isNotEmpty())
        patterns.forEach { pattern ->
            var run = 0
            pattern.forEach { c ->
                if (c == BACKSLASH) {
                    run++
                } else {
                    assertTrue("$pattern has a lone escape that aapt2 will eat", run % 2 == 0)
                    run = 0
                }
            }
            assertTrue("$pattern ends in a lone escape", run % 2 == 0)
        }
    }

    /**
     * One pattern reaches a name with one dot in it, and no further.
     *
     * The glob's `.*` stops at the first occurrence of the character that follows it, which
     * is the dot, so a plan called `marathon.v2.steadyplan` needs the next rung of the
     * ladder. `pathSuffix` says what is actually meant and needs API 31; this app runs from
     * 28, so the ladder is what carries it.
     */
    @Test
    fun `the pattern ladder is deep enough for a name with dots in it`() {
        val rungs = patterns.count { it.endsWith(PlanFile.EXTENSION) }
        assertTrue("only $rungs patterns for ${PlanFile.EXTENSION}", rungs >= 3)
        assertTrue(
            "pathSuffix is the right answer where it is available",
            manifest.contains("""pathSuffix="${PlanFile.EXTENSION}""""),
        )
    }

    /**
     * `pathAdvancedPattern` looks like the modern answer and is a trap: its `*` is greedy and
     * never gives anything back, so a leading `.*` swallows the whole path and the filter
     * matches nothing at all, silently, while reading as perfectly correct.
     */
    @Test
    fun `the matcher that cannot do this is not used`() {
        assertTrue(
            "pathAdvancedPattern cannot express \"ends with\"; see the manifest comment",
            // The attribute, not the word: the comment beside the filter explains at length
            // why this matcher is not used, and must go on being allowed to say so.
            !manifest.contains("android:pathAdvancedPattern="),
        )
    }

    @Test
    fun `the manifest offers the media type this app claims`() {
        assertTrue(
            "the manifest does not declare ${PlanFile.MIME}",
            manifest.contains(PlanFile.MIME),
        )
    }

    /**
     * Opening a plan while Steady is already running must arrive in the running app.
     *
     * Without this the system starts a second copy on top of the first, and the recents list
     * ends up with two Steadys that disagree about what is going on.
     */
    @Test
    fun `opening a file reaches the app that is already open`() {
        assertTrue(
            "MainActivity must be singleTask for onNewIntent to deliver the file",
            manifest.contains("""android:launchMode="singleTask""""),
        )
        val activity = Fixtures.repoFile("app/src/main/java/com/gowthaman/steady/MainActivity.kt")
        assertTrue("MainActivity must handle onNewIntent", activity.readText().contains("onNewIntent"))
    }

    /**
     * An XML comment may not contain two dashes in a row.
     *
     * The manifest merger says only "Error parsing", every build after it installs the
     * previous APK, and correct code tests as broken. It has happened twice here, both times
     * from a comment written in the prose style the rest of this repository uses.
     */
    @Test
    fun `no comment in the manifest can stop it parsing`() {
        manifest.split("<!--").drop(1).forEach { block ->
            val inner = block.substringBefore("-->")
            assertTrue(
                "a manifest comment contains a double dash:\n$inner",
                !inner.contains("--"),
            )
        }
    }

    @Test
    fun `every published plan is published under the type`() {
        val dir = Fixtures.repoFile(Fixtures.PLAN_PATH).parentFile
        val files = dir.listFiles { f -> f.isFile }!!.map { it.name }
        assertTrue("no plans found to check", files.isNotEmpty())
        files.forEach {
            assertTrue("$it should use ${PlanFile.EXTENSION}", it.endsWith(PlanFile.EXTENSION))
        }
    }

    private companion object {
        const val BACKSLASH = '\\'
    }
}
