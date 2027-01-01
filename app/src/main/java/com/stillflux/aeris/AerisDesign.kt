package com.stillflux.aeris

import android.content.res.AssetManager
import android.util.Log

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Native text scaling and a readable floor for ordinary labels. */
private val BaseType = Typography()
private val DefaultAerisTypography = BaseType.copy(
    bodySmall = BaseType.bodySmall.copy(fontSize = 14.sp, lineHeight = 20.sp),
    bodyMedium = BaseType.bodyMedium.copy(fontSize = 15.sp, lineHeight = 22.sp),
    labelSmall = BaseType.labelSmall.copy(fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.sp),
    labelMedium = BaseType.labelMedium.copy(fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.sp),
    labelLarge = BaseType.labelLarge.copy(fontSize = 15.sp, lineHeight = 21.sp, letterSpacing = 0.sp),
    titleSmall = BaseType.titleSmall.copy(fontSize = 16.sp, lineHeight = 22.sp),
    titleMedium = BaseType.titleMedium.copy(fontSize = 18.sp, lineHeight = 24.sp),
    titleLarge = BaseType.titleLarge.copy(fontSize = 22.sp, lineHeight = 28.sp)
)

/**
 * Optional local Stillflux font family. No font is downloaded at runtime.
 *
 * The public source can build without proprietary font files. It uses the
 * original Android typography unless a valid regular face is supplied.
 * An authorised distributor may package properly licensed static .ttf/.otf
 * files in assets/fonts, named by their actual weight and style.
 */
private fun loadAerisFont(assets: AssetManager): FontFamily? {
    val names = runCatching { assets.list("fonts").orEmpty().toSet() }
        .getOrDefault(emptySet())

    fun face(name: String, weight: FontWeight, style: FontStyle = FontStyle.Normal): Font? {
        val filename = listOf("$name.ttf", "$name.otf").firstOrNull { it in names } ?: return null
        return runCatching {
            // Validate the local font before registering a blocking Compose font.
            android.graphics.Typeface.createFromAsset(assets, "fonts/$filename")
            Font("fonts/$filename", assets, weight, style)
        }.onFailure {
            Log.w("AerisTypography", "Unable to load $filename; retaining available faces")
        }.getOrNull()
    }

    val regular = face("aeris_regular", FontWeight.Normal) ?: return null
    val faces = listOfNotNull(
        regular,
        face("aeris_thin", FontWeight.Thin),
        face("aeris_light", FontWeight.Light),
        face("aeris_medium", FontWeight.Medium),
        face("aeris_semibold", FontWeight.SemiBold),
        face("aeris_bold", FontWeight.Bold),
        face("aeris_italic", FontWeight.Normal, FontStyle.Italic),
        face("aeris_bold_italic", FontWeight.Bold, FontStyle.Italic)
    )
    return FontFamily(*faces.toTypedArray())
}

/** Apply the chosen family to every Material 3 typography role once. */
@Composable
internal fun rememberAerisTypography(): Typography {
    val assets = LocalContext.current.assets
    return remember(assets) {
        val family = loadAerisFont(assets)
        val type = DefaultAerisTypography
        if (family == null) type
        else type.copy(
            displayLarge = type.displayLarge.copy(fontFamily = family),
            displayMedium = type.displayMedium.copy(fontFamily = family),
            displaySmall = type.displaySmall.copy(fontFamily = family),
            headlineLarge = type.headlineLarge.copy(fontFamily = family),
            headlineMedium = type.headlineMedium.copy(fontFamily = family),
            headlineSmall = type.headlineSmall.copy(fontFamily = family),
            titleLarge = type.titleLarge.copy(fontFamily = family),
            titleMedium = type.titleMedium.copy(fontFamily = family),
            titleSmall = type.titleSmall.copy(fontFamily = family),
            bodyLarge = type.bodyLarge.copy(fontFamily = family),
            bodyMedium = type.bodyMedium.copy(fontFamily = family),
            bodySmall = type.bodySmall.copy(fontFamily = family),
            labelLarge = type.labelLarge.copy(fontFamily = family),
            labelMedium = type.labelMedium.copy(fontFamily = family),
            labelSmall = type.labelSmall.copy(fontFamily = family)
        )
    }
}

