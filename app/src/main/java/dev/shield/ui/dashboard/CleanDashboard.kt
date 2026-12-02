package dev.shield.ui.dashboard

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.shield.R
import dev.shield.core.checks.StatusLevel
import dev.shield.data.TunnelMode
import dev.shield.ui.common.Format
import dev.shield.ui.common.StatusDot
import dev.shield.ui.common.statusIcon
import dev.shield.ui.common.statusText
import dev.shield.ui.nav.Routes
import dev.shield.ui.theme.LocalStatusColors

/**
 * The "Clean" dashboard: one calm status card with a single clear button, a compact number row and the
 * protection layers as a list. Same content and actions as the classic dashboard, less visual noise.
 */
@Composable
internal fun CleanDashboard(ui: DashUi, a: DashActions, vm: DashboardViewModel) {
    val tunnel = ui.tunnel
    val data = ui.data
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
    ) {
        Spacer(Modifier.height(20.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            // protection level as a quiet pill; opens the protection settings
            Surface(
                onClick = { a.openSettings(Routes.PROTECTION) },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(levelName(ui.settings.protectionLevel)), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        Spacer(Modifier.height(16.dp))

        StatusHero(ui, a)

        if (ui.guardVisible) {
            Spacer(Modifier.height(12.dp))
            GuardianPanel(ui, a)
        }

        Spacer(Modifier.height(16.dp))
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(vertical = 18.dp)) {
                Stat(Format.number(data.blockedToday), stringResource(R.string.clean_blocked), Modifier.weight(1f)) { a.openLog() }
                Stat(Format.number(data.queriesToday), stringResource(R.string.clean_queries), Modifier.weight(1f)) { a.openLog() }
                Stat(ui.overview?.score?.score?.toString() ?: "–", stringResource(R.string.clean_score), Modifier.weight(1f)) {
                    a.openSettings(Routes.CHECKS)
                }
            }
        }

        Spacer(Modifier.height(24.dp))
        Label(stringResource(R.string.clean_layers))
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
            Column {
                LayerRow(
                    Icons.Filled.Block, stringResource(R.string.layer_blocker),
                    stringResource(R.string.blocked_today) + " · " + Format.number(data.blockedToday),
                    if (tunnel.running) StatusLevel.PROTECTED else StatusLevel.UNPROTECTED,
                ) { a.openLog() }
                Divider()
                LayerRow(Icons.Filled.VpnKey, stringResource(R.string.layer_vpn), vpnTitle(tunnel) + " · " + vpnDetail(tunnel, ui.server), vpnLevel(tunnel)) {
                    a.openSettings(Routes.VPN)
                }
                Divider()
                LayerRow(
                    Icons.Filled.Apps, stringResource(R.string.layer_firewall),
                    Format.number(data.firewallBlocked) + " " +
                        stringResource(if (tunnel.mode == TunnelMode.FULL) R.string.apps_blocked_packet else R.string.apps_blocked_dns),
                    if (tunnel.running) StatusLevel.PROTECTED else StatusLevel.UNPROTECTED,
                ) { a.openSettings(Routes.APPS) }
                Divider()
                LayerRow(
                    Icons.Filled.Wifi, stringResource(R.string.layer_network),
                    listOf(networkTitle(ui.net), networkDetail(ui.net, tunnel)).filter { it.isNotBlank() }.joinToString(" · "),
                    networkLevel(ui.net, tunnel),
                ) { a.openSettings(Routes.CHECKS) }
            }
        }
        if (data.phishingToday > 0) {
            Text(
                stringResource(R.string.phishing_blocked, data.phishingToday),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 8.dp),
            )
        }

        Spacer(Modifier.height(16.dp))
        SelfTestRow(ui.overview?.selfTest, ui.testing || ui.guard.busy, onRun = a.runSelfTest, onOpen = a.showTests)

        Spacer(Modifier.height(28.dp))
        ChartSection(data)

        Spacer(Modifier.height(28.dp))
        TopLists(data, ui.settings, vm, a)

        ui.overview?.let { o ->
            if (o.score.topFindings.isNotEmpty()) {
                Spacer(Modifier.height(28.dp))
                SectionHeader(stringResource(R.string.recommendations))
                o.score.topFindings.forEach { f -> RecommendationRow(f, vm, a.openSettings) }
            }
        }

        Spacer(Modifier.height(16.dp))
        AdFreeCard(a)
        AiAndPanic(ui, a, vm)
    }
}

