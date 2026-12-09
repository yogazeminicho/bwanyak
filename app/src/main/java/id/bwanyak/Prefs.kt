package id.bwanyak

import android.app.ActivityManager
import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class Account(
    val id: String,
    var name: String,
    /** Selalu aktif: tidak pernah ditidurkan otomatis, notifikasinya selalu jalan. Default untuk semua akun. */
    var pinned: Boolean = false,
) {
    /** Nama profil WebView: cookie, IndexedDB, cache, service worker terpisah per akun. */
    val profileName: String get() = "wa_$id"
}

object Prefs {
    const val MAX_ACCOUNTS = 10
    private lateinit var sp: SharedPreferences
    private lateinit var appCtx: Context

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
        sp = ctx.getSharedPreferences("bwanyak", Context.MODE_PRIVATE)
        // Migrasi sekali: semua akun yang sudah ada jadi "selalu aktif" (tidak ditidurkan otomatis).
        if (!sp.getBoolean("m_always_on", false)) {
            saveAccounts(accounts().map { it.copy(pinned = true) })
            sp.edit().putInt("idleSleep", 0).putBoolean("m_always_on", true).apply()
        }
    }

    // ---------- Akun ----------
    fun accounts(): MutableList<Account> {
        val arr = JSONArray(sp.getString("accounts", "[]"))
        return MutableList(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            Account(o.getString("id"), o.getString("name"), o.optBoolean("pinned"))
        }
    }

    fun saveAccounts(list: List<Account>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("id", it.id).put("name", it.name).put("pinned", it.pinned)) }
        sp.edit().putString("accounts", arr.toString()).apply()
    }

    fun addAccount(name: String): Account {
        val list = accounts()
        val acc = Account(UUID.randomUUID().toString().take(8), name, pinned = true)
        list.add(acc)
        saveAccounts(list)
        return acc
    }

    fun updateAccount(acc: Account) {
        saveAccounts(accounts().map { if (it.id == acc.id) acc else it })
    }

    fun removeAccount(id: String) {
        saveAccounts(accounts().filterNot { it.id == id })
    }

    fun account(id: String): Account? = accounts().firstOrNull { it.id == id }

    var lastAccountId: String?
        get() = sp.getString("last", null)
        set(v) = sp.edit().putString("last", v).apply()

    // ---------- Pengaturan ----------
    /** Berapa akun yang boleh "bangun" (dimuat di RAM) bersamaan. */
    var maxLive: Int
        get() = sp.getInt("maxLive", defaultMaxLive())
        set(v) = sp.edit().putInt("maxLive", v.coerceIn(1, MAX_ACCOUNTS)).apply()

    /**
     * Lebar tampilan (px CSS). 0 = ikuti lebar layar HP (huruf paling besar, WhatsApp Web tampil satu panel seperti aplikasi HP).
     * Makin besar angkanya, makin kecil hurufnya dan makin mirip desktop (dua panel).
     */
    var viewportWidth: Int
        get() = sp.getInt("vpw2", 0)
        set(v) = sp.edit().putInt("vpw2", v).apply()

    /** Jalankan foreground service agar akun yang bangun tetap menerima pesan saat aplikasi di latar belakang. */
    var keepAlive: Boolean
        get() = sp.getBoolean("keepAlive", true)
        set(v) = sp.edit().putBoolean("keepAlive", v).apply()

    /** Hemat data & RAM: jangan muat gambar otomatis. */
    var blockImages: Boolean
        get() = sp.getBoolean("blockImages", false)
        set(v) = sp.edit().putBoolean("blockImages", v).apply()

    /** Layout HP satu panel (daftar chat penuh layar, ketuk chat -> layar penuh). Mati = layout desktop dua panel. */
    var mobileLayout: Boolean
        get() = sp.getBoolean("mobileLayout", true)
        set(v) = sp.edit().putBoolean("mobileLayout", v).apply()

    /** Skala huruf isi halaman (persen). */
    var textZoom: Int
        get() = sp.getInt("textZoom", 100)
        set(v) = sp.edit().putInt("textZoom", v).apply()

    /** Tema aplikasi. Default cerah. */
    var darkTheme: Boolean
        get() = sp.getBoolean("dark", false)
        set(v) = sp.edit().putBoolean("dark", v).apply()

    var tutorialSeen: Boolean
        get() = sp.getBoolean("tutorialSeen", false)
        set(v) = sp.edit().putBoolean("tutorialSeen", v).apply()

    /** Akun yang tidak dibuka selama N menit otomatis ditidurkan (0 = mati, default). Akun yang selalu aktif (pin) dikecualikan. */
    var idleSleepMin: Int
        get() = sp.getInt("idleSleep", 0)
        set(v) = sp.edit().putInt("idleSleep", v).apply()

    /** Mode ringan: matikan animasi/transisi/blur WhatsApp Web supaya hemat CPU & lebih responsif. */
    var liteMode: Boolean
        get() = sp.getBoolean("lite", true)
        set(v) = sp.edit().putBoolean("lite", v).apply()

    /** Default berdasarkan total RAM perangkat. Satu sesi WA Web kira-kira 150-300 MB. */
    fun defaultMaxLive(): Int {
        val am = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val gb = mi.totalMem / (1024.0 * 1024 * 1024)
        return when {
            gb < 4.5 -> 1
            gb < 9 -> 2
            else -> 3
        }
    }
}
