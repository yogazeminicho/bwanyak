package id.bwanyak

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.MutableContextWrapper
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject

/** Satu akun WA yang sedang "bangun" (dimuat di memori). */
class Session(val accountId: String, val ctx: MutableContextWrapper, val webView: WebView)

/** Activity yang sedang menampilkan sesi (untuk file picker & izin mikrofon). */
interface SessionHost {
    val hostContext: Context
    fun onSessionsChanged()
    fun showFileChooser(callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean
    fun requestMic(request: PermissionRequest)
}

/**
 * Pusat penghematan RAM.
 *
 * - Semua akun memakai SATU proses renderer WebView bersama (bukan 1 browser per akun),
 *   dipisah lewat WebView Profile (cookie/IndexedDB/service worker sendiri-sendiri).
 * - Hanya [Prefs.maxLive] akun yang dimuat bersamaan. Sisanya "tidur": WebView-nya
 *   dihancurkan dan RAM-nya dilepas, tapi login tersimpan di profil, jadi saat dibuka
 *   lagi langsung masuk tanpa scan QR (cuma perlu beberapa detik memuat ulang).
 * - Akun yang paling lama tidak dibuka ditidurkan duluan (LRU). Akun yang di-pin dikecualikan.
 * - Saat sistem kekurangan memori, semua akun yang tidak terlihat & tidak di-pin langsung ditidurkan.
 */
object SessionManager {
    private const val TAG = "BWA"
    private val main = Handler(Looper.getMainLooper())

    /** accessOrder = true -> urutan dari yang paling lama tidak dipakai (LRU). */
    private val sessions = LinkedHashMap<String, Session>(16, 0.75f, true)
    private val unread = HashMap<String, Int>()
    /** Akun yang sudah selesai login (daftar chat sudah tampil). */
    private val ready = HashSet<String>()
    /** Akun yang sedang menampilkan layar chat (bukan daftar chat) di layout HP. */
    private val chatOpen = HashSet<String>()

    fun isChatOpen(): Boolean = visibleId?.let { it in chatOpen } ?: false

    /** Dari layar chat kembali ke daftar chat. */
    fun goBackToList() {
        evalVisible("window.__bwaBack && window.__bwaBack();")
    }
    /** Kapan terakhir tiap akun terlihat di layar (untuk tidur otomatis). */
    private val lastSeen = HashMap<String, Long>()
    private const val IDLE_CHECK_MS = 60_000L
    private val idleCheck = object : Runnable {
        override fun run() {
            sleepIdle()
            if (sessions.isNotEmpty()) main.postDelayed(this, IDLE_CHECK_MS)
        }
    }

    var visibleId: String? = null
        private set
    var appInForeground = false
        private set

    private var host: SessionHost? = null
    private var container: FrameLayout? = null

    val multiProfileSupported: Boolean by lazy { WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) }

    /** Sedang menautkan: ada akun yang terlihat tapi belum login. Layar dijaga tetap menyala saat ini. */
    fun isLinking(): Boolean = visibleId?.let { sessions.containsKey(it) && it !in ready } ?: false

    /** Klik "Tautkan dengan nomor telepon" begitu layar login siap (dicoba berulang sampai halamannya selesai dimuat). */
    fun autoPhoneLogin(attempt: Int = 0) {
        if (attempt > 15 || !isLinking()) return
        evalVisible(WaScripts.CLICK_PHONE_LOGIN) { r ->
            if (r?.contains("ok") != true) main.postDelayed({ autoPhoneLogin(attempt + 1) }, 1500)
        }
    }

    fun isAwake(id: String) = sessions.containsKey(id)
    fun awakeCount() = sessions.size
    fun unreadOf(id: String) = unread[id] ?: 0
    fun totalUnread() = unread.values.sum()

    // ---------------- Host / lifecycle ----------------

    fun attach(h: SessionHost, c: FrameLayout) {
        host = h
        container = c
        sessions.values.forEach { s ->
            s.ctx.baseContext = h.hostContext
            (s.webView.parent as? ViewGroup)?.removeView(s.webView)
            c.addView(s.webView, matchParent())
            s.webView.visibility = if (s.accountId == visibleId) View.VISIBLE else View.GONE
        }
    }

