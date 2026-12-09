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
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.PopupMenu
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
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        tabs = findViewById(R.id.tabs)
        container = findViewById(R.id.container)
        placeholder = findViewById(R.id.placeholder)

        findViewById<ImageButton>(R.id.btnAdd).setOnClickListener { addAccountDialog() }
        findViewById<ImageButton>(R.id.btnMenu).setOnClickListener { showMenu(it) }

        // Tombol back: jangan tutup aplikasi (biar sesi tidak hilang), cukup pindah ke latar belakang.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { moveTaskToBack(true) }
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

        val target = intent.getStringExtra(Notifier.EXTRA_ACCOUNT)
            ?: SessionManager.visibleId
            ?: Prefs.lastAccountId?.takeIf { Prefs.account(it) != null }
            ?: Prefs.accounts().firstOrNull()?.id
        if (target != null) SessionManager.show(target) else onSessionsChanged()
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
                setTextColor(getColor(R.color.white))
                textSize = 14f
                gravity = Gravity.CENTER_VERTICAL
                val dp = resources.displayMetrics.density
                setPadding((14 * dp).toInt(), (7 * dp).toInt(), (14 * dp).toInt(), (7 * dp).toInt())
                background = GradientDrawable().apply {
                    cornerRadius = 18 * dp
                    setColor(if (selected) getColor(R.color.wa_green) else 0xFF202C33.toInt())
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
        pm.menu.add(0, 2, 1, if (acc.pinned) "Lepas pin (boleh ditidurkan)" else "Pin (selalu aktif, notifikasi terjamin)")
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

    private fun showMenu(anchor: View) {
        val pm = PopupMenu(this, anchor)
        pm.menu.add(0, 1, 0, "Maks. akun aktif bersamaan: ${Prefs.maxLive}")
        pm.menu.add(0, 2, 1, "Notifikasi saat di latar belakang: ${if (Prefs.keepAlive) "Nyala" else "Mati (super hemat)"}")
        pm.menu.add(0, 3, 2, "Muat gambar otomatis: ${if (Prefs.blockImages) "Mati" else "Nyala"}")
        pm.menu.add(0, 4, 3, "Ukuran huruf & tampilan")
        pm.menu.add(0, 8, 4, "Tidur otomatis: ${if (Prefs.idleSleepMin == 0) "Mati" else "setelah ${Prefs.idleSleepMin} menit tidak dibuka"}")
        pm.menu.add(0, 9, 4, "Mode ringan (tanpa animasi): ${if (Prefs.liteMode) "Nyala" else "Mati"}")
        pm.menu.add(0, 5, 4, "Info memori")
        pm.menu.add(0, 6, 5, "Tidurkan semua akun")
        pm.menu.add(0, 7, 6, "Tentang")
        pm.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> maxLiveDialog()
                2 -> {
                    Prefs.keepAlive = !Prefs.keepAlive
                    KeepAliveService.refresh(this)
                    toast(if (Prefs.keepAlive) "Akun aktif tetap tersambung di latar belakang" else "JavaScript dibekukan saat aplikasi ditutup: paling hemat, tapi tidak ada notifikasi")
                }
                3 -> { Prefs.blockImages = !Prefs.blockImages; toast("Berlaku untuk akun yang dibuka berikutnya") }
                4 -> viewportDialog()
                5 -> memoryInfo()
                6 -> SessionManager.sleepAll()
                7 -> about()
                8 -> idleDialog()
                9 -> {
                    Prefs.liteMode = !Prefs.liteMode
                    toast("Berlaku setelah akun dimuat ulang / dibangunkan lagi")
                }
            }
            true
        }
        pm.show()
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
