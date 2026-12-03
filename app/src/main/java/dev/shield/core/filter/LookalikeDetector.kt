package dev.shield.core.filter

import java.net.IDN
import java.text.Normalizer

/** A domain that imitates a well-known site. */
data class LookalikeHit(
    val kind: Kind,
    /** Name of the imitated brand (null: mixed alphabets without a known brand). */
    val brand: String? = null,
    /** The brand's real address, e.g. "paypal.com". */
    val official: String? = null,
    /** How the address looks in the browser if it uses international characters (punycode). */
    val unicode: String? = null,
) {
    enum class Kind {
        /** Swapped look-alike letters: paypa1, rnicrosoft, g00gle, a Cyrillic "a" (U+0430), amazon with "ö". */
        HOMOGLYPH,

        /** Latin mixed with Cyrillic/Greek letters in one name – a known spoofing trick. */
        MIXED_SCRIPT,

        /** Brand name plus "login", "konto", "verify" … on a domain that does not belong to the brand. */
        BRAND_IMPERSONATION,
    }
}

/**
 * Detects fake addresses of well-known sites, on the device and without any online lookup.
 * Used only to warn (the user can always open the site), and the rules are kept narrow on purpose:
 * a brand name alone, a strange top-level domain or a long name is never enough.
 */
object LookalikeDetector {
    private class Brand(
        val name: String,
        val official: String,
        /** Labels or hyphen parts that stand for the brand, e.g. "icloud" for Apple. */
        val tokens: Set<String>,
        /** Regional banks: "sparkasse-hannover.de" is genuine. */
        val regional: Boolean = false,
        val extraOfficial: Set<String> = emptySet(),
    )

    private val BRANDS = listOf(
        Brand("PayPal", "paypal.com", setOf("paypal")),
        Brand("Amazon", "amazon.de", setOf("amazon")),
        Brand("Apple", "apple.com", setOf("apple", "icloud", "itunes", "appleid")),
        Brand("Google", "google.com", setOf("google", "gmail", "youtube")),
        Brand("Microsoft", "microsoft.com", setOf("microsoft", "outlook", "hotmail", "office365", "onedrive", "xbox")),
        Brand("Facebook", "facebook.com", setOf("facebook")),
        Brand("Instagram", "instagram.com", setOf("instagram")),
        Brand("WhatsApp", "whatsapp.com", setOf("whatsapp")),
        Brand("Netflix", "netflix.com", setOf("netflix")),
        Brand("Spotify", "spotify.com", setOf("spotify")),
        Brand("eBay", "ebay.de", setOf("ebay")),
        Brand("DHL", "dhl.de", setOf("dhl")),
        Brand("DPD", "dpd.de", setOf("dpd")),
        Brand("Hermes", "myhermes.de", setOf("hermes", "myhermes")),
        Brand("Sparkasse", "sparkasse.de", setOf("sparkasse"), regional = true),
        Brand("Volksbank", "vr.de", setOf("volksbank", "raiffeisenbank"), regional = true, extraOfficial = setOf("vr.de")),
        Brand("Commerzbank", "commerzbank.de", setOf("commerzbank")),
        Brand("Postbank", "postbank.de", setOf("postbank")),
        Brand("comdirect", "comdirect.de", setOf("comdirect")),
        Brand("Consorsbank", "consorsbank.de", setOf("consorsbank")),
        Brand("DKB", "dkb.de", setOf("dkb")),
        Brand("N26", "n26.com", setOf("n26")),
        Brand("Telekom", "telekom.de", setOf("telekom")),
        Brand("Vodafone", "vodafone.de", setOf("vodafone")),
        Brand("Steam", "steampowered.com", setOf("steampowered", "steamcommunity")),
        Brand("Binance", "binance.com", setOf("binance")),
        Brand("Coinbase", "coinbase.com", setOf("coinbase")),
        Brand("MetaMask", "metamask.io", setOf("metamask")),
        Brand("Klarna", "klarna.com", setOf("klarna")),
        Brand("ELSTER", "elster.de", setOf("elster")),
        Brand("DocuSign", "docusign.com", setOf("docusign")),
        Brand("Dropbox", "dropbox.com", setOf("dropbox")),
        Brand("LinkedIn", "linkedin.com", setOf("linkedin")),
        Brand("Mastercard", "mastercard.de", setOf("mastercard")),
    )