    fun detach(h: SessionHost) {
        if (host !== h) return
        // Activity dihancurkan tapi sesi tetap hidup (mis. dijaga KeepAliveService).
        sessions.values.forEach { s ->
            (s.webView.parent as? ViewGroup)?.removeView(s.webView)
            s.ctx.baseContext = App.instance
        }
        host = null
        container = null
    }

    private var timersPaused = false

    fun onForeground() {
        appInForeground = true
        if (timersPaused) {
            sessions.values.firstOrNull()?.webView?.resumeTimers()
            timersPaused = false
        }
        current()?.webView?.onResume()
        sleepIdle()
    }

    /** Tidurkan akun (bukan yang sedang dilihat, bukan yang di-pin) yang sudah lama tidak dibuka. */
    fun sleepIdle() {
        val min = Prefs.idleSleepMin
        if (min <= 0) return
        val limit = System.currentTimeMillis() - min * 60_000L
        val pinned = Prefs.accounts().filter { it.pinned }.map { it.id }.toSet()
        sessions.keys.toList().forEach { id ->
            if (id == visibleId && appInForeground) return@forEach
            if (id in pinned) return@forEach
            if ((lastSeen[id] ?: 0L) < limit) {
                Log.i(TAG, "Tidur otomatis: $id tidak dibuka > $min menit")
                sleep(id)
            }
        }
    }

    fun onBackground() {
        appInForeground = false
        visibleId?.let { lastSeen[it] = System.currentTimeMillis() }
        // Kalau notifikasi latar belakang menyala, jangan di-pause: QR/login & koneksi tetap berjalan normal.
        if (!Prefs.keepAlive) current()?.webView?.onPause()
        if (!Prefs.keepAlive) {
            // Mode super hemat: bekukan semua JavaScript saat aplikasi tidak dibuka.
            sessions.values.firstOrNull()?.let {
                it.webView.pauseTimers()
                timersPaused = true
            }
        }
    }

    // ---------------- Tampilkan / tidurkan ----------------

    fun current(): Session? = visibleId?.let { sessions[it] }

    fun show(id: String) {
        val acc = Prefs.account(id) ?: return
        val s = sessions[id] ?: create(acc)  // get() juga memperbarui urutan LRU
        val prev = visibleId
        val now = System.currentTimeMillis()
        prev?.let { lastSeen[it] = now }
        lastSeen[id] = now
        visibleId = id
        Prefs.lastAccountId = id
        sessions.values.forEach { other ->
            if (other.accountId == id) {
                other.webView.visibility = View.VISIBLE
                other.webView.onResume()
                setPriority(other.webView, visible = true)
            } else if (other.accountId == prev || other.webView.visibility == View.VISIBLE) {
                other.webView.visibility = View.GONE
                // onPause menghentikan animasi/render; JS tetap jalan jadi pesan tetap masuk.
                other.webView.onPause()
                setPriority(other.webView, visible = false)
            }
        }
        s.webView.requestFocus()
        Notifier.cancel(App.instance, id)
        enforceLimit()
        changed()
    }

    fun sleep(id: String) {
        val s = sessions.remove(id) ?: return
        ready.remove(id)
        chatOpen.remove(id)
        destroyWebView(s)
        if (visibleId == id) visibleId = null
        changed()
    }

    /** Jalankan skrip di akun yang sedang dilihat. */
    fun evalVisible(js: String, cb: ((String?) -> Unit)? = null) {
        current()?.webView?.evaluateJavascript(js) { cb?.invoke(it) }
    }

    fun reload(id: String) {
        sessions[id]?.webView?.reload()
    }

    /** Bangunkan semua akun "selalu aktif" di latar belakang (bergantian supaya RAM tidak melonjak). */
    fun wakePinned() {
        Prefs.accounts().filter { it.pinned && !isAwake(it.id) }.forEachIndexed { i, a ->
            main.postDelayed({
                val acc = Prefs.account(a.id)
                if (acc != null && acc.pinned && !isAwake(acc.id)) {
                    val s = create(acc)
                    if (acc.id != visibleId) { s.webView.onPause(); setPriority(s.webView, visible = false) }
                    changed()
                }
            }, 2500L * (i + 1))
        }
    }

