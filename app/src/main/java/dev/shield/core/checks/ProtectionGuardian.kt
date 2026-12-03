package dev.shield.core.checks

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.shield.R
import dev.shield.core.filter.BlocklistRepository
import dev.shield.core.firewall.NetType
import dev.shield.core.vpn.NetworkMonitor
import dev.shield.core.vpn.TunnelPhase
import dev.shield.core.vpn.VpnController
import dev.shield.data.repo.SettingsRepository
import dev.shield.logging.EventLogger
import dev.shield.logging.EventType
import dev.shield.logging.ShieldLog
import dev.shield.ui.common.GuardianTexts
import dev.shield.ui.common.Notifications
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/** What the guardian is doing right now (shown under the power button). */
enum class GuardianPhase {
    /** Protection is off (or panic mode): nothing to watch. */
    IDLE,

    /** The tunnel is (re)starting. */
    STARTING,

    /** The self-test is running. */
    CHECKING,

    /** Something is still settling (VPN handshake, DNS, lists); tests again in a moment. */
    WAITING,

    /** Repairing: reconnecting the tunnel or reloading the blocklists. */
    REPAIRING,

    /** No network: tests again as soon as one is back. */
    OFFLINE,

    /** A problem only the user can fix; tests again regularly so the fix is noticed without a tap. */
    NEEDS_USER,

    /** Every check passed. */
    OK,

    /** The self-test failed and self-repair is turned off. */
    FAILED,
}

enum class RepairKind { TUNNEL, LISTS }

data class GuardianState(
    val phase: GuardianPhase = GuardianPhase.IDLE,
    /** Self-tests in the current repair session. */
    val checks: Int = 0,
    /** Tunnel restarts in the current repair session. */
    val restarts: Int = 0,
    val repair: RepairKind? = null,
    val waitReason: WaitReason? = null,
    val userAction: UserAction? = null,
    /** When the next attempt starts (0 = now). */
    val nextAt: Long = 0,
    val failed: Set<TestId> = emptySet(),
    /** Time of the last finished self-test. */
    val lastCheck: Long = 0,
) {
    /** Shield is still working on it: show progress instead of a final verdict. */
    val busy: Boolean
        get() = phase == GuardianPhase.STARTING || phase == GuardianPhase.CHECKING ||
            phase == GuardianPhase.WAITING || phase == GuardianPhase.REPAIRING
}

/**
 * Keeps the protection working without the user having to tap again and again: after every (re)start,
 * on request and periodically it runs the self-test and repairs what is broken – reconnect, reload
 * lists, wait for the VPN handshake or the network – until every check passes. Problems only the user
 * can fix (Private DNS, WLAN login, VPN permission) are shown with a button and re-checked on their own.
 * The decisions are made by [RecoveryPlanner] (unit tested); restarts back off up to 5 minutes, so a
 * permanent problem never causes a restart storm.
 */