    /** Words fake login pages put next to the brand name. */
    private val KEYWORDS = setOf(
        "login", "signin", "logon", "anmelden", "anmeldung", "verify", "verification", "verifizierung",
        "verifizieren", "secure", "security", "sicherheit", "account", "accounts", "konto", "kundenkonto",
        "update", "auth", "authentication", "confirm", "confirmation", "bestaetigen", "bestaetigung", "unlock",
        "entsperren", "recovery", "restore", "wiederherstellen", "wallet", "billing", "rechnung", "payment",
        "zahlung", "refund", "erstattung", "rueckerstattung", "support", "kundenservice", "helpdesk", "password",
        "passwort", "validate", "validierung", "suspended", "gesperrt", "sperrung", "limited", "alert",
        "zustellung", "sendungsverfolgung",
    )

    /** Top-level and common second-level labels ("co.uk", "com.au"): "amazon.co.uk" is Amazon's. */
    private val SUFFIXES = setOf(
        "com", "net", "org", "info", "biz", "io", "co", "me", "tv", "app", "dev", "eu", "de", "at", "ch", "li",
        "uk", "fr", "it", "es", "nl", "be", "lu", "pl", "cz", "sk", "hu", "ro", "bg", "gr", "pt", "ie", "dk", "se",
        "no", "fi", "is", "ee", "lv", "lt", "si", "hr", "rs", "tr", "us", "ca", "mx", "br", "ar", "cl", "au", "nz",
        "jp", "kr", "cn", "tw", "hk", "sg", "in", "ae", "sa", "il", "za", "ac", "gov", "edu", "ne", "or",
    )

    /** Look-alike sequences: fake on the left, the letter it imitates on the right. */
    private val SWAPS = listOf("rn" to "m", "vv" to "w", "cl" to "d", "0" to "o", "1" to "l", "1" to "i")

    /** Cyrillic (U+04xx/05xx), Greek (U+03xx) and Latin (U+01xx/02xx) letters that look like plain Latin ones. */
    private val CONFUSABLE: Map<Char, Char> = mapOf(
        '\u0430' to 'a', '\u0435' to 'e', '\u043e' to 'o', '\u0440' to 'p', '\u0441' to 'c', '\u0445' to 'x',
        '\u0443' to 'y', '\u0456' to 'i', '\u0458' to 'j', '\u0455' to 's', '\u0501' to 'd', '\u04bb' to 'h',
        '\u04cf' to 'l', '\u051b' to 'q', '\u051d' to 'w', '\u043a' to 'k', '\u043f' to 'n', '\u0442' to 't',
        '\u043c' to 'm', '\u0432' to 'b', '\u043d' to 'h', '\u0433' to 'r', '\u03b1' to 'a', '\u03bf' to 'o',
        '\u03c1' to 'p', '\u03bd' to 'v', '\u03b9' to 'i', '\u03ba' to 'k', '\u03c4' to 't', '\u03c5' to 'u',
        '\u03b5' to 'e', '\u03c7' to 'x', '\u03f2' to 'c', '\u0131' to 'i', '\u0251' to 'a', '\u0261' to 'g',
        '\u0269' to 'i',
    )

    private val SPOOF_SCRIPTS = setOf(
        Character.UnicodeScript.CYRILLIC, Character.UnicodeScript.GREEK,
        Character.UnicodeScript.ARMENIAN, Character.UnicodeScript.CHEROKEE,
    )

