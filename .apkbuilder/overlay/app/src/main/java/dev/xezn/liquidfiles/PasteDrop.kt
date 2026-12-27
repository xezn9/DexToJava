package dev.xezn.liquidfiles

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.ui.unit.Dp
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.icons.SfSymbol

/*
 * كل الأرقام مقاسة من الفيديو فريم بفريم (بكسلات شاشة 1080، يعني 3px = 1dp).
 * الوقت بالملي ثانية.
 */

// ───────────── قنوات الانيميشن ─────────────
private const val X0 = 0     // يسار الزر
private const val X1 = 1     // يمين الزر
private const val HT = 2     // ارتفاع الزر
private const val FX = 3     // مكان زر المجلد
private const val CR = 4     // اللون
private const val CG = 5
private const val CB = 6
private const val TA = 7     // النص: شفافية / تغبيش / حجم
private const val TB = 8
private const val TS = 9
private const val KA = 10    // الصح: شفافية / تغبيش / حجم
private const val KB = 11
private const val KS = 12
private const val NECK = 13  // الجسر السائل بين الزرين
private const val TIP = 14   // رؤوس الجسر قبل ما يتصل
private const val COUNT = 15

private class PasteTrack(private vararg val v: Float) {
    fun at(t: Float): Float {
        if (t <= v[0]) return v[1]
        var i = 2
        while (i < v.size) {
            if (t <= v[i]) {
                val p = (t - v[i - 2]) / (v[i] - v[i - 2])
                return v[i - 1] + (v[i + 1] - v[i - 1]) * p
            }
            i += 2
        }
        return v[v.size - 1]
    }
}

private fun k(vararg v: Number) = PasteTrack(*FloatArray(v.size) { v[it].toFloat() })
private fun c(x: Number) = k(0, x)

private class PasteSegment(val duration: Int, private vararg val tracks: PasteTrack) {
    init { require(tracks.size == COUNT) }
    fun at(t: Float) = FloatArray(COUNT) { tracks[it].at(t) }
}

// ───────────── الحالات الثابتة ─────────────
private val RestEdit = PasteSegment(
    120,
    c(48), c(255), c(132), c(292), c(31), c(31), c(31),
    c(1), c(0), c(1), c(0), c(18), c(.8f), c(0), c(0)
)
private val RestCheck = PasteSegment(
    120,
    c(48), c(180), c(132), c(216), c(255), c(61), c(129),
    c(0), c(18), c(.8f), c(1), c(0), c(1), c(0), c(0)
)

// ───────────── لمسة الإصبع ─────────────
private val PressGray = k(0, 31, 17, 43, 34, 58, 51, 68, 67, 74, 84, 76)
private val PressEdit = PasteSegment(
    84,
    c(48), c(255), c(132), c(292), PressGray, PressGray, PressGray,
    k(0, 1, 17, .55f, 50, .75f, 67, 1), c(0), c(1), c(0), c(18), c(.8f), c(0), c(0)
)
private val PressCheck = PasteSegment(
    85,
    c(48), c(180), c(132), c(216), c(255),
    k(0, 61, 17, 67, 34, 77, 51, 81, 68, 85, 85, 86),
    k(0, 129, 17, 145, 34, 166, 51, 178, 68, 186, 85, 189),
    c(0), c(18), c(.8f), c(1), c(0), c(1), c(0), c(0)
)

