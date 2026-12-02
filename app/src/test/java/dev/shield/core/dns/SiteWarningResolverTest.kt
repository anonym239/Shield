package dev.shield.core.dns

import dev.shield.core.filter.BlocklistParser
import dev.shield.core.filter.FilterDecision
import dev.shield.core.filter.FilterEngine
import dev.shield.core.filter.ListCategory
import dev.shield.core.filter.LoadedList
import dev.shield.core.filter.SiteWarningMemory
import dev.shield.core.filter.SiteWarningRules
import dev.shield.core.filter.WarnVerdict
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The resolver side of the warning page: held back, open anyway, browsers only. */
class SiteWarningResolverTest {
    private val browserUid = 10_100
    private val records = mutableListOf<Pair<QueryResult, String?>>()
    private val filter = FilterEngine().apply {
        setLists(
            listOf(
                LoadedList("phishing_army", "Phishing Army", ListCategory.PHISHING, BlocklistParser.parse("||evil.example^")),
                LoadedList("ads", "Werbung", ListCategory.ADS, BlocklistParser.parse("||ads.example^")),
            ),
        )
    }
    private val memory = SiteWarningMemory()
    private val warned = mutableListOf<String>()

    /** Same decisions as SiteWarnings, without Android (browser = one uid, overlay always possible). */
    private val hook = object : SiteWarningHook {
        override fun check(uid: Int, domain: String, decision: FilterDecision): WarnVerdict {
            val w = SiteWarningRules.warningFor(domain, decision, uid == browserUid) ?: return WarnVerdict.NONE
            if (memory.isAllowed(w.domain)) return WarnVerdict.BYPASS
            if (uid != browserUid) return WarnVerdict.NONE
            if (memory.claim(w.domain, 3_000)) warned += w.domain
            return WarnVerdict.WARN
        }

        override fun bypassed(domain: String) = memory.isAllowed(domain.trimEnd('.').lowercase())
    }

    private val resolver = DnsResolver(
        filter, DnsCache(), { _, _, _, r, rule, _, _ -> records += r to rule }, { null }, { true }, warnings = hook,
    )

    private class Upstream : DnsUpstream {
        var calls = 0
        override suspend fun resolve(query: ByteArray): ByteArray {
            calls++
            val q = DnsCodec.parseQuery(query)!!
            return DnsCodec.withId(DnsCodec.blockedResponse(query, q, true), 0)
        }
    }

    @Test
    fun browserGetsWarningAndNxdomainOnce() = runBlocking {
        val up = Upstream()
        val a = resolver.resolve(browserUid, DnsCodec.buildQuery(1, "login.evil.example", DnsCodec.TYPE_A), up)!!
        val aaaa = resolver.resolve(browserUid, DnsCodec.buildQuery(2, "login.evil.example", DnsCodec.TYPE_AAAA), up)!!
        assertEquals(DnsCodec.RCODE_NXDOMAIN, DnsCodec.rcode(a))
        assertEquals(DnsCodec.RCODE_NXDOMAIN, DnsCodec.rcode(aaaa))
        assertEquals(0, up.calls)
        assertEquals(listOf("login.evil.example"), warned)
        assertTrue(records.all { it.first == QueryResult.BLOCKED && it.second == "Warnseite · Phishing Army" })
    }

    @Test
    fun otherAppsAreBlockedSilentlyAsBefore() = runBlocking {
        val r = resolver.resolve(10_200, DnsCodec.buildQuery(1, "evil.example", DnsCodec.TYPE_A), Upstream())!!
        assertEquals(1, DnsCodec.u16(r, 6)) // 0.0.0.0 answer, not NXDOMAIN
        assertEquals("Phishing Army", records.single().second)
        assertTrue(warned.isEmpty())
    }

    @Test
    fun adsStayBlockedWithoutWarning() = runBlocking {
        resolver.resolve(browserUid, DnsCodec.buildQuery(1, "ads.example", DnsCodec.TYPE_A), Upstream())
        assertEquals("Werbung", records.single().second)
        assertTrue(warned.isEmpty())
    }

    @Test
    fun openAnywayResolvesNormally() = runBlocking {
        memory.allow("evil.example", 60_000)
        val up = Upstream()
        val r = resolver.resolve(browserUid, DnsCodec.buildQuery(1, "evil.example", DnsCodec.TYPE_A), up)!!
        assertEquals(1, up.calls)
        assertEquals(DnsCodec.RCODE_NOERROR, DnsCodec.rcode(r))
        assertEquals(QueryResult.ALLOWED to "Trotzdem geöffnet (Warnung übergangen)", records.single())
        // stage B: no final answer for a name not in the cache yet, the core forwards it
        assertNull(resolver.filterOnly(browserUid, DnsCodec.buildQuery(2, "www.evil.example", DnsCodec.TYPE_A)))
    }

    @Test
    fun lookalikeHeldBackOnlyInBrowsers() = runBlocking {
        val up = Upstream()
        val r = resolver.resolve(browserUid, DnsCodec.buildQuery(1, "paypa1.com", DnsCodec.TYPE_A), up)!!
        assertEquals(DnsCodec.RCODE_NXDOMAIN, DnsCodec.rcode(r))
        assertEquals("Warnseite · verdächtige Adresse", records.single().second)
        resolver.resolve(10_200, DnsCodec.buildQuery(2, "paypa1.com", DnsCodec.TYPE_A), up)
        assertEquals(1, up.calls)
    }

    @Test
    fun selfTestDomainIsNeverAWarning() = runBlocking {
        resolver.resolve(browserUid, DnsCodec.buildQuery(1, FilterEngine.SELFTEST_DOMAIN, DnsCodec.TYPE_A), Upstream())
        assertTrue(warned.isEmpty())
    }
}
