package com.xezn.imageresizer

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * تصميم "المخطط الهندسي" لواجهة الأبعاد:
 *  - منصّة المعاينة: شبكة خطوط + إطار الصورة يتمدد ويتقلص حياً، والحجم الأصلي خط متقطع،
 *    وخطوط قياس هندسية (العرض تحت، الطول على الجنب) بكبسولات ملونة.
 *  - الإدخال: صفّين طويلين (العرض / الطول) يربطهم قوس جانبي وفيه زر القفل.
 *  - التحجيم السريع: مسطرة نسب مع مؤشر ينزلق (نقر أو سحب).
 */

private val WidthColor = IosColors.Indigo
private val HeightColor = IosColors.Purple

/* ------------------------------------------------------------------ */
/*  المنصّة                                                             */
/* ------------------------------------------------------------------ */
@Composable
fun DimStage(
    ui: UiCtx,
    image: LoadedImage?,
    w: Int,
    h: Int,
    busy: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(34.dp)
    val gridColor = ui.text.copy(alpha = if (ui.dark) 0.06f else 0.07f)
    // الرسم الهندسي نفسه ثابت الاتجاه (يسار/يمين) بغض النظر عن RTL
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(340.dp)
                .clip(shape)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            ui.accent.copy(alpha = if (ui.dark) 0.18f else 0.10f),
                            Color.Transparent
                        )
                    )
                )
                .drawBehind {
                    val step = 28.dp.toPx()
                    val sw = 1.dp.toPx()
                    var x = step
                    while (x < size.width) {
                        drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), sw)
                        x += step
                    }
                    var y = step
                    while (y < size.height) {
                        drawLine(gridColor, Offset(0f, y), Offset(size.width, y), sw)
                        y += step
                    }
                }
                .border(1.dp, ui.text.copy(alpha = 0.10f), shape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    enabled = !busy,
                    onClick = onClick
                )
        ) {
            if (image == null) {
                DimStageEmpty(ui, busy)
            } else {
                DimStageContent(ui, image, w, h, busy, maxWidth.value, maxHeight.value)
            }
        }
    }
}

@Composable
private fun DimStageEmpty(ui: UiCtx, busy: Boolean) {
    val dash = ui.accent.copy(alpha = 0.55f)
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            val inset = 34.dp.toPx()
            drawRoundRect(
                color = dash,
                topLeft = Offset(inset, inset),
                size = Size(size.width - inset * 2, size.height - inset * 2),
                cornerRadius = CornerRadius(22.dp.toPx()),
                style = Stroke(
                    width = 1.6.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(14.dp.toPx(), 10.dp.toPx()))
                )
            )
        }
        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(ui.accent.copy(alpha = 0.20f)),
                contentAlignment = Alignment.Center
            ) {
                AppIcon(R.drawable.ic_row_photo, 30.dp, tint = lerp(ui.accent, ui.text, 0.3f))
            }
            Spacer(Modifier.height(14.dp))
            Text(
                if (busy) "جارٍ التحميل..." else "اضغط لاختيار صورة",
                color = ui.text,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(4.dp))
            Text("وشاهد الإطار يتغيّر مع كل رقم", color = ui.subText, fontSize = 13.sp)
        }
    }
}

