package scoops

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConfigTest {
    @Test
    fun `parses aliases and options`() {
        val dir = tempDir()
        File(dir, CONFIG_FILE).writeText(
            """
            module = shop
            buildType=staging
            brandUK.alias = brand_uk
            brandDE.alias=brand_de
            outputDir=~/Releases/{project}/{date}
            jdkVersion=17
            keysDirProperty=releaseKeysDir
            keysDirEnv=RELEASE_KEYS_DIR
            keysDirRequired=TRUE
            keystoresInKeysDir=true
            empty.alias=
            """.trimIndent()
        )
        val c = loadProjectConfig(dir)
        assertEquals("shop", c.module)
        assertEquals("staging", c.buildType)
        assertEquals(mapOf("brandUK" to "brand_uk", "brandDE" to "brand_de"), c.aliases)
        assertEquals("~/Releases/{project}/{date}", c.outputDir)
        assertEquals(17, c.jdkVersion)
        assertEquals("releaseKeysDir", c.keysDirProperty)
        assertEquals("RELEASE_KEYS_DIR", c.keysDirEnv)
        assertTrue(c.keysDirRequired)
        assertTrue(c.keystoresInKeysDir)
    }

    @Test
    fun `defaults`() {
        val dir = tempDir()
        File(dir, CONFIG_FILE).writeText("brandUK.alias=a\noutputDir=  \n")
        val c = loadProjectConfig(dir)
        assertEquals("app", c.module)
        assertEquals("release", c.buildType)
        assertNull(c.outputDir)
        assertNull(c.jdkVersion)
        assertFalse(c.keysDirRequired)
        assertFalse(c.keystoresInKeysDir)
    }

    @Test
    fun `jdkVersion must be a number`() {
        val dir = tempDir()
        File(dir, CONFIG_FILE).writeText("jdkVersion=seventeen\n")
        val e = assertFailsWith<IllegalArgumentException> { loadProjectConfig(dir) }
        assertTrue("jdkVersion" in e.message!! && "seventeen" in e.message!!)
    }

    @Test
    fun `missing scoops properties`() {
        val dir = tempDir()
        val e = assertFailsWith<IllegalArgumentException> { loadProjectConfig(dir) }
        assertEquals("Missing ${File(dir, CONFIG_FILE).path}. Add it to the project root.", e.message)
        val e2 = assertFailsWith<ScoopsException> { AndroidProject.open(dir) }
        assertTrue(e2.message!!.startsWith("Missing "))
    }

    @Test
    fun `parses flavors from tasks output`() {
        val output = """
            Build tasks
            -----------
            assemble - Assemble main outputs for all the variants.
            assembleRelease - Assembles main output for all Release variants.
            assembleBrandUKRelease - Assembles main output for brandUKRelease.
            assembleBrandDERelease - Assembles main output for brandDERelease.
            assembleBrandUKReleaseUnitTest - Assembles unit tests.
            bundleBrandUKRelease - Assemble bundles for brandUKRelease.
            bundleZetaRelease - Assemble bundles for zetaRelease.
            assembleBrandUKDebug - Assembles main output for brandUKDebug.
               assembleIndentedRelease
            compileBrandUKReleaseKotlin - Compiles.
        """.trimIndent()
        assertEquals(listOf("brandDE", "brandUK", "indented", "zeta"), parseFlavors(output, "release"))
        assertEquals(listOf("brandUK"), parseFlavors(output, "debug"))
    }

    @Test
    fun `keystores grouped by flavor`() {
        val f = File(tempDir(), KEYSTORES_FILE)
        f.writeText("brandUK.storeFile=../keys/uk.jks\nbrandUK.password=s3cret!\nbrand.de.storeFile=de.jks\n")
        val k = loadKeystores(f)
        assertEquals(KeystoreEntry("../keys/uk.jks", "s3cret!"), k["brandUK"])
        assertEquals(KeystoreEntry("de.jks", null), k["brand.de"])
        assertFalse("s3cret" in k["brandUK"].toString())
        assertTrue(loadKeystores(File(tempDir(), "none.properties")).isEmpty())
    }

    @Test
    fun `gradle property`() {
        val f = File(tempDir(), "gradle.properties")
        f.writeText("releaseKeysDir=C\\:\\\\keys\norg.gradle.jvmargs=-Xmx2g\n")
        assertEquals("C:\\keys", readGradleProperty(f, "releaseKeysDir"))
        assertNull(readGradleProperty(f, "nope"))
        assertNull(readGradleProperty(File(f.parentFile, "missing"), "x"))
    }

    @Test
    fun `messages keep file and flavor names`() {
        assertEquals("No alias", "no alias".capitalizeMessage())
        assertEquals("keystores.properties is not gitignored", "keystores.properties is not gitignored".capitalizeMessage())
        assertEquals("brandFR: bad", "brandFR: bad".capitalizeMessage())
        assertEquals("Cancelled.", "cancelled.".capitalizeMessage())
    }
}
