package dev.shield.core.checks

enum class TestId { TUNNEL, SYSTEM_DNS, TEST_DOMAIN, UPSTREAM, LISTS, VPN }

/** Why a self-test failed, where the detail text alone is not enough to pick the repair. */
enum class FailCause { PRIVATE_DNS }

/** Why the guardian waits before testing again (nothing is broken yet, something is still settling). */
enum class WaitReason { DNS_SETTLING, VPN_HANDSHAKE, LISTS_LOADING, UPSTREAM_RETRY }

/** Problems Shield cannot repair on its own; the dashboard shows a button for them. */
enum class UserAction { PRIVATE_DNS, CAPTIVE_PORTAL, VPN_PERMISSION }

/** What the guardian does after a failed self-test. Delays are in milliseconds. */
sealed interface RecoveryStep {
    /** Test again after [delayMs] without touching the tunnel. */
    data class Recheck(val delayMs: Long, val why: WaitReason) : RecoveryStep

    /** Reconnect the tunnel after [delayMs]. */
    data class RestartTunnel(val delayMs: Long) : RecoveryStep

    /** Download the blocklists again after [delayMs]. */
    data class ReloadLists(val delayMs: Long) : RecoveryStep

    /** No network at all: restarting cannot help, wait until a network is back. */
    data object WaitForNetwork : RecoveryStep

    /** Needs the user; test again every [recheckMs] so a fix is noticed without any tap. */
    data class NeedsUser(val action: UserAction, val recheckMs: Long) : RecoveryStep
}

data class RecoveryInput(
    val failed: Set<TestId>,
    val causes: Set<FailCause> = emptySet(),
    val networkAvailable: Boolean = true,
    val captivePortal: Boolean = false,
    /** Time since the tunnel was (re)started. */
    val tunnelUptimeMs: Long = Long.MAX_VALUE,
    /** Time since the WireGuard connection state last changed (or the tunnel started). */
    val vpnWaitMs: Long = Long.MAX_VALUE,
    val wgWanted: Boolean = false,
    val wgConnected: Boolean = false,
    val listsUpdating: Boolean = false,
    /** Tunnel restarts so far in this repair session. */
    val restarts: Int = 0,
    /** List downloads so far in this repair session. */
    val listReloads: Int = 0,
    /** Checks in a row that only waited (no repair in between). */
    val rechecks: Int = 0,
)

/**
 * Pure decision logic of the self-repair (unit tested). Replaces the old "max. 3 per hour" rule:
 * Shield now keeps trying until every check passes, but waits where waiting is the fix (VPN handshake,
 * DNS settling, no network) and backs off between restarts so a permanent problem cannot cause a
 * restart storm.
 */
object RecoveryPlanner {
    /** Android needs a moment to apply the VPN's DNS servers. */
    const val DNS_GRACE_MS = 12_000L

    /** A WireGuard handshake is retried every 5 s; give it a few tries before reconnecting. */
    const val VPN_GRACE_MS = 30_000L

    private val RESTART_BACKOFF = longArrayOf(0, 2_000, 5_000, 10_000, 20_000, 40_000, 60_000, 120_000, 300_000)
    private val LISTS_BACKOFF = longArrayOf(0, 30_000, 60_000, 120_000, 300_000, 900_000)
    private val USER_RECHECK = longArrayOf(10_000, 20_000, 30_000, 60_000)

    fun restartDelay(restarts: Int): Long = RESTART_BACKOFF[restarts.coerceIn(0, RESTART_BACKOFF.lastIndex)]

    fun listsDelay(reloads: Int): Long = LISTS_BACKOFF[reloads.coerceIn(0, LISTS_BACKOFF.lastIndex)]

    private fun userRecheck(rechecks: Int): Long = USER_RECHECK[rechecks.coerceIn(0, USER_RECHECK.lastIndex)]

    fun next(i: RecoveryInput): RecoveryStep? {
        val f = i.failed
        if (f.isEmpty()) return null
        // the user turned on "Private DNS" with a host name: Android sends DNS past every VPN
        if (TestId.SYSTEM_DNS in f && FailCause.PRIVATE_DNS in i.causes) {
            return RecoveryStep.NeedsUser(UserAction.PRIVATE_DNS, userRecheck(i.rechecks))
        }
        if (TestId.TUNNEL in f) return RecoveryStep.RestartTunnel(restartDelay(i.restarts))
        if (!i.networkAvailable) return RecoveryStep.WaitForNetwork
        val online = setOf(TestId.UPSTREAM, TestId.VPN, TestId.LISTS)
        if (i.captivePortal && f.any { it in online }) {
            return RecoveryStep.NeedsUser(UserAction.CAPTIVE_PORTAL, userRecheck(i.rechecks))
        }
        // still settling: waiting is the repair, a restart would only start the clock again
        if (TestId.VPN in f && i.wgWanted && !i.wgConnected && i.vpnWaitMs < VPN_GRACE_MS) {
            return RecoveryStep.Recheck(3_000, WaitReason.VPN_HANDSHAKE)
        }
        if ((TestId.SYSTEM_DNS in f || TestId.TEST_DOMAIN in f) && i.tunnelUptimeMs < DNS_GRACE_MS) {
            return RecoveryStep.Recheck(2_000, WaitReason.DNS_SETTLING)
        }
        if (f == setOf(TestId.LISTS)) {
            return if (i.listsUpdating) {
                RecoveryStep.Recheck(5_000, WaitReason.LISTS_LOADING)
            } else {
                RecoveryStep.ReloadLists(listsDelay(i.listReloads))
            }
        }
        // a single DoH hiccup: the failover server usually answers on the next try
        if (f == setOf(TestId.UPSTREAM) && i.rechecks < 2) {
            return RecoveryStep.Recheck(3_000, WaitReason.UPSTREAM_RETRY)
        }
        return RecoveryStep.RestartTunnel(restartDelay(i.restarts))
    }
}