internal enum class AerisSymbol {
    LOCATIONS, APPEARANCE, SUN, MOON, SYSTEM, REFRESH, CLOCK, SAVED,
    HIGH, LOW, TEMP, WATER, RAIN, CHART, CALENDAR, WIND, UV, EYE, CLOUD,
    GAUGE, SUNRISE, SUNSET, AIR, SEARCH, TARGET, TRASH, CHECK, PREVIOUS,
    NEXT, MOTION, INFO, SETTINGS
}

/** Original line icons with consistent stroke, no bundled icon font or dependency. */
@Composable
internal fun AerisIcon(
    symbol: AerisSymbol,
    modifier: Modifier = Modifier.size(22.dp),
    tint: Color = MaterialTheme.colorScheme.primary,
    description: String? = null
) {
    Canvas(if (description == null) modifier else modifier.semantics { contentDescription = description }) {
        val u = size.minDimension / 24f
        if (u <= 0f) return@Canvas
        val origin = Offset((size.width - 24f * u) / 2f, (size.height - 24f * u) / 2f)
        val stroke = 1.75f * u
        val outline = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun p(x: Float, y: Float) = origin + Offset(x * u, y * u)
        fun line(x: Float, y: Float, xx: Float, yy: Float) =
            drawLine(tint, p(x,y),p(xx,yy),strokeWidth = stroke, cap = StrokeCap.Round)
        fun ring(x: Float, y: Float, r: Float) =
            drawCircle(tint, r * u, p(x,y), style = outline)
        fun dot(x: Float, y: Float, r: Float = 0.9f) = drawCircle(tint,r*u,p(x,y))
        fun poly(vararg xy: Float, closed: Boolean = false) {
            val path = Path().apply {
                moveTo(p(xy[0],xy[1]).x,p(xy[0],xy[1]).y)
                for (i in 2 until xy.size step 2) lineTo(p(xy[i],xy[i+1]).x,p(xy[i],xy[i+1]).y)
                if (closed) close()
            }
            drawPath(path,tint,style=outline)
        }
        fun arc(x: Float,y: Float,r: Float,start: Float,sweep: Float) {
            drawArc(color = tint, startAngle = start, sweepAngle = sweep, useCenter = false,
                topLeft = p(x-r,y-r), size = Size(2*r*u,2*r*u), style = outline)
        }
        fun curve(x:Float,y:Float, vararg xy:Float, closed:Boolean=false) {
            val path = Path().apply {
                moveTo(p(x,y).x,p(x,y).y)
                for (i in xy.indices step 6) {
                    val a=p(xy[i],xy[i+1]);val b=p(xy[i+2],xy[i+3]);val c=p(xy[i+4],xy[i+5])
                    cubicTo(a.x,a.y,b.x,b.y,c.x,c.y)
                }
                if(closed) close()
            }
            drawPath(path,tint,style=outline)
        }
        fun sun() {
            ring(12f,12f,4f)
            for (i in 0 until 8) {
                val a=i*PI/4;val dx=cos(a).toFloat();val dy=sin(a).toFloat()
                line(12+dx*7,12+dy*7,12+dx*9.5f,12+dy*9.5f)
            }
        }
        fun cloud(y:Float=0f) {
            curve(6f,17f+y, 0f,17f+y, 1f,9f+y, 6f,9f+y,
                8f,2f+y, 17f,3f+y, 18f,10f+y, 25f,10f+y, 23f,17f+y, 18f,17f+y,closed=true)
        }
        fun drop() {
            curve(12f,3f, 9f,8f,5f,12f,5f,15f, 5f,24f,19f,24f,19f,15f, 19f,12f,15f,8f,12f,3f,closed=true)
        }
        when (symbol) {
            AerisSymbol.LOCATIONS -> {
                curve(12f,21f, 10f,19f,4.5f,13f,4.5f,9f, 4.5f,0f,19.5f,0f,19.5f,9f, 19.5f,13f,14f,19f,12f,21f,closed=true)
                ring(12f,9f,2.4f)
            }
            AerisSymbol.APPEARANCE -> {
                ring(12f,12f,9f)
                arc(12f,12f,6.4f,90f,180f)
                line(12f,3f,12f,21f)
            }
            AerisSymbol.SETTINGS -> {
                val teeth = mutableListOf<Float>()
                for (i in 0 until 8) {
                    for (j in 0 until 4) {
                        val a = (i * 45.0 + listOf(-22.5, -11.0, 11.0, 22.5)[j]) * PI / 180.0
                        val r = if (j == 1 || j == 2) 10f else 7.8f
                        teeth.add(12f + r * cos(a).toFloat())
                        teeth.add(12f + r * sin(a).toFloat())
                    }
                }
                poly(*teeth.toFloatArray(), closed = true)
                ring(12f, 12f, 3.4f)
            }
            AerisSymbol.SUN -> sun()
            AerisSymbol.MOON -> curve(13f,3f, 5f,2f,1f,9f,4f,16f, 7f,24f,18f,22f,21f,15f, 13f,17f,8f,10f,13f,3f,closed=true)
            AerisSymbol.SYSTEM -> {
                poly(3f,4f,21f,4f,21f,17f,3f,17f,closed=true)
                line(12f,17f,12f,21f);line(8f,21f,16f,21f)
            }
            AerisSymbol.REFRESH -> {
                arc(12f,12f,8f,35f,290f);poly(20f,3f,20f,8f,15f,8f)
            }
            AerisSymbol.CLOCK -> {ring(12f,12f,9f);poly(12f,6f,12f,12f,16f,14f)}
            AerisSymbol.SAVED -> {
                poly(5f,3f,17f,3f,20f,6f,20f,21f,4f,21f,4f,3f,closed=true)
                poly(8f,3f,8f,9f,15f,9f,15f,3f);poly(8f,21f,8f,15f,16f,15f,16f,21f)
            }
            AerisSymbol.HIGH -> {line(12f,20f,12f,4f);poly(6f,10f,12f,4f,18f,10f)}
            AerisSymbol.LOW -> {line(12f,4f,12f,20f);poly(6f,14f,12f,20f,18f,14f)}
            AerisSymbol.TEMP -> {
                curve(9f,14f, 9f,10f,9f,7f,9f,4f, 9f,1f,15f,1f,15f,4f,
                    15f,7f,15f,10f,15f,14f, 21f,19f,16f,23f,12f,23f,
                    7f,23f,3f,18f,9f,14f,closed=true)
                line(12f,8f,12f,17f);dot(12f,18f,1.5f)
            }
            AerisSymbol.WATER -> drop()
            AerisSymbol.RAIN -> {cloud(-2f);line(8f,18f,6.5f,21f);line(13f,18f,11.5f,21f);line(18f,18f,16.5f,21f)}
            AerisSymbol.CHART -> {poly(3f,4f,3f,21f,21f,21f);poly(6f,15f,10f,10f,14f,13f,21f,5f)}
            AerisSymbol.CALENDAR -> {
                poly(3f,6f,21f,6f,21f,21f,3f,21f,closed=true)
                line(3f,10f,21f,10f);line(8f,3f,8f,8f);line(16f,3f,16f,8f)
                for (x in listOf(8f,12f,16f)) dot(x,15f)
            }
            AerisSymbol.WIND -> {
                curve(2f,8f, 5f,8f,11f,8f,15f,8f, 21f,8f,21f,1f,16f,3f)
                curve(2f,13f, 8f,13f,14f,13f,19f,13f, 24f,13f,23f,7f,20f,8f)
                curve(4f,18f, 8f,18f,12f,18f,15f,18f, 20f,18f,20f,24f,15f,22f)
            }
            AerisSymbol.UV -> sun()
            AerisSymbol.EYE -> {
                curve(2f,12f, 7f,3f,17f,3f,22f,12f, 17f,21f,7f,21f,2f,12f,closed=true)
                ring(12f,12f,3f)
            }
            AerisSymbol.CLOUD -> cloud()
            AerisSymbol.GAUGE -> {
                arc(12f,13f,9f,150f,240f);line(12f,13f,17f,8f);dot(12f,13f,1.2f)
                line(5f,19f,19f,19f)
            }
            AerisSymbol.SUNRISE, AerisSymbol.SUNSET -> {
                arc(12f,16f,5f,180f,180f);line(3f,17f,21f,17f);line(5f,21f,19f,21f)
                if(symbol==AerisSymbol.SUNRISE){line(12f,10f,12f,3f);poly(9f,6f,12f,3f,15f,6f)}
                else {line(12f,3f,12f,10f);poly(9f,7f,12f,10f,15f,7f)}
            }
            AerisSymbol.AIR -> {
                line(3f,6f,21f,6f);line(3f,18f,21f,18f)
                for (x in listOf(6f,12f,18f)) dot(x,12f,1.3f)
            }
            AerisSymbol.SEARCH -> {ring(10.5f,10.5f,6.5f);line(15.5f,15.5f,21f,21f)}
            AerisSymbol.TARGET -> {
                ring(12f,12f,7f);ring(12f,12f,2.5f)
                line(12f,2f,12f,5f);line(12f,19f,12f,22f);line(2f,12f,5f,12f);line(19f,12f,22f,12f)
            }
            AerisSymbol.TRASH -> {
                poly(6f,7f,7f,21f,17f,21f,18f,7f);line(3f,7f,21f,7f)
                poly(9f,7f,9f,3f,15f,3f,15f,7f);line(10f,11f,10f,17f);line(14f,11f,14f,17f)
            }
            AerisSymbol.CHECK -> poly(5f,12f,10f,17f,20f,6f)
            AerisSymbol.PREVIOUS -> poly(15f,5f,8f,12f,15f,19f)
            AerisSymbol.NEXT -> poly(9f,5f,16f,12f,9f,19f)
            AerisSymbol.MOTION -> {
                curve(2f,12f, 6f,2f,10f,22f,14f,12f, 17f,5f,19f,6f,22f,12f)
            }
            AerisSymbol.INFO -> {ring(12f,12f,9f);dot(12f,7f);line(12f,11f,12f,17f)}
        }
    }
}