    fun check(domainInput: String): LookalikeHit? {
        val domain = domainInput.trim().trimEnd('.').lowercase()
        val labels = domain.split('.')
        if (labels.size < 2 || labels.any { it.isEmpty() }) return null
        val shown = labels.map { if (it.startsWith("xn--")) decode(it) ?: it else it }
        val unicode = shown.joinToString(".").takeIf { it != domain }
        // hyphen parts of every label except the top-level domain: raw and in Latin look-alike form
        val parts = shown.dropLast(1).flatMap { it.split('-') }.filter { it.isNotEmpty() }
        val latin = parts.map { latinize(it) }

        for (brand in BRANDS) {
            if (isOfficial(domain, labels, brand)) continue
            val homoglyph = parts.indices.any { i ->
                brand.tokens.any { t ->
                    parts[i] != t && (latin[i] == t || (t.length >= 5 && confusable(latin[i], t)))
                }
            }
            if (homoglyph) return LookalikeHit(LookalikeHit.Kind.HOMOGLYPH, brand.name, brand.official, unicode)
            if (latin.any { it in brand.tokens } && latin.any { it in KEYWORDS }) {
                return LookalikeHit(LookalikeHit.Kind.BRAND_IMPERSONATION, brand.name, brand.official, unicode)
            }
        }
        if (shown.any { mixesScripts(it) }) return LookalikeHit(LookalikeHit.Kind.MIXED_SCRIPT, unicode = unicode)
        return null
    }

    /** brand label followed only by suffix labels ("signin.amazon.co.uk"), or a regional bank's name. */
    private fun isOfficial(domain: String, labels: List<String>, brand: Brand): Boolean {
        if (brand.extraOfficial.any { domain == it || domain.endsWith(".$it") }) return true
        for (i in 0 until labels.size - 1) {
            if (!labels.subList(i + 1, labels.size).all { it in SUFFIXES }) continue
            val label = labels[i]
            if (label in brand.tokens) return true
            if (brand.regional) {
                val p = label.split('-')
                if (p.size >= 2 && p[0] in brand.tokens && p.drop(1).none { it in KEYWORDS }) return true
            }
        }
        return false
    }

    /** True if [fake] becomes [real] by undoing look-alike swaps (at least one, since fake != real). */
    internal fun confusable(fake: String, real: String): Boolean {
        if (fake == real || fake.length < real.length - 1 || fake.length > real.length + 3) return false
        fun go(i: Int, j: Int): Boolean {
            if (i == fake.length && j == real.length) return true
            if (i < fake.length && j < real.length && fake[i] == real[j] && go(i + 1, j + 1)) return true
            return SWAPS.any { (f, r) -> fake.startsWith(f, i) && real.startsWith(r, j) && go(i + f.length, j + r.length) }
        }
        return go(0, 0)
    }

    private fun decode(label: String): String? = try {
        IDN.toUnicode(label, IDN.ALLOW_UNASSIGNED).lowercase()
    } catch (_: IllegalArgumentException) {
        null
    }

    /** Maps look-alike letters to Latin and drops accents: Cyrillic "a" + "amazon with ö" -> "amazon". */
    private fun latinize(s: String): String {
        if (s.all { it.code < 128 }) return s
        val sb = StringBuilder(s.length)
        for (c in Normalizer.normalize(s, Normalizer.Form.NFD)) {
            if (Character.getType(c) == Character.NON_SPACING_MARK.toInt()) continue
            sb.append(CONFUSABLE[c] ?: c)
        }
        return sb.toString()
    }

    private fun mixesScripts(label: String): Boolean {
        if (label.all { it.code < 128 }) return false
        val scripts = HashSet<Character.UnicodeScript>()
        label.codePoints().forEach { cp -> if (Character.isLetter(cp)) scripts += Character.UnicodeScript.of(cp) }
        return Character.UnicodeScript.LATIN in scripts && scripts.any { it in SPOOF_SCRIPTS }
    }
}