    fun sleepAll() {
        sessions.keys.toList().forEach { sleep(it) }
    }

    /** Tidurkan akun paling lama tidak dipakai sampai jumlah akun bangun <= batas. */
    fun enforceLimit() {
        val max = Prefs.maxLive
        val pinned = Prefs.accounts().filter { it.pinned }.map { it.id }.toSet()
        val it = sessions.keys.toList().iterator() // urutan LRU: paling lama -> paling baru
        var count = sessions.size
        while (count > max && it.hasNext()) {
            val id = it.next()
            if (id == visibleId || id in pinned) continue
            Log.i(TAG, "Menidurkan $id (batas $max akun bangun)")
            sleep(id)
            count--
        }
    }

    fun trim(aggressive: Boolean) {
        val pinned = Prefs.accounts().filter { it.pinned }.map { it.id }.toSet()
        sessions.keys.toList().forEach { id ->
            if (id == visibleId && appInForeground) return@forEach
            if (id in pinned) return@forEach  // akun "selalu aktif" tidak pernah ditidurkan otomatis
            sleep(id)
        }
    }

    fun deleteAccount(id: String) {
        sleep(id)
        unread.remove(id)
        val profile = "wa_$id"
        Prefs.removeAccount(id)
        Notifier.cancel(App.instance, id)
        // Hapus seluruh data login akun ini. Profil hanya bisa dihapus setelah WebView-nya benar-benar hancur.
        if (multiProfileSupported) main.postDelayed({
            try { ProfileStore.getInstance().deleteProfile(profile) } catch (e: Exception) { Log.w(TAG, "deleteProfile", e) }
        }, 500)
        changed()
    }

    // ---------------- Pembuatan WebView ----------------

