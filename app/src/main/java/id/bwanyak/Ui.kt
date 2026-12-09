package id.bwanyak

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable

/** Warna & helper UI untuk tema cerah (default) dan gelap. */
object Ui {
    val dark: Boolean get() = Prefs.darkTheme

    val green = 0xFF128C7E.toInt()
    val bar: Int get() = if (dark) 0xFF111B21.toInt() else 0xFFF0F2F5.toInt()
    val bg: Int get() = if (dark) 0xFF0B141A.toInt() else Color.WHITE
    val surface: Int get() = if (dark) 0xFF1F2C34.toInt() else 0xFFF4F6F8.toInt()
    val chip: Int get() = if (dark) 0xFF202C33.toInt() else 0xFFE1E5EA.toInt()
    val text: Int get() = if (dark) 0xFFE9EDEF.toInt() else 0xFF202C33.toInt()
    val sub: Int get() = if (dark) 0xFF8696A0.toInt() else 0xFF667781.toInt()
    val stroke: Int get() = if (dark) 0xFF2A3942.toInt() else 0xFFE2E6EA.toInt()

    fun dp(ctx: Context, v: Number): Int = (v.toFloat() * ctx.resources.displayMetrics.density).toInt()

    fun round(ctx: Context, color: Int, radiusDp: Number, strokeColor: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = radiusDp.toFloat() * ctx.resources.displayMetrics.density
            setColor(color)
            if (strokeColor != null) setStroke(dp(ctx, 1), strokeColor)
        }
}