@Composable
private fun DimStageContent(
    ui: UiCtx,
    image: LoadedImage,
    w: Int,
    h: Int,
    busy: Boolean,
    stageW: Float,
    stageH: Float
) {
    // هوامش لخطوط القياس: يسار (الطول)، تحت (العرض)
    val mL = 80f
    val mR = 24f
    val mT = 44f
    val mB = 84f
    val pad = 7f // الإطار والنقاط تطلع شوي برا حافة الصورة
    val aw = stageW - mL - mR
    val ah = stageH - mT - mB

    val ow = image.origW.toFloat()
    val oh = image.origH.toFloat()
    val nw = if (w > 0) w.toFloat() else ow
    val nh = if (h > 0) h.toFloat() else oh
    // المقياس ثابت نسبةً للحجم الأصلي (الأصلي ياخذ نص المنصّة تقريباً)، فالصورة تكبر وتصغر فعلاً
    // مع الأبعاد. بس لو الأبعاد أكبر من 200% يتضغط المقياس عشان ما تطلع الصورة برا المنصّة.
    val fit = min(aw / max(ow * 2f, nw), ah / max(oh * 2f, nh))

    val spec = spring<Float>(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow)
    val fw by animateFloatAsState((nw * fit).coerceAtLeast(8f), spec, label = "stageW")
    val fh by animateFloatAsState((nh * fit).coerceAtLeast(8f), spec, label = "stageH")
    val gw by animateFloatAsState((ow * fit).coerceAtLeast(6f), spec, label = "ghostW")
    val gh by animateFloatAsState((oh * fit).coerceAtLeast(6f), spec, label = "ghostH")

    val cx = mL + aw / 2f
    val cy = mT + ah / 2f
    // الصورة
    val left = cx - fw / 2f
    val top = cy - fh / 2f
    // الإطار (أوسع من الصورة بـ pad)
    val fl = left - pad
    val ft = top - pad
    val fr = left + fw + pad
    val fb = top + fh + pad
    val changed = w > 0 && h > 0 && (w != image.origW || h != image.origH)

    val bitmap = remember(image) { image.preview.asImageBitmap() }

    Box(Modifier.fillMaxSize()) {
        // الصورة تتمطط مع الإطار (التصدير يمطّها للأبعاد المطلوبة بالضبط)
        Image(
            bitmap = bitmap,
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier
                .offset(left.dp, top.dp)
                .size(fw.dp, fh.dp)
                .clip(RoundedCornerShape(8.dp))
        )

        Canvas(Modifier.fillMaxSize()) {
            val d = density
            fun p(v: Float) = v * d

            // الحجم الأصلي كمرجع (خط متقطع) عشان تشوف الفرق مع الجديد
            if (changed) {
                drawRoundRect(
                    color = ui.text.copy(alpha = 0.55f),
                    topLeft = Offset(p(cx - gw / 2f), p(cy - gh / 2f)),
                    size = Size(p(gw), p(gh)),
                    cornerRadius = CornerRadius(p(8f)),
                    style = Stroke(
                        width = p(1.2f),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(p(7f), p(6f)))
                    )
                )
            }

            // إطار الأبعاد الجديدة
            drawRoundRect(
                color = ui.accent,
                topLeft = Offset(p(fl), p(ft)),
                size = Size(p(fr - fl), p(fb - ft)),
                cornerRadius = CornerRadius(p(12f)),
                style = Stroke(width = p(1.6f))
            )

            // خطوط التمديد (خفيفة) من زوايا الإطار لخط القياس
            val dimY = fb + 26f
            val dimX = fl - 30f
            val ext = ui.text.copy(alpha = 0.22f)
            drawLine(ext, Offset(p(fl), p(fb)), Offset(p(fl), p(dimY + 6f)), p(1f))
            drawLine(ext, Offset(p(fr), p(fb)), Offset(p(fr), p(dimY + 6f)), p(1f))
            drawLine(ext, Offset(p(fl), p(ft)), Offset(p(dimX - 6f), p(ft)), p(1f))
            drawLine(ext, Offset(p(fl), p(fb)), Offset(p(dimX - 6f), p(fb)), p(1f))

            // خط قياس العرض (تحت)
            drawLine(WidthColor, Offset(p(fl), p(dimY)), Offset(p(fr), p(dimY)), p(1.8f))
            drawLine(WidthColor, Offset(p(fl), p(dimY - 6f)), Offset(p(fl), p(dimY + 6f)), p(1.8f))
            drawLine(WidthColor, Offset(p(fr), p(dimY - 6f)), Offset(p(fr), p(dimY + 6f)), p(1.8f))
            // خط قياس الطول (جنب)
            drawLine(HeightColor, Offset(p(dimX), p(ft)), Offset(p(dimX), p(fb)), p(1.8f))
            drawLine(HeightColor, Offset(p(dimX - 6f), p(ft)), Offset(p(dimX + 6f), p(ft)), p(1.8f))
            drawLine(HeightColor, Offset(p(dimX - 6f), p(fb)), Offset(p(dimX + 6f), p(fb)), p(1.8f))

            // مقابض الزوايا (على الإطار، برا حافة الصورة)
            val corners = listOf(
                Offset(p(fl), p(ft)), Offset(p(fr), p(ft)),
                Offset(p(fl), p(fb)), Offset(p(fr), p(fb))
            )
            corners.forEach { c ->
                drawCircle(Color.White, p(5.5f), c)
                drawCircle(ui.accent, p(5.5f), c, style = Stroke(width = p(2f)))
            }
        }

        // كبسولة العرض (على خط القياس تحت)
        Box(
            modifier = Modifier
                .offset((cx - 55f).dp, (fb + 26f - 12f).dp)
                .width(110.dp),
            contentAlignment = Alignment.Center
        ) {
            DimPill("${if (w > 0) w else "-"} px", WidthColor)
        }
        // كبسولة الطول (على خط القياس الجانبي)
        Box(
            modifier = Modifier
                .offset((fl - 30f - 30f).dp, (cy - 12f).dp)
                .width(60.dp),
            contentAlignment = Alignment.Center
        ) {
            DimPill("${if (h > 0) h else "-"}", HeightColor)
        }

        // الأصلية (يسار فوق)
        Text(
            text = "الأصلية ${image.origW} × ${image.origH}",
            color = ui.subText,
            fontSize = 12.sp,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 18.dp, top = 14.dp)
        )
        // النسبة من الأصل (يمين فوق)
        val pct = ((nw * 100f) / ow).roundToInt()
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = 16.dp, top = 10.dp)
                .clip(CircleShape)
                .border(1.dp, ui.accent.copy(alpha = 0.6f), CircleShape)
                .padding(horizontal = 10.dp, vertical = 3.dp)
        ) {
            Text(
                "$pct%",
                color = lerp(ui.accent, ui.text, 0.35f),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
            )
        }
        // تلميح تغيير الصورة
        Text(
            text = if (busy) "جارٍ التحميل..." else "اضغط على المنصّة لتغيير الصورة",
            color = lerp(ui.accent, ui.text, 0.35f).copy(alpha = 0.85f),
            fontSize = 11.sp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 9.dp)
        )
    }
}

