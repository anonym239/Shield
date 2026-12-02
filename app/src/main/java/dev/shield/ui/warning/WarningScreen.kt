package dev.shield.ui.warning

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.GppBad
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.shield.R
import dev.shield.core.filter.LookalikeHit
import dev.shield.core.filter.SiteWarning
import dev.shield.core.filter.SiteWarnings
import dev.shield.core.filter.WarnKind

/** The warning shown over the browser: what was held back, why, and the two ways out. */
@Composable
fun WarningScreen(shown: SiteWarnings.Shown, onBack: () -> Unit, onOpenAnyway: (Boolean) -> Unit) {
    val w = shown.warning
    val test = w.kind == WarnKind.TEST
    val colors = MaterialTheme.colorScheme
    val accent = if (test) colors.primary else colors.error
    val accentContainer = if (test) colors.primaryContainer else colors.errorContainer
    var expanded by rememberSaveable { mutableStateOf(false) }
    var always by rememberSaveable { mutableStateOf(false) }

    Surface(Modifier.fillMaxSize(), color = colors.surface) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Shield, contentDescription = null, tint = colors.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(32.dp))
            Box(
                Modifier.size(104.dp).clip(CircleShape).background(accentContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (test) Icons.Filled.Science else Icons.Filled.GppBad,
                    contentDescription = stringResource(if (test) R.string.warn_icon_test else R.string.warn_icon_desc),
                    tint = accent,
                    modifier = Modifier.size(56.dp),
                )
            }
            Spacer(Modifier.height(24.dp))
            Text(
                title(w),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.warn_held),
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
                color = colors.onSurfaceVariant,
            )
            Spacer(Modifier.height(20.dp))

            Surface(shape = RoundedCornerShape(16.dp), color = colors.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.warn_address), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    val unicode = w.lookalike?.unicode
                    Text(unicode ?: w.domain, style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Monospace)
                    if (unicode != null) {
                        Text(
                            stringResource(R.string.warn_real_name, w.domain),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    w.lookalike?.official?.let {
                        Text(stringResource(R.string.warn_official, it), style = MaterialTheme.typography.bodyMedium, color = colors.primary)
                    }
                    Text(stringResource(R.string.warn_opened_in, shown.appLabel), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(12.dp))
            InfoRow(Icons.Outlined.Info, reason(w))
            if (!test) InfoRow(Icons.Outlined.Password, stringResource(R.string.warn_tip))
            Spacer(Modifier.height(24.dp))

            Button(onClick = onBack, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.warn_back), style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(8.dp))
            if (!expanded) {
                TextButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.warn_continue_more), color = colors.onSurfaceVariant)
                }
            } else {
                // second step on purpose: no accidental tap opens a phishing page
                Surface(shape = RoundedCornerShape(16.dp), color = accentContainer.copy(alpha = 0.45f), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            stringResource(if (test) R.string.warn_continue_explain_test else R.string.warn_continue_explain),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (!test) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .toggleable(value = always, role = Role.Checkbox, onValueChange = { always = it }),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = always, onCheckedChange = null)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.warn_always_allow), style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        OutlinedButton(
                            onClick = { onOpenAnyway(always) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = accent),
                            border = BorderStroke(1.dp, accent),
                        ) { Text(stringResource(R.string.warn_continue)) }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                stringResource(R.string.warn_footer),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun InfoRow(icon: ImageVector, text: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun title(w: SiteWarning): String = when (w.kind) {
    WarnKind.PHISHING -> stringResource(R.string.warn_title_phishing)
    WarnKind.MALWARE -> stringResource(R.string.warn_title_malware)
    WarnKind.LOOKALIKE -> w.lookalike?.brand?.let { stringResource(R.string.warn_title_lookalike_brand, it) }
        ?: stringResource(R.string.warn_title_lookalike)
    WarnKind.TEST -> stringResource(R.string.warn_title_test)
}

@Composable
private fun reason(w: SiteWarning): String {
    val unknown = stringResource(R.string.warn_unknown_list)
    return when (w.kind) {
        WarnKind.PHISHING -> stringResource(R.string.warn_reason_phishing, w.listName ?: unknown)
        WarnKind.MALWARE -> stringResource(R.string.warn_reason_malware, w.listName ?: unknown)
        WarnKind.TEST -> stringResource(R.string.warn_reason_test)
        WarnKind.LOOKALIKE -> {
            val hit = w.lookalike
            when (hit?.kind) {
                LookalikeHit.Kind.HOMOGLYPH -> stringResource(R.string.warn_reason_homoglyph, hit.official ?: "")
                LookalikeHit.Kind.BRAND_IMPERSONATION -> stringResource(R.string.warn_reason_brand, hit.brand ?: "", hit.official ?: "")
                LookalikeHit.Kind.MIXED_SCRIPT, null -> stringResource(R.string.warn_reason_mixed)
            }
        }
    }
}
