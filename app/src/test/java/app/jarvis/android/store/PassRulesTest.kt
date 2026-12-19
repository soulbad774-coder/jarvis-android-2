package app.jarvis.android.store

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

class PassRulesTest {
    private val keys = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private val public = Base64.getEncoder().encodeToString(keys.public.encoded)

    private fun sign(text: String) = Base64.getEncoder().encodeToString(
        Signature.getInstance("SHA256withECDSA").run {
            initSign(keys.private)
            update(text.toByteArray())
            sign()
        },
    )

    @Test
    fun onlyABackendSignedUnexpiredReceiptCounts() {
        val hash = PassRules.tokenHash("token")
        val sig = sign(PassRules.receiptText("app.jarvis.android", hash, 5_000))
        assertTrue(PassRules.receiptValid(public, "app.jarvis.android", hash, 5_000, sig, now = 1_000))
        assertFalse(PassRules.receiptValid(public, "app.jarvis.android", hash, 5_000, sig, now = 6_000)) // expired
        assertFalse(PassRules.receiptValid(public, "app.jarvis.android", hash, 9_000, sig, now = 1_000)) // expiry edited
        assertFalse(PassRules.receiptValid(public, "other.app", hash, 5_000, sig, now = 1_000))
        assertFalse(PassRules.receiptValid("", "app.jarvis.android", hash, 5_000, sig, now = 1_000)) // no backend key
        assertFalse(PassRules.receiptValid(public, "app.jarvis.android", hash, 5_000, "bogus", now = 1_000))
    }

    @Test
    fun adsAreRareAndOnlyAtQuietMoments() {
        assertTrue(PassRules.adAllowed(quiet = true, adFree = false, lastShown = 0, shownToday = 0, now = PassRules.MIN_GAP_MS))
        assertFalse(PassRules.adAllowed(quiet = false, adFree = false, lastShown = 0, shownToday = 0, now = PassRules.MIN_GAP_MS))
        assertFalse(PassRules.adAllowed(quiet = true, adFree = true, lastShown = 0, shownToday = 0, now = PassRules.MIN_GAP_MS))
        assertFalse(PassRules.adAllowed(quiet = true, adFree = false, lastShown = 0, shownToday = PassRules.MAX_PER_DAY, now = PassRules.MIN_GAP_MS))
        assertFalse(PassRules.adAllowed(quiet = true, adFree = false, lastShown = 1_000, shownToday = 1, now = 2_000))
    }
}

/** A valid backend-style ECDSA receipt is accepted only for the exact app and expiry. */
class ServerReceiptTest {
    @Test
    fun signedReceiptVerifies() {
        val pair = KeyPairGenerator.getInstance("EC")
            .apply { initialize(ECGenParameterSpec("secp256r1")) }
            .generateKeyPair()
        val publicKey = Base64.getEncoder().encodeToString(pair.public.encoded)
        val hash = PassRules.tokenHash("test-token")
        val expiresAt = 4_102_444_800_000L
        val text = PassRules.receiptText("app.jarvis.android", hash, expiresAt)
        val signature = Signature.getInstance("SHA256withECDSA").run {
            initSign(pair.private)
            update(text.toByteArray())
            Base64.getEncoder().encodeToString(sign())
        }
        assertTrue(PassRules.receiptValid(publicKey, "app.jarvis.android", hash, expiresAt, signature, now = 1_000L))
        assertFalse(PassRules.receiptValid(publicKey, "other.app", hash, expiresAt, signature, now = 1_000L))
    }

    @Test
    fun fullScreenAdsAreRareAndNeverHandsFree() {
        val hour = 60 * 60_000L
        assertTrue(PassRules.interstitialAllowed(handsFree = false, adFree = false, actionsSince = 2, lastShown = 0, shownToday = 0, now = hour))
        // Never when the user can't tap to close it, never for pass holders.
        assertFalse(PassRules.interstitialAllowed(handsFree = true, adFree = false, actionsSince = 9, lastShown = 0, shownToday = 0, now = hour))
        assertFalse(PassRules.interstitialAllowed(handsFree = false, adFree = true, actionsSince = 9, lastShown = 0, shownToday = 0, now = hour))
        // At least two actions apart, 30 minutes apart, two a day.
        assertFalse(PassRules.interstitialAllowed(false, false, actionsSince = 1, lastShown = 0, shownToday = 0, now = hour))
        assertFalse(PassRules.interstitialAllowed(false, false, actionsSince = 5, lastShown = hour - 60_000, shownToday = 1, now = hour))
        assertFalse(PassRules.interstitialAllowed(false, false, actionsSince = 5, lastShown = 0, shownToday = 2, now = 10 * hour))
    }
}
