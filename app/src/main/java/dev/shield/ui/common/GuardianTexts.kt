package dev.shield.ui.common

import android.content.Context
import android.content.Intent
import android.provider.Settings
import dev.shield.R
import dev.shield.core.checks.GuardianPhase
import dev.shield.core.checks.GuardianState
import dev.shield.core.checks.RepairKind
import dev.shield.core.checks.UserAction
import dev.shield.core.checks.WaitReason

/** Texts for what the self-repair is doing (dashboard, notification). */
object GuardianTexts {
    fun line(ctx: Context, g: GuardianState): String = when (g.phase) {
        GuardianPhase.STARTING -> ctx.getString(R.string.guard_starting)
        GuardianPhase.CHECKING ->
            if (g.checks > 0) ctx.getString(R.string.guard_checking_again, g.checks + 1) else ctx.getString(R.string.guard_checking)
        GuardianPhase.WAITING -> ctx.getString(
            when (g.waitReason) {
                WaitReason.VPN_HANDSHAKE -> R.string.guard_wait_vpn
                WaitReason.DNS_SETTLING -> R.string.guard_wait_dns
                WaitReason.LISTS_LOADING -> R.string.guard_wait_lists
                WaitReason.UPSTREAM_RETRY, null -> R.string.guard_wait_upstream
            },
        )
        GuardianPhase.REPAIRING ->
            if (g.repair == RepairKind.LISTS) {
                ctx.getString(R.string.guard_repair_lists)
            } else {
                ctx.getString(R.string.guard_repair_tunnel, maxOf(1, g.restarts + if (g.nextAt > 0) 1 else 0))
            }
        GuardianPhase.OFFLINE -> ctx.getString(R.string.guard_offline)
        GuardianPhase.NEEDS_USER -> ctx.getString(userAction(g.userAction))
        GuardianPhase.FAILED -> ctx.getString(R.string.guard_failed)
        GuardianPhase.OK, GuardianPhase.IDLE -> ""
    }

    fun userAction(a: UserAction?): Int = when (a) {
        UserAction.PRIVATE_DNS -> R.string.guard_user_private_dns
        UserAction.CAPTIVE_PORTAL -> R.string.guard_user_captive
        UserAction.VPN_PERMISSION, null -> R.string.guard_user_vpn_permission
    }

    /** Button label for a problem the user has to fix (null: VPN permission, handled by the power button flow). */
    fun userButton(a: UserAction?): Int = when (a) {
        UserAction.PRIVATE_DNS -> R.string.guard_open_settings
        UserAction.CAPTIVE_PORTAL -> R.string.guard_open_wifi
        UserAction.VPN_PERMISSION, null -> R.string.guard_allow_vpn
    }

    /** System screen that fixes the problem. Private DNS sits under "Network & internet" (no public direct link). */
    fun userIntent(a: UserAction?): Intent? = when (a) {
        UserAction.PRIVATE_DNS -> Intent(Settings.ACTION_WIRELESS_SETTINGS)
        UserAction.CAPTIVE_PORTAL -> Intent(Settings.ACTION_WIFI_SETTINGS)
        else -> null
    }

    /** "12 s" / "3 min" until [at]. */
    fun countdown(ctx: Context, at: Long, now: Long): String {
        val s = ((at - now + 999) / 1000).coerceAtLeast(0)
        return if (s < 60) ctx.getString(R.string.guard_seconds, s) else ctx.getString(R.string.guard_minutes, (s + 59) / 60)
    }
}