/** Status card: a soft glowing orb, one word, one line of explanation, one button. */
@Composable
private fun StatusHero(ui: DashUi, a: DashActions) {
    val ctx = LocalContext.current
    val colors = LocalStatusColors.current
    val target = when {
        !ui.on -> MaterialTheme.colorScheme.outline
        ui.checking -> MaterialTheme.colorScheme.primary
        else -> colors.of(ui.level)
    }
    val tint by animateColorAsState(target, tween(600), label = "orb")
    val inf = rememberInfiniteTransition(label = "orb")
    val sweep by inf.animateFloat(0f, 360f, infiniteRepeatable(tween(1600, easing = LinearEasing)), label = "sweep")
    val pulse by inf.animateFloat(0.85f, 1f, infiniteRepeatable(tween(2200), RepeatMode.Reverse), label = "pulse")
    val stateText = when {
        ui.tunnel.panic -> stringResource(R.string.status_panic)
        !ui.on -> stringResource(R.string.off)
        ui.checking -> stringResource(R.string.status_checking)
        else -> statusText(ui.level)
    }
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(148.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val r = size.minDimension / 2
                    val glow = if (ui.on && !ui.checking) pulse else 1f
                    drawCircle(tint.copy(alpha = 0.08f * glow), radius = r)
                    drawCircle(tint.copy(alpha = 0.14f), radius = r * 0.74f)
                    if (ui.checking) {
                        val w = 3.dp.toPx()
                        drawArc(
                            tint, sweep - 90f, 80f, useCenter = false,
                            topLeft = androidx.compose.ui.geometry.Offset(w / 2, w / 2),
                            size = androidx.compose.ui.geometry.Size(size.width - w, size.height - w),
                            style = Stroke(w, cap = StrokeCap.Round),
                        )
                    }
                }
                Box(
                    Modifier.size(76.dp).clip(CircleShape).background(tint.copy(alpha = if (ui.on) 0.22f else 0.12f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        when {
                            !ui.on -> Icons.Filled.PowerSettingsNew
                            ui.checking || ui.level == StatusLevel.PROTECTED -> Icons.Filled.Shield
                            else -> statusIcon(ui.level)
                        },
                        contentDescription = null,
                        tint = if (ui.on) tint else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(40.dp),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(stateText, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(4.dp))
            Text(
                hintText(ui),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(20.dp))
            val switchModifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).semantics {
                contentDescription = ctx.getString(R.string.cd_protection_switch)
                stateDescription = stateText
            }
            if (!ui.on) {
                Button(onClick = { a.toggle(true) }, shape = CircleShape, modifier = switchModifier) {
                    Icon(Icons.Filled.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.clean_turn_on), style = MaterialTheme.typography.titleMedium)
                }
            } else {
                FilledTonalButton(onClick = { a.toggle(false) }, shape = CircleShape, modifier = switchModifier) {
                    Text(stringResource(R.string.clean_turn_off), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
private fun Stat(value: String, label: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun Label(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
    )
}

@Composable
private fun Divider() = HorizontalDivider(Modifier.padding(start = 60.dp), color = MaterialTheme.colorScheme.outlineVariant)

/** One protection layer as a list row: icon, name, one line of detail, status icon (never colour alone). */
@Composable
private fun LayerRow(icon: ImageVector, title: String, detail: String, level: StatusLevel?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(32.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (level != null) StatusDot(level)
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}
