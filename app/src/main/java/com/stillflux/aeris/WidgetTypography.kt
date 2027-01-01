package com.stillflux.aeris

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.widget.RemoteViews
import kotlin.math.ceil

/**
 * App widgets are inflated outside Aeris. A restricted launcher context cannot
 * reliably load bundled font resources, even when android:fontFamily is set.
 *
 * Render only the text in our own process, preserving the forecast's native
 * containers, responsiveness, clicks, weather icons and accessible descriptions.
 * The host tints the white text masks in either light/dark mode. Identical
 * masks are shared across responsive variants during the same widget update.
 */
internal class WidgetTypography(context: Context, enabled: Boolean) {
    private val metrics = context.resources.displayMetrics
    // Fonts are immutable packaged assets for the lifetime of this process.
    // Reuse just the two faces, never an Activity or a bitmap across updates.
    private val faces = if (enabled) loadedFaces(context.applicationContext) else null
    private val regular = faces?.regular
    private val bold = faces?.bold
    val custom: Boolean get() = regular != null
    private data class Key(val text: String, val spec: WidgetLabelSpec)
    private val masks = HashMap<Key, Bitmap>()
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        color = Color.WHITE
    }

    private data class Faces(val regular: Typeface?, val bold: Typeface?)

    private companion object {
        private var cachedFaces: Faces? = null

        @Synchronized
        fun loadedFaces(context: Context): Faces {
            cachedFaces?.let { return it }
            val names = runCatching { context.assets.list("fonts").orEmpty().toSet() }.getOrDefault(emptySet())
            fun findFace(name: String): Typeface? {
                for (extension in listOf("ttf", "otf")) {
                    if ("$name.$extension" !in names) continue
                    val face = runCatching {
                        Typeface.createFromAsset(context.assets, "fonts/$name.$extension")
                    }.getOrNull()
                    if (face != null) return face
                }
                val id = context.resources.getIdentifier(name, "font", context.packageName)
                return if (id != 0) runCatching { context.resources.getFont(id) }.getOrNull() else null
            }
            val regular = findFace("aeris_regular")
            val bold = regular?.let { findFace("aeris_bold") ?: Typeface.create(it, Typeface.BOLD) }
            return Faces(regular, bold).also { cachedFaces = it }
        }
    }

    fun layoutId(original: Int): Int =
        if (custom) WidgetFontLayouts.layoutId(original) else original

    fun colourMethod(method: String): String =
        if (custom && method == "setTextColor") "setImageTintList" else method

    fun label(view: RemoteViews, originalLayout: Int, id: Int, value: String) {
        if (!custom) {
            view.setTextViewText(id, value)
            return
        }
        val spec = WidgetFontLayouts.spec(originalLayout, id)
        val key = Key(value, spec)
        val bitmap = masks.getOrPut(key) { render(value, spec) }
        view.setImageViewBitmap(id, bitmap)
        view.setContentDescription(id, value)
    }

    private fun render(text: String, spec: WidgetLabelSpec): Bitmap {
        // Reuse the paint within this one render; every StaticLayout is drawn
        // immediately into its own bitmap before another label changes the paint.
        paint.typeface = if (spec.bold) checkNotNull(bold) else checkNotNull(regular)
        // Android 14 nonlinear font scaling and the existing host dimensions.
        paint.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,
            spec.sp.toFloat(), metrics).coerceIn(1f, 220f)
        val line = text.replace('\n', ' ').replace('\r', ' ')
        val padding = 2
        val desired = Layout.getDesiredWidth(line, paint)
        val width = ceil(desired.toDouble()).toInt().coerceIn(1, 1000)
        val layout = StaticLayout.Builder.obtain(line, 0, line.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
            .setIncludePad(false)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setMaxLines(1)
            .build()
        return Bitmap.createBitmap(width + padding * 2,
            layout.height.coerceAtLeast(1) + padding * 2, Bitmap.Config.ARGB_8888).apply {
            density = metrics.densityDpi
            Canvas(this).apply {
                translate(padding.toFloat(), padding.toFloat())
                layout.draw(this)
            }
        }
    }
}
