package id.bwanyak

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Tutorial 3 halaman layar penuh: gambar + anak panah + penjelasan singkat. */
class Tutorial(private val act: Activity, private val onFinish: () -> Unit) {

    private class Page(val image: Int, val title: String, val body: String)

    private val pages = listOf(
        Page(
            R.drawable.tut_1, "1. Tambah & pindah akun",
            "① Ketuk + untuk menambah akun WhatsApp (maks. ${Prefs.MAX_ACCOUNTS}).\n" +
                "② Ketuk nama akun untuk berpindah.\n" +
                "③ Tahan lama nama akun untuk ganti nama, hapus, atau atur hemat RAM.",
        ),
        Page(
            R.drawable.tut_2, "2. Tautkan dengan kode",
            "Saat menambah akun, pilih \"Pakai kode nomor telepon\" (atau menu ⋮ > Login kode).\n" +
                "① Isi nomor WA yang mau ditautkan.\n" +
                "② Ketuk Berikutnya, kode 8 huruf muncul.\n" +
                "③ Ketik kode itu di WhatsApp > Perangkat tertaut. Mau pindah ke WhatsApp? Ketuk \"Jendela kecil\" dulu supaya bWAnyak tidak tertutup.",
        ),
        Page(
            R.drawable.tut_3, "3. Menu, tema & hemat RAM",
            "Ketuk ⋮ untuk membuka menu.\n" +
                "① Tema: cerah atau gelap.\n" +
                "② Performa: atur hemat RAM.\n" +
                "③ Masukan: kirim kritik & saran ke pengembang.",
        ),
    )

    private var index = 0
    private lateinit var dialog: Dialog
    private lateinit var image: ImageView
    private lateinit var title: TextView
    private lateinit var body: TextView
    private lateinit var dots: LinearLayout
    private lateinit var prev: TextView
    private lateinit var next: TextView

    private fun dp(v: Number) = Ui.dp(act, v)

    fun show() {
        dialog = Dialog(act).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setCancelable(true)
            setOnCancelListener { onFinish() }
        }
        val root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.bg)
            setPadding(dp(16), dp(12), dp(16), dp(16))
        }

        val top = LinearLayout(act).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(TextView(act).apply {
            text = "Cara pakai bWAnyak"; textSize = 15f; setTextColor(Ui.sub)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(TextView(act).apply {
            text = "Lewati"; textSize = 15f; setTextColor(Ui.green); setPadding(dp(12), dp(8), dp(4), dp(8))
            setOnClickListener { finish() }
        })
        root.addView(top)

        image = ImageView(act).apply {
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = Ui.round(act, Color.WHITE, 16, Ui.stroke)
            setPadding(dp(2), dp(2), dp(2), dp(2))
            clipToOutline = true
        }
        root.addView(image, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(8); bottomMargin = dp(10) })

        title = TextView(act).apply { textSize = 19f; setTextColor(Ui.text); setTypeface(typeface, android.graphics.Typeface.BOLD) }
        root.addView(title)
        body = TextView(act).apply { textSize = 14.5f; setTextColor(Ui.text); setLineSpacing(0f, 1.15f); setPadding(0, dp(6), 0, 0) }
        root.addView(body)

        dots = LinearLayout(act).apply { gravity = Gravity.CENTER; setPadding(0, dp(10), 0, dp(8)) }
        root.addView(dots)

        val nav = LinearLayout(act).apply { gravity = Gravity.CENTER_VERTICAL }
        prev = TextView(act).apply {
            text = "←"; textSize = 22f; gravity = Gravity.CENTER; setTextColor(Ui.text)
            background = Ui.round(act, Ui.chip, 26)
            setOnClickListener { go(index - 1) }
        }
        nav.addView(prev, LinearLayout.LayoutParams(dp(52), dp(52)))
        next = TextView(act).apply {
            textSize = 17f; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            background = Ui.round(act, Ui.green, 26)
            setOnClickListener { if (index == pages.lastIndex) finish() else go(index + 1) }
        }
        nav.addView(next, LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginStart = dp(12) })
        root.addView(nav)

        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Ui.bg))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        go(0)
        dialog.show()
    }

    private fun go(i: Int) {
        index = i.coerceIn(0, pages.lastIndex)
        val p = pages[index]
        image.setImageResource(p.image)
        title.text = p.title
        body.text = p.body
        prev.visibility = if (index == 0) View.INVISIBLE else View.VISIBLE
        next.text = if (index == pages.lastIndex) "Mulai pakai ✓" else "Lanjut  →"
        dots.removeAllViews()
        for (k in pages.indices) {
            dots.addView(View(act).apply {
                background = Ui.round(act, if (k == index) Ui.green else Ui.chip, 4)
            }, LinearLayout.LayoutParams(if (k == index) dp(22) else dp(8), dp(8)).apply { marginStart = dp(3); marginEnd = dp(3) })
        }
    }

    private fun finish() {
        dialog.setOnCancelListener(null)
        dialog.dismiss()
        onFinish()
    }
}