@Composable
private fun DimPill(text: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(color)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            text,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false
        )
    }
}

/* ------------------------------------------------------------------ */
/*  الإدخال: صفّان يربطهم قوس فيه زر القفل                              */
/* ------------------------------------------------------------------ */
private val DimRowH = 68.dp
private val DimRowGap = 8.dp

@Composable
fun DimInputs(
    ui: UiCtx,
    wText: String,
    hText: String,
    locked: Boolean,
    onW: (String) -> Unit,
    onH: (String) -> Unit,
    lockButton: @Composable () -> Unit
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val bracket by animateColorAsState(
        if (locked) ui.accent else ui.subText.copy(alpha = 0.35f),
        tween(260),
        label = "bracket"
    )
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(DimRowGap)) {
            DimFieldRow(ui, "العرض", R.drawable.ic_row_width, WidthColor, wText, onW)
            DimFieldRow(ui, "الطول", R.drawable.ic_row_height, HeightColor, hText, onH)
        }
        // القوس + القفل (على جهة النهاية)
        Box(
            modifier = Modifier
                .width(52.dp)
                .height(DimRowH * 2 + DimRowGap),
            contentAlignment = Alignment.Center
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val sw = 2.dp.toPx()
                val x0 = if (rtl) size.width else 0f
                val x1 = size.width / 2f
                val y0 = (DimRowH / 2).toPx()
                val y1 = (DimRowH * 1.5f + DimRowGap).toPx()
                drawLine(bracket, Offset(x0, y0), Offset(x1, y0), sw)
                drawLine(bracket, Offset(x1, y0), Offset(x1, y1), sw)
                drawLine(bracket, Offset(x1, y1), Offset(x0, y1), sw)
            }
            lockButton()
        }
    }
}