/** A standard 48 dp button with a labelled action and a visually smaller tonal circle. */
@Composable
internal fun AerisAction(
    symbol: AerisSymbol,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    tonal: Boolean = false,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    IconButton(onClick = onClick, enabled = enabled,
        modifier = modifier.size(48.dp).semantics { contentDescription = label }) {
        Box(Modifier.size(40.dp).then(
            if (tonal) Modifier.background(cs.primaryContainer.copy(alpha = if (enabled) 0.88f else 0.40f), CircleShape)
            else Modifier
        ), contentAlignment = Alignment.Center) {
            AerisIcon(symbol, Modifier.size(23.dp),
                tint = if (!enabled) cs.onSurfaceVariant.copy(alpha = 0.45f)
                else if (tonal) cs.onPrimaryContainer else cs.primary)
        }
    }
}

@Composable
internal fun AerisHeading(symbol: AerisSymbol, title: String, compact: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AerisIcon(symbol, Modifier.size(if (compact) 19.dp else 22.dp),
            tint = MaterialTheme.colorScheme.primary)
        Text(title, modifier = Modifier.weight(1f, fill = false),
            style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun AerisDetail(symbol: AerisSymbol, text: String, colour: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        AerisIcon(symbol, Modifier.size(16.dp), tint = colour)
        Text(text, color = colour, style = MaterialTheme.typography.bodySmall)
    }
}
