package dev.shield.core.filter

import java.util.concurrent.ConcurrentHashMap

enum class WarnKind {
    /** On a phishing list. */
    PHISHING,

    /** On a malware / dangerous sites list. */
    MALWARE,

    /** Fake address of a well-known site ([LookalikeDetector]). */
    LOOKALIKE,

    /** Shield's test page ("Warnseite ausprobieren"). */
    TEST,
}

/** Why a site is held back before it loads. */
data class SiteWarning(
    val domain: String,
    val kind: WarnKind,
    /** List that knows the site (PHISHING / MALWARE). */
    val listName: String? = null,
    val lookalike: LookalikeHit? = null,
)

/** Answer of the warning page for one DNS query. */
enum class WarnVerdict {
    /** Not a case for the warning page: normal filtering. */
    NONE,

    /** Held back: answered with NXDOMAIN, the warning is shown over the browser. */
    WARN,

    /** The user chose "open anyway": resolve normally even if a list blocks it. */
    BYPASS,
}

/** Which filter decisions lead to the warning page (pure, unit tested). */
object SiteWarningRules {
    /** Opened by "Warnseite ausprobieren"; never exists (.invalid, RFC 6761). */
    const val TEST_DOMAIN = "warnseite-test.shield.invalid"

    /** Lists that block for other reasons than dangerous sites (DNS bypass servers). */
    val NO_WARN_LISTS = setOf("hagezi_doh")

    /**
     * @param lookalikes also check domains no list knows for fake addresses of well-known sites.
     */
    fun warningFor(domainInput: String, d: FilterDecision, lookalikes: Boolean): SiteWarning? {
        val domain = domainInput.trimEnd('.').lowercase()
        if (domain == TEST_DOMAIN) return SiteWarning(domain, WarnKind.TEST)
        if (d.blocked) {
            if (d.reason != DecisionReason.LIST || d.listId in NO_WARN_LISTS) return null
            return when (d.category) {
                ListCategory.PHISHING -> SiteWarning(domain, WarnKind.PHISHING, listName = d.rule)
                ListCategory.MALWARE -> SiteWarning(domain, WarnKind.MALWARE, listName = d.rule)
                else -> null
            }
        }
        // own allow rules and list exceptions are trusted
        if (!lookalikes || d.reason != DecisionReason.NONE) return null
        return LookalikeDetector.check(domain)?.let { SiteWarning(domain, WarnKind.LOOKALIKE, lookalike = it) }
    }
}

/**
 * "Open anyway" approvals (domain and its subdomains, for a limited time) and repeat suppression
 * (a browser asks for A, AAAA and HTTPS records at once: one warning, not three). Thread-safe.
 */
class SiteWarningMemory(private val clock: () -> Long = System::currentTimeMillis) {
    private val allowed = ConcurrentHashMap<String, Long>()
    private val shown = ConcurrentHashMap<String, Long>()

    fun allow(domain: String, forMs: Long) {
        allowed[domain] = clock() + forMs
    }

    fun isAllowed(domain: String): Boolean {
        val now = clock()
        return Domains.forEachSuffix(domain) { suffix -> (allowed[suffix] ?: 0L) > now }
    }

    /** True if a warning for [domain] may be shown now; then no other for [cooldownMs]. */
    fun claim(domain: String, cooldownMs: Long): Boolean {
        val now = clock()
        var ok = false
        shown.compute(domain) { _, last -> if (last == null || now - last >= cooldownMs) now.also { ok = true } else last }
        return ok
    }

    /** Restarts the repeat suppression (e.g. when the warning is closed). */
    fun touch(domain: String) {
        shown[domain] = clock()
    }

    fun clear() {
        allowed.clear()
        shown.clear()
    }
}
