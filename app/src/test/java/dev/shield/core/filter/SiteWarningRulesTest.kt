package dev.shield.core.filter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteWarningRulesTest {
    private fun listed(category: ListCategory, id: String = "x", name: String = "Liste") =
        FilterDecision(true, DecisionReason.LIST, name, category, id)

    private val allowed = FilterDecision(false, DecisionReason.NONE)

    @Test
    fun phishingAndMalwareListsWarn() {
        val p = SiteWarningRules.warningFor("evil.example", listed(ListCategory.PHISHING, name = "Phishing Army"), true)!!
        assertEquals(WarnKind.PHISHING, p.kind)
        assertEquals("Phishing Army", p.listName)
        assertEquals(WarnKind.MALWARE, SiteWarningRules.warningFor("bad.example.", listed(ListCategory.MALWARE), true)?.kind)
    }

    @Test
    fun adsTrackersOwnRulesAndBypassListsDoNotWarn() {
        assertNull(SiteWarningRules.warningFor("ads.example", listed(ListCategory.ADS), true))
        assertNull(SiteWarningRules.warningFor("t.example", listed(ListCategory.TRACKING), true))
        assertNull(SiteWarningRules.warningFor("dns.example", listed(ListCategory.MALWARE, id = "hagezi_doh"), true))
        val own = FilterDecision(true, DecisionReason.CUSTOM_BLOCK, "Eigene Regel", ListCategory.CUSTOM)
        assertNull(SiteWarningRules.warningFor("mine.example", own, true))
        val self = FilterDecision(true, DecisionReason.SELFTEST, "Selbsttest")
        assertNull(SiteWarningRules.warningFor(FilterEngine.SELFTEST_DOMAIN, self, true))
    }

    @Test
    fun lookalikesOnlyWhenEnabledAndNotTrustedByUser() {
        assertEquals(WarnKind.LOOKALIKE, SiteWarningRules.warningFor("paypa1.com", allowed, true)?.kind)
        assertNull(SiteWarningRules.warningFor("paypa1.com", allowed, false))
        val ownAllow = FilterDecision(false, DecisionReason.CUSTOM_ALLOW, "Eigene Regel", ListCategory.CUSTOM)
        assertNull(SiteWarningRules.warningFor("paypa1.com", ownAllow, true))
        assertNull(SiteWarningRules.warningFor("example.com", allowed, true))
    }

    @Test
    fun testPage() {
        assertEquals(WarnKind.TEST, SiteWarningRules.warningFor(SiteWarningRules.TEST_DOMAIN, allowed, false)?.kind)
    }

    @Test
    fun openAnywayIsTemporaryAndCoversSubdomains() {
        var now = 1_000L
        val m = SiteWarningMemory { now }
        m.allow("evil.example", 60_000)
        assertTrue(m.isAllowed("evil.example"))
        assertTrue(m.isAllowed("cdn.evil.example"))
        assertFalse(m.isAllowed("example"))
        assertFalse(m.isAllowed("other.example"))
        now += 60_000
        assertFalse(m.isAllowed("evil.example"))
    }

    @Test
    fun oneWarningForTheBurstOfQueries() {
        var now = 0L
        val m = SiteWarningMemory { now }
        assertTrue(m.claim("evil.example", 3_000)) // A
        assertFalse(m.claim("evil.example", 3_000)) // AAAA
        assertFalse(m.claim("evil.example", 3_000)) // HTTPS
        assertTrue(m.claim("other.example", 3_000))
        now += 3_000
        assertTrue(m.claim("evil.example", 3_000))
        m.touch("evil.example")
        now += 1_000
        assertFalse(m.claim("evil.example", 3_000))
    }
}
