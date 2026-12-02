package scoops

import java.io.File
import java.security.KeyStore
import java.security.PrivateKey
import java.security.UnrecoverableKeyException
import java.security.cert.X509Certificate
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.concurrent.ConcurrentHashMap

data class KeystoreCheck(
    val flavor: String,
    val problems: List<String>,
    val warnings: List<String>,
    val notAfter: Instant?,
)

const val EXPIRY_WARNING_DAYS = 90L
private val DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneId.systemDefault())

/** Expired, or expiring within 90 days. Android still installs such apps, so these never block. */
fun expiryWarnings(notAfter: Instant?, now: Instant): List<String> = when {
    notAfter == null -> emptyList()
    notAfter.isBefore(now) -> listOf("certificate expired on ${DAY.format(notAfter)}")
    notAfter.isBefore(now.plus(EXPIRY_WARNING_DAYS, ChronoUnit.DAYS)) ->
        listOf("certificate expires on ${DAY.format(notAfter)}")
    else -> emptyList()
}

/**
 * Opens the keystore with the flavor's password and checks the alias, the key and its certificate.
 * Messages never contain the password or an exception message that might.
 */
fun checkKeystore(
    flavor: String,
    storeFile: File,
    password: String,
    alias: String,
    now: Instant = Instant.now(),
): KeystoreCheck {
    val chars = password.toCharArray()
    try {
        val ks = try {
            KeyStore.getInstance(storeFile, chars) // JDK 9+: detects JKS and PKCS12
        } catch (_: Exception) {
            return KeystoreCheck(flavor, listOf("keystore could not be opened: wrong password or damaged file"), emptyList(), null)
        }
        if (!ks.containsAlias(alias)) {
            val aliases = ks.aliases().toList().sorted().joinToString(", ").ifEmpty { "(none)" }
            return KeystoreCheck(flavor, listOf("alias $alias not found. Aliases in this keystore: $aliases"), emptyList(), null)
        }
        val cert = ks.getCertificate(alias) as? X509Certificate
        val notAfter = cert?.notAfter?.toInstant()
        if (!ks.isKeyEntry(alias)) {
            return KeystoreCheck(flavor, listOf("the entry $alias is not a private key"), expiryWarnings(notAfter, now), notAfter)
        }
        val key = try {
            ks.getKey(alias, chars)
        } catch (_: UnrecoverableKeyException) {
            return KeystoreCheck(flavor, listOf("the key password differs from the store password"), expiryWarnings(notAfter, now), notAfter)
        } catch (_: Exception) {
            return KeystoreCheck(flavor, listOf("the key $alias could not be read"), expiryWarnings(notAfter, now), notAfter)
        }
        if (key !is PrivateKey) {
            return KeystoreCheck(flavor, listOf("the entry $alias is not a private key"), expiryWarnings(notAfter, now), notAfter)
        }
        return KeystoreCheck(flavor, emptyList(), expiryWarnings(notAfter, now), notAfter)
    } finally {
        chars.fill('\u0000')
    }
}

/**
 * Remembers keystore checks for this session, in memory only. The key covers every input (keystore
 * path, size and modified time, the keystores file and its modified time, the alias), so a change to
 * any of them misses the cache and the keystore is opened again. It cannot go stale.
 */
class KeystoreCheckCache {
    private data class Key(
        val store: String, val size: Long, val modified: Long,
        val keystores: String, val keystoresModified: Long, val alias: String,
    )

    private val results = ConcurrentHashMap<Key, KeystoreCheck>()

    fun check(
        flavor: String,
        storeFile: File,
        password: String,
        alias: String,
        keystoresFile: File,
        now: Instant = Instant.now(),
    ): KeystoreCheck {
        val key = Key(
            runCatching { storeFile.canonicalPath }.getOrDefault(storeFile.absolutePath),
            storeFile.length(), storeFile.lastModified(),
            keystoresFile.absolutePath, keystoresFile.lastModified(), alias,
        )
        val hit = results[key]
        if (hit != null) {
            return hit.copy(flavor = flavor, warnings = expiryWarnings(hit.notAfter, now))
        }
        val fresh = checkKeystore(flavor, storeFile, password, alias, now)
        results[key] = fresh
        return fresh
    }

    val size: Int get() = results.size

    fun clear() = results.clear()
}
