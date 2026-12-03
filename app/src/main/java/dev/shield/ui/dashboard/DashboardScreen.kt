@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package dev.shield.ui.dashboard

import android.Manifest
import android.app.Activity
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PowerSettingsNew
import dev.shield.data.ProtectionLevel
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.mutableLongStateOf
import dev.shield.core.checks.GuardianPhase
import dev.shield.core.checks.GuardianState
import dev.shield.core.checks.Overview
import dev.shield.core.checks.SelfTestProgress
import dev.shield.data.Settings
import dev.shield.data.UiStyle
import dev.shield.ui.common.GuardianTexts
import dev.shield.ui.theme.LocalUiStyle
import kotlinx.coroutines.delay
import dev.shield.R
import dev.shield.core.checks.Finding
import dev.shield.core.checks.SelfTestReport
import dev.shield.core.checks.StatusLevel
import dev.shield.core.checks.StatusReason
import dev.shield.core.checks.TestId
import dev.shield.core.firewall.NetType
import dev.shield.core.vpn.AutoVpnPolicy
import dev.shield.core.vpn.NetworkState
import dev.shield.core.vpn.TunnelPhase
import dev.shield.core.vpn.TunnelState
import dev.shield.data.TunnelMode
import dev.shield.ui.common.AppIcon
import dev.shield.ui.common.Format
import dev.shield.ui.common.Recommendations
import dev.shield.ui.common.StatusDot
import dev.shield.ui.common.statusIcon
import dev.shield.ui.common.statusText
import dev.shield.ui.nav.Routes
import dev.shield.ui.theme.BigNumber
import dev.shield.ui.theme.LocalStatusColors

/** Everything the dashboard shows, collected once and handed to the chosen design. */
internal data class DashUi(
    val tunnel: TunnelState,
    val overview: Overview?,
    val data: DashboardData,
    val net: NetworkState,
    val testing: Boolean,
    val settings: Settings,
    val guard: GuardianState,
    val progress: SelfTestProgress,
    val server: ActiveServer?,
) {
    val level: StatusLevel get() = overview?.status?.level ?: if (tunnel.running) StatusLevel.LIMITED else StatusLevel.UNPROTECTED
    val reasons: List<StatusReason> get() = overview?.status?.reasons.orEmpty()

    /** On = the user wants protection and it is running, starting or being repaired. */
    val on: Boolean get() = settings.protectionEnabled && (tunnel.phase != TunnelPhase.STOPPED || guard.busy)

    /** Still working on it: spinner instead of a final verdict. */
    val checking: Boolean
        get() = on && (tunnel.phase == TunnelPhase.STARTING || testing || guard.busy || StatusReason.SELFTEST_PENDING in reasons)

    /** The self-repair has something to show (progress, waiting, or it needs the user). */
    val guardVisible: Boolean
        get() = settings.protectionEnabled && !tunnel.panic && guard.phase != GuardianPhase.OK && guard.phase != GuardianPhase.IDLE
}