@Singleton
class ProtectionGuardian @Inject constructor(
    @ApplicationContext private val context: Context,
    private val controller: VpnController,
    private val runner: SelfTestRunner,
    private val blocklists: BlocklistRepository,
    private val settings: SettingsRepository,
    private val network: NetworkMonitor,
    private val events: EventLogger,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(GuardianState())
    val state: StateFlow<GuardianState> = _state.asStateFlow()

    private val kick = MutableStateFlow(0L)

    @Volatile private var fullPending = false

    @Volatile private var manualPending = false

    @Volatile private var skipWait = false

    private var started = false

    /** Counters of one repair session (from the first problem until everything passes). */
    private class Session {
        var checks = 0
        var restarts = 0
        var listReloads = 0
        var rechecks = 0
        var manual = false
        var lastRunQuiet = false
        var loggedUserAction: UserAction? = null
    }

    // only touched by the supervisor coroutine (collectLatest runs one block at a time)
    private var session = Session()
    private var lastWg: Boolean? = null
    private var wgChangedAt = 0L

    private data class Key(
        val enabled: Boolean,
        val panic: Boolean,
        val autoHeal: Boolean,
        val phase: TunnelPhase,
        val startedAt: Long,
        val wgWanted: Boolean,
        val wgConnected: Boolean,
        val online: Boolean,
        val kick: Long,
    )

    @Synchronized
    fun start() {
        if (started) return
        started = true
        network.start()
        scope.launch {
            combine(controller.state, settings.settings, network.state, kick) { t, s, n, k ->
                Key(
                    enabled = s.protectionEnabled,
                    panic = s.panic || t.panic,
                    autoHeal = s.autoHeal,
                    phase = t.phase,
                    startedAt = t.startedAt,
                    wgWanted = t.wgWanted,
                    wgConnected = t.wgConnected,
                    online = n.type != NetType.NONE,
                    kick = k,
                )
            }.distinctUntilChanged().collectLatest { key ->
                try {
                    supervise(key)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    ShieldLog.e(TAG, "guardian step failed", e)
                    events.record(EventType.ERROR, dev.shield.logging.Severity.WARNING, "Selbstheilung: ${e.message ?: e.javaClass.simpleName}")
                    delay(ERROR_RETRY_MS)
                    kickSelf()
                }
            }
        }
    }

    /**
     * Test now and repair whatever is found (dashboard opened, "Jetzt prüfen", periodic worker).
     * @param full includes the online leak test (only on the user's tap).
     * @param manual the user asked: repair even if automatic self-repair is turned off.
     */
    fun checkNow(full: Boolean = false, manual: Boolean = false) {
        if (full) fullPending = true
        if (manual) manualPending = true
        kickSelf()
    }

    /** Skip the current waiting time and try again at once. */
    fun retryNow() {
        skipWait = true
        manualPending = true
        kickSelf()
    }

    /** Checks and waits (bounded) for the verdict; used by the periodic worker. */
    suspend fun checkAndAwait(timeoutMs: Long): GuardianState {
        val since = System.currentTimeMillis()
        checkNow()
        return withTimeoutOrNull(timeoutMs) {
            state.first { !it.busy && (it.lastCheck >= since || it.phase in WAITING_ON_OTHERS) }
        } ?: state.value
    }

    private fun kickSelf() = kick.update { it + 1 }

    private fun now() = System.currentTimeMillis()

    private suspend fun supervise(k: Key) {
        if (lastWg != k.wgConnected) {
            lastWg = k.wgConnected
            wgChangedAt = now()
        }
        if (!k.enabled || k.panic) {
            session = Session()
            fullPending = false
            manualPending = false
            skipWait = false
            set(GuardianState(lastCheck = _state.value.lastCheck))
            return
        }
        if (manualPending) {
            session.manual = true
            manualPending = false
        }
        when (k.phase) {
            TunnelPhase.STOPPED -> onStopped(k)
            TunnelPhase.STARTING -> onStarting(k)
            TunnelPhase.ERROR -> onError(k)
            TunnelPhase.RUNNING -> onRunning(k)
        }
    }

    private fun repairAllowed(k: Key) = k.autoHeal || session.manual

    /** Protection is on but the tunnel is not running (service killed, crashed, not started yet). */
    private suspend fun onStopped(k: Key) {
        if (controller.permissionIntent() != null) {
            needsUser(UserAction.VPN_PERMISSION, emptySet(), 0)
            return
        }
        publish(GuardianPhase.STARTING)
        delay(STOPPED_GRACE_MS) // the service may be starting right now
        if (!repairAllowed(k)) {
            publish(GuardianPhase.FAILED, failed = setOf(TestId.TUNNEL))
            return
        }
        restartTunnel("Schutzdienst lief nicht – wird gestartet")
        kickSelf()
    }

    private suspend fun onStarting(k: Key) {
        publish(GuardianPhase.STARTING)
        delay(STARTING_TIMEOUT_MS)
        if (repairAllowed(k)) {
            restartTunnel("Start hängt – Tunnel wird neu gestartet")
            kickSelf()
        }
    }

    private suspend fun onError(k: Key) {
        if (!repairAllowed(k)) {
            publish(GuardianPhase.FAILED, failed = setOf(TestId.TUNNEL))
            return
        }
        if (!k.online) {
            // e.g. the VPN server's name cannot be resolved without a network
            publish(GuardianPhase.OFFLINE, failed = setOf(TestId.TUNNEL))
            delay(OFFLINE_RECHECK_MS)
        } else {
            restartTunnel("Tunnel-Fehler – neuer Start")
        }
        kickSelf()
    }

    private suspend fun onRunning(k: Key) {
        publish(GuardianPhase.CHECKING)
        // Android applies the VPN's DNS servers asynchronously
        val uptime = now() - controller.state.value.startedAt
        if (uptime in 0 until SETTLE_MS) delay(SETTLE_MS - uptime)
        // very first start: the blocklists are still being downloaded
        val lists = blocklists.state.value
        if (lists.totalRules == 0 && lists.updating) {
            publish(GuardianPhase.WAITING, waitReason = WaitReason.LISTS_LOADING)
            withTimeoutOrNull(LISTS_WAIT_MS) { blocklists.state.first { !it.updating } }
        }
        while (true) {
            publish(GuardianPhase.CHECKING)
            val full = fullPending
            fullPending = false
            val quiet = session.checks > 0 && !full
            val report = runner.run(full = full, quiet = quiet)
            session.checks++
            session.lastRunQuiet = quiet
            if (report.allPassed) {
                succeed(report)
                return
            }
            val failed = report.results.filter { it.passed == false }.map { it.id }.toSet()
            if (!repairAllowed(k)) {
                publish(GuardianPhase.FAILED, failed = failed, lastCheck = now())
                return
            }
            val t = controller.state.value
            val n = network.state.value
            val step = RecoveryPlanner.next(
                RecoveryInput(
                    failed = failed,
                    causes = report.results.mapNotNull { it.cause }.toSet(),
                    networkAvailable = n.type != NetType.NONE,
                    captivePortal = n.captivePortal,
                    tunnelUptimeMs = now() - t.startedAt,
                    vpnWaitMs = now() - maxOf(t.startedAt, wgChangedAt),
                    wgWanted = t.wgWanted,
                    wgConnected = t.wgConnected,
                    listsUpdating = blocklists.state.value.updating,
                    restarts = session.restarts,
                    listReloads = session.listReloads,
                    rechecks = session.rechecks,
                ),
            )
            when (step) {
                null -> {
                    succeed(report)
                    return
                }
                is RecoveryStep.Recheck -> {
                    session.rechecks++
                    publish(GuardianPhase.WAITING, waitReason = step.why, failed = failed, nextAt = now() + step.delayMs, lastCheck = now())
                    waitFor(step.delayMs)
                }
                is RecoveryStep.ReloadLists -> {
                    publish(GuardianPhase.REPAIRING, repair = RepairKind.LISTS, failed = failed, nextAt = now() + step.delayMs, lastCheck = now())
                    waitFor(step.delayMs)
                    session.listReloads++
                    session.rechecks = 0
                    publish(GuardianPhase.REPAIRING, repair = RepairKind.LISTS, failed = failed, lastCheck = now())
                    events.warn(EventType.SELF_REPAIR, "Selbstheilung: Blocklisten werden neu geladen (Versuch ${session.listReloads})")
                    blocklists.update(force = true)
                }
                is RecoveryStep.RestartTunnel -> {
                    restartTunnel("Tunnel wird neu verbunden (${failed.joinToString { it.name }})", failed, step.delayMs)
                    kickSelf()
                    return
                }
                RecoveryStep.WaitForNetwork -> {
                    publish(GuardianPhase.OFFLINE, failed = failed, lastCheck = now())
                    delay(OFFLINE_RECHECK_MS) // a new network changes the key and checks at once
                }
                is RecoveryStep.NeedsUser -> {
                    session.rechecks++
                    needsUser(step.action, failed, step.recheckMs)
                    waitFor(step.recheckMs)
                }
            }
        }
    }

    private suspend fun restartTunnel(why: String, failed: Set<TestId> = setOf(TestId.TUNNEL), wait: Long = RecoveryPlanner.restartDelay(session.restarts)) {
        publish(GuardianPhase.REPAIRING, repair = RepairKind.TUNNEL, failed = failed, nextAt = now() + wait)
        waitFor(wait)
        session.restarts++
        session.rechecks = 0
        publish(GuardianPhase.REPAIRING, repair = RepairKind.TUNNEL, failed = failed)
        events.warn(EventType.SELF_REPAIR, "Selbstheilung: $why (Versuch ${session.restarts})")
        controller.restart() // starts the service if it is not running
        // normally the tunnel state changes now and a new check replaces this one
        delay(START_TIMEOUT_MS)
    }

    private fun needsUser(action: UserAction, failed: Set<TestId>, recheckMs: Long) {
        if (session.loggedUserAction != action) {
            session.loggedUserAction = action
            events.warn(
                EventType.SELF_REPAIR,
                when (action) {
                    UserAction.PRIVATE_DNS -> "Selbstheilung braucht dich: „Privates DNS“ umgeht den Filter"
                    UserAction.CAPTIVE_PORTAL -> "Selbstheilung braucht dich: WLAN-Anmeldung nötig"
                    UserAction.VPN_PERMISSION -> "Selbstheilung braucht dich: VPN-Erlaubnis fehlt"
                },
            )
            Notifications.alert(context, context.getString(R.string.notif_needs_you), context.getString(GuardianTexts.userAction(action)))
        }
        publish(
            GuardianPhase.NEEDS_USER, userAction = action, failed = failed,
            nextAt = if (recheckMs > 0) now() + recheckMs else 0, lastCheck = now(),
        )
    }

    private fun succeed(report: SelfTestReport) {
        val s = session
        if (s.lastRunQuiet) runner.recordEvents(report)
        if (s.restarts > 0 || s.listReloads > 0 || s.checks > 1) {
            events.info(
                EventType.SELF_REPAIR,
                "Alles läuft: Selbsttest bestanden nach ${s.checks} Prüfungen, ${s.restarts} Neustarts, ${s.listReloads} Listen-Downloads",
            )
        }
        session = Session()
        skipWait = false
        set(GuardianState(phase = GuardianPhase.OK, lastCheck = now()))
        Notifications.cancelAlert(context)
    }

    private fun set(new: GuardianState) {
        val old = _state.value
        _state.value = new
        Notifications.guardian = new
        if (old.phase != new.phase || old.repair != new.repair || old.waitReason != new.waitReason || old.userAction != new.userAction) {
            Notifications.updateStatus(context, controller.state.value)
        }
    }

    private suspend fun waitFor(ms: Long) {
        if (ms <= 0) return
        if (skipWait) {
            skipWait = false
            return
        }
        delay(ms)
    }

    private fun publish(
        phase: GuardianPhase,
        repair: RepairKind? = null,
        waitReason: WaitReason? = null,
        userAction: UserAction? = null,
        failed: Set<TestId> = _state.value.failed,
        nextAt: Long = 0,
        lastCheck: Long = _state.value.lastCheck,
    ) {
        set(
            GuardianState(
                phase = phase,
                checks = session.checks,
                restarts = session.restarts,
                repair = repair,
                waitReason = waitReason,
                userAction = userAction,
                nextAt = nextAt,
                failed = failed,
                lastCheck = lastCheck,
            ),
        )
    }

    companion object {
        private const val TAG = "Guardian"
        const val SETTLE_MS = 2_500L
        const val LISTS_WAIT_MS = 90_000L
        const val STOPPED_GRACE_MS = 4_000L
        const val STARTING_TIMEOUT_MS = 45_000L
        const val START_TIMEOUT_MS = 30_000L
        const val OFFLINE_RECHECK_MS = 60_000L
        const val ERROR_RETRY_MS = 30_000L
        private val WAITING_ON_OTHERS = setOf(GuardianPhase.IDLE, GuardianPhase.NEEDS_USER, GuardianPhase.OFFLINE, GuardianPhase.FAILED)
    }
}
