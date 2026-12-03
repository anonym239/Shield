package dev.shield.ui.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.shield.R
import dev.shield.core.vpn.TunnelPhase
import dev.shield.data.Settings
import dev.shield.ui.common.Recommendations
import dev.shield.ui.common.SectionTitle
import dev.shield.ui.common.SwitchRow
import dev.shield.ui.theme.LocalStatusColors

/** Settings → Schutz → Warnseite: switches, the overlay permission and a test. */
@Composable
internal fun SiteWarningSection(s: Settings, vm: SettingsViewModel) {
    val ctx = LocalContext.current
    val allowed by vm.siteWarnings.overlayAllowed.collectAsStateWithLifecycle()
    val tunnel by vm.tunnel.collectAsStateWithLifecycle()
    // the permission is granted in the system settings: read it again when coming back
    LifecycleResumeEffect(Unit) {
        vm.siteWarnings.refreshPermission()
        onPauseOrDispose { }
    }

    SectionTitle(stringResource(R.string.set_warnings))
    SwitchRow(
        stringResource(R.string.set_site_warnings), stringResource(R.string.set_site_warnings_sub), s.siteWarnings,
        { v -> vm.update { it.copy(siteWarnings = v) } },
    )
    SwitchRow(
        stringResource(R.string.set_lookalike), stringResource(R.string.set_lookalike_sub), s.lookalikeWarnings,
        { v -> vm.update { it.copy(lookalikeWarnings = v) } }, enabled = s.siteWarnings,
    )
    if (!s.siteWarnings) return

    val status = LocalStatusColors.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        // state as icon + text, never by colour alone
        Icon(
            if (allowed) Icons.Filled.CheckCircle else Icons.Filled.Warning,
            contentDescription = null,
            tint = if (allowed) status.green else status.red,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.set_overlay_perm), style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(if (allowed) R.string.set_overlay_ok else R.string.set_overlay_missing),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!allowed) {
            Spacer(Modifier.width(8.dp))
            Button(onClick = { openOverlaySettings(ctx) }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.set_overlay_grant))
            }
        }
    }
    OutlinedButton(
        onClick = {
            if (tunnel.phase != TunnelPhase.RUNNING) {
                vm.message(ctx.getString(R.string.set_warn_try_needs_on))
            } else {
                openTestPage(ctx, vm)
            }
        },
        enabled = allowed,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).heightIn(min = 48.dp),
    ) {
        Icon(Icons.Filled.OpenInBrowser, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.set_warn_try))
    }
    Text(
        stringResource(R.string.set_warn_try_sub),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

private fun openOverlaySettings(ctx: Context) {
    val intent = Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:${ctx.packageName}".toUri())
    Recommendations.open(ctx, intent)
}

private fun openTestPage(ctx: Context, vm: SettingsViewModel) {
    val intent = Intent(Intent.ACTION_VIEW, vm.siteWarnings.testUrl.toUri())
        .addCategory(Intent.CATEGORY_BROWSABLE)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        ctx.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        vm.message(ctx.getString(R.string.set_warn_no_browser))
    }
}