@Composable
private fun DimFieldRow(
    ui: UiCtx,
    title: String,
    icon: Int,
    iconBg: Color,
    value: String,
    onChange: (String) -> Unit
) {
    val focus = remember { FocusRequester() }
    val shape = RoundedCornerShape(26.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(DimRowH)
            .clip(shape)
            .background(ui.text.copy(alpha = 0.05f))
            .border(1.dp, ui.text.copy(alpha = 0.09f), shape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { focus.requestFocus() }
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(iconBg),
            contentAlignment = Alignment.Center
        ) {
            AppIcon(icon, 22.dp)
        }
        Spacer(Modifier.width(10.dp))
        Text(
            title,
            color = ui.subText,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            softWrap = false
        )
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = TextStyle(
                color = ui.text,
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.End
            ),
            cursorBrush = SolidColor(ui.accent),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier
                .weight(1f)
                .focusRequester(focus),
            decorationBox = { inner ->
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                    if (value.isEmpty()) {
                        Text(
                            "0",
                            color = ui.subText.copy(alpha = 0.6f),
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    inner()
                }
            }
        )
        Spacer(Modifier.width(8.dp))
        Text("بكسل", color = ui.subText, fontSize = 14.sp, maxLines = 1, softWrap = false)
    }
}

/* ------------------------------------------------------------------ */
/*  مسطرة التحجيم السريع                                               */
/* ------------------------------------------------------------------ */
@Composable
fun ScaleRuler(
    ui: UiCtx,
    steps: List<Int>,
    activeIndex: Int?,
    enabled: Boolean,
    onPick: (Int) -> Unit
) {
    val shape = CircleShape
    // المسطرة دايماً من الصغير لليمين للكبير (ثابتة الاتجاه)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
                .clip(shape)
                .background(ui.text.copy(alpha = 0.05f))
                .border(1.dp, ui.text.copy(alpha = 0.09f), shape)
                .pointerInput(steps.size, enabled) {
                    if (enabled) {
                        detectTapGestures { o ->
                            val i = ((o.x / size.width) * steps.size).toInt().coerceIn(0, steps.lastIndex)
                            onPick(i)
                        }
                    }
                }
                .pointerInput(steps.size, enabled) {
                    if (enabled) {
                        detectHorizontalDragGestures { change, _ ->
                            change.consume()
                            val i = ((change.position.x / size.width) * steps.size).toInt()
                                .coerceIn(0, steps.lastIndex)
                            onPick(i)
                        }
                    }
                }
        ) {
            val cellW = maxWidth / steps.size
            val pos by animateFloatAsState(
                (activeIndex ?: 0).toFloat(),
                spring(dampingRatio = 0.75f, stiffness = 380f),
                label = "rulerPos"
            )
            val pillAlpha by animateFloatAsState(
                if (activeIndex != null && enabled) 1f else 0f,
                tween(200),
                label = "rulerAlpha"
            )
            // المؤشر المنزلق
            Box(
                modifier = Modifier
                    .offset(x = cellW * pos + 4.dp, y = 4.dp)
                    .size(cellW - 8.dp, 48.dp)
                    .graphicsLayer { alpha = pillAlpha }
                    .clip(CircleShape)
                    .background(ui.accent)
            )
            Row(Modifier.fillMaxSize()) {
                steps.forEachIndexed { i, p ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "$p%",
                            color = if (i == activeIndex && enabled) Color.White else ui.subText,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}
