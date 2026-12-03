package scoops

import kotlin.test.Test
import kotlin.test.assertEquals

class SigningHintTest {
    private val flavors = listOf("brandUK", "brandZA", "myBrandUK")

    private fun failure(task: String, vararg cause: String) = listOf(
        "* What went wrong:",
        "Execution failed for task '$task'.",
        *cause,
        "",
        "* Try:",
        "> Run with --stacktrace option to get the stack trace.",
    )

    @Test
    fun `wrong password in Gradle is a signing failure`() {
        val lines = failure(
            ":app:packageBrandUKRelease",
            "> A failure occurred while executing com.android.build.gradle.tasks.PackageAndroidArtifact\$IncrementalSplitterRunnable",
            "   > com.android.ide.common.signing.KeytoolException: Failed to read key brandUK from store \"C:\\keys\\uk.jks\": Keystore was tampered with, or password was incorrect",
        )
        assertEquals(setOf("brandUK"), signingFailures(lines, flavors, "release"))
    }

    @Test
    fun `bundle signing and a missing alias, with several failures`() {
        val lines = listOf("FAILURE: Build completed with 2 failures.", "", "1: Task failed with an exception.", "-----------") +
            failure(":app:signBrandZAReleaseBundle", "> No key with alias 'za' found in keystore /keys/za.jks") +
            listOf("2: Task failed with an exception.", "-----------") +
            failure(":app:compileBrandUKReleaseKotlin", "> Compilation error. See log for more details")
        assertEquals(setOf("brandZA"), signingFailures(lines, flavors, "release"))
    }

    @Test
    fun `the longest flavor name wins`() {
        val lines = failure(":app:packageMyBrandUKRelease", "> Cannot recover key")
        assertEquals(setOf("myBrandUK"), signingFailures(lines, flavors, "release"))
    }

    @Test
    fun `a signing word after the failure section does not count`() {
        val lines = failure(":app:compileBrandUKReleaseKotlin", "> Compilation error") +
            listOf("Keystore was tampered with, or password was incorrect")
        assertEquals(emptySet(), signingFailures(lines, flavors, "release"))
    }

    @Test
    fun `a missing signing property and a missing keystore file`() {
        val lines = failure(":app:validateSigningBrandUKRelease", "> Keystore file 'C:\\keys\\uk.jks' not found for signing config 'brandUK'.") +
            failure(":app:packageBrandZARelease", "> SigningConfig \"brandZA\" is missing required property \"storePassword\".")
        assertEquals(setOf("brandUK", "brandZA"), signingFailures(lines, flavors, "release"))
    }
}
