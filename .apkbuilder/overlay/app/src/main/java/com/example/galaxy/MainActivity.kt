package com.example.galaxy

import android.graphics.Paint
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.random.Random

/** true = ترجع نجوم الخلفية الصغيرة */
private const val SHOW_BG_STARS = false

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { GalaxyScreen() }
    }
}

@Composable
fun GalaxyScreen() {
    val engine = remember { GalaxyEngine(count = 3500) }

    // نجوم الخلفية الثابتة (قيم 0..1 نسبة للشاشة)
    val bgStars = remember {
        val r = Random(99)
        FloatArray(160 * 2) { r.nextFloat() }
    }
    val bgBuffer = remember { FloatArray(bgStars.size) }

    // رسّامات: واحدة لكل bucket + واحدة للخلفية
    val paints = remember {
        Array(GalaxyEngine.BUCKETS) {
            Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
        }
    }
    val bgPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeCap = Paint.Cap.ROUND
            color = 0x66FFFFFF
        }
    }

    var tick by remember { mutableLongStateOf(0L) }
    var dragYaw by remember { mutableFloatStateOf(0f) }
    var dragPitch by remember { mutableFloatStateOf(0f) }
    var zoom by remember { mutableFloatStateOf(1f) }

    // حلقة الإطارات: كل vsync
    LaunchedEffect(Unit) {
        val t0 = androidx.compose.runtime.withFrameNanos { it }
        while (true) {
            androidx.compose.runtime.withFrameNanos { tick = it - t0 }
        }
    }

    // الاسم يتغير فقط عند تغير الشكل، فلا إعادة composition كل إطار
    val label by remember { derivedStateOf { engine.labelAt(tick / 1_000_000_000f) } }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, gestureZoom, _ ->
                        dragYaw += pan.x * 0.006f
                        dragPitch = (dragPitch + pan.y * 0.006f).coerceIn(-1.2f, 0.5f)
                        zoom = (zoom * gestureZoom).coerceIn(0.5f, 2.5f)
                    }
                }
        ) {
            val time = tick / 1_000_000_000f  // قراءة tick هنا = إعادة رسم فقط
            val w = size.width
            val h = size.height
            val d = density

            engine.update(time, dragYaw, dragPitch, zoom, w, h)

            val en = engine.energy

            // توهج النواة: يظهر فقط وقت التحول، ووقت الثبات الخلفية سوداء تماماً
            if (en > 0.01f) {
                val core = Color(engine.binColors[0])
                val glowR = minOf(w, h) * (0.25f + 0.30f * en) * zoom
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(core.copy(alpha = 0.34f * en), Color.Transparent),
                        center = Offset(w / 2f, h / 2f),
                        radius = glowR,
                    ),
                    radius = glowR,
                    center = Offset(w / 2f, h / 2f),
                )
            }

            drawIntoCanvas { canvas ->
                val nc = canvas.nativeCanvas

                // نجوم الخلفية (مطفية: الخلفية سوداء تماماً)
                if (SHOW_BG_STARS) {
                    for (i in 0 until bgStars.size step 2) {
                        bgBuffer[i] = bgStars[i] * w
                        bgBuffer[i + 1] = bgStars[i + 1] * h
                    }
                    bgPaint.strokeWidth = 1.3f * d
                    nc.drawPoints(bgBuffer, bgPaint)
                }

                // نجوم المجرة: bucket بعد bucket (الأبعد أولاً)
                for (bk in 0 until GalaxyEngine.BUCKETS) {
                    val start = engine.bucketStart[bk]
                    val end = engine.bucketStart[bk + 1]
                    if (end == start) continue
                    val depth = bk / GalaxyEngine.COLOR_BINS
                    val colorBin = bk % GalaxyEngine.COLOR_BINS
                    val f = depth / (GalaxyEngine.DEPTH_BINS - 1f)
                    val alpha = (90 + 165 * f + 50 * en).toInt().coerceAtMost(255)
                    val p = paints[bk]
                    p.strokeWidth = (1.1f + 2.3f * f) * (1f + 0.35f * en) * d
                    p.color = (alpha shl 24) or (engine.binColors[colorBin] and 0xFFFFFF)
                    nc.drawPoints(engine.sorted, start * 2, (end - start) * 2, p)
                }
            }
        }

        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Crossfade(targetState = label, label = "shapeName") { name ->
                Text(
                    text = name,
                    color = Color.White.copy(alpha = 0.92f),
                    fontSize = 22.sp,
                    textAlign = TextAlign.Center,
                )
            }
            Text(
                text = "اسحب للتدوير  ·  اقرص للتقريب",
                color = Color.White.copy(alpha = 0.4f),
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}
