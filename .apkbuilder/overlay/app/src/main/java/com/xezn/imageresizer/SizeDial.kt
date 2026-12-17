package com.xezn.imageresizer

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import androidx.compose.ui.unit.min as dpMin

/*
 * تصميم واجهة "الحجم": مقياس دائري (Dial) بدل صفوف iOS والبطاقات.
 *  - شريط ملف مصغّر (صورة + معلومات) بدل مربع المعاينة الكبير.
 *  - قرص مفتوح 270° تسحب عليه المقبض لتحديد الحجم (مقياس لوغاريتمي من 5 KB إلى حجم الصورة الأصلي)
 *    ورقم كبير بالنص تكتبه مباشرة، ومفتاح KB/MB منزلق تحته.
 *  - ثلاث خانات: الحالي | المطلوب | التوفير، ثم أزرار نسب سريعة.
 */

private const val MIN_TARGET = 5.0 * 1024.0

/** أقصى حجم مطلوب: 10 ميجابايت */
const val MAX_TARGET_BYTES = 10.0 * 1024.0 * 1024.0
private const val ARC_START = 135f
private const val ARC_SWEEP = 270f
private const val TICKS = 54

/** رقم بدون أصفار زايدة: 100+ صحيح، وغيره لين خانتين عشريتين. */
fun sizeNumText(v: Double): String {
    if (v >= 100.0) return v.roundToInt().toString()
    return String.format(Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')
}

/** من الحجم بالبايت إلى مكان المقبض (0..1) على مقياس لوغاريتمي. */
private fun sizeToFraction(target: Double, ref: Double): Float {
    if (target <= MIN_TARGET || ref <= MIN_TARGET * 1.01) return 0f
    return (ln(target / MIN_TARGET) / ln(ref / MIN_TARGET)).coerceIn(0.0, 1.0).toFloat()
}

/** من مكان المقبض (0..1) إلى الحجم بالبايت. */
private fun fractionToSize(f: Float, ref: Double): Double =
    MIN_TARGET * exp(f.toDouble() * ln(max(ref, MIN_TARGET * 1.01) / MIN_TARGET))

/* ------------------------------------------------------------------ */
/*  شريط الملف                                                          */
/* ------------------------------------------------------------------ */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SizeFileStrip(ui: UiCtx, image: LoadedImage?, busy: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
        label = "stripPress"
    )
    val dashColor = ui.accent.copy(alpha = 0.55f)
    val base = Modifier
        .fillMaxWidth()
        .graphicsLayer { scaleX = press; scaleY = press }
        .clip(RoundedCornerShape(30.dp))

    Row(
        modifier = (
            if (image == null) {
                base
                    .background(ui.accent.copy(alpha = 0.07f))
                    .drawBehind {
                        val sw = 2.dp.toPx()
                        drawRoundRect(
                            color = dashColor,
                            topLeft = Offset(sw / 2f, sw / 2f),
                            size = Size(size.width - sw, size.height - sw),
                            cornerRadius = CornerRadius(30.dp.toPx() - sw / 2f),
                            style = Stroke(width = sw, pathEffect = PathEffect.dashPathEffect(floatArrayOf(22f, 16f)))
                        )
                    }
            } else {
                base.background(ui.cardBg)
            }
            )
            .clickable(interactionSource = interaction, indication = null, enabled = !busy, onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (image == null) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(ui.accent.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center
            ) {
                AppIcon(R.drawable.ic_row_photo, 28.dp, tint = ui.accent)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    if (busy) "جارٍ التحميل..." else "اختيار صورة",
                    color = ui.text,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Text("اضغط لاختيار الصورة المراد ضبط حجمها", color = ui.subText, fontSize = 13.sp)
            }
        } else {
            val bmp = remember(image) { image.preview.asImageBitmap() }
            Image(
                bitmap = bmp,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(68.dp)
                    .clip(RoundedCornerShape(20.dp))
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                // الاسم الطويل يتحرك ويتعرض كامل (marquee) بدل ما ينقص بنقاط
                Text(
                    image.name,
                    color = ui.text,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .basicMarquee(
                            iterations = Int.MAX_VALUE,
                            velocity = 32.dp
                        )
                )
                Text("${image.origW} × ${image.origH}", color = ui.subText, fontSize = 13.sp)
                Text(formatBytes(image.sizeBytes), color = ui.accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(ui.accent.copy(alpha = 0.16f))
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text(
                    if (busy) "..." else "تغيير",
                    color = ui.accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

/* ------------------------------------------------------------------ */
/*  بطاقة المقياس                                                       */
/* ------------------------------------------------------------------ */
@Composable
fun SizeDialCard(
    ui: UiCtx,
    sizeText: String,
    unit: Int,
    refBytes: Double,
    currentBytes: Long?,
    onTextChange: (String) -> Unit,
    onUnitChange: (Int) -> Unit,
    onBytesChange: (Double) -> Unit,
    limitHint: Boolean = false
) {
    val accent = ui.accent
    val accentLight = lerp(accent, Color.White, 0.4f)
    val factor = if (unit == 0) 1024.0 else 1024.0 * 1024.0
    val target = (sizeText.toDoubleOrNull() ?: 0.0) * factor
    val fraction = sizeToFraction(target, refBytes)

    val dragging = remember { mutableStateOf(false) }
    // الضغط على الحلقة أو على نسبة جاهزة: المقبض يمشي بزنبرك هادي وناعم (مو بسرعة)،
    // وأثناء السحب الفعلي يلحق الإصبع مباشرة.
    val spec: AnimationSpec<Float> =
        if (dragging.value) tween(70) else spring(dampingRatio = 0.74f, stiffness = 110f)
    val animF by animateFloatAsState(fraction, animationSpec = spec, label = "dialFraction")

    val latestBytes by rememberUpdatedState(onBytesChange)
    val latestRef by rememberUpdatedState(refBytes)

    val cardTop = ui.cardBg
    val cardBottom = lerp(ui.cardBg, accent, if (ui.dark) 0.14f else 0.08f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(40.dp))
            .background(Brush.verticalGradient(listOf(cardTop, cardBottom)))
            .padding(horizontal = 18.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val dial: Dp = dpMin(maxWidth, 290.dp)
            val inner: Dp = dial * 0.56f
            val fontScale = LocalDensity.current.fontScale
            val trackColor = ui.text.copy(alpha = 0.08f)
            val tickOff = ui.text.copy(alpha = 0.16f)

            Box(Modifier.size(dial), contentAlignment = Alignment.Center) {
                val hintAlpha by animateFloatAsState(
                    targetValue = if (limitHint) 1f else 0f,
                    animationSpec = tween(260),
                    label = "limitHint"
                )
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            val cx = size.width / 2f
                            val cy = size.height / 2f
                            val sw = 20.dp.toPx()
                            val r = size.width.coerceAtMost(size.height) / 2f - 22.dp.toPx() - sw / 2f

                            fun handle(p: Offset) {
                                val deg = Math.toDegrees(
                                    atan2((p.y - cy).toDouble(), (p.x - cx).toDouble())
                                ).toFloat()
                                var rel = (deg - ARC_START + 720f) % 360f
                                if (rel > ARC_SWEEP) {
                                    rel = if (rel - ARC_SWEEP < 360f - rel) ARC_SWEEP else 0f
                                }
                                latestBytes(fractionToSize(rel / ARC_SWEEP, latestRef))
                            }

                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val d0 = hypot(down.position.x - cx, down.position.y - cy)
                                // نلتقط اللمس بس إذا كان على الحلقة، عشان ما نمنع تمرير الصفحة
                                if (abs(d0 - r) > sw * 1.15f) return@awaitEachGesture
                                down.consume()
                                // أول لمسة = ضغطة: المقبض ينتقل بأنيميشن ناعم للمكان
                                handle(down.position)
                                var moved = false
                                drag(down.id) { change ->
                                    change.consume()
                                    if (!moved && (change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                                        moved = true
                                        dragging.value = true
                                    }
                                    if (moved) handle(change.position)
                                }
                                dragging.value = false
                            }
                        }
                ) {
                    val sw = 20.dp.toPx()
                    val outer = size.minDimension / 2f
                    val r = outer - 22.dp.toPx() - sw / 2f
                    val c = center

                    // وهج ناعم خلف الرقم
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(accent.copy(alpha = 0.16f), Color.Transparent),
                            center = c,
                            radius = r * 0.95f
                        ),
                        radius = r * 0.95f,
                        center = c
                    )

                    // التدريجات الخارجية
                    for (i in 0..TICKS) {
                        val t = i / TICKS.toFloat()
                        val ang = (ARC_START + ARC_SWEEP * t) * (PI / 180.0)
                        val major = i % 9 == 0
                        val len = if (major) 12.dp.toPx() else 6.dp.toPx()
                        val o = outer - 2.dp.toPx()
                        val ca = cos(ang).toFloat()
                        val sa = sin(ang).toFloat()
                        drawLine(
                            color = if (t <= animF + 0.001f && animF > 0.001f) accent.copy(alpha = if (major) 1f else 0.75f) else tickOff,
                            start = Offset(c.x + ca * o, c.y + sa * o),
                            end = Offset(c.x + ca * (o - len), c.y + sa * (o - len)),
                            strokeWidth = if (major) 3.dp.toPx() else 2.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }

                    val tl = Offset(c.x - r, c.y - r)
                    val arcSize = Size(r * 2f, r * 2f)

                    // المسار الفاضي
                    drawArc(
                        color = trackColor,
                        startAngle = ARC_START,
                        sweepAngle = ARC_SWEEP,
                        useCenter = false,
                        topLeft = tl,
                        size = arcSize,
                        style = Stroke(width = sw, cap = StrokeCap.Round)
                    )

                    // المسار المعبّى بتدرّج مخروطي
                    if (animF > 0.001f) {
                        rotate(ARC_START, pivot = c) {
                            drawArc(
                                brush = Brush.sweepGradient(
                                    0f to accentLight,
                                    0.75f to accent,
                                    1f to accent,
                                    center = c
                                ),
                                startAngle = 0f,
                                sweepAngle = ARC_SWEEP * animF,
                                useCenter = false,
                                topLeft = tl,
                                size = arcSize,
                                style = Stroke(width = sw, cap = StrokeCap.Round)
                            )
                        }
                    }

                    // المقبض
                    val kAng = (ARC_START + ARC_SWEEP * animF) * (PI / 180.0)
                    val kp = Offset(c.x + r * cos(kAng).toFloat(), c.y + r * sin(kAng).toFloat())
                    drawCircle(accent.copy(alpha = 0.25f), radius = 25.dp.toPx(), center = kp)
                    drawCircle(Color.Black.copy(alpha = 0.22f), radius = 15.dp.toPx(), center = kp + Offset(0f, 1.5.dp.toPx()))
                    drawCircle(Color.White, radius = 14.dp.toPx(), center = kp)
                    drawCircle(accent, radius = 6.dp.toPx(), center = kp)
                }

                // الرقم + الوحدة بنص المقياس
                Column(
                    modifier = Modifier.width(inner),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text("الحجم المطلوب", color = ui.subText, fontSize = 13.sp, maxLines = 1, softWrap = false)
                    val digits = max(sizeText.length, 3)
                    val numSize = ((inner.value / (digits * 0.62f)) / fontScale).coerceIn(28f, 58f).sp
                    BasicTextField(
                        value = sizeText,
                        onValueChange = onTextChange,
                        singleLine = true,
                        textStyle = TextStyle(
                            color = ui.text,
                            fontSize = numSize,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        ),
                        cursorBrush = SolidColor(accent),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                        decorationBox = { innerField ->
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                if (sizeText.isEmpty()) {
                                    Text(
                                        "0",
                                        color = ui.subText.copy(alpha = 0.55f),
                                        fontSize = numSize,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                innerField()
                            }
                        }
                    )
                    UnitPill(ui, unit, onUnitChange)
                }

                // تنبيه الحد الأقصى: يطلع بفراغ أسفل القرص ويختفي لحاله
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 4.dp)
                        .graphicsLayer {
                            alpha = hintAlpha
                            translationY = (1f - hintAlpha) * 8.dp.toPx()
                        }
                        .clip(CircleShape)
                        .background(ui.accent.copy(alpha = if (ui.dark) 0.22f else 0.14f))
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Text(
                        "أقصى شيء 10 ميجابايت",
                        color = lerp(ui.accent, ui.text, 0.35f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        // الحالي | المطلوب | التوفير
        val hasTarget = target > 0.0
        val saved: Double? = if (currentBytes != null && currentBytes > 0 && hasTarget) {
            (1.0 - target / currentBytes.toDouble()) * 100.0
        } else null
        val savedText = when {
            saved == null -> "—"
            else -> "${abs(saved).roundToInt()}%"
        }
        val savedLabel = if (saved != null && saved < 0) "الزيادة" else "التوفير"
        val savedColor = when {
            saved == null -> ui.subText
            saved < 0 -> IosColors.Orange
            else -> IosColors.Green
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatCell(ui, "الحالي", if (currentBytes != null) formatBytes(currentBytes) else "—", ui.text, Modifier.weight(1f))
            StatDivider(ui)
            StatCell(ui, "المطلوب", if (hasTarget) formatBytes(target.toLong()) else "—", accent, Modifier.weight(1f))
            StatDivider(ui)
            StatCell(ui, savedLabel, savedText, savedColor, Modifier.weight(1f))
        }

        // نسب سريعة
        val presets: List<Pair<String, Double>> = if (currentBytes != null && currentBytes > 0) {
            listOf(75, 50, 25, 10).map { p ->
                "$p%" to max(currentBytes * p / 100.0, MIN_TARGET).coerceAtMost(MAX_TARGET_BYTES)
            }.distinctBy { it.second }
        } else {
            listOf(
                "100 KB" to 100.0 * 1024.0,
                "500 KB" to 500.0 * 1024.0,
                "1 MB" to 1024.0 * 1024.0,
                "2 MB" to 2.0 * 1024.0 * 1024.0
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            presets.forEach { (label, bytes) ->
                val selected = hasTarget && abs(target - bytes) / bytes < 0.02
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(CircleShape)
                        .background(if (selected) accent.copy(alpha = 0.2f) else ui.fieldBg)
                        .then(
                            if (selected) Modifier.border(1.5.dp, accent, CircleShape) else Modifier
                        )
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onBytesChange(bytes) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        label,
                        color = if (selected) accent else ui.text,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@Composable
private fun StatCell(ui: UiCtx, label: String, value: String, valueColor: Color, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(value, color = valueColor, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        Text(label, color = ui.subText, fontSize = 12.sp, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun StatDivider(ui: UiCtx) {
    Box(
        Modifier
            .width(1.dp)
            .height(30.dp)
            .background(ui.text.copy(alpha = 0.1f))
    )
}

/** مفتاح KB | MB بكبسولة منزلقة (يُرسم LTR ثابت عشان الإزاحة ما تنعكس). */
@Composable
private fun UnitPill(ui: UiCtx, unit: Int, onChange: (Int) -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        val w = 48.dp
        val h = 30.dp
        val x by animateDpAsState(
            targetValue = if (unit == 0) 0.dp else w,
            animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium),
            label = "unitThumb"
        )
        Box(
            Modifier
                .clip(CircleShape)
                .background(ui.fieldBg)
                .padding(3.dp)
        ) {
            Box(
                Modifier
                    .offset(x = x)
                    .size(w, h)
                    .clip(CircleShape)
                    .background(ui.accent)
            )
            Row {
                listOf("KB", "MB").forEachIndexed { i, label ->
                    Box(
                        modifier = Modifier
                            .size(w, h)
                            .clip(CircleShape)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { onChange(i) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            label,
                            color = if (unit == i) Color.White else ui.subText,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
