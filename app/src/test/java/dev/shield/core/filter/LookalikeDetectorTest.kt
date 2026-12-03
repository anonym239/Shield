package dev.shield.core.filter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.IDN

class LookalikeDetectorTest {
    private fun hit(domain: String) = LookalikeDetector.check(domain)

    private fun assertHit(domain: String, kind: LookalikeHit.Kind, brand: String?) {
        val h = hit(domain)
        assertEquals("$domain kind", kind, h?.kind)
        assertEquals("$domain brand", brand, h?.brand)
    }

    @Test
    fun swappedLookAlikeLetters() {
        assertHit("paypa1.com", LookalikeHit.Kind.HOMOGLYPH, "PayPal")
        assertHit("www.g00gle.de", LookalikeHit.Kind.HOMOGLYPH, "Google")
        assertHit("rnicrosoft.com", LookalikeHit.Kind.HOMOGLYPH, "Microsoft")
        assertHit("arnazon-de.shop", LookalikeHit.Kind.HOMOGLYPH, "Amazon")
        assertHit("steamcornmunity.ru", LookalikeHit.Kind.HOMOGLYPH, "Steam")
        assertHit("rn1crosoft.net", LookalikeHit.Kind.HOMOGLYPH, "Microsoft")
    }

    @Test
    fun internationalLettersThatLookLatin() {
        // "p\u0430ypal": "paypal" with a Cyrillic "a" (U+0430)
        val fake = IDN.toASCII("p\u0430ypal.com")
        assertTrue(fake.startsWith("xn--"))
        val h = hit(fake)!!
        assertEquals(LookalikeHit.Kind.HOMOGLYPH, h.kind)
        assertEquals("PayPal", h.brand)
        assertEquals("paypal.com", h.official)
        assertEquals("p\u0430ypal.com", h.unicode)
        // "apple" written only with Cyrillic letters
        assertHit(IDN.toASCII("\u0430\u0440\u0440\u04cf\u0435.com", IDN.ALLOW_UNASSIGNED), LookalikeHit.Kind.HOMOGLYPH, "Apple")
        // accent: amaz\u00f6n
        assertHit(IDN.toASCII("amaz\u00f6n.de"), LookalikeHit.Kind.HOMOGLYPH, "Amazon")
    }

    @Test
    fun mixedAlphabetsWithoutBrand() {
        assertHit(IDN.toASCII("ex\u0430mple.com"), LookalikeHit.Kind.MIXED_SCRIPT, null)
    }

    @Test
    fun brandWithLoginWordsOnForeignDomain() {
        assertHit("paypal-login-secure.com", LookalikeHit.Kind.BRAND_IMPERSONATION, "PayPal")
        assertHit("paypal.com.konto-verifizierung.top", LookalikeHit.Kind.BRAND_IMPERSONATION, "PayPal")
        assertHit("sparkasse-sicherheit.de", LookalikeHit.Kind.BRAND_IMPERSONATION, "Sparkasse")
        assertHit("dhl-zustellung.info", LookalikeHit.Kind.BRAND_IMPERSONATION, "DHL")
        assertHit("appleid-verify.net", LookalikeHit.Kind.BRAND_IMPERSONATION, "Apple")
        assertHit("secure.netflix-account-update.com", LookalikeHit.Kind.BRAND_IMPERSONATION, "Netflix")
    }

    @Test
    fun genuineSitesAreNotFlagged() {
        listOf(
            "paypal.com", "www.paypal.com", "secure.paypal.com", "paypalobjects.com", "paypal.me",
            "accounts.google.com", "accounts.google.com.br", "mail.google.com", "accounts.youtube.com",
            "update.googleapis.com", "google-analytics.com", "login.microsoftonline.com", "outlook.live.com",
            "signin.amazon.co.uk", "www.amazon.de", "amazonaws.com", "s3.eu-central-1.amazonaws.com",
            "appleid.apple.com", "icloud.com", "support.apple.com",
            "sparkasse-hannover.de", "www.sparkasse-koelnbonn.de", "banking.sparkasse-hannover.de",
            "www.volksbank-mittelhessen.de", "banking.vr.de",
            "steamcommunity.com", "store.steampowered.com", "www.kleinanzeigen.de", "dhl.de", "nolp.dhl.de",
            "example.com", "apply.com", "appie.nl", "goggle.com", "wikipedia.org", "spiegel.de",
            "login.example.org", "account.mozilla.org", "secure.example-bank.de",
        ).forEach { assertNull(it, hit(it)) }
    }

    @Test
    fun genuineInternationalNamesAreNotFlagged() {
        listOf("müller.de", "bücher.de", "яндекс.рф", "español.com", "日本語.jp").forEach {
            val ascii = IDN.toASCII(it, IDN.ALLOW_UNASSIGNED)
            assertNull("$it ($ascii)", hit(ascii))
        }
    }

    @Test
    fun confusableNeedsAtLeastOneLookAlikeSwap() {
        assertTrue(LookalikeDetector.confusable("paypa1", "paypal"))
        assertTrue(LookalikeDetector.confusable("vvhatsapp", "whatsapp"))
        assertFalse(LookalikeDetector.confusable("paypal", "paypal"))
        assertFalse(LookalikeDetector.confusable("apply", "apple"))
        assertFalse(LookalikeDetector.confusable("goggle", "google"))
    }

    @Test
    fun malformedInputIsIgnored() {
        listOf("", "com", "a..b", "xn--.com", ".").forEach { assertNull(it, hit(it)) }
    }
}
