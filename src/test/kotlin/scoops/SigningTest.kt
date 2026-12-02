package scoops

import java.io.File
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SigningTest {
    private val password = "correct-horse-42"
    private val dir = tempDir("keys")

    private fun noPassword(c: KeystoreCheck) {
        (c.problems + c.warnings).forEach { assertFalse(password in it, it) }
    }

    @Test
    fun `pkcs12 and jks open with the right password and alias`() {
        for (type in listOf("PKCS12", "JKS")) {
            val f = File(dir, "ok-$type.ks")
            createKeystore(f, "brand_uk", password, type = type)
            val c = checkKeystore("uk", f, password, "brand_uk")
            assertTrue(c.problems.isEmpty(), "$type: ${c.problems}")
            assertTrue(c.warnings.isEmpty(), "$type: ${c.warnings}")
        }
    }

    @Test
    fun `wrong password`() {
        val f = File(dir, "wrong.p12")
        createKeystore(f, "brand_uk", password)
        val c = checkKeystore("uk", f, "not-the-password", "brand_uk")
        assertEquals(listOf("keystore could not be opened: wrong password or damaged file"), c.problems)
    }

    @Test
    fun `missing alias lists the real aliases`() {
        val f = File(dir, "alias.p12")
        createKeystore(f, "brand_de", password)
        val c = checkKeystore("uk", f, password, "brand_uk")
        assertEquals(listOf("alias brand_uk not found. Aliases in this keystore: brand_de"), c.problems)
        noPassword(c)
    }

    @Test
    fun `different key password`() {
        val f = File(dir, "keypass.jks")
        createKeystore(f, "brand_uk", password, keyPass = "another-pass-99", type = "JKS")
        val c = checkKeystore("uk", f, password, "brand_uk")
        assertEquals(listOf("the key password differs from the store password"), c.problems)
        noPassword(c)
    }

    @Test
    fun `certificate expiring within 90 days warns`() {
        val f = File(dir, "short.p12")
        createKeystore(f, "brand_uk", password, validityDays = 30)
        val c = checkKeystore("uk", f, password, "brand_uk")
        assertTrue(c.problems.isEmpty())
        assertEquals(1, c.warnings.size)
        assertTrue(c.warnings[0].startsWith("certificate expires on "))
    }

    @Test
    fun `cache reuses results until the file changes`() {
        val f = File(dir, "cache.p12")
        createKeystore(f, "brand_uk", password)
        val ksFile = File(dir, KEYSTORES_FILE).apply { writeText("x") }
        val cache = KeystoreCheckCache()
        val first = cache.check("uk", f, password, "brand_uk", ksFile)
        assertTrue(first.problems.isEmpty())
        // Same inputs: the stored result is used, even with a wrong password (proves no reopen).
        assertTrue(cache.check("uk", f, "wrong-password", "brand_uk", ksFile).problems.isEmpty())
        assertEquals(1, cache.size)
        // The keystore changed: opened again.
        f.setLastModified(f.lastModified() - 10_000)
        assertFalse(cache.check("uk", f, "wrong-password", "brand_uk", ksFile).problems.isEmpty())
        cache.clear()
        assertEquals(0, cache.size)
    }

    @Test
    fun `flavor checks catch a wrong password before Gradle runs`() {
        val root = fakeProject()
        val project = AndroidProject.open(root)
        createKeystore(File(root, "keys/uk.p12"), "brand_uk", password)
        createKeystore(File(root, "keys/de.p12"), "brand_de", password)
        File(root, KEYSTORES_FILE).writeText(
            "brandUK.storeFile=../keys/uk.p12\nbrandUK.password=$password\n" +
                "brandDE.storeFile=../keys/de.p12\nbrandDE.password=bad-password\n"
        )
        val keys = keysSetup(project, null, emptyMap(), tempDir("gh"))
        val checks = checkFlavors(project, listOf("brandUK", "brandDE", "brandFR"), "out", LocalDateTime.now(), keys, KeystoreCheckCache())
        assertTrue(checks[0].ok, checks[0].problems.toString())
        assertEquals("uk.p12", checks[0].keystoreName)
        assertEquals(listOf("keystore could not be opened: wrong password or damaged file"), checks[1].problems)
        assertTrue(checks[2].problems.any { it.startsWith("no alias") })
        assertTrue(checks[2].problems.any { it.startsWith("no entry") })
        checks.flatMap { it.problems + it.warnings }.forEach { assertFalse(password in it) }
        assertEquals(setOf(password, "bad-password"), loadSecrets(keys).toSet())
    }
}