/** Navigation and actions shared by both designs. */
internal class DashActions(
    val toggle: (Boolean) -> Unit,
    val openApp: (String) -> Unit,
    val openLog: () -> Unit,
    val openSettings: (String) -> Unit,
    val showTests: () -> Unit,
    val runSelfTest: () -> Unit,
    val retryNow: () -> Unit,
    val userAction: () -> Unit,
    val panic: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    onOpenApp: (String) -> Unit,
    onOpenLog: () -> Unit,
    onOpenSettings: (String) -> Unit,
    vm: DashboardViewModel = hiltViewModel(),
) {
    val ctx = LocalContext.current
    val tunnel by vm.tunnel.collectAsStateWithLifecycle()
    val overview by vm.overview.collectAsStateWithLifecycle()
    val data by vm.data.collectAsStateWithLifecycle()
    val net by vm.network.collectAsStateWithLifecycle()
    val testing by vm.selfTestRunning.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val guard by vm.guard.collectAsStateWithLifecycle()
    val progress by vm.selfTestProgress.collectAsStateWithLifecycle()
    val server by vm.activeServer.collectAsStateWithLifecycle()
    var showTests by rememberSaveable { mutableStateOf(false) }
    var confirmPanic by remember { mutableStateOf(false) }

    // every time the dashboard comes back (e.g. after fixing "Private DNS" in the system settings)
    LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose { }
    }

    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val vpnPermission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) vm.setProtection(true)
    }
    val toggle: (Boolean) -> Unit = { on ->
        if (on) {
            if (Build.VERSION.SDK_INT >= 33 && !settings.quietMode) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            val intent = vm.controller.permissionIntent()
            if (intent != null) vpnPermission.launch(intent) else vm.setProtection(true)
        } else {
            vm.setProtection(false)
        }
    }
    val ui = DashUi(tunnel, overview, data, net, testing, settings, guard, progress, server)
    val actions = DashActions(
        toggle = toggle,
        openApp = onOpenApp,
        openLog = onOpenLog,
        openSettings = onOpenSettings,
        showTests = { showTests = true },
        runSelfTest = vm::runSelfTest,
        retryNow = vm::retryNow,
        userAction = {
            val intent = GuardianTexts.userIntent(guard.userAction)
            if (intent != null) Recommendations.open(ctx, intent) else toggle(true)
        },
        panic = { if (tunnel.panic) vm.setPanic(false) else confirmPanic = true },
    )

    if (LocalUiStyle.current == UiStyle.CLEAN) {
        CleanDashboard(ui, actions, vm)
    } else {
        ClassicDashboard(ui, actions, vm)
    }

    if (showTests) {
        ModalBottomSheet(onDismissRequest = { showTests = false }) {
            SelfTestList(overview?.selfTest)
        }
    }
    if (confirmPanic) {
        AlertDialog(
            onDismissRequest = { confirmPanic = false },
            title = { Text(stringResource(R.string.panic_button)) },
            text = { Text(stringResource(R.string.panic_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmPanic = false
                    vm.setPanic(true)
                }) { Text(stringResource(R.string.panic_do)) }
            },
            dismissButton = { TextButton(onClick = { confirmPanic = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** Text under the power button: what Shield is doing right now, or why it is yellow/red. */
@Composable
internal fun hintText(u: DashUi): String {
    val ctx = LocalContext.current
    val g = u.guard
    return when {
        u.tunnel.panic -> stringResource(R.string.reason_panic)
        u.guardVisible && (g.busy || g.phase in GUARD_NEEDS_ATTENTION) -> GuardianTexts.line(ctx, g)
        !u.on -> stringResource(R.string.tap_to_enable)
        u.checking -> stringResource(R.string.reason_selftest_pending)
        else -> u.reasons.firstOrNull()?.let { stringResource(reasonText(it)) } ?: stringResource(R.string.tap_to_disable)
    }
}

internal val GUARD_NEEDS_ATTENTION = setOf(GuardianPhase.OFFLINE, GuardianPhase.NEEDS_USER, GuardianPhase.FAILED)

@Composable
private fun ClassicDashboard(ui: DashUi, a: DashActions, vm: DashboardViewModel) {
    val tunnel = ui.tunnel
    val data = ui.data
    val settings = ui.settings
    val overview = ui.overview
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(28.dp))
        PowerRing(level = ui.level, on = ui.on, checking = ui.checking, panic = tunnel.panic, onToggle = { a.toggle(!ui.on) })
        Spacer(Modifier.height(12.dp))
        Text(
            hintText(ui),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            stringResource(levelName(settings.protectionLevel)),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 4.dp).clickable { a.openSettings(Routes.PROTECTION) }.padding(8.dp),
        )
        if (ui.guardVisible) {
            Spacer(Modifier.height(12.dp))
            GuardianPanel(ui, a)
        }
        Spacer(Modifier.height(20.dp))

        // 2x2 protection layer cards
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LayerCard(
                Modifier.weight(1f), Icons.Filled.Block, stringResource(R.string.layer_blocker),
                if (tunnel.running) StatusLevel.PROTECTED else StatusLevel.UNPROTECTED,
                Format.number(data.blockedToday), stringResource(R.string.blocked_today),
            ) { a.openLog() }
            LayerCard(
                Modifier.weight(1f), Icons.Filled.VpnKey, stringResource(R.string.layer_vpn),
                vpnLevel(tunnel), vpnTitle(tunnel), vpnDetail(tunnel, ui.server),
            ) { a.openSettings(Routes.VPN) }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LayerCard(
                Modifier.weight(1f), Icons.Filled.Apps, stringResource(R.string.layer_firewall),
                if (tunnel.running) StatusLevel.PROTECTED else StatusLevel.UNPROTECTED,
                Format.number(data.firewallBlocked),
                stringResource(if (tunnel.mode == TunnelMode.FULL) R.string.apps_blocked_packet else R.string.apps_blocked_dns),
            ) { a.openSettings(Routes.APPS) }
            LayerCard(
                Modifier.weight(1f), Icons.Filled.Wifi, stringResource(R.string.layer_network),
                networkLevel(ui.net, tunnel), networkTitle(ui.net), networkDetail(ui.net, tunnel),
            ) { a.openSettings(Routes.CHECKS) }
        }
        if (data.phishingToday > 0) {
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.phishing_blocked, data.phishingToday),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }

        Spacer(Modifier.height(20.dp))
        SelfTestRow(overview?.selfTest, ui.testing || ui.guard.busy, onRun = a.runSelfTest, onOpen = a.showTests)

        Spacer(Modifier.height(28.dp))
        ChartSection(data)

        Spacer(Modifier.height(28.dp))
        TopLists(data, settings, vm, a)

        Spacer(Modifier.height(28.dp))
        overview?.let { o ->
            SectionHeader(stringResource(R.string.recommendations))
            Text(
                stringResource(R.string.score_value, o.score.score),
                style = BigNumber,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                stringResource(R.string.score_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            if (o.score.topFindings.isEmpty()) Hint(stringResource(R.string.no_recommendations))
            o.score.topFindings.forEach { f -> RecommendationRow(f, vm, a.openSettings) }
        }

        Spacer(Modifier.height(12.dp))
        AdFreeCard(a)
        AiAndPanic(ui, a, vm)
    }
}

@Composable
internal fun ChartSection(data: DashboardData) {
    SectionHeader(stringResource(R.string.chart_title))
    HourChart(data.hours)
    Text(
        stringResource(R.string.chart_summary, Format.number(data.queriesToday), Format.number(data.blockedToday)),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
    )
}

@Composable
internal fun TopLists(data: DashboardData, settings: Settings, vm: DashboardViewModel, a: DashActions) {
    SectionHeader(stringResource(R.string.top_apps))
    if (data.topApps.isEmpty()) {
        Hint(stringResource(R.string.no_data_yet))
    }
    data.topApps.forEach { app ->
        val (pkg, label) = vm.apps.resolve(app.uid)
        TopRow(
            leading = { AppIcon(vm.apps, pkg, label, 36) },
            title = label,
            value = Format.number(app.blocked),
            onClick = { a.openApp(pkg) },
        )
    }
    Spacer(Modifier.height(20.dp))
    SectionHeader(stringResource(R.string.top_domains))
    if (data.topDomains.isEmpty()) {
        Hint(stringResource(if (settings.noHistory) R.string.no_history_hint else R.string.no_data_yet))
    }
    data.topDomains.forEach { d ->
        TopRow(leading = null, title = d.domain, value = Format.number(d.count), onClick = a.openLog)
    }
}

@Composable
internal fun AdFreeCard(a: DashActions) {
    Card(
        onClick = { a.openSettings(Routes.ADFREE) },
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Block, contentDescription = null)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.adfree_title), style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(R.string.adfree_dashboard_sub),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun AiAndPanic(ui: DashUi, a: DashActions, vm: DashboardViewModel) {
    val ai by vm.aiVerdict.collectAsStateWithLifecycle()
    if (ui.settings.aiEnabled) ai?.let {
        Spacer(Modifier.height(12.dp))
        dev.shield.ui.settings.AiVerdictCard(it)
    }
    Spacer(Modifier.height(28.dp))
    if (ui.tunnel.running) {
        OutlinedButton(
            onClick = a.panic,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Icon(Icons.Filled.PanTool, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(if (ui.tunnel.panic) R.string.panic_off else R.string.panic_button))
        }
    }
    Spacer(Modifier.height(32.dp))
}

/**
 * Live start-up check: every test with ✓/✗/spinner while Shield checks and repairs, the next attempt
 * with a countdown, and a button when only the user can fix something.
 */
@Composable
internal fun GuardianPanel(ui: DashUi, a: DashActions) {
    val ctx = LocalContext.current
    val g = ui.guard
    val colors = LocalStatusColors.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(g.nextAt) {
        now = System.currentTimeMillis()
        while (now < g.nextAt) {
            delay(500)
            now = System.currentTimeMillis()
        }
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.guard_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (g.checks > 1 || g.restarts > 0) {
                    Text(
                        stringResource(R.string.guard_stats, g.checks, g.restarts),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (g.busy) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(8.dp))
            val p = ui.progress
            val shown = if (p.results.isNotEmpty() || p.current != null) p.results else ui.overview?.selfTest?.results.orEmpty()
            TestId.entries.forEach { id ->
                val r = shown.firstOrNull { it.id == id }
                val current = p.current == id
                // the VPN check only counts with a VPN profile
                if (id == TestId.VPN && !ui.tunnel.wgWanted && (r == null || r.passed == null) && !current) return@forEach
                val state = when {
                    current -> stringResource(R.string.test_state_running)
                    r?.passed == true -> stringResource(R.string.test_state_passed)
                    r?.passed == false -> stringResource(R.string.test_state_failed)
                    else -> stringResource(R.string.test_state_pending)
                }
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 32.dp).semantics(mergeDescendants = true) { stateDescription = state },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                        when {
                            current -> CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            r?.passed == true -> Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = colors.green, modifier = Modifier.size(20.dp))
                            r?.passed == false -> Icon(Icons.Filled.Cancel, contentDescription = null, tint = colors.red, modifier = Modifier.size(20.dp))
                            else -> Icon(
                                Icons.Outlined.RadioButtonUnchecked, contentDescription = null,
                                tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        stringResource(testName(id)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (r == null && !current) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            val waiting = g.nextAt > now
            if (waiting || g.phase in GUARD_NEEDS_ATTENTION) {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (waiting) stringResource(R.string.guard_next_in, GuardianTexts.countdown(ctx, g.nextAt, now)) else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    when (g.phase) {
                        GuardianPhase.NEEDS_USER -> Button(onClick = a.userAction, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(GuardianTexts.userButton(g.userAction)))
                        }
                        GuardianPhase.FAILED -> Button(onClick = a.runSelfTest, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.guard_repair_now))
                        }
                        else -> TextButton(onClick = a.retryNow, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.guard_retry_now))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PowerRing(level: StatusLevel, on: Boolean, checking: Boolean, panic: Boolean, onToggle: () -> Unit) {
    val ctx = LocalContext.current
    val colors = LocalStatusColors.current
    val target = when {
        !on -> MaterialTheme.colorScheme.outline
        checking -> MaterialTheme.colorScheme.primary
        else -> colors.of(level)
    }
    val ringColor by animateColorAsState(target, tween(600), label = "ring")
    val track = MaterialTheme.colorScheme.surfaceContainerHigh
    val inf = rememberInfiniteTransition(label = "power")
    val sweep by inf.animateFloat(0f, 360f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "sweep")
    val breathe by inf.animateFloat(0.92f, 1f, infiniteRepeatable(tween(1800), RepeatMode.Reverse), label = "breathe")
    val glow = if (on && !checking) breathe else 1f
    val stateText = when {
        panic -> stringResource(R.string.status_panic)
        !on -> stringResource(R.string.off)
        checking -> stringResource(R.string.status_checking)
        else -> statusText(level)
    }
    Box(
        Modifier
            .size(236.dp)
            .clip(CircleShape)
            .clickable(role = Role.Switch, onClick = onToggle)
            .semantics {
                contentDescription = ctx.getString(R.string.cd_protection_switch)
                stateDescription = stateText
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize().padding(10.dp)) {
            val w = 16.dp.toPx()
            drawCircle(track, style = Stroke(w))
            if (checking) {
                drawArc(ringColor, sweep - 90f, 100f, useCenter = false, style = Stroke(w, cap = StrokeCap.Round))
            } else if (on) {
                drawCircle(ringColor.copy(alpha = 0.12f * glow), radius = size.minDimension / 2 - w)
                drawArc(ringColor, -90f, 360f, useCenter = false, style = Stroke(w, cap = StrokeCap.Round))
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier
                    .size((96 * glow).dp)
                    .clip(CircleShape)
                    .background(if (on) ringColor.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    when {
                        !on -> Icons.Filled.PowerSettingsNew
                        checking -> Icons.Filled.Shield
                        level == StatusLevel.PROTECTED -> Icons.Filled.Shield
                        else -> statusIcon(level)
                    },
                    contentDescription = null,
                    tint = if (on) ringColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(56.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(stateText, style = MaterialTheme.typography.headlineMedium)
        }
    }
}

fun levelName(l: ProtectionLevel): Int = when (l) {
    ProtectionLevel.STANDARD -> R.string.level_standard
    ProtectionLevel.STRICT -> R.string.level_strict
    ProtectionLevel.MAXIMUM -> R.string.level_max
}

@Composable
internal fun LayerCard(
    modifier: Modifier,
    icon: ImageVector,
    title: String,
    level: StatusLevel?,
    big: String,
    detail: String,
    onClick: () -> Unit,
) {
    Card(
        modifier = modifier.heightIn(min = 132.dp).clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (level != null) {
                    StatusDot(level)
                } else {
                    Icon(
                        Icons.Filled.Info,
                        contentDescription = stringResource(R.string.not_configured),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(big, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun SelfTestRow(report: SelfTestReport?, running: Boolean, onRun: () -> Unit, onOpen: () -> Unit) {
    val ctx = LocalContext.current
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.selftest), style = MaterialTheme.typography.titleSmall)
                Text(
                    if (report == null) {
                        stringResource(R.string.selftest_never)
                    } else {
                        stringResource(
                            R.string.selftest_summary,
                            Format.ago(ctx, report.time),
                            report.passedCount,
                            report.applicable.size,
                        )
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (running) {
                CircularProgressIndicator(Modifier.size(28.dp))
            } else {
                FilledTonalButton(onClick = onRun, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.check_now))
                }
            }
        }
    }
}

@Composable
fun SelfTestList(report: SelfTestReport?) {
    Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 32.dp)) {
        Text(stringResource(R.string.selftest), style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(12.dp))
        if (report == null) {
            Text(stringResource(R.string.selftest_never))
            return
        }
        report.results.forEach { r ->
            val level = when (r.passed) {
                true -> StatusLevel.PROTECTED
                false -> StatusLevel.UNPROTECTED
                null -> StatusLevel.LIMITED
            }
            Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when (r.passed) { true -> "✓"; false -> "✗"; null -> "–" },
                    style = MaterialTheme.typography.titleLarge,
                    color = LocalStatusColors.current.of(level),
                    modifier = Modifier.width(32.dp),
                )
                Column {
                    Text(stringResource(testName(r.id)), style = MaterialTheme.typography.bodyLarge)
                    Text(r.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

fun testName(id: TestId): Int = when (id) {
    TestId.TUNNEL -> R.string.test_tunnel
    TestId.SYSTEM_DNS -> R.string.test_system_dns
    TestId.TEST_DOMAIN -> R.string.test_domain
    TestId.UPSTREAM -> R.string.test_upstream
    TestId.LISTS -> R.string.test_lists
    TestId.VPN -> R.string.test_vpn
}

@Composable
internal fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
    )
}

@Composable
internal fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
    )
}

@Composable
internal fun TopRow(leading: (@Composable () -> Unit)?, title: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(12.dp))
        }
        Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
internal fun RecommendationRow(f: Finding, vm: DashboardViewModel, onOpenSettings: (String) -> Unit) {
    val ctx = LocalContext.current
    val sys = Recommendations.systemIntent(f)
    val action: (() -> Unit)? = when {
        sys != null -> { { Recommendations.open(ctx, sys) } }
        f == Finding.LISTS_OUTDATED -> { { vm.updateLists() } }
        f == Finding.OPEN_WIFI_WITHOUT_VPN || f == Finding.KILL_SWITCH_OFF -> { { onOpenSettings(Routes.VPN) } }
        f == Finding.RISKY_APPS || f == Finding.CAPTIVE_PORTAL || f == Finding.DNS_LEAK -> { { onOpenSettings(Routes.CHECKS) } }
        f == Finding.PHISHING_OFF || f == Finding.SITE_WARNINGS_BLOCKED -> { { onOpenSettings(Routes.PROTECTION) } }
        f == Finding.SELFTEST_FAILED -> { { vm.runSelfTest() } }
        else -> null
    }
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).let { if (action != null) it.clickable(onClick = action) else it },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Row(Modifier.padding(16.dp).heightIn(min = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Lightbulb, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Text(stringResource(Recommendations.text(f)), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

fun reasonText(r: StatusReason): Int = when (r) {
    StatusReason.TUNNEL_OFF -> R.string.reason_tunnel_off
    StatusReason.TUNNEL_ERROR -> R.string.reason_tunnel_error
    StatusReason.SELFTEST_FAILED -> R.string.reason_selftest_failed
    StatusReason.PANIC -> R.string.reason_panic
    StatusReason.LISTS_MISSING -> R.string.reason_lists_missing
    StatusReason.LISTS_OUTDATED -> R.string.reason_lists_outdated
    StatusReason.VPN_DISCONNECTED -> R.string.reason_vpn_disconnected
    StatusReason.OPEN_WIFI_NO_VPN -> R.string.reason_open_wifi
    StatusReason.SELFTEST_PENDING -> R.string.reason_selftest_pending
}

/** null = no VPN profile set up (neutral, not a warning). */
internal fun vpnLevel(t: TunnelState): StatusLevel? = when {
    !t.wgWanted -> null
    !t.running -> StatusLevel.UNPROTECTED
    t.wgConnected -> StatusLevel.PROTECTED
    else -> StatusLevel.LIMITED
}

@Composable
internal fun vpnTitle(t: TunnelState): String = when {
    t.wgWanted && t.wgConnected -> stringResource(R.string.vpn_title_connected)
    t.wgWanted && t.running -> stringResource(R.string.vpn_title_connecting)
    t.wgWanted -> stringResource(R.string.vpn_title_off)
    else -> stringResource(R.string.not_configured)
}

@Composable
internal fun vpnDetail(t: TunnelState, server: ActiveServer?): String {
    val ctx = LocalContext.current
    val where = server?.let { s -> listOfNotNull(s.country?.let { dev.shield.core.vpn.Countries.flag(it) }, s.name).joinToString(" ") }
    return when {
        t.wgWanted && t.wgConnected -> listOfNotNull(where, stringResource(R.string.vpn_connected_since, Format.duration(ctx, t.wgSince)))
            .joinToString(" · ")
        t.wgWanted -> where ?: stringResource(R.string.vpn_connecting)
        else -> stringResource(R.string.vpn_setup_hint)
    }
}

internal fun networkLevel(n: NetworkState, t: TunnelState): StatusLevel = when {
    n.type == NetType.NONE -> StatusLevel.LIMITED
    n.type == NetType.WIFI && AutoVpnPolicy.isOpen(n.security) && !t.wgConnected -> StatusLevel.LIMITED
    n.captivePortal -> StatusLevel.LIMITED
    else -> StatusLevel.PROTECTED
}

@Composable
internal fun networkTitle(n: NetworkState): String = when (n.type) {
    NetType.WIFI -> stringResource(R.string.net_wifi)
    NetType.MOBILE -> stringResource(R.string.net_mobile)
    NetType.OTHER -> stringResource(R.string.net_other)
    NetType.NONE -> stringResource(R.string.net_none)
}

@Composable
internal fun networkDetail(n: NetworkState, t: TunnelState): String = when {
    n.type == NetType.WIFI && AutoVpnPolicy.isOpen(n.security) ->
        stringResource(if (t.wgConnected) R.string.net_open_vpn else R.string.net_open_insecure)
    n.type == NetType.WIFI -> stringResource(R.string.net_wifi_secure, n.security.name)
    n.type == NetType.MOBILE -> stringResource(R.string.net_mobile_detail)
    else -> ""
}
