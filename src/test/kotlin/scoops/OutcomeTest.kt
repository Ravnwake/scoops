package scoops

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OutcomeTest {
    private val tasks = mapOf(
        "uk" to listOf(":app:assembleUkRelease", ":app:bundleUkRelease"),
        "de" to listOf(":app:assembleDeRelease", ":app:bundleDeRelease"),
        "fr" to listOf(":app:assembleFrRelease", ":app:bundleFrRelease"),
    )

    @Test
    fun `parses task lines with each suffix`() {
        val o = TaskOutcomes.parse(
            listOf(
                "> Task :app:preBuild UP-TO-DATE",
                "> Task :app:compile FROM-CACHE",
                "> Task :app:res NO-SOURCE",
                "> Task :app:lint SKIPPED",
                "> Task :app:sign FAILED",
                "> Task :app:assembleUkRelease",
                "Some other line",
            )
        )
        assertEquals("UP-TO-DATE", o.outcomes[":app:preBuild"])
        assertEquals("FROM-CACHE", o.outcomes[":app:compile"])
        assertEquals("NO-SOURCE", o.outcomes[":app:res"])
        assertEquals("SKIPPED", o.outcomes[":app:lint"])
        assertTrue(o.failed(":app:sign"))
        assertTrue(o.ran(":app:assembleUkRelease"))
        assertNull(o.outcomes[":app:assembleUkRelease"])
        assertFalse(o.ran(":app:nope"))
    }

    @Test
    fun `exit 0 means every flavor succeeded`() {
        assertEquals(setOf("uk", "de", "fr"), succeededFlavors(listOf("uk", "de", "fr"), tasks, TaskOutcomes.parse(emptyList()), 0))
    }

    @Test
    fun `one failed flavor and one that never ran`() {
        val o = TaskOutcomes.parse(
            listOf(
                "> Task :app:assembleUkRelease",
                "> Task :app:bundleUkRelease UP-TO-DATE",
                "> Task :app:assembleDeRelease",
                "> Task :app:bundleDeRelease",
                "> Task :app:bundleDeRelease FAILED",
            )
        )
        assertEquals(setOf("uk"), succeededFlavors(listOf("uk", "de", "fr"), tasks, o, 1))
    }

    @Test
    fun `progress counts a flavor once all its tasks appear, and fails it on any failed task`() {
        val p = BuildProgress(tasks + ("ukPlus" to listOf(":app:assembleUkPlusRelease", ":app:bundleUkPlusRelease")), "release")
        val events = listOf(
            "> Task :app:preBuild UP-TO-DATE",
            "> Task :app:assembleUkRelease",
            "> Task :app:assembleUkPlusRelease",
            "> Task :app:bundleUkRelease UP-TO-DATE",
            "> Task :app:packageDeRelease FAILED",
            "> Task :app:assembleDeRelease", // after its failure: ignored
            "Some other line",
        ).mapNotNull { p.line(it)?.let(p::event) }
        assertEquals(listOf("uk built (1/4 flavor(s) done)", "de failed (1/4 flavor(s) done, 1 failed)"), events)
        assertEquals("1/4 flavor(s) done, 1 failed", p.summary())
    }

    @Test
    fun `jvm target mismatch per flavor, or for all when the task names no flavor`() {
        val flavors = listOf("brandUK", "brandDE")
        val perFlavor = listOf(
            "Execution failed for task ':app:compileBrandUKReleaseKotlin'.",
            "> Inconsistent JVM-target compatibility detected for tasks 'compileBrandUKReleaseJavaWithJavac' (17) and 'compileBrandUKReleaseKotlin' (24).",
        )
        assertEquals(mapOf("brandUK" to JvmTargetMismatch("17", "24")), jvmTargetMismatches(perFlavor, flavors, "release"))
        val library = listOf("> Inconsistent JVM-target compatibility detected for tasks 'compileReleaseKotlin' (24) and 'compileReleaseJavaWithJavac' (17).")
        assertEquals(setOf("brandUK", "brandDE"), jvmTargetMismatches(library, flavors, "release").keys)
        assertEquals(JvmTargetMismatch("17", "24"), jvmTargetMismatches(library, flavors, "release")["brandDE"])
        assertTrue(jvmTargetMismatches(listOf("> Task :app:compileBrandUKReleaseKotlin FAILED"), flavors, "release").isEmpty())

        val hint = failureHints(perFlavor, flavors, "release", JdkInfo(java.io.File("jdk"), 25, "25", "JDK 25")).getValue("brandUK").single()
        assertEquals(
            "Java compiles for JVM 17 but Kotlin for 24: without a Kotlin jvmTarget, Kotlin follows the JDK that runs Gradle " +
                "(here JDK 25). Set jdkVersion=17 in scoops.properties or choose a JDK 17 for Gradle, or add " +
                "kotlin { jvmToolchain(17) } to the module's build.gradle.",
            hint,
        )
    }
}
