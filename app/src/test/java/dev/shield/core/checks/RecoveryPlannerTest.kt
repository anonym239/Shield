package dev.shield.core.checks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecoveryPlannerTest {
    private fun next(vararg failed: TestId, f: (RecoveryInput) -> RecoveryInput = { it }) =
        RecoveryPlanner.next(f(RecoveryInput(failed.toSet())))

    @Test
    fun nothingFailedNothingToDo() {
        assertNull(RecoveryPlanner.next(RecoveryInput(emptySet())))
    }

    @Test
    fun deadTunnelIsRestartedAtOnce() {
        assertEquals(RecoveryStep.RestartTunnel(0), next(TestId.TUNNEL, TestId.SYSTEM_DNS))
    }

    /** The bug users saw: the VPN test ran 2.5 s after start and the "repair" killed the handshake. */
    @Test
    fun waitsForWireGuardHandshakeInsteadOfRestarting() {
        val step = next(TestId.VPN) { it.copy(wgWanted = true, wgConnected = false, vpnWaitMs = 4_000) }
        assertEquals(RecoveryStep.Recheck(3_000, WaitReason.VPN_HANDSHAKE), step)
        // after the grace period the tunnel is reconnected
        val later = next(TestId.VPN) { it.copy(wgWanted = true, wgConnected = false, vpnWaitMs = 31_000) }
        assertEquals(RecoveryStep.RestartTunnel(0), later)
    }

    @Test
    fun waitsWhileAndroidAppliesDns() {
        val step = next(TestId.SYSTEM_DNS, TestId.TEST_DOMAIN) { it.copy(tunnelUptimeMs = 3_000) }
        assertEquals(RecoveryStep.Recheck(2_000, WaitReason.DNS_SETTLING), step)
        val later = next(TestId.TEST_DOMAIN) { it.copy(tunnelUptimeMs = 20_000) }
        assertTrue(later is RecoveryStep.RestartTunnel)
    }

    @Test
    fun privateDnsNeedsTheUserNotARestart() {
        val step = next(TestId.SYSTEM_DNS, TestId.TEST_DOMAIN) { it.copy(causes = setOf(FailCause.PRIVATE_DNS)) }
        assertTrue(step is RecoveryStep.NeedsUser && step.action == UserAction.PRIVATE_DNS)
    }

    @Test
    fun noNetworkMeansWaitNotRestart() {
        assertEquals(RecoveryStep.WaitForNetwork, next(TestId.UPSTREAM, TestId.VPN) { it.copy(networkAvailable = false) })
    }

    @Test
    fun captivePortalNeedsLogin() {
        val step = next(TestId.UPSTREAM) { it.copy(captivePortal = true) }
        assertTrue(step is RecoveryStep.NeedsUser && step.action == UserAction.CAPTIVE_PORTAL)
    }

    @Test
    fun listsAreReloadedOrAwaited() {
        assertEquals(RecoveryStep.ReloadLists(0), next(TestId.LISTS))
        assertEquals(RecoveryStep.Recheck(5_000, WaitReason.LISTS_LOADING), next(TestId.LISTS) { it.copy(listsUpdating = true) })
        assertEquals(RecoveryStep.ReloadLists(RecoveryPlanner.listsDelay(2)), next(TestId.LISTS) { it.copy(listReloads = 2) })
    }

    @Test
    fun upstreamHiccupGetsTwoRechecksThenRestart() {
        assertTrue(next(TestId.UPSTREAM) { it.copy(rechecks = 0) } is RecoveryStep.Recheck)
        assertTrue(next(TestId.UPSTREAM) { it.copy(rechecks = 1) } is RecoveryStep.Recheck)
        assertTrue(next(TestId.UPSTREAM) { it.copy(rechecks = 2) } is RecoveryStep.RestartTunnel)
    }

    /** Never gives up, but backs off so a permanent problem cannot cause a restart storm. */
    @Test
    fun restartsBackOffAndNeverStop() {
        val delays = (0..20).map { n -> (next(TestId.UPSTREAM, TestId.VPN) { it.copy(restarts = n) } as RecoveryStep.RestartTunnel).delayMs }
        assertEquals(0L, delays.first())
        assertTrue(delays.zipWithNext().all { (a, b) -> b >= a })
        assertEquals(300_000L, delays.last())
    }
}
