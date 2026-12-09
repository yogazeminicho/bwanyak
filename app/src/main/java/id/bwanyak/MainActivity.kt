package id.bwanyak

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.PopupMenu
import android.widget.GridLayout
import android.view.Window
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.widget.TextView
import android.widget.Toast
import android.app.AlertDialog
import android.view.Gravity
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity(), SessionHost {

    private companion object {
        const val FEEDBACK_NUMBER = "6287887765799"
    }

    private lateinit var tabs: LinearLayout
    private lateinit var container: FrameLayout
    private lateinit var placeholder: TextView

    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var pendingMic: PermissionRequest? = null

    private val filePicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        fileCallback?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res.resultCode, res.data))
        fileCallback = null
    }

    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        pendingMic?.let { if (ok) it.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE)) else it.deny() }
        pendingMic = null
    }

    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override val hostContext: Context get() = this

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(if (Prefs.darkTheme) R.style.Theme_BWAnyak_Dark else R.style.Theme_BWAnyak)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        tabs = findViewById(R.id.tabs)
        container = findViewById(R.id.container)
        placeholder = findViewById(R.id.placeholder)

        findViewById<TextView>(R.id.btnBack).setOnClickListener { SessionManager.goBackToList() }
        findViewById<TextView>(R.id.btnAdd).setOnClickListener { addAccountDialog() }
        findViewById<TextView>(R.id.btnMenu).setOnClickListener { showMenuSheet() }
        applyChrome()

        // Tombol back: jangan tutup aplikasi (biar sesi tidak hilang), cukup pindah ke latar belakang.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // Di layar chat: kembali ke daftar chat dulu. Di daftar chat: sembunyikan aplikasi.
                if (SessionManager.isChatOpen()) SessionManager.goBackToList() else moveTaskToBack(true)
            }
        })

        SessionManager.attach(this, container)

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)

        if (!SessionManager.multiProfileSupported) {
            AlertDialog.Builder(this)
                .setTitle("WebView perlu diperbarui")
                .setMessage(
                    "Untuk membuka beberapa akun WA terpisah, perbarui \"Android System WebView\" (atau Chrome) " +
                        "di Play Store ke versi terbaru. Sampai itu diperbarui, hanya 1 akun yang bisa dipakai."
                )
                .setPositiveButton("Buka Play Store") { _, _ ->
                    openUrl("market://details?id=com.google.android.webview")
                }
                .setNegativeButton("Nanti", null)
                .show()
        }

        if (!Prefs.tutorialSeen) {
            Prefs.tutorialSeen = true
            window.decorView.post { showTutorial() }
        }

        val target = intent.getStringExtra(Notifier.EXTRA_ACCOUNT)
            ?: SessionManager.visibleId
            ?: Prefs.lastAccountId?.takeIf { Prefs.account(it) != null }
            ?: Prefs.accounts().firstOrNull()?.id
        if (target != null) SessionManager.show(target) else onSessionsChanged()
        SessionManager.wakePinned()
    }

    // ---------------- Jendela kecil (PiP) ----------------
    // Saat menautkan akun dan harus pindah ke WhatsApp, bWAnyak tetap tampil sebagai jendela mengambang.
    // Aplikasi yang masih terlihat tidak dianggap "latar belakang", jadi tidak dimatikan Android.

    private fun pipParams(): android.app.PictureInPictureParams? {
        if (Build.VERSION.SDK_INT < 26) return null
        return android.app.PictureInPictureParams.Builder()
            .setAspectRatio(android.util.Rational(9, 16))
            .apply { if (Build.VERSION.SDK_INT >= 31) setAutoEnterEnabled(SessionManager.isLinking()) }
            .build()
    }

    private fun enterPip(): Boolean {
        val params = pipParams() ?: return false
        return try {
            enterPictureInPictureMode(params)
        } catch (e: Exception) {
            false
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (SessionManager.isLinking()) enterPip()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        findViewById<View>(R.id.topBar).visibility = if (isInPictureInPictureMode) View.GONE else View.VISIBLE
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(Notifier.EXTRA_ACCOUNT)?.let { SessionManager.show(it) }
    }

    override fun onStart() {
        super.onStart()
        SessionManager.onForeground()
        KeepAliveService.refresh(this)
    }

    override fun onStop() {
        SessionManager.onBackground()
        super.onStop()
    }

    override fun onDestroy() {
        SessionManager.detach(this)
        if (!Prefs.keepAlive) SessionManager.sleepAll()
        super.onDestroy()
    }

    // ---------------- Tab akun ----------------

    override fun onSessionsChanged() {
        if (isFinishing || isDestroyed) return
        tabs.removeAllViews()
        val accounts = Prefs.accounts()
        accounts.forEach { acc ->
            val awake = SessionManager.isAwake(acc.id)
            val n = SessionManager.unreadOf(acc.id)
            val selected = acc.id == SessionManager.visibleId
            val chip = TextView(this).apply {
                text = buildString {
                    if (acc.pinned) append("📌 ")
                    append(acc.name)
                    if (n > 0) append("  ($n)")
                    if (!awake) append("  💤")
                }
                setTextColor(if (selected) Color.WHITE else Ui.text)
                textSize = 14f
                gravity = Gravity.CENTER_VERTICAL
                val dp = resources.displayMetrics.density
                setPadding((14 * dp).toInt(), (7 * dp).toInt(), (14 * dp).toInt(), (7 * dp).toInt())
                background = GradientDrawable().apply {
                    cornerRadius = 18 * dp
                    setColor(if (selected) Ui.green else Ui.chip)
                }
                alpha = if (awake) 1f else 0.6f
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { marginEnd = (6 * dp).toInt() }
                setOnClickListener { SessionManager.show(acc.id) }
                setOnLongClickListener { accountMenu(it, acc); true }
            }
            tabs.addView(chip)
        }
        if (Build.VERSION.SDK_INT >= 31) pipParams()?.let { setPictureInPictureParams(it) }
        // Mode penautan: layar tetap menyala selama akun yang terlihat belum selesai login.
        if (SessionManager.isLinking()) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        findViewById<View>(R.id.btnBack).visibility = if (SessionManager.isChatOpen()) View.VISIBLE else View.GONE
        placeholder.setTextColor(Ui.sub)
        placeholder.visibility = if (SessionManager.current() == null) View.VISIBLE else View.GONE
        placeholder.text = if (accounts.isEmpty()) {
            "Belum ada akun.\n\nKetuk + untuk menambah akun WhatsApp (maks. ${Prefs.MAX_ACCOUNTS}).\n\n" +
                "Akun ditautkan sebagai \"Perangkat tertaut\". Kalau WA-nya ada di HP ini juga, pilih " +
                "\"Tautkan dengan nomor telepon\" di layar login lalu masukkan kodenya di WhatsApp > Perangkat tertaut."
        } else "Pilih akun di atas."
        val total = SessionManager.totalUnread()
        title = if (total > 0) "($total) BWAnyak" else "BWAnyak"
    }

    private fun accountMenu(anchor: View, acc: Account) {
        val pm = PopupMenu(this, anchor)
        val awake = SessionManager.isAwake(acc.id)
        pm.menu.add(0, 1, 0, "Ganti nama")
        pm.menu.add(0, 2, 1, if (acc.pinned) "Boleh ditidurkan otomatis (hemat RAM)" else "Selalu aktif (jangan ditidurkan otomatis)")
        if (awake) {
            pm.menu.add(0, 3, 2, "Tidurkan sekarang (lepas RAM)")
            pm.menu.add(0, 4, 3, "Muat ulang")
        }
        pm.menu.add(0, 5, 4, "Hapus akun")
        pm.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> renameDialog(acc)
                2 -> { acc.pinned = !acc.pinned; Prefs.updateAccount(acc); SessionManager.enforceLimit(); onSessionsChanged() }
                3 -> SessionManager.sleep(acc.id)
                4 -> SessionManager.reload(acc.id)
                5 -> AlertDialog.Builder(this)
                    .setTitle("Hapus ${acc.name}?")
                    .setMessage("Data login akun ini di aplikasi akan dihapus. Hapus juga perangkatnya di HP utama: WhatsApp > Perangkat tertaut.")
                    .setPositiveButton("Hapus") { _, _ ->
                        SessionManager.deleteAccount(acc.id)
                        Prefs.accounts().firstOrNull()?.let { SessionManager.show(it.id) }
                    }
                    .setNegativeButton("Batal", null)
                    .show()
            }
            true
        }
        pm.show()
    }

    private fun addAccountDialog() {
        val list = Prefs.accounts()
        if (list.size >= Prefs.MAX_ACCOUNTS) {
            toast("Maksimal ${Prefs.MAX_ACCOUNTS} akun"); return
        }
        if (!SessionManager.multiProfileSupported && list.isNotEmpty()) {
            toast("Perbarui Android System WebView dulu untuk menambah akun kedua"); return
        }
        val input = EditText(this).apply {
            hint = "Nama akun (mis. Pribadi, Toko, Kantor)"
            setText("WA ${list.size + 1}")
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            selectAll()
        }
        AlertDialog.Builder(this)
            .setTitle("Tambah akun WhatsApp")
            .setView(padded(input))
            .setPositiveButton("Tambah") { _, _ ->
                val acc = Prefs.addAccount(input.text.toString().trim().ifEmpty { "WA ${list.size + 1}" })
                SessionManager.show(acc.id)
                linkGuideDialog()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun renameDialog(acc: Account) {
        val input = EditText(this).apply { setText(acc.name); selectAll() }
        AlertDialog.Builder(this)
            .setTitle("Ganti nama")
            .setView(padded(input))
            .setPositiveButton("Simpan") { _, _ ->
                acc.name = input.text.toString().trim().ifEmpty { acc.name }
                Prefs.updateAccount(acc)
                onSessionsChanged()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    // ---------------- Menu & pengaturan ----------------

    /** Warna tema cerah/gelap untuk bilah atas, status bar, dan latar. */
    private fun applyChrome() {
        findViewById<View>(R.id.root).setBackgroundColor(Ui.bg)
        findViewById<View>(R.id.topBar).setBackgroundColor(Ui.bar)
        listOf(R.id.btnBack, R.id.btnAdd, R.id.btnMenu).forEach { findViewById<TextView>(it).setTextColor(Ui.text) }
        window.statusBarColor = Ui.bar
        window.navigationBarColor = Ui.bar
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !Ui.dark
            isAppearanceLightNavigationBars = !Ui.dark
        }
    }

    /** Menu utama: kartu ber-ikon, label di bawah ikon. */
    private fun showMenuSheet() {
        val dlg = android.app.Dialog(this)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        fun dp(v: Number) = Ui.dp(this, v)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(16), dp(14), dp(22))
            background = GradientDrawable().apply {
                setColor(Ui.bg)
                val r = dp(24).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
        }
        root.addView(TextView(this).apply {
            text = "Menu"; textSize = 18f; setTextColor(Ui.text)
            setTypeface(typeface, android.graphics.Typeface.BOLD); setPadding(dp(6), 0, 0, dp(10))
        })
        val grid = GridLayout(this).apply { columnCount = 4 }
        val items: List<Triple<String, String, () -> Unit>> = listOf(
            Triple(if (Ui.dark) "🌙" else "☀️", "Tema", { themeDialog() }),
            Triple("🔠", "Tampilan", { displayDialog() }),
            Triple("⚡", "Performa", { performanceDialog() }),
            Triple("🔑", "Login kode", {
                if (SessionManager.current() == null) toast("Pilih atau tambah akun dulu") else SessionManager.autoPhoneLogin()
            }),
            Triple("🛡️", "Anti tutup", { requestBatteryExemption(force = true) }),
            Triple("📖", "Cara pakai", { showTutorial() }),
            Triple("💬", "Masukan", { feedbackDialog() }),
            Triple("ℹ️", "Tentang", { about() }),
        )
        items.forEach { (icon, label, action) ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(2), dp(12), dp(2), dp(10))
                background = android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x33128C7E),
                    Ui.round(this@MainActivity, Ui.surface, 16, Ui.stroke), null,
                )
                isClickable = true
                setOnClickListener { dlg.dismiss(); action() }
            }
            card.addView(TextView(this).apply { text = icon; textSize = 26f; gravity = Gravity.CENTER })
            card.addView(TextView(this).apply {
                text = label; textSize = 11.5f; gravity = Gravity.CENTER; setTextColor(Ui.text)
                setPadding(0, dp(6), 0, 0); maxLines = 1
            })
            grid.addView(card, GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply {
                width = 0; height = ViewGroup.LayoutParams.WRAP_CONTENT; setMargins(dp(4), dp(4), dp(4), dp(4))
            })
        }
        root.addView(grid)
        dlg.setContentView(root)
        dlg.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM)
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dlg.show()
    }

    private fun themeDialog() {
        val opts = arrayOf("☀️  Cerah (default)", "🌙  Gelap")
        AlertDialog.Builder(this)
            .setTitle("Tema")
            .setSingleChoiceItems(opts, if (Prefs.darkTheme) 1 else 0) { d, which ->
                val dark = which == 1
                d.dismiss()
                if (dark != Prefs.darkTheme) {
                    Prefs.darkTheme = dark
                    // Halaman WhatsApp dimuat ulang dengan tema baru (login tetap tersimpan).
                    SessionManager.sleepAll()
                    recreate()
                }
            }
            .show()
    }

    private fun reloadVisible() {
        SessionManager.visibleId?.let { id -> SessionManager.sleep(id); SessionManager.show(id) }
    }

    private fun displayDialog() {
        val labels = mutableListOf(
            "Tampilan: ${if (Prefs.mobileLayout) "Mode HP (satu panel)" else "Desktop (dua panel)"}",
            "Ukuran huruf isi chat: ${Prefs.textZoom}%",
        )
        if (!Prefs.mobileLayout) labels.add("Lebar tampilan desktop")
        AlertDialog.Builder(this)
            .setTitle("Tampilan")
            .setItems(labels.toTypedArray()) { _, which ->
                when (which) {
                    0 -> { Prefs.mobileLayout = !Prefs.mobileLayout; reloadVisible(); displayDialog() }
                    1 -> textZoomDialog()
                    2 -> viewportDialog()
                }
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    private fun performanceDialog() {
        val labels = arrayOf(
            "Batas akun aktif (akun yang boleh tidur): ${Prefs.maxLive}",
            "Tidur otomatis: ${if (Prefs.idleSleepMin == 0) "Mati" else "setelah ${Prefs.idleSleepMin} menit"}",
            "Mode ringan (tanpa animasi): ${if (Prefs.liteMode) "Nyala" else "Mati"}",
            "Muat gambar otomatis: ${if (Prefs.blockImages) "Mati" else "Nyala"}",
            "Notifikasi di latar belakang: ${if (Prefs.keepAlive) "Nyala" else "Mati (super hemat)"}",
            "Info memori",
            "Tidurkan semua akun sekarang",
        )
        AlertDialog.Builder(this)
            .setTitle("Performa & hemat RAM")
            .setItems(labels) { _, which ->
                when (which) {
                    0 -> maxLiveDialog()
                    1 -> idleDialog()
                    2 -> { Prefs.liteMode = !Prefs.liteMode; toast("Berlaku setelah akun dimuat ulang"); performanceDialog() }
                    3 -> { Prefs.blockImages = !Prefs.blockImages; toast("Berlaku untuk akun yang dibuka berikutnya"); performanceDialog() }
                    4 -> { Prefs.keepAlive = !Prefs.keepAlive; KeepAliveService.refresh(this); performanceDialog() }
                    5 -> memoryInfo()
                    6 -> SessionManager.sleepAll()
                }
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    private fun maxLiveDialog() {
        val items = (1..Prefs.MAX_ACCOUNTS).map { n ->
            val rec = if (n == Prefs.defaultMaxLive()) "  (disarankan untuk HP ini)" else ""
            "$n akun$rec"
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Akun aktif bersamaan")
            .setSingleChoiceItems(items, Prefs.maxLive - 1) { d, which ->
                Prefs.maxLive = which + 1
                SessionManager.enforceLimit()
                onSessionsChanged()
                d.dismiss()
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    private fun showTutorial() {
        Tutorial(this) { requestBatteryExemption() }.show()
    }

    private fun linkGuideDialog() {
        AlertDialog.Builder(this)
            .setTitle("Tautkan akun ini")
            .setMessage(
                "Pilih cara menautkan:\n\n" +
                    "• Kode nomor telepon (disarankan): nggak perlu cepat-cepat, dan bisa dari HP ini juga.\n" +
                    "• QR: scan dari HP lain. QR diganti WhatsApp tiap ±20 detik, itu normal.\n\n" +
                    "Selama menautkan, layar dijaga menyala.\n\n" +
                    "PENTING: kalau harus pindah ke WhatsApp untuk memasukkan kode, ketuk \"Jendela kecil\" dulu. " +
                    "bWAnyak akan tetap terlihat mengambang di layar sehingga tidak ditutup Android dan kodenya tidak hilang. " +
                    "(Alternatif: pakai split screen / layar terbagi.)"
            )
            .setNeutralButton("Jendela kecil") { _, _ ->
                SessionManager.autoPhoneLogin()
                if (!enterPip()) toast("HP ini tidak mendukung jendela kecil. Pakai split screen (layar terbagi), atau izinkan \"Picture-in-picture\" di pengaturan aplikasi.")
            }
            .setPositiveButton("Pakai kode nomor telepon") { _, _ -> SessionManager.autoPhoneLogin() }
            .setNegativeButton("Pakai QR", null)
            .show()
    }

    /** Minta pengecualian hemat baterai supaya Android (terutama Xiaomi/Oppo/Vivo/Samsung) tidak mematikan aplikasi di latar belakang. */
    private fun requestBatteryExemption(force: Boolean = false) {
        val pm = getSystemService(android.os.PowerManager::class.java)
        if (pm.isIgnoringBatteryOptimizations(packageName)) {
            if (force) toast("Sudah dikecualikan dari penghematan baterai 👍")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Supaya tidak tertutup sendiri")
            .setMessage(
                "Android sering menutup aplikasi yang ditinggal untuk pindah ke aplikasi lain, sehingga login (QR) dimuat ulang. " +
                    "Izinkan bWAnyak berjalan tanpa penghematan baterai.\n\n" +
                    "Di HP Xiaomi/Oppo/Vivo/Samsung, buka juga pengaturan aplikasi ini lalu aktifkan \"Mulai otomatis\" / pilih baterai \"Tanpa batasan\", dan kunci aplikasi di layar recent apps."
            )
            .setPositiveButton("Izinkan") { _, _ ->
                try {
                    startActivity(Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
                } catch (_: Exception) {
                    try { startActivity(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } catch (_: Exception) {}
                }
            }
            .setNeutralButton("Buka pengaturan aplikasi") { _, _ ->
                try {
                    startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                } catch (_: Exception) {}
            }
            .setNegativeButton("Nanti", null)
            .show()
    }

    private fun feedbackDialog() {
        val input = EditText(this).apply {
            hint = "Tulis kritik, masukan, atau saran kamu di sini"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 4
            gravity = Gravity.TOP or Gravity.START
        }
        AlertDialog.Builder(this)
            .setTitle("Kritik, Masukan dan Saran")
            .setMessage("Pesan akan dikirim ke pengembang lewat WhatsApp yang terpasang di HP ini. Kamu masih bisa mengeditnya sebelum menekan kirim di WhatsApp.")
            .setView(padded(input))
            .setPositiveButton("Kirim") { _, _ ->
                val text = input.text.toString().trim()
                if (text.isEmpty()) toast("Masukan masih kosong") else sendFeedback(text)
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun sendFeedback(text: String) {
        val version = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (_: Exception) { "?" }
        val msg = "*Masukan bWAnyak* (v$version, Android ${Build.VERSION.RELEASE})\n\n$text"
        val uri = Uri.parse("https://wa.me/$FEEDBACK_NUMBER?text=" + Uri.encode(msg))
        // Utamakan WhatsApp biasa, lalu WhatsApp Business, terakhir apa pun yang bisa membuka tautan.
        for (pkg in listOf("com.whatsapp", "com.whatsapp.w4b", null)) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, uri).apply { pkg?.let { setPackage(it) } })
                return
            } catch (_: Exception) {}
        }
        toast("WhatsApp tidak ditemukan di HP ini")
    }

    private fun textZoomDialog() {
        val opts = intArrayOf(90, 100, 115, 130, 150)
        AlertDialog.Builder(this)
            .setTitle("Ukuran huruf isi chat")
            .setSingleChoiceItems(opts.map { "$it%" }.toTypedArray(), opts.indexOf(Prefs.textZoom).coerceAtLeast(1)) { d, which ->
                Prefs.textZoom = opts[which]
                SessionManager.visibleId?.let { id -> SessionManager.sleep(id); SessionManager.show(id) }
                d.dismiss()
            }
            .show()
    }

    private fun idleDialog() {
        val opts = intArrayOf(0, 5, 15, 30, 60)
        AlertDialog.Builder(this)
            .setTitle("Tidurkan otomatis akun yang tidak dibuka")
            .setSingleChoiceItems(
                opts.map { if (it == 0) "Mati" else "Setelah $it menit" }.toTypedArray(),
                opts.indexOf(Prefs.idleSleepMin).coerceAtLeast(0),
            ) { d, which ->
                Prefs.idleSleepMin = opts[which]
                SessionManager.sleepIdle()
                d.dismiss()
            }
            .show()
    }

    private fun viewportDialog() {
        val opts = intArrayOf(0, 480, 600, 820, 1100)
        val labels = arrayOf(
            "Huruf paling besar (satu panel, seperti app HP)",
            "Besar",
            "Sedang",
            "Kecil (dua panel)",
            "Sangat kecil (desktop)",
        )
        AlertDialog.Builder(this)
            .setTitle("Ukuran huruf & tampilan")
            .setSingleChoiceItems(labels, opts.indexOf(Prefs.viewportWidth).coerceAtLeast(0)) { d, which ->
                Prefs.viewportWidth = opts[which]
                // Dibangun ulang supaya pengaturan langsung terlihat (login tetap tersimpan).
                SessionManager.visibleId?.let { id -> SessionManager.sleep(id); SessionManager.show(id) }
                d.dismiss()
            }
            .show()
    }

    private fun memoryInfo() {
        val am = getSystemService(ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val mb = 1024 * 1024
        val pss = am.getProcessMemoryInfo(intArrayOf(android.os.Process.myPid()))[0].totalPss / 1024
        AlertDialog.Builder(this)
            .setTitle("Info memori")
            .setMessage(
                "RAM perangkat: ${mi.totalMem / mb} MB\n" +
                    "RAM tersedia: ${mi.availMem / mb} MB${if (mi.lowMemory) " (RENDAH)" else ""}\n" +
                    "Aplikasi (tanpa renderer): $pss MB\n\n" +
                    "Akun aktif: ${SessionManager.awakeCount()} dari ${Prefs.accounts().size}\n" +
                    "Batas aktif: ${Prefs.maxLive}\n\n" +
                    "Perkiraan: tiap akun aktif memakai ~150-300 MB di proses renderer WebView. " +
                    "Akun yang tidur hampir 0 MB."
            )
            .setPositiveButton("OK", null)
            .show()
    }

    private fun about() {
        AlertDialog.Builder(this)
            .setTitle("BWAnyak")
            .setMessage(
                "Membuka beberapa akun WhatsApp Web resmi (web.whatsapp.com) sebagai perangkat tertaut, " +
                    "masing-masing dengan penyimpanan terpisah.\n\n" +
                    "Aplikasi ini tidak berafiliasi dengan WhatsApp/Meta dan tidak mengubah protokol WhatsApp. " +
                    "Gunakan secara wajar; spam atau otomasi bisa membuat nomor diblokir oleh WhatsApp."
            )
            .setPositiveButton("OK", null)
            .show()
    }

    // ---------------- SessionHost ----------------

    override fun showFileChooser(callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean {
        fileCallback?.onReceiveValue(null)
        fileCallback = callback
        return try {
            filePicker.launch(params.createIntent().apply {
                if (params.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            })
            true
        } catch (e: Exception) {
            fileCallback = null
            callback.onReceiveValue(null)
            true
        }
    }

    override fun requestMic(request: PermissionRequest) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            request.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE))
        } else {
            pendingMic?.deny()
            pendingMic = request
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    // ---------------- util ----------------

    private fun padded(v: View): View = FrameLayout(this).apply {
        val p = (20 * resources.displayMetrics.density).toInt()
        setPadding(p, p / 2, p, 0)
        addView(v)
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun openUrl(u: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) } catch (_: Exception) {}
    }
}