    @SuppressLint("SetJavaScriptEnabled")
    private fun create(acc: Account): Session {
        val ctx = MutableContextWrapper(host?.hostContext ?: App.instance)
        val wv = WebView(ctx)
        if (multiProfileSupported) {
            // Harus dipanggil sebelum apa pun pada WebView ini.
            ProfileStore.getInstance().getOrCreateProfile(acc.profileName)
            WebViewCompat.setProfile(wv, acc.profileName)
        }
        if (timersPaused) { wv.resumeTimers(); timersPaused = false }
        val session = Session(acc.id, ctx, wv)

        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            @Suppress("DEPRECATION")
            databaseEnabled = true
            userAgentString = WaScripts.desktopUserAgent(WebSettings.getDefaultUserAgent(ctx))
            useWideViewPort = true
            loadWithOverviewMode = false
            textZoom = Prefs.textZoom
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = false
            blockNetworkImage = Prefs.blockImages
            cacheMode = WebSettings.LOAD_DEFAULT
            setSupportMultipleWindows(false)
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)
        // Tema halaman mengikuti tema aplikasi (prefers-color-scheme), tanpa penggelapan paksa.
        @Suppress("DEPRECATION")
        if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)) {
            androidx.webkit.WebSettingsCompat.setForceDark(
                wv.settings,
                if (Prefs.darkTheme) androidx.webkit.WebSettingsCompat.FORCE_DARK_ON else androidx.webkit.WebSettingsCompat.FORCE_DARK_OFF,
            )
            if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK_STRATEGY)) {
                androidx.webkit.WebSettingsCompat.setForceDarkStrategy(
                    wv.settings, androidx.webkit.WebSettingsCompat.DARK_STRATEGY_WEB_THEME_DARKENING_ONLY,
                )
            }
        }

        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(wv, WaScripts.documentStart(Prefs.viewportWidth, Prefs.liteMode, Prefs.mobileLayout, Prefs.darkTheme), setOf(WaScripts.ORIGIN))
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.addWebMessageListener(wv, WaScripts.BRIDGE, setOf(WaScripts.ORIGIN)) { _, message, _, _, _ ->
                onBridgeMessage(acc.id, message.data)
            }
        }

        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val host = request.url.host ?: return false
                if (host == "web.whatsapp.com" || host.endsWith(".whatsapp.net")) return false
                // Link lain dibuka di browser biasa, bukan di dalam sesi WA.
                try {
                    view.context.startActivity(Intent(Intent.ACTION_VIEW, request.url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: Exception) {}
                return true
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                // Renderer mati (biasanya karena OOM). Semua WebView di renderer itu harus dibuang,
                // kalau tidak aplikasi ikut crash. Login tetap aman di profil.
                Log.w(TAG, "Renderer hilang (crash=${detail.didCrash()}) untuk ${acc.id}")
                val wasVisible = visibleId == acc.id
                sessions.entries.firstOrNull { it.value.webView === view }?.let { sessions.remove(it.key); ready.remove(it.key); chatOpen.remove(it.key) }
                (view.parent as? ViewGroup)?.removeView(view)
                view.destroy()
                if (wasVisible) visibleId = null
                main.post {
                    if (wasVisible && Prefs.account(acc.id) != null) show(acc.id) else changed()
                }
                return true
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onReceivedTitle(view: WebView, title: String?) {
                val n = WaScripts.unreadFromTitle(title)
                if (unread[acc.id] != n) {
                    unread[acc.id] = n
                    changed()
                }
            }

            override fun onShowFileChooser(
                webView: WebView, filePathCallback: ValueCallback<Array<Uri>>, fileChooserParams: FileChooserParams,
            ): Boolean = host?.showFileChooser(filePathCallback, fileChooserParams) ?: run {
                filePathCallback.onReceiveValue(null); true
            }

            override fun onPermissionRequest(request: PermissionRequest) {
                if (request.origin.toString().startsWith(WaScripts.ORIGIN) &&
                    request.resources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
                ) {
                    host?.requestMic(request) ?: request.deny()
                } else request.deny()
            }
        }

        val c = container
        if (c != null) c.addView(wv, matchParent())
        wv.visibility = View.GONE
        sessions[acc.id] = session
        lastSeen[acc.id] = System.currentTimeMillis()
        main.removeCallbacks(idleCheck)
        main.postDelayed(idleCheck, IDLE_CHECK_MS)
        wv.loadUrl(WaScripts.ORIGIN + "/")
        return session
    }

    private fun destroyWebView(s: Session) {
        val wv = s.webView
        (wv.parent as? ViewGroup)?.removeView(wv)
        wv.stopLoading()
        wv.loadUrl("about:blank")
        wv.removeAllViews()
        wv.destroy()
    }

    private fun setPriority(wv: WebView, visible: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            wv.setRendererPriorityPolicy(
                if (visible) WebView.RENDERER_PRIORITY_IMPORTANT else WebView.RENDERER_PRIORITY_BOUND,
                // false = prioritas renderer TIDAK diturunkan saat aplikasi di latar belakang. Kalau true,
                // Android mematikan renderer duluan saat RAM menipis -> halaman dimuat ulang -> QR berganti / login hilang dari layar.
                !Prefs.keepAlive,
            )
        }
    }

    private fun onBridgeMessage(accountId: String, data: String?) {
        try {
            val o = JSONObject(data ?: return)
            when (o.optString("t")) {
                "ready" -> if (ready.add(accountId)) changed()
                "chat" -> {
                    val changedState = if (o.optBoolean("open")) chatOpen.add(accountId) else chatOpen.remove(accountId)
                    if (changedState) host?.onSessionsChanged()
                }
                "notify" -> {
                    // Jangan munculkan notifikasi kalau akun itu sedang dilihat.
                    if (appInForeground && visibleId == accountId) return
                    val acc = Prefs.account(accountId) ?: return
                    Notifier.showMessage(App.instance, acc, o.optString("title"), o.optString("body"))
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "bridge", e)
        }
    }

    private fun changed() {
        host?.onSessionsChanged()
        KeepAliveService.refresh(App.instance)
    }

    private fun matchParent() = FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
    )
}