// ───────────── تحرير ← صح ─────────────
private val ToCheck = PasteSegment(
    520,
    // L
    k(0,48, 20,48, 51,46, 67,44, 84,40, 100,38, 117,36, 134,35, 151,34, 168,34, 185,35, 203,36,
      219,38, 235,40, 251,42, 269,43, 286,45, 303,46, 319,48, 359,49, 386,50, 436,50, 469,49, 520,48),
    // R
    k(0,255, 20,254, 51,250, 67,246, 84,234, 100,228, 117,223, 134,216, 151,212, 168,206, 185,203,
      203,196, 219,192, 235,190, 251,186, 269,184, 286,182, 303,180, 319,178, 436,178, 469,180),
    // H
    k(0,132, 20,134, 51,136, 67,139, 84,144, 100,148, 117,152, 168,152, 185,151, 203,148, 219,146,
      235,143, 251,140, 269,139, 286,136, 303,135, 319,133, 359,132, 386,131, 436,131, 469,132),
    // FX
    k(0,292, 20,290, 51,284, 67,276, 84,260, 100,252, 117,245, 134,238, 151,232, 168,228, 185,224,
      203,221, 219,219, 235,217, 251,216, 269,215, 286,215, 303,214, 359,214, 386,215, 436,216),
    // CR, CG, CB
    k(0,76, 20,88, 51,117, 67,154, 84,227, 100,253, 520,255),
    k(0,76, 51,76, 84,79, 168,77, 203,77, 219,75, 251,71, 286,67, 319,65, 386,63, 469,61),
    k(0,76, 20,82, 51,91, 67,105, 84,131, 100,139, 117,146, 134,153, 168,156, 203,159, 219,154,
      251,150, 286,145, 319,138, 386,135, 469,129),
    // TA, TB, TS
    k(0,1, 51,1, 67,.75f, 84,.4f, 100,.12f, 117,0),
    k(0,0, 20,1, 51,4, 67,9, 84,16, 117,20),
    k(0,1, 51,1, 84,.86f),
    // KA, KB, KS
    k(0,0, 67,0, 84,.12f, 100,.3f, 117,.45f, 151,.65f, 168,.85f, 203,1),
    k(0,18, 100,16, 134,12, 168,7, 203,2.5f, 251,0),
    k(0,.8f, 84,.82f, 117,.9f, 168,1),
    // NECK, TIP
    c(0),
    k(0,0, 100,0, 117,7, 134,8, 151,0)
)

// ───────────── صح ← تحرير ─────────────
private val ToEdit = PasteSegment(
    530,
    // L
    k(0,48, 15,47, 64,44, 81,42, 101,32, 119,30, 166,30, 200,31, 216,33, 232,39, 251,42, 267,44,
      282,46, 299,48, 317,49, 332,50, 350,51, 449,51, 466,50, 500,49, 530,48),
    // R
    k(0,180, 15,184, 64,198, 81,210, 101,250, 119,258, 150,262, 166,266, 200,269, 216,270,
      232,267, 251,264, 267,261, 282,259, 299,258, 317,256, 332,255, 350,254, 366,253,
      383,252, 433,252, 449,253, 483,254, 530,255),
    // H
    k(0,132, 15,135, 64,139, 81,143, 101,152, 150,152, 166,151, 200,148, 216,146, 232,140,
      251,138, 267,136, 282,134, 299,132, 350,130, 433,130, 449,132),
    // FX
    k(0,216, 15,218, 64,231, 81,239, 101,263, 119,275, 150,279, 166,283, 200,286, 216,287,
      232,292, 251,293, 267,294, 332,294, 350,293, 416,293, 433,292),
    // CR, CG, CB
    k(0,255, 64,255, 81,253, 101,130, 119,103, 150,83, 166,68, 200,55, 216,45, 232,36, 282,33, 350,31),
    k(0,84, 64,79, 81,73, 101,54, 119,48, 150,48, 166,44, 200,40, 216,38, 232,36, 282,33, 350,31),
    k(0,178, 64,158, 81,142, 101,79, 119,68, 150,61, 166,53, 200,47, 216,40, 232,36, 282,33, 350,31),
    // TA, TB, TS
    k(0,0, 81,0, 101,.4f, 119,.65f, 150,.75f, 166,.75f, 200,.9f, 216,1),
    k(0,18, 101,18, 119,12, 150,10, 166,6, 200,3, 216,1.5f, 232,0),
    k(0,.8f, 101,.8f, 119,.92f, 150,1),
    // KA, KB, KS
    k(0,1, 64,.85f, 81,.5f, 101,0),
    k(0,0, 15,0, 64,4, 81,10, 101,18),
    k(0,1, 64,1, 81,.9f, 101,.8f),
    // NECK, TIP
    k(0,0, 108,0, 119,14, 150,24, 166,26, 200,12, 214,0),
    k(0,0, 81,0, 101,8, 118,0)
)

