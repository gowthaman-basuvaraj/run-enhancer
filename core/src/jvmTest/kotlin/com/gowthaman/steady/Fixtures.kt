package com.gowthaman.steady

import com.gowthaman.steady.data.Parsed
import com.gowthaman.steady.data.Plan
import com.gowthaman.steady.data.PlanFile
import com.gowthaman.steady.data.PlanJson
import java.io.File
import org.junit.Assert.fail

/**
 * The real plan file is the test fixture.
 *
 * Not a hand-rolled miniature plan, deliberately. The thing that has to keep working is the
 * plan somebody is actually training on, and a fixture written to suit the code would stop
 * noticing when the code and the published schema drift apart.
 */
object Fixtures {

    const val PLAN_PATH = "plans/sub6-10k" + PlanFile.EXTENSION
    const val SCHEMA_PATH = "schema/plan.schema.json"

    /** Gradle runs tests from the module directory, so walk up to the repository root. */
    fun repoFile(relative: String): File {
        var dir: File? = File(".").canonicalFile
        repeat(6) {
            val candidate = File(dir, relative)
            if (candidate.isFile) return candidate
            dir = dir?.parentFile
        }
        fail("Cannot find $relative from ${File(".").canonicalFile}")
        error("unreachable")
    }

    fun planText(): String = repoFile(PLAN_PATH).readText()

    fun plan(): Plan = when (val parsed = PlanJson.parse(planText())) {
        is Parsed.Ok -> parsed.value
        is Parsed.Failed -> {
            fail("$PLAN_PATH does not parse:\n  " + parsed.problems.joinToString("\n  "))
            error("unreachable")
        }
    }
}
