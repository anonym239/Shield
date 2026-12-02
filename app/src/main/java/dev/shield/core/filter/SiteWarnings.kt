package dev.shield.core.filter

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.widget.Toast
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.shield.R
import dev.shield.core.dns.SiteWarningHook
import dev.shield.data.Settings
import dev.shield.data.repo.AppRepository
import dev.shield.data.repo.RulesRepository
import dev.shield.data.repo.SettingsRepository
import dev.shield.logging.EventLogger
import dev.shield.logging.EventType
import dev.shield.logging.Severity
import dev.shield.logging.ShieldLog
import dev.shield.ui.warning.WarningOverlay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Warning page: when a browser – any browser – asks for a phishing / dangerous site or a fake address
 * of a well-known site, the name is answered with NXDOMAIN (the page does not load) and Shield shows a
 * full-screen warning over the browser with "Zurück in Sicherheit" and "Trotzdem öffnen".
 *
 * Why an overlay and not a page inside the browser: almost every site uses HTTPS. Shield cannot answer
 * in the site's name without breaking HTTPS (a fake certificate would be a man-in-the-middle and is
 * refused by browsers), so the warning is shown above the browser instead. This needs the permission
 * "Über anderen Apps einblenden"; without it dangerous sites stay silently blocked as before.
 *
 * Other apps are never interrupted: their requests are filtered exactly as before.
 */