// ───────────── المشغّل ─────────────
private class PastePlayer(start: PasteSegment) {
    private var segment by mutableStateOf(start)
    private val time = Animatable(0f)
    private var from = start.at(0f)

    fun values(): FloatArray {
        val t = time.value
        val s = segment
        val now = s.at(t)
        // إذا انضغط الزر بنص الحركة ما يصير قفز
        val w = 1f - t / 120f
        if (w > 0f) {
            val first = s.at(0f)
            for (i in 0 until COUNT) now[i] += (from[i] - first[i]) * w
        }
        return now
    }

    suspend fun play(next: PasteSegment) {
        from = values()
        time.snapTo(0f)
        segment = next
        time.animateTo(next.duration.toFloat(), tween(next.duration, easing = LinearEasing))
    }
}

private val FolderGray = Color(0xFF1F1F1F)

/** قطرة البحث تتحول لزر لصق: نفس توقيتات ToCheck و ToEdit، على قياس زرنا */
@Composable
fun PasteDrop(pasting: Boolean, gap: Dp, accent: Color, modifier: Modifier = Modifier) {
    val player = remember { PastePlayer(if (pasting) RestCheck else RestEdit) }
    var shown by remember { mutableStateOf(pasting) }
    LaunchedEffect(pasting) {
        if (pasting != shown) {
            shown = pasting
            player.play(if (pasting) ToCheck else ToEdit)
        }
    }
    fun Modifier.icon(a: Int, b: Int, s: Int) = graphicsLayer {
        val v = player.values()
        val u = size.height / 132f
        translationX = -(48f - v[X0]) * u / 2f
        alpha = v[a].coerceIn(0f, 1f)
        scaleX = v[s]
        scaleY = v[s]
        val blur = v[b] * u
        renderEffect = if (blur > .5f) BlurEffect(blur, blur, TileMode.Decal) else null
    }
    Box(modifier, Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val v = player.values()
            val u = size.height / 132f
            val cy = size.height / 2f
            // الجسر السائل باتجاه الشريط
            val a = size.width - 6f * u
            val b = size.width + gap.toPx() + 5f * u
            if (v[NECK] > .5f) {
                val mid = (a + b) / 2f
                val ctrl = (v[NECK] - 24f) * u
                val base = 24f * u
                drawPath(Path().apply {
                    moveTo(a, cy - base)
                    quadraticTo(mid, cy - ctrl, b, cy - base)
                    lineTo(b, cy + base)
                    quadraticTo(mid, cy + ctrl, a, cy + base)
                    close()
                }, FolderGray)
            } else if (v[TIP] > .5f) {
                for ((x, dir) in listOf(a to 1f, b to -1f)) drawPath(Path().apply {
                    moveTo(x, cy - 20f * u)
                    quadraticTo(x + dir * 5f * u, cy - 4f * u, x + dir * (5f + v[TIP]) * u, cy)
                    quadraticTo(x + dir * 5f * u, cy + 4f * u, x, cy + 20f * u)
                    close()
                }, FolderGray)
            }
            // 0 = زجاج البحث، 1 = وردي اللصق
            val fill = ((v[CR] - v[CG]) / 194f).coerceIn(0f, 1f)
            val extra = (48f - v[X0]) * u
            val h = v[HT] * u
            if (fill > .01f) drawRoundRect(
                Color(v[CR] / 255f, v[CG] / 255f, v[CB] / 255f, fill),
                Offset(-extra, cy - h / 2f), Size(size.width + extra, h), CornerRadius(h / 2f),
            )
        }
        SfIcon(SfSymbol.Search, null, Modifier.fillMaxSize().icon(TA, TB, TS).wrapContentSize(), tint = accent, size = 26.dp)
        SfIcon("doc.on.clipboard", null, Modifier.fillMaxSize().icon(KA, KB, KS).wrapContentSize(), tint = Color.White, size = 26.dp)
    }
}