@Singleton
class SiteWarnings @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsRepo: SettingsRepository,
    private val rules: RulesRepository,
    private val apps: AppRepository,
    private val events: EventLogger,
) : SiteWarningHook {

    /** A warning on screen. */
    data class Shown(val warning: SiteWarning, val appLabel: String, val at: Long)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val main = Handler(Looper.getMainLooper())
    private val memory = SiteWarningMemory()
    private val overlay by lazy { WarningOverlay(context) }

    private val _current = MutableStateFlow<Shown?>(null)

    /** The warning on screen right now (null: none). */
    val current: StateFlow<Shown?> = _current.asStateFlow()

    private val _overlayAllowed = MutableStateFlow(canDrawOverlays())

    /** "Über anderen Apps einblenden" granted (refreshed by [refreshPermission]). */
    val overlayAllowed: StateFlow<Boolean> = _overlayAllowed.asStateFlow()

    @Volatile private var settings = Settings()

    @Volatile private var browserApps: Set<Int> = emptySet()

    @Volatile private var browsersLoadedAt = 0L

    @Volatile private var missingPermissionLogged = false

    /** The warning window is attached right now (tests, diagnostics). */
    @Volatile var windowShown: Boolean = false
        private set

    /** End-to-end tests: uids handled like a browser. */
    val testBrowserUids: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    init {
        scope.launch { settingsRepo.settings.collect { settings = it } }
    }

    override fun check(uid: Int, domain: String, decision: FilterDecision): WarnVerdict {
        val s = settings
        if (!s.siteWarnings) return WarnVerdict.NONE
        val browser = isBrowser(uid)
        // the look-alike check only runs for browsers: app traffic is never second-guessed
        val w = SiteWarningRules.warningFor(domain, decision, s.lookalikeWarnings && browser) ?: return WarnVerdict.NONE
        if (memory.isAllowed(w.domain)) return WarnVerdict.BYPASS
        if (!browser) return WarnVerdict.NONE
        if (!refreshPermission()) {
            if (!missingPermissionLogged) {
                missingPermissionLogged = true
                events.warn(
                    EventType.SITE_WARNING,
                    "Warnseite nicht möglich: Erlaubnis „Über anderen Apps einblenden“ fehlt – ${w.domain} wurde still blockiert",
                )
            }
            return WarnVerdict.NONE
        }
        // one warning at a time; a browser asks for A, AAAA and HTTPS at once
        if (_current.value == null && memory.claim(w.domain, REPEAT_MS)) show(w, uid)
        return WarnVerdict.WARN
    }

    override fun bypassed(domain: String): Boolean = memory.isAllowed(domain.trimEnd('.').lowercase())

    /** Re-reads the overlay permission (it can change in the system settings at any time). */
    fun refreshPermission(): Boolean = canDrawOverlays().also { _overlayAllowed.value = it }

    /** "Zurück in Sicherheit": the site stays held back. */
    fun goBack() {
        val c = _current.value ?: return
        memory.touch(c.warning.domain)
        close()
        events.info(EventType.SITE_WARNING, "Zurück: ${c.warning.domain} wurde nicht geöffnet")
    }

    /** "Trotzdem öffnen": released for [ALLOW_MS]; [always] adds an own allow rule. */
    fun openAnyway(always: Boolean) {
        val c = _current.value ?: return
        val d = c.warning.domain
        close()
        if (c.warning.kind == WarnKind.TEST) {
            toast(R.string.warn_toast_test)
            return
        }
        memory.allow(d, ALLOW_MS)
        events.warn(EventType.SITE_WARNING, "Trotzdem geöffnet: $d (für 1 Stunde freigegeben)")
        if (always) {
            scope.launch {
                val ok = try {
                    rules.setCustomRule(d, allow = true)
                } catch (e: Exception) {
                    ShieldLog.e(TAG, "allow rule failed", e)
                    false
                }
                if (!ok) events.record(EventType.ERROR, Severity.WARNING, "Warnseite: Regel „$d erlauben“ konnte nicht gespeichert werden")
            }
        }
        toast(R.string.warn_toast_reload)
    }

    /** Address of Shield's test page; a browser opening it gets the warning. */
    val testUrl: String get() = "http://${SiteWarningRules.TEST_DOMAIN}/"

    private fun show(w: SiteWarning, uid: Int) {
        val shown = Shown(w, apps.resolve(uid).second, System.currentTimeMillis())
        // DNS threads run in parallel: only one warning wins, the others stay held back silently
        if (!_current.compareAndSet(null, shown)) return
        events.warn(EventType.SITE_WARNING, "Warnseite: ${w.domain} angehalten (${reason(w)}) – ${shown.appLabel}")
        val s = settings
        main.post {
            try {
                overlay.show(shown, s, onBack = ::goBack, onOpenAnyway = ::openAnyway)
                windowShown = true
            } catch (e: Exception) {
                // e.g. permission withdrawn a moment ago: the site stays blocked, the log says why
                ShieldLog.e(TAG, "overlay failed", e)
                events.record(EventType.ERROR, Severity.WARNING, "Warnseite konnte nicht angezeigt werden (${e.javaClass.simpleName})")
                _current.value = null
            }
        }
    }

    private fun close() {
        _current.value = null
        main.post {
            try {
                overlay.hide()
                windowShown = false
            } catch (e: Exception) {
                ShieldLog.e(TAG, "overlay hide failed", e)
            }
        }
    }

    private fun toast(res: Int) = main.post { Toast.makeText(context, context.getString(res), Toast.LENGTH_LONG).show() }

    private fun reason(w: SiteWarning): String = when (w.kind) {
        WarnKind.PHISHING -> "Phishing-Liste: ${w.listName}"
        WarnKind.MALWARE -> "Liste gefährlicher Seiten: ${w.listName}"
        WarnKind.LOOKALIKE -> w.lookalike?.official?.let { "sieht aus wie $it" } ?: "gemischte Alphabete"
        WarnKind.TEST -> "Test"
    }

    private fun canDrawOverlays(): Boolean = android.provider.Settings.canDrawOverlays(context)

    /** Apps that open any web address: Chrome, Firefox, Samsung Internet, Brave, Edge, DuckDuckGo … */
    fun isBrowser(uid: Int): Boolean {
        if (uid in testBrowserUids) return true
        if (uid < Process.FIRST_APPLICATION_UID) return false
        val now = SystemClock.elapsedRealtime()
        if (browsersLoadedAt == 0L || now - browsersLoadedAt > BROWSERS_TTL_MS) {
            browsersLoadedAt = now
            browserApps = loadBrowsers()
        }
        // same app in a work profile / second user: compare the app id
        return uid % PER_USER_RANGE in browserApps
    }

    @Suppress("DEPRECATION") // the flags overload needs API 33
    private fun loadBrowsers(): Set<Int> = try {
        val web = Intent(Intent.ACTION_VIEW, "http://example.com/".toUri()).addCategory(Intent.CATEGORY_BROWSABLE)
        context.packageManager.queryIntentActivities(web, PackageManager.MATCH_ALL)
            .mapTo(HashSet()) { it.activityInfo.applicationInfo.uid % PER_USER_RANGE }
    } catch (e: Exception) {
        ShieldLog.e(TAG, "browser list failed", e)
        events.record(EventType.ERROR, Severity.WARNING, "Warnseite: Liste der Browser nicht lesbar (${e.javaClass.simpleName})")
        browserApps
    }

    companion object {
        private const val TAG = "SiteWarnings"

        /** "Trotzdem öffnen" releases the site for one hour. */
        const val ALLOW_MS = 60 * 60_000L

        /** No second warning for the same site within this time. */
        const val REPEAT_MS = 3_000L
        private const val BROWSERS_TTL_MS = 10 * 60_000L
        private const val PER_USER_RANGE = 100_000
    }
}
