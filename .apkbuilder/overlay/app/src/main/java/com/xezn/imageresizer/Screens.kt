package com.xezn.imageresizer

import androidx.compose.ui.layout.positionInWindow
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.runtime.CompositionLocalProvider
import io.github.neoruaa.glasmio.ui.GlasmioSegmentedControl
import io.github.neoruaa.glasmio.glass.GlasmioBackdropProvider
import io.github.neoruaa.glasmio.core.glasmioColorScheme
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.blur
import androidx.compose.foundation.ScrollState
import androidx.compose.animation.Crossfade
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.LocalGlasmioDisplayCutoutFixEnabled
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberCanvasBackdrop
import io.github.neoruaa.glasmio.ui.GlasmioSlider
import io.github.neoruaa.glasmio.ui.GlasmioSwitch
import io.github.neoruaa.glasmio.ui.GlasmioIconButton
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.zIndex
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.documentfile.provider.DocumentFile
import java.io.File
import com.xezn.imageresizer.anim.Cascade
import com.xezn.imageresizer.anim.FadeIn
import com.xezn.imageresizer.anim.POWER4_OUT
import com.xezn.imageresizer.anim.blurEffect
import com.xezn.imageresizer.anim.seg
import com.xezn.imageresizer.liquid.LiveBackgroundLayer
import com.xezn.imageresizer.liquid.liveBackgroundTouch
import com.xezn.imageresizer.liquid.rememberLiveBackground
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val IconArtRes = listOf(
    R.drawable.ic_icon_art_0, R.drawable.ic_icon_art_1, R.drawable.ic_icon_art_2,
    R.drawable.ic_icon_art_3, R.drawable.ic_icon_art_4
)

private fun toast(ctx: Context, msg: String) {
    Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
}

/**
 * Reveal من HyperSpringAnimations.kt على شكل Modifier (نفس الحركة: 760ms + POWER4_OUT + ارتفاع 22dp).
 * كل عنصر ياخذ دوره من الـ Cascade فيطلع بعد اللي قبله.
 */
@Composable
private fun Modifier.rise(c: Cascade, dy: Dp = 22.dp): Modifier {
    val delayMs = remember { c.take() }
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(delayMs.toLong())
        a.animateTo(1f, tween(760, easing = POWER4_OUT))
    }
    return this.graphicsLayer {
        alpha = a.value
        translationY = (1f - a.value) * dy.toPx()
    }
}

/** الصفحة توقف بالضبط وين ما ينرفع الإصبع */
private object NoFling : FlingBehavior {
    override suspend fun ScrollScope.performFling(initialVelocity: Float): Float = 0f
}

/**
 * الصفحة تتمدد على كامل الشاشة: الـ padding حق شريط الحالة وشريط التنقل "داخل" الـ scroll،
 * فالمحتوى يمر تحت الشريطين بدل ما ينقص عند حافتهم.
 */
@Composable
private fun ScreenColumn(
    revealBase: Int,
    scrollState: ScrollState = rememberScrollState(),
    fling: FlingBehavior? = null,
    content: @Composable ColumnScope.(Cascade) -> Unit
) {
    val cascade = remember { Cascade(revealBase) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(scrollState, flingBehavior = fling ?: ScrollableDefaults.flingBehavior())
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 130.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
        content = { this.content(cascade) }
    )
}

/** العنوان الكبير مثل iOS */
@Composable
private fun Title(ui: UiCtx, title: String, subtitle: String, modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, color = ui.text, fontSize = 34.sp, fontWeight = FontWeight.Bold)
        Text(subtitle, color = ui.subText, fontSize = 14.sp)
    }
}

/** مجموعة (بطاقة صفوف) + شرح صغير تحتها، وتطلع مع الـ Cascade. */
@Composable
private fun Section(
    c: Cascade,
    ui: UiCtx,
    footer: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .rise(c),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        IosGroup(ui, content = content)
        if (footer != null) IosFooter(ui, footer)
    }
}

@Composable
private fun PreviewBox(ui: UiCtx, image: LoadedImage?, ratio: Float, newW: Int = 0, newH: Int = 0) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(300.dp),
        contentAlignment = Alignment.Center
    ) {
        if (image == null) {
            Text("لم يتم اختيار صورة بعد", color = ui.subText, fontSize = 14.sp)
        } else {
            val ow = image.origW.toFloat()
            val oh = image.origH.toFloat()
            val hasNew = newW > 0 && newH > 0
            val nw = if (hasNew) newW.toFloat() else ow
            val nh = if (hasNew) newH.toFloat() else oh
            // المقياس: أكبر قياس (الأصلي أو الجديد) يملأ المربع، فيبين الفرق بالحجم فعلياً
            val fit = min(maxWidth.value / max(ow, nw), maxHeight.value / max(oh, nh))
            if (hasNew && (newW != image.origW || newH != image.origH)) {
                // إطار خفيف يمثل الحجم الأصلي للمقارنة
                Box(
                    modifier = Modifier
                        .size((ow * fit).coerceAtLeast(4f).dp, (oh * fit).coerceAtLeast(4f).dp)
                        .border(1.dp, ui.subText.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                )
            }
            Image(
                bitmap = image.preview.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size((nw * fit).coerceAtLeast(4f).dp, (nh * fit).coerceAtLeast(4f).dp)
                    .clip(RoundedCornerShape(16.dp))
                    .border(1.dp, ui.accent.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
            )
        }
    }
}

/** بطاقة المعاينة الكبيرة: نفسها زر اختيار الصورة (ما بقى فيه زر منفصل). */
@Composable
private fun PickPreviewCard(
    ui: UiCtx,
    image: LoadedImage?,
    ratio: Float,
    newW: Int,
    newH: Int,
    busy: Boolean,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(
        targetValue = if (pressed) 0.98f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
        label = "pickCardScale"
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { scaleX = press; scaleY = press }
            .clip(RoundedCornerShape(36.dp))
            .background(ui.cardBg)
            .clickable(interactionSource = interaction, indication = null, enabled = !busy, onClick = onClick)
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (image == null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(248.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(ui.accent.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center
                ) {
                    AppIcon(R.drawable.ic_row_photo, 32.dp, tint = ui.accent)
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    if (busy) "جارٍ التحميل..." else "لم يتم اختيار صورة بعد",
                    color = ui.text,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(6.dp))
                Text("لم يتم اختيار صورة بعد", color = ui.subText, fontSize = 15.sp)
            }
        } else {
            PreviewBox(ui, image, ratio, newW, newH)
            Spacer(Modifier.height(10.dp))
            Text(
                text = "الأصلية: ${image.origW} × ${image.origH}   |   الجديدة: ${if (newW > 0) newW else "-"} × ${if (newH > 0) newH else "-"}",
                color = ui.subText,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (busy) "جارٍ التحميل..." else "اضغط لتغيير الصورة",
                color = ui.accent,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/** بطاقة قياس واحدة (العرض أو الطول): أيقونة + عنوان، رقم كبير بالنص، و"بكسل" تحته. */
@Composable
private fun DimensionCard(
    ui: UiCtx,
    title: String,
    icon: Int,
    iconBg: Color,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val focus = remember { FocusRequester() }
    val fontScale = LocalDensity.current.fontScale
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(32.dp))
            .background(ui.cardBg)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { focus.requestFocus() }
            .padding(horizontal = 14.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // الأيقونة + العنوان: العنوان سطر واحد دايماً (ما ينكسر "العر / ض")
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(iconBg),
                contentAlignment = Alignment.Center
            ) {
                AppIcon(icon, 22.dp)
            }
            Spacer(Modifier.width(8.dp))
            Text(
                title,
                color = ui.subText,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(8.dp))
        // الرقم: حجمه يُحسب من عرض البطاقة الفعلي وعدد خاناته، فما يطلع برا البطاقة أبداً
        // (قبل: أحجام ثابتة 52/42/34sp كانت أكبر من العرض المتاح، فالرقم ينقص/يختفي داخل الخانة)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val digits = max(value.length, 3)
            val numSize = ((maxWidth.value / (digits * 0.66f)) / fontScale).coerceIn(20f, 48f).sp
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = TextStyle(
                    color = ui.text,
                    fontSize = numSize,
                    fontWeight = FontWeight.Bold
                ),
                cursorBrush = SolidColor(ui.accent),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focus),
                decorationBox = { inner ->
                    // التوسيط يصير من الـ Box (مو من textAlign) عشان يشتغل صح مع RTL
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        if (value.isEmpty()) {
                            Text(
                                "0",
                                color = ui.subText.copy(alpha = 0.6f),
                                fontSize = numSize,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        inner()
                    }
                }
            )
        }
        Spacer(Modifier.height(2.dp))
        Text("بكسل", color = ui.subText, fontSize = 15.sp, maxLines = 1, softWrap = false)
    }
}

/*
 * انيميشن زر القفل: نفس انيميشن زر "تحرير <-> صح"، مقاس من الفيديو فريم بفريم.
 *  - القفل (مثل تحرير -> صح): الزر ينتفخ ويتمطط، اللون يتعبى، الأيقونة القديمة تتغبش وتختفي
 *    والجديدة تطلع من الضبابية.
 *  - الفتح (مثل صح -> تحرير): يتمطط أعرض ويرجع، واللون يرجع رمادي.
 * لمعة اللمس والانضغاط من زر Glasmio الزجاجي نفسه.
 * الأوقات بالـ ms من لحظة التبديل.
 */
private class LockKf(private val t: FloatArray, private val v: FloatArray) {
    fun at(x: Float): Float {
        if (x <= t[0]) return v[0]
        for (i in 1 until t.size) {
            if (x <= t[i]) {
                val k = (x - t[i - 1]) / (t[i] - t[i - 1])
                return v[i - 1] + (v[i] - v[i - 1]) * k
            }
        }
        return v.last()
    }
}

/** أزواج (وقت، قيمة) */
private fun lockKf(vararg p: Number) = LockKf(
    FloatArray(p.size / 2) { p[it * 2].toFloat() },
    FloatArray(p.size / 2) { p[it * 2 + 1].toFloat() }
)

private const val LOCK_TOTAL_MS = 520f

/** حركة اتجاه واحد (قفل أو فتح) */
private class LockMotion(
    val width: LockKf, val height: LockKf,
    /** مقدار اللون البرتقالي 0..1 */
    val tint: LockKf,
    /** لمعة بيضاء فوق اللون */
    val flash: LockKf,
    val oldAlpha: LockKf, val oldBlur: LockKf, val oldScale: LockKf,
    val newAlpha: LockKf, val newBlur: LockKf, val newScale: LockKf
)

// تغبيش الأيقونات بـ dp
private val Locking = LockMotion(
    width = lockKf(0, 1, 51, 1.06f, 100, 1.28f, 117, 1.33f, 151, 1.29f, 185, 1.2f, 235, 1.08f,
        303, .98f, 340, .955f, 386, .975f, 436, .985f, 469, 1),
    height = lockKf(0, 1, 51, 1.03f, 84, 1.09f, 117, 1.15f, 168, 1.15f, 203, 1.12f, 251, 1.06f,
        303, 1.02f, 359, 1, 386, .99f, 436, .99f, 469, 1),
    tint = lockKf(0, 0, 20, .07f, 51, .25f, 67, .45f, 84, .85f, 100, 1),
    flash = lockKf(0, 0, 84, .05f, 117, .13f, 200, .14f, 251, .09f, 320, .05f, 470, 0),
    oldAlpha = lockKf(0, 1, 51, 1, 67, .75f, 84, .4f, 100, .12f, 117, 0),
    oldBlur = lockKf(0, 0, 20, .33f, 51, 1.33f, 67, 3, 84, 5.33f, 117, 6.67f),
    oldScale = lockKf(0, 1, 51, 1, 84, .86f),
    newAlpha = lockKf(0, 0, 67, 0, 84, .12f, 100, .3f, 117, .45f, 151, .65f, 168, .85f, 203, 1),
    newBlur = lockKf(0, 6, 100, 5.33f, 134, 4, 168, 2.33f, 203, .83f, 251, 0),
    newScale = lockKf(0, .8f, 84, .82f, 117, .9f, 168, 1)
)

private val Unlocking = LockMotion(
    width = lockKf(0, 1, 64, 1.1f, 81, 1.2f, 101, 1.36f, 150, 1.42f, 200, 1.4f, 232, 1.26f,
        267, 1.13f, 317, 1.02f, 366, .96f, 433, .96f, 500, .99f, 520, 1),
    height = lockKf(0, 1, 15, 1.02f, 64, 1.05f, 101, 1.15f, 166, 1.14f, 232, 1.06f, 299, 1,
        350, .985f, 433, .985f, 449, 1),
    tint = lockKf(0, 1, 64, 1, 81, .95f, 101, .44f, 119, .32f, 150, .23f, 166, .17f, 200, .11f,
        216, .06f, 240, .02f, 282, 0),
    flash = lockKf(0, .12f, 64, .08f, 101, 0),
    oldAlpha = lockKf(0, 1, 64, .85f, 81, .5f, 101, 0),
    oldBlur = lockKf(0, 0, 15, 0, 64, 1.33f, 81, 3.33f, 101, 6),
    oldScale = lockKf(0, 1, 64, 1, 81, .9f, 101, .8f),
    newAlpha = lockKf(0, 0, 81, 0, 101, .4f, 119, .65f, 150, .75f, 166, .75f, 200, .9f, 216, 1),
    newBlur = lockKf(0, 6, 101, 6, 119, 4, 150, 3.33f, 166, 2, 200, 1, 216, .5f, 232, 0),
    newScale = lockKf(0, .8f, 101, .8f, 119, .92f, 150, 1)
)

@Composable
private fun LockGlyph(ui: UiCtx, locked: Boolean, alpha: Float, blur: Float, scale: Float) {
    AppIcon(
        if (locked) R.drawable.ic_row_lock else R.drawable.ic_row_unlock,
        24.dp,
        modifier = Modifier.graphicsLayer {
            this.alpha = alpha
            scaleX = scale
            scaleY = scale
            renderEffect = blurEffect(blur.dp.toPx())
        },
        tint = if (locked) Color.White else ui.subText
    )
}

/** الزر الزجاجي (Glasmio) اللي بين البطاقتين: قفل/فتح النسبة. */
@Composable
private fun RatioLockButton(ui: UiCtx, locked: Boolean, onToggle: () -> Unit) {
    // ساعة الانيميشن بالـ ms: LOCK_TOTAL_MS = منتهي. أول تركيب ما يشغّل شي.
    val clock = remember { Animatable(LOCK_TOTAL_MS) }
    var settled by remember { mutableStateOf(locked) }
    LaunchedEffect(locked) {
        if (settled != locked) {
            clock.snapTo(0f)
            settled = locked
            clock.animateTo(LOCK_TOTAL_MS, tween(LOCK_TOTAL_MS.toInt(), easing = LinearEasing))
        }
    }

    // الفريم الأول بعد الضغط يبدأ من الصفر (بدون ومضة للحالة الجديدة)
    val t = if (settled != locked) 0f else clock.value
    val animating = t < LOCK_TOTAL_MS
    val motion = if (locked) Locking else Unlocking

    // بلون التطبيق للمقفول ولون البطاقة لغير المقفول
    val tint = if (animating) motion.tint.at(t) else if (locked) 1f else 0f
    val flash = if (animating) motion.flash.at(t) else 0f
    val color = lerp(lerp(ui.cardBg, ui.accent, tint), Color.White, flash)

    val width = if (animating) motion.width.at(t) else 1f
    val height = if (animating) motion.height.at(t) else 1f

    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
        GlasmioControls(ui) {
            GlasmioIconButton(
                onClick = onToggle,
                // requiredSize: يتمطط فعلياً (كبسولة) بدون ما يحرك البطاقتين ولا يشوّه الأيقونة
                modifier = Modifier.requiredSize(44.dp * width, 44.dp * height),
                backdrop = rememberCanvasBackdrop(ui.cardBg),
                navigationSurfaceColor = color,
                navigationSurfaceAlphaMultiplier = 1f,
                size = 44.dp
            ) {
                if (animating) {
                    LockGlyph(ui, !locked, motion.oldAlpha.at(t), motion.oldBlur.at(t), motion.oldScale.at(t))
                    LockGlyph(ui, locked, motion.newAlpha.at(t), motion.newBlur.at(t), motion.newScale.at(t))
                } else {
                    LockGlyph(ui, locked, 1f, 0f, 1f)
                }
            }
        }
    }
}

/* ------------------------------------------------------------------ */
/*  تبويب 1: تحديد الأبعاد                                              */
/* ------------------------------------------------------------------ */
private val ScaleSteps = listOf(10, 25, 50, 75, 100, 125, 150, 200)

private fun scaledDim(orig: Int, percent: Int): Int =
    max(1, (orig * percent / 100.0).roundToInt()).coerceAtMost(99999)

@Composable
fun ResizeScreen(ui: UiCtx, settings: SettingsStore, revealBase: Int) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var image by remember { mutableStateOf<LoadedImage?>(null) }
    var wText by remember { mutableStateOf("") }
    var hText by remember { mutableStateOf("") }
    var lockRatio by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }

    val gallery = LocalGallery.current
    fun onPicked(uri: Uri) {
        scope.launch {
            busy = true
            val loaded = withContext(Dispatchers.IO) {
                runCatching { ImageUtils.loadImage(ctx, uri) }.getOrNull()
            }
            busy = false
            if (loaded != null) {
                image = loaded
                wText = loaded.origW.toString()
                hText = loaded.origH.toString()
            } else {
                toast(ctx, "تعذر فتح الصورة")
            }
        }
    }
    // احتياط: مستعرض النظام لو المستعرض المدمج مو متوفر
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onPicked(uri)
    }

    val w = wText.toIntOrNull() ?: 0
    val h = hText.toIntOrNull() ?: 0
    val current = image
    val ratio = if (w > 0 && h > 0) w.toFloat() / h.toFloat()
    else if (current != null) current.origW.toFloat() / current.origH.toFloat() else 1f

    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize()) {
        // الصورة المختارة تطلع بالوراء مغبّشة وتختفي تدريجياً من الأسفل (نفس شاشة الصيغة)
        Crossfade(targetState = current, animationSpec = tween(500), label = "bg") { img ->
            if (img != null) FormatBackdropImage(img, ui.dark, scroll)
        }

        ScreenColumn(revealBase, scroll) { c ->
            Title(ui, "الأبعاد", "اختر صورة وحدّد الطول والعرض وشاهد النتيجة فوراً", Modifier.rise(c))

            // منصّة المخطط: الإطار يتمدد حياً مع خطوط القياس (ونفسها زر اختيار/تغيير الصورة)
            Box(Modifier.fillMaxWidth().rise(c)) {
                DimStage(ui, current, w, h, busy) {
                    if (gallery != null) gallery.open { onPicked(it) }
                    else picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
            }

            // العرض والطول: صفّان يربطهم قوس فيه زر القفل
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .rise(c),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DimInputs(
                    ui = ui,
                    wText = wText,
                    hText = hText,
                    locked = lockRatio,
                    onW = { v ->
                        val d = v.filter { it.isDigit() }.take(5)
                        wText = d
                        val img = image
                        val num = d.toIntOrNull()
                        if (lockRatio && img != null && num != null) {
                            hText = max(1, (num.toDouble() * img.origH / img.origW).roundToInt()).toString()
                        }
                    },
                    onH = { v ->
                        val d = v.filter { it.isDigit() }.take(5)
                        hText = d
                        val img = image
                        val num = d.toIntOrNull()
                        if (lockRatio && img != null && num != null) {
                            wText = max(1, (num.toDouble() * img.origW / img.origH).roundToInt()).toString()
                        }
                    },
                    lockButton = { RatioLockButton(ui, lockRatio) { lockRatio = !lockRatio } }
                )
                IosFooter(
                    ui,
                    if (lockRatio) "الأبعاد بالبكسل. النسبة مقفلة: تغيير قياس يعدّل الثاني تلقائياً."
                    else "الأبعاد بالبكسل. النسبة غير مقفلة: كل قياس مستقل عن الثاني."
                )
            }

            // مسطرة التحجيم السريع: انقر أو اسحب المؤشر
            val activeScale = if (current != null && w > 0 && h > 0) {
                ScaleSteps.indexOfFirst { p ->
                    scaledDim(current.origW, p) == w && scaledDim(current.origH, p) == h
                }.takeIf { it >= 0 }
            } else null
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .rise(c),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "تحجيم سريع",
                    color = ui.subText,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                ScaleRuler(
                    ui = ui,
                    steps = ScaleSteps,
                    activeIndex = activeScale,
                    enabled = current != null,
                    onPick = { idx ->
                        val img = image
                        if (img != null) {
                            wText = scaledDim(img.origW, ScaleSteps[idx]).toString()
                            hText = scaledDim(img.origH, ScaleSteps[idx]).toString()
                        }
                    }
                )
                IosFooter(ui, "انقر على نسبة أو اسحب المؤشر، وتنطبق على العرض والطول مباشرة.")
            }

            GlassButton(
                text = if (busy) "جارٍ التصدير..." else "تصدير الصورة",
                ui = ui,
                enabled = !busy && current != null,
                modifier = Modifier.fillMaxWidth().rise(c)
            ) {
                val img = image
                if (img == null) {
                    toast(ctx, "اختر صورة أولاً")
                } else if (w < 1 || h < 1 || w > 12000 || h > 12000 || w.toLong() * h > 50_000_000L) {
                    toast(ctx, "أبعاد غير صالحة (الحد الأقصى 12000 بكسل وأقل من 50 مليون بكسل)")
                } else {
                    val prefs = settings.exportPrefs()
                    scope.launch {
                        busy = true
                        val result = withContext(Dispatchers.Default) {
                            runCatching { ImageUtils.exportResized(ctx, img, w, h, prefs) }
                                .getOrElse { SaveResult(false, "فشل التصدير: ${it.message}") }
                        }
                        busy = false
                        toast(ctx, result.message)
                    }
                }
            }
        }
    }
}

/* ------------------------------------------------------------------ */
/*  تبويب 2: تحديد الحجم                                                */
/* ------------------------------------------------------------------ */
@Composable
fun SizeScreen(ui: UiCtx, settings: SettingsStore, revealBase: Int) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var image by remember { mutableStateOf<LoadedImage?>(null) }
    var sizeText by remember { mutableStateOf("") }
    var unit by remember { mutableStateOf(0) } // 0 = KB, 1 = MB
    var busy by remember { mutableStateOf(false) }

    val gallery = LocalGallery.current
    fun onPicked(uri: Uri) {
        scope.launch {
            busy = true
            val loaded = withContext(Dispatchers.IO) {
                runCatching { ImageUtils.loadImage(ctx, uri) }.getOrNull()
            }
            busy = false
            if (loaded != null) {
                image = loaded
            } else {
                toast(ctx, "تعذر فتح الصورة")
            }
        }
    }
    // احتياط: مستعرض النظام لو المستعرض المدمج مو متوفر
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onPicked(uri)
    }

    val current = image
    val ratio = if (current != null) current.origW.toFloat() / current.origH.toFloat() else 1f

    // نهاية المقياس = الحجم الأصلي للصورة (أو 10 MB إذا ما فيه صورة)
    val refBytes = if (current != null) {
        max(current.sizeBytes.toDouble(), 64.0 * 1024.0).coerceAtMost(MAX_TARGET_BYTES)
    } else MAX_TARGET_BYTES

    // تنبيه "أقصى شيء 10 ميجابايت": يطلع لحظات وبعدها يختفي
    var limitHint by remember { mutableStateOf(false) }
    var limitTick by remember { mutableStateOf(0) }
    LaunchedEffect(limitTick) {
        if (limitTick > 0) {
            limitHint = true
            delay(2600)
            limitHint = false
        }
    }

    // سحب المقبض أو الضغط على نسبة جاهزة: يختار KB أو MB تلقائياً حسب الحجم
    fun setBytes(raw: Double) {
        val b = if (raw > MAX_TARGET_BYTES) { limitTick++; MAX_TARGET_BYTES } else raw
        val useMb = b >= 1024.0 * 1024.0
        unit = if (useMb) 1 else 0
        sizeText = sizeNumText(b / (if (useMb) 1024.0 * 1024.0 else 1024.0))
    }

    fun openPicker() {
        if (gallery != null) gallery.open { onPicked(it) }
        else picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize()) {
        // الصورة المختارة تطلع بالوراء مغبّشة وتختفي تدريجياً من الأسفل (نفس شاشة الصيغة)
        Crossfade(targetState = current, animationSpec = tween(500), label = "bg") { img ->
            if (img != null) FormatBackdropImage(img, ui.dark, scroll)
        }

        ScreenColumn(revealBase, scroll) { c ->
            Title(ui, "الحجم", "اختر صورة وحدّد الحجم المطلوب بالكيلوبايت أو الميجابايت", Modifier.rise(c))

            // شريط الملف (نفسه زر اختيار/تغيير الصورة)
            Box(Modifier.fillMaxWidth().rise(c)) {
                SizeFileStrip(ui, current, busy) { openPicker() }
            }

            // المقياس الدائري: اسحب المقبض أو اكتب الرقم
            Box(Modifier.fillMaxWidth().rise(c)) {
                SizeDialCard(
                    ui = ui,
                    sizeText = sizeText,
                    unit = unit,
                    refBytes = refBytes,
                    currentBytes = current?.sizeBytes,
                    onTextChange = { v ->
                        val f = v.filter { it.isDigit() || it == '.' }.take(8)
                        val num = f.toDoubleOrNull()
                        // رقم أكبر من الحد: يتحول تلقائياً لـ 10 ميجابايت ويطلع التنبيه
                        if (num != null && num * (if (unit == 0) 1024.0 else 1024.0 * 1024.0) > MAX_TARGET_BYTES + 0.5) {
                            unit = 1
                            sizeText = "10"
                            limitTick++
                        } else {
                            sizeText = f
                        }
                    },
                    onUnitChange = { u ->
                        // التحويل لـ MB: لو الرقم أكبر من الحد (10 MB) يصير 10 ميجابايت تلقائياً ويطلع التنبيه
                        val num = sizeText.toDoubleOrNull()
                        if (num != null && num * (if (u == 0) 1024.0 else 1024.0 * 1024.0) > MAX_TARGET_BYTES + 0.5) {
                            unit = 1
                            sizeText = "10"
                            limitTick++
                        } else {
                            unit = u
                        }
                    },
                    onBytesChange = { setBytes(it) },
                    limitHint = limitHint
                )
            }

            IosFooter(
                ui,
                "اسحب المقبض على القرص أو اكتب الرقم مباشرة. يطلع الملف بالحجم المطلوب بالضبط (بالبايت)، وإذا الحجم أكبر من الصورة يُضاف حشو غير مرئي ولا يتأثر شكل الصورة. وإذا أصغر منها تُضغط بأعلى جودة ممكنة، وصيغة PNG لا تدعم ضبط الجودة فتُصغَّر الأبعاد تلقائياً. الحجم محسوب بنظام 1 KB = 1024 بايت.",
                Modifier.rise(c)
            )

            GlassButton(
                text = if (busy) "جارٍ المعالجة..." else "ضغط وتصدير",
                ui = ui,
                enabled = !busy && current != null,
                modifier = Modifier.fillMaxWidth().rise(c)
            ) {
                val img = image
                val value = sizeText.toDoubleOrNull()
                if (img == null) {
                    toast(ctx, "اختر صورة أولاً")
                } else if (value == null || value <= 0.0) {
                    toast(ctx, "أدخل حجماً صحيحاً")
                } else {
                    val target = (value * (if (unit == 0) 1024.0 else 1024.0 * 1024.0)).toLong()
                    if (target < 5 * 1024L) {
                        toast(ctx, "الحجم صغير جداً (الحد الأدنى 5 KB)")
                    } else if (target > 10L * 1024L * 1024L) {
                        toast(ctx, "أقصى شيء 10 ميجابايت")
                    } else {
                        val prefs = settings.exportPrefs()
                        scope.launch {
                            busy = true
                            val result = withContext(Dispatchers.Default) {
                                runCatching { ImageUtils.exportToSize(ctx, img, target, prefs) }
                                    .getOrElse { SaveResult(false, "فشل التصدير: ${it.message}") }
                            }
                            busy = false
                            toast(ctx, result.message)
                        }
                    }
                }
            }
        }
    }
}

/* ------------------------------------------------------------------ */
/*  تبويب 3: تواصل                                                      */
/* ------------------------------------------------------------------ */
fun openLink(ctx: Context, url: String) {
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(intent)
    } catch (_: Exception) {
        toast(ctx, "تعذر فتح الرابط")
    }
}

@Composable
fun ContactScreen(ui: UiCtx, revealBase: Int) {
    // واجهة التواصل بتصميم KV Freight (KvContact.kt): تيليجرام @xezn9 وتيك توك @xezn99
    val ctx = LocalContext.current
    // صفحة التواصل تعكس وضع التطبيق: التطبيق فاتح = صفحة داكنة، والتطبيق داكن = صفحة فاتحة
    KvContact(revealBase, ui.accent, !ui.dark) { url -> openLink(ctx, url) }
}

/* ------------------------------------------------------------------ */
/*  تبويب 3: الصيغة (PNG / JPG / WebP)                                  */
/*  تصميم مختلف عن باقي الشاشات: بطاقة صورة كبيرة، مفتاح منزلق، ومقاييس   */
/* ------------------------------------------------------------------ */
private val FormatKeys = listOf("PNG", "JPG", "WEBP")
private val FormatLabels = listOf("PNG", "JPG", "WebP")
private val FormatColors = listOf(Color(0xFFBF5AF2), Color(0xFFFF9F0A), Color(0xFF30D158))
private val FormatTitles = listOf("أعلى دقة", "جودة وحجم متوازنين", "أصغر حجم")
private val FormatDescs = listOf(
    "تُكبَّر الصورة إلى ضعف أبعادها بدون أي فقد في الجودة، والملف يصير أكبر.",
    "جودة جيدة وحجم مناسب، الأفضل للاستخدام اليومي والمشاركة.",
    "يقلّ حجم الملف كثير وتبقى الدقة والجودة عالية."
)
private val FormatFooters = listOf(
    "PNG: يرفع أبعاد الصورة 2× (بحد أقصى 36 مليون بكسل) ويحفظها بدون ضغط يفقد الجودة، فالحجم يزيد كثير. التكبير يزيد عدد البكسلات بنعومة، لكنه ما يضيف تفاصيل جديدة مو موجودة بالأصل. الشفافية تبقى محفوظة.",
    "JPG: تبقى الأبعاد نفسها وتُحفظ بجودة 85% — جودة ممتازة بالعين وحجم جيد. الشفافية تتحول لخلفية بيضاء.",
    "WebP: تبقى الأبعاد نفسها وتُحفظ بجودة 80% — غالباً أصغر من JPG بنفس الوضوح تقريباً. الشفافية تبقى محفوظة."
)

private class FormatMeter(val label: String, val value: Float, val text: String, val bigIsBad: Boolean = false)

private val FormatMeters = listOf(
    listOf(
        FormatMeter("الدقة", 1f, "2× الأبعاد"),
        FormatMeter("الجودة", 1f, "بدون فقد"),
        FormatMeter("الحجم", 0.95f, "كبير جداً", true)
    ),
    listOf(
        FormatMeter("الدقة", 0.55f, "تبقى كما هي"),
        FormatMeter("الجودة", 0.75f, "جيدة"),
        FormatMeter("الحجم", 0.5f, "متوسط", true)
    ),
    listOf(
        FormatMeter("الدقة", 0.55f, "تبقى عالية"),
        FormatMeter("الجودة", 0.85f, "عالية"),
        FormatMeter("الحجم", 0.22f, "صغير", true)
    )
)

/** بطاقة الصورة الكبيرة: الصورة تملأ البطاقة، وفوقها شارة الصيغة والأبعاد. بدون صورة: اسم الصيغة عملاق خلفية */
@Composable
private fun FormatHero(
    ui: UiCtx,
    image: LoadedImage?,
    fmt: Int,
    newW: Int,
    newH: Int,
    busy: Boolean,
    onClick: () -> Unit
) {
    val color by animateColorAsState(FormatColors[fmt], tween(300), label = "heroColor")
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(
        targetValue = if (pressed) 0.98f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
        label = "heroScale"
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(300.dp)
            .graphicsLayer { scaleX = press; scaleY = press }
            .clip(RoundedCornerShape(40.dp))
            .background(ui.cardBg)
            .clickable(interactionSource = interaction, indication = null, enabled = !busy, onClick = onClick)
    ) {
        if (image == null) {
            Text(
                FormatLabels[fmt],
                color = color.copy(alpha = 0.22f),
                fontSize = 112.sp,
                fontWeight = FontWeight.Black,
                modifier = Modifier.align(Alignment.Center)
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 30.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    if (busy) "جارٍ التحميل..." else "اضغط لاختيار صورة",
                    color = ui.text,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold
                )
                Text("وتتحوّل إلى ${FormatLabels[fmt]}", color = ui.subText, fontSize = 14.sp)
            }
        } else {
            Image(
                bitmap = image.preview.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.45f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.78f)
                        )
                    )
            )
            // الأبعاد (تحت)
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    "$newW × $newH",
                    color = Color.White,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "الأصلية ${image.origW} × ${image.origH}  •  ${formatBytes(image.sizeBytes)}",
                    color = Color.White.copy(alpha = 0.75f),
                    fontSize = 13.sp
                )
                if (busy) {
                    Text(
                        "جارٍ التحميل...",
                        color = Color.White.copy(alpha = 0.6f),
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}

/** مفتاح الصيغ: Liquid Glass من Glasmio (GlasmioSegmentedControl)، يتلوّن اسم الصيغة المختارة */
@Composable
private fun FormatSwitcher(ui: UiCtx, selected: Int, onSelect: (Int) -> Unit) {
    val items = remember { FormatLabels.mapIndexed { i, label -> i to label } }
    CompositionLocalProvider(LocalGlasmioDisplayCutoutFixEnabled provides false) {
        GlasmioTheme(
            isDark = ui.dark,
            colorScheme = remember(ui.dark, ui.accent) { glasmioColorScheme(ui.dark, ui.accent) }
        ) {
            GlasmioBackdropProvider(ui.glassBg) {
                GlasmioSegmentedControl(
                    items = items,
                    selected = selected,
                    onSelected = onSelect,
                    modifier = Modifier.fillMaxWidth(),
                    backdrop = ui.glassBg,
                    height = 60.dp,
                    itemContent = { i, sel ->
                        Text(
                            FormatLabels[i],
                            color = if (sel) FormatColors[i] else ui.text,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                )
            }
        }
    }
}

/** شريط مقياس واحد (الدقة / الجودة / الحجم) يتحرك لما تتغير الصيغة */
@Composable
private fun FormatMeterRow(ui: UiCtx, m: FormatMeter, accent: Color) {
    val v by animateFloatAsState(m.value, tween(550, easing = POWER4_OUT), label = "meter")
    val barColor = if (m.bigIsBad) lerp(Color(0xFF30D158), Color(0xFFFF9F0A), v) else accent
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(m.label, color = ui.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Text(m.text, color = barColor, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(CircleShape)
                .background(ui.text.copy(alpha = 0.10f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(v.coerceIn(0.03f, 1f))
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(barColor)
            )
        }
    }
}

/** لوحة الصيغة المختارة: العنوان + الوصف + المقاييس */
@Composable
private fun FormatInfoPanel(ui: UiCtx, fmt: Int) {
    val color by animateColorAsState(FormatColors[fmt], tween(300), label = "panelColor")
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(32.dp))
            .background(ui.cardBg)
            .padding(horizontal = 22.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(FormatTitles[fmt], color = color, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Text(FormatDescs[fmt], color = ui.subText, fontSize = 14.sp, lineHeight = 20.sp)
        }
        FormatMeters[fmt].forEach { m -> FormatMeterRow(ui, m, color) }
    }
}

/** نتيجة التحويل: قبل ← بعد، ونسبة التغيير بالنص */
@Composable
private fun FormatResultCard(ui: UiCtx, image: LoadedImage, res: ConvertResult) {
    val pct = if (image.sizeBytes > 0)
        ((res.outBytes - image.sizeBytes) * 100.0 / image.sizeBytes).roundToInt() else null
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(32.dp))
            .background(ui.cardBg)
            .padding(horizontal = 18.dp, vertical = 20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("قبل", color = ui.subText, fontSize = 12.sp)
            Text(formatBytes(image.sizeBytes), color = ui.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("${image.origW} × ${image.origH}", color = ui.subText, fontSize = 12.sp)
        }
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(
                    (if (pct == null) ui.accent else if (pct <= 0) IosColors.Green else IosColors.Orange)
                        .copy(alpha = 0.18f)
                )
                .padding(horizontal = 12.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                when {
                    pct == null -> "←"
                    pct > 0 -> "+$pct%"
                    pct < 0 -> "−${-pct}%"
                    else -> "0%"
                },
                color = if (pct == null) ui.accent else if (pct <= 0) IosColors.Green else IosColors.Orange,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("بعد", color = ui.subText, fontSize = 12.sp)
            Text(formatBytes(res.outBytes), color = ui.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("${res.outW} × ${res.outH}", color = ui.subText, fontSize = 12.sp)
        }
    }
}

/**
 * صورة الخلفية: الصورة المختارة مكبّرة ومغبّشة خلف الصفحة، قوية من فوق وتختفي تدريجياً لتحت،
 * وتتحرك مع التمرير مثل رأس الصفحة.
 */
@Composable
private fun FormatBackdropImage(image: LoadedImage, dark: Boolean, scroll: ScrollState) {
    Image(
        bitmap = image.preview.asImageBitmap(),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier
            .fillMaxWidth()
            .height(560.dp)
            .graphicsLayer {
                translationY = -scroll.value.toFloat()
                compositingStrategy = CompositingStrategy.Offscreen
            }
            .drawWithContent {
                drawContent()
                // تعتيم خفيف يحافظ على وضوح العنوان بالوضع الداكن
                if (dark) drawRect(Color.Black.copy(alpha = 0.25f))
                // القناع: يمسح الصورة تدريجياً من الأسفل فقط
                drawRect(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.95f),
                        0.45f to Color.Black.copy(alpha = 0.6f),
                        1f to Color.Transparent
                    ),
                    blendMode = BlendMode.DstIn
                )
            }
            .blur(12.dp)
    )
}

@Composable
fun FormatScreen(ui: UiCtx, settings: SettingsStore, revealBase: Int) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var image by remember { mutableStateOf<LoadedImage?>(null) }
    var fmt by remember { mutableStateOf(1) } // 0 = PNG, 1 = JPG, 2 = WebP
    var busy by remember { mutableStateOf(false) }
    var converting by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<ConvertResult?>(null) }

    val gallery = LocalGallery.current
    fun onPicked(uri: Uri) {
        scope.launch {
            busy = true
            val loaded = withContext(Dispatchers.IO) {
                runCatching { ImageUtils.loadImage(ctx, uri) }.getOrNull()
            }
            busy = false
            if (loaded != null) {
                image = loaded
                result = null
            } else {
                toast(ctx, "تعذر فتح الصورة")
            }
        }
    }
    // احتياط: مستعرض النظام لو المستعرض المدمج مو متوفر
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onPicked(uri)
    }

    val current = image
    // الأبعاد المتوقعة بعد التحويل: PNG يكبّر، والباقي نفس الأبعاد
    val (newW, newH) = when {
        current == null -> Pair(0, 0)
        fmt == 0 -> ImageUtils.pngUpscaleSize(current.origW, current.origH)
        else -> Pair(current.origW, current.origH)
    }
    val scroll = rememberScrollState()
    val openPicker: () -> Unit = {
        if (gallery != null) gallery.open { onPicked(it) }
        else picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    Box(Modifier.fillMaxSize()) {
        // الصورة المختارة تطلع بالوراء مغبّشة وتختفي تدريجياً من الأسفل
        Crossfade(targetState = current, animationSpec = tween(500), label = "formatBg") { img ->
            if (img != null) FormatBackdropImage(img, ui.dark, scroll)
        }

        ScreenColumn(revealBase, scroll) { c ->
            Title(ui, "الصيغة", "اختر صورة وحوّلها إلى PNG أو JPG أو WebP", Modifier.rise(c))

            Box(Modifier.fillMaxWidth().rise(c)) {
                FormatHero(ui, current, fmt, newW, newH, busy || converting) { openPicker() }
            }

            // زر اختيار الصورة (زجاجي واضح)
            GlassButton(
                text = if (busy) "جارٍ التحميل..." else if (current == null) "اختيار صورة" else "تغيير الصورة",
                ui = ui,
                enabled = !busy && !converting,
                modifier = Modifier.fillMaxWidth().rise(c)
            ) { openPicker() }

            Box(Modifier.fillMaxWidth().rise(c)) {
                FormatSwitcher(ui, fmt) { i ->
                    if (fmt != i) {
                        fmt = i
                        result = null
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .rise(c),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FormatInfoPanel(ui, fmt)
                IosFooter(ui, FormatFooters[fmt])
            }

            // نتيجة آخر تحويل
            val res = result
            if (res != null && res.ok && current != null) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FormatResultCard(ui, current, res)
                    IosFooter(ui, res.message)
                }
            }

            GlassButton(
                text = if (converting) "جارٍ التحويل..." else "تحويل إلى ${FormatLabels[fmt]}",
                ui = ui,
                tint = FormatColors[fmt],
                enabled = !busy && !converting && current != null,
                modifier = Modifier.fillMaxWidth().rise(c)
            ) {
                val img = image
                if (img == null) {
                    toast(ctx, "اختر صورة أولاً")
                } else {
                    val key = FormatKeys[fmt]
                    val prefs = settings.exportPrefs()
                    scope.launch {
                        converting = true
                        result = null
                        val r = withContext(Dispatchers.Default) {
                            runCatching { ImageUtils.exportConverted(ctx, img, key, prefs) }
                                .getOrElse {
                                    ConvertResult(
                                        false,
                                        if (it is OutOfMemoryError) "الذاكرة ما تكفي لهذي الصورة، جرّب صيغة ثانية أو صورة أصغر"
                                        else "فشل التحويل: ${it.message}",
                                        0L, 0, 0
                                    )
                                }
                        }
                        converting = false
                        result = r
                        toast(ctx, r.message)
                    }
                }
            }
        }
    }
}

/** ثيم Glasmio حول أدوات التحكم فقط */
@Composable
private fun GlasmioControls(ui: UiCtx, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalGlasmioDisplayCutoutFixEnabled provides false) {
        GlasmioTheme(isDark = ui.dark, content = content)
    }
}

/** صف سلايدر: [أيقونة] العنوان ... النسبة، وتحته GlasmioSlider */
@Composable
private fun GlassSliderRow(
    ui: UiCtx,
    title: String,
    icon: Int,
    iconBg: Color,
    value: Float,
    onChange: (Float) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IosIcon(icon, iconBg)
            Spacer(Modifier.width(12.dp))
            Text(title, color = ui.text, fontSize = 17.sp)
            Spacer(Modifier.weight(1f))
            Text("${(value * 100f).roundToInt()}%", color = ui.subText, fontSize = 15.sp)
        }
        GlasmioControls(ui) {
            GlasmioSlider(
                value = value,
                onValueChange = onChange,
                backdrop = rememberCanvasBackdrop(ui.cardBg)
            )
        }
    }
}

/** معاينة أيقونة التطبيق: الصورة المنزّلة من GitHub إذا جهزت، وإلا النسخة الصغيرة المدمجة. */
@Composable
internal fun AppIconThumb(ctx: Context, i: Int, modifier: Modifier = Modifier) {
    val remote by produceState<ImageBitmap?>(null, IconArt.ready, i) {
        value = if (IconArt.ready) {
            withContext(Dispatchers.IO) { IconArt.load(ctx, i) }?.asImageBitmap()
        } else null
    }
    val bmp = remote
    if (bmp != null) {
        Image(bitmap = bmp, contentDescription = null, modifier = modifier)
    } else {
        Image(painter = painterResource(IconArtRes[i]), contentDescription = null, modifier = modifier)
    }
}

/** محتوى قائمة "أيقونة التطبيق": الأيقونات الخمس بصف واحد. الاختيار يغيّر الأيقونة ويسكّر القائمة. */
@Composable
private fun AppIconGridMenuContent(ui: UiCtx, ctx: Context, selectedIndex: Int, onSelect: (Int) -> Unit, onPicked: () -> Unit) {
    Row(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconBackgrounds.indices.forEach { i ->
            val selected = selectedIndex == i
            Box(
                Modifier
                    .size(50.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .border(
                        if (selected) 3.dp else 1.dp,
                        if (selected) ui.text else Color.White.copy(alpha = 0.3f),
                        RoundedCornerShape(15.dp)
                    )
                    .clickable {
                        // الاختيار مؤقت: الأيقونة ما تتغير فعلياً إلا لما تضغط "تم"
                        onSelect(i)
                        onPicked()
                    }
            ) {
                AppIconThumb(ctx, i, Modifier.fillMaxSize())
            }
        }
    }
}

/* ------------------------------------------------------------------ */
/*  تبويب 4: الإعدادات                                                  */
/* ------------------------------------------------------------------ */
@Composable
fun SettingsScreen(ui: UiCtx, settings: SettingsStore, revealBase: Int) {
    val ctx = LocalContext.current
    val fileBrowser = LocalFileBrowser.current
    val studio = LocalThemeStudio.current
    val contact = LocalContact.current
    // مستعرض النظام: يبقى كخيار احتياطي لو المستخدم ما يبي يعطي إذن الوصول لكل الملفات
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                ctx.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
            settings.updateFolderUri(uri.toString())
            settings.updateFolderPath("")
            settings.updateUseCustomFolder(true)
        }
    }

    // صف الاسم المخصص يبقى مركّب لين تخلص حركة الذوبان (وقت اختيار "الاسم الأصلي")، وبعدها يُحذف
    var nameRowVisible by remember { mutableStateOf(settings.useCustomName) }
    var nameRowAnimateIn by remember { mutableStateOf(false) }   // true = الصف انولد توه لأن المستخدم اختار الخيار (يكبر من الدائرة)
    LaunchedEffect(settings.useCustomName) {
        if (settings.useCustomName && !nameRowVisible) {
            nameRowAnimateIn = true
            nameRowVisible = true
        }
    }

    val scroll = rememberScrollState()
    DisposableEffect(scroll) {
        CameraDrop.scroll = scroll
        onDispose {
            if (CameraDrop.scroll === scroll) {
                CameraDrop.scroll = null
                CameraDrop.rest = Offset.Unspecified
            }
        }
    }
    ScreenColumn(revealBase, scroll, NoFling) { c ->
        SettingsHeader(ui, ctx, settings, Modifier.rise(c))
        ThemeHero(ui, settings, Modifier.rise(c)) { studio?.open(it) }
        Column(
            Modifier.fillMaxWidth().rise(c),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                "صيغة حفظ الصورة بعد تعديلها",
                color = ui.subText,
                fontSize = 14.sp,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            FormatTiles(ui, settings)
        }

        val folderName = remember(settings.folderPath, settings.folderUri) {
            when {
                settings.folderPath.isNotBlank() -> File(settings.folderPath).name
                settings.folderUri.isBlank() -> null
                else -> runCatching {
                    DocumentFile.fromTreeUri(ctx, Uri.parse(settings.folderUri))?.name
                }.getOrNull()
            }
        }
        val folderLabel = remember(settings.folderPath, folderName) {
            if (settings.folderPath.isNotBlank()) storageRelativeLabel(File(settings.folderPath)) else folderName
        }
        // بطاقة واحدة مقسّمة: اسم الملف، مكان الحفظ، التحقق من التحديثات، تواصل
        Section(
            c, ui,
            footer = if (settings.useCustomFolder) {
                if (folderLabel != null) "المجلد الحالي: $folderLabel" else "لم يتم اختيار مجلد (سيتم الحفظ في التنزيلات)"
            } else null
        ) {
            IosMenuRow(
                ui = ui,
                title = "اسم الملف",
                options = listOf("الاسم الأصلي", "اسم مخصص"),
                selected = if (settings.useCustomName) 1 else 0,
                onSelect = { settings.updateUseCustomName(it == 1) },
                icon = R.drawable.ic_row_text,
                iconBg = IosColors.Purple
            )
            // صف "الاسم المخصص": الخانة هي الزر (pill) وتتحرك بانيميشن AttachMicPill (PillFieldRow.kt):
            // عند اختيار "اسم مخصص" تكبر الخانة من دائرة صغيرة بلون التطبيق، وعند "الاسم الأصلي" تذوب راجعة لدائرة ثم يُحذف الصف.
            if (nameRowVisible) {
                FadeIn(0) { IosDivider(ui) }
                IosPillFieldRow(
                    ui = ui,
                    title = "الاسم المخصص",
                    value = settings.customName,
                    onChange = { settings.updateCustomName(it) },
                    placeholder = "اكتب الاسم",
                    icon = R.drawable.ic_row_text,
                    iconBg = IosColors.Purple,
                    shown = settings.useCustomName,
                    animateFirst = nameRowAnimateIn,
                    onExited = {
                        nameRowVisible = false
                        nameRowAnimateIn = false
                    }
                )
            }

            IosDivider(ui)
            IosMenuRow(
                ui = ui,
                title = "مكان الحفظ",
                options = listOf("مجلد التنزيلات", "مجلد مخصص"),
                selected = if (settings.useCustomFolder) 1 else 0,
                onSelect = { settings.updateUseCustomFolder(it == 1) },
                icon = R.drawable.ic_row_folder,
                iconBg = IosColors.Blue
            )
            if (settings.useCustomFolder) {
                FadeIn(0) {
                    Column {
                        IosDivider(ui)
                        IosValueRow(
                            ui = ui,
                            title = "اختيار المجلد",
                            value = folderName ?: "",
                            icon = R.drawable.ic_row_folder,
                            iconBg = IosColors.Cyan,
                            onClick = {
                                if (fileBrowser != null) {
                                    // مستعرض الملفات المدمج (نفس شكل مستعرض الصور)
                                    fileBrowser.open(
                                        startPath = settings.folderPath,
                                        onSystemPicker = { folderPicker.launch(null) }
                                    ) { path ->
                                        settings.updateFolderPath(path)
                                        settings.updateFolderUri("")
                                        settings.updateUseCustomFolder(true)
                                    }
                                } else {
                                    folderPicker.launch(null)
                                }
                            }
                        )
                    }
                }
            }

            // التحقق من وجود تحديثات: الزر موجود بس بدون وظيفة حالياً (نربطه لاحقاً)
            IosDivider(ui)
            IosRow(
                ui, "التحقق من وجود تحديثات",
                icon = R.drawable.ic_row_app,
                iconBg = IosColors.Green,
                onClick = { /* TODO: فارغ مؤقتاً */ }
            ) {
                IosChevron(ui)
            }

            // التواصل (كان تبويب بالشريط السفلي): زر يفتح صفحة التواصل كورقة سفلية
            IosDivider(ui)
            IosRow(
                ui, "تواصل",
                icon = R.drawable.ic_tab_contact,
                iconBg = IosColors.Telegram,
                onClick = { contact?.open() }
            ) {
                IosChevron(ui)
            }
        }
        // مساحة إضافية حتى يكفي السحب لإكمال الاندماج
        Spacer(Modifier.height(60.dp))
    }
}

/* ------------------------------------------------------------------ */
/*  تصميم الإعدادات + واجهة "ثيم التطبيق"                              */
/* ------------------------------------------------------------------ */
private fun onColor(c: Color): Color =
    if (0.299f * c.red + 0.587f * c.green + 0.114f * c.blue > 0.65f) Color(0xFF101828) else Color.White

@Composable
private fun SettingsHeader(ui: UiCtx, ctx: Context, settings: SettingsStore, modifier: Modifier) {
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        AppIconThumb(
            ctx, settings.iconIndex,
            Modifier
                .size(84.dp)
                .onGloballyPositioned {
                    val top = it.positionInWindow()
                    CameraDrop.rest = Offset(
                        top.x + it.size.width / 2f,
                        top.y + it.size.height / 2f + (CameraDrop.scroll?.value ?: 0)
                    )
                }
                .graphicsLayer { alpha = if (CameraDrop.progress() > 0f) 0f else 1f }
                .clip(RoundedCornerShape(24.dp))
        )
        Spacer(Modifier.height(10.dp))
        Text("الإعدادات", color = ui.text, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text("خصّص التطبيق كما تريد", color = ui.subText, fontSize = 14.sp)
    }
}

/** زر "ثيم التطبيق": بطاقة كبيرة بلون التطبيق، والواجهة تنفتح من مكان اللمسة */
@Composable
private fun ThemeHero(ui: UiCtx, settings: SettingsStore, modifier: Modifier, onOpen: (Offset) -> Unit) {
    var center by remember { mutableStateOf(Offset.Zero) }
    val on = onColor(ui.accent)
    Box(
        modifier
            .fillMaxWidth()
            .onGloballyPositioned { center = it.boundsInWindow().center }
            .clip(RoundedCornerShape(32.dp))
            .background(Brush.linearGradient(listOf(ui.accent, lerp(ui.accent, Color.Black, 0.55f))))
            .drawWithContent {
                val p = Offset(size.width * 0.08f, size.height * 0.2f)
                for (k in 1..4) drawCircle(
                    on.copy(alpha = 0.16f), k * 26.dp.toPx(), p,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx())
                )
                drawContent()
            }
            .clickable { onOpen(center) }
            .padding(22.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("ثيم التطبيق", color = on, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text("الألوان، الأيقونة، الخلفية والزجاج", color = on.copy(alpha = 0.85f), fontSize = 14.sp)
            Spacer(Modifier.height(14.dp))
            Text(
                (if (settings.darkMode) "داكن" else "فاتح") + "، خلفية " +
                    (if (settings.dotsBackground) "منقطة" else "سادة"),
                color = on,
                fontSize = 13.sp,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(on.copy(alpha = 0.18f))
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            )
        }
    }
}

@Composable
private fun FormatTiles(ui: UiCtx, settings: SettingsStore) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf("PNG" to "جودة كاملة", "JPG" to "حجم أصغر").forEach { (key, hint) ->
            val sel = (settings.format == "PNG") == (key == "PNG")
            val bg by animateColorAsState(if (sel) ui.accent else ui.fieldBg, label = "tile")
            val fg = if (sel) onColor(ui.accent) else ui.text
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(24.dp))
                    .background(bg)
                    .clickable { settings.updateFormat(key) }
                    .padding(18.dp)
            ) {
                Text(key, color = fg, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text(hint, color = fg.copy(alpha = 0.75f), fontSize = 13.sp)
            }
        }
    }
}

/** حركة فتح واجهة الثيم: بداية ناعمة وتباطؤ بالنهاية (مو متسارعة من أول لحظة عشان الحركة تبين) */
private val ThemeOpenEasing = CubicBezierEasing(0.33f, 0f, 0.15f, 1f)
private val ThemeCloseEasing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)

/** الواجهة تنفتح بدائرة تكبر من الزر، وبعدها البطاقات تطلع وحدة وحدة */
@Composable
fun ThemeStudioOverlay(state: ThemeStudioState, ui: UiCtx, settings: SettingsStore) {
    LaunchedEffect(state.visible) {
        if (state.visible) {
            // أول تركيب للواجهة ثقيل (سلايدرات وقوائم وزجاج). لو بدأنا الانيميشن معه، الإطار الثقيل ياكل
            // أغلب الحركة وتبين كأنها انفتحت فجأة. فننتظر كم إطار لين تستقر، وبعدين نشغّل الدائرة.
            repeat(3) { withFrameNanos { } }
            state.progress.animateTo(1f, tween(800, easing = ThemeOpenEasing))
        } else {
            state.progress.animateTo(0f, tween(520, easing = ThemeCloseEasing))
            state.mounted = false
        }
    }
    if (!state.mounted) return
    val ctx = LocalContext.current
    val themeReveal = LocalThemeReveal.current
    // الأيقونة المختارة لكن لسا ما انطبقت: تنطبق فقط لما يضغط المستخدم "تم"
    var pendingIcon by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(state.visible) { if (state.visible) pendingIcon = null }
    androidx.activity.compose.BackHandler(state.visible) { state.close() }
    // قيمة الزر المتوقعة أثناء التقاط صورة الشاشة (PixelCopy غير متزامن ياخذ عدة إطارات).
    // بدونها الزر يشوف settings.darkMode القديمة فيرجع لمكانه ثم يقفز لما يتبدّل الثيم.
    var pendingDark by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(settings.darkMode) { pendingDark = null }
    // ننتظر لين تخلص حركة الزر، وبعدها نشغّل انيميشن تبديل الثيم
    LaunchedEffect(pendingDark) {
        val v = pendingDark ?: return@LaunchedEffect
        delay(380)
        val window = ctx.findActivity()?.window ?: return@LaunchedEffect
        if (v == settings.darkMode) {
            pendingDark = null
        } else {
            themeReveal?.start(window, v) {
                settings.updateDarkMode(v)
                pendingDark = null
            }
        }
    }

    // أي تعديل بالواجهة عن حالتها وقت الفتح → الزر يتحول من (×) إلى (تم)
    fun snapshot(): List<Any?> = listOf(
        pendingDark ?: settings.darkMode, settings.dotsBackground, settings.barShrinkEnabled,
        settings.accentIndex, settings.customAccent, settings.accentHue, settings.accentSat, settings.accentVal,
        settings.refraction, settings.blurLevel, settings.transparency, settings.iridescence,
        pendingIcon ?: settings.iconIndex
    )
    var baseline by remember { mutableStateOf(snapshot()) }
    LaunchedEffect(state.visible) { if (state.visible) baseline = snapshot() }
    val dirty by remember { derivedStateOf { snapshot() != baseline } }

    // نسخة مستقلة من الخلفية المنقطة لواجهة الثيم (الـ Drawable يقبل callback واحد فقط، فما نشاركه مع الخلفية الرئيسية)
    val studioBg = rememberLiveBackground(
        ui.dark, ui.accent,
        paused = { !settings.dotsBackground || !state.visible || themeReveal?.overlayVisible == true }
    )
    var rootOrigin by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { rootOrigin = it.positionInWindow() }
            .graphicsLayer {
                // الواجهة تكبر شوي مع الدائرة (من نقطة اللمسة) عشان تبين الحركة
                val p = state.progress.value
                val o = state.origin - rootOrigin
                val sc = 0.94f + 0.06f * p
                scaleX = sc
                scaleY = sc
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(
                    (o.x / size.width).coerceIn(0f, 1f), (o.y / size.height).coerceIn(0f, 1f)
                )
            }
            .drawWithContent {
                val p = state.progress.value
                if (p >= 1f) {
                    drawContent()
                } else {
                    val o = state.origin - rootOrigin
                    // نصف القطر يوصل أبعد زاوية بالضبط عند p = 1، فالدائرة تكبر بشكل ظاهر طول المدة
                    val far = maxOf(
                        kotlin.math.hypot(o.x, o.y),
                        kotlin.math.hypot(size.width - o.x, o.y),
                        kotlin.math.hypot(o.x, size.height - o.y),
                        kotlin.math.hypot(size.width - o.x, size.height - o.y)
                    )
                    val r = far * p
                    val path = androidx.compose.ui.graphics.Path().apply {
                        addOval(androidx.compose.ui.geometry.Rect(o, r))
                    }
                    clipPath(path) { this@drawWithContent.drawContent() }
                }
            }
            .background(if (ui.dark) Color.Black else Color(0xFFF4F4F7))
            .clickable(remember { MutableInteractionSource() }, indication = null) {}
            .liveBackgroundTouch(studioBg)
    ) {
        // الخلفية المنقطة (نفس خلفية التطبيق) تحت واجهة الثيم، وبعدها لمسة لون التطبيق من فوق
        if (settings.dotsBackground) {
            LiveBackgroundLayer(studioBg, Modifier.fillMaxSize())
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(ui.accent.copy(alpha = 0.35f), Color.Transparent), endY = 900f))
        )
        // البطاقات تبدأ تطلع بعد ما الدائرة تبدأ تنفتح (مو قبلها)
        ScreenColumn(240) { c ->
            Row(Modifier.fillMaxWidth().rise(c), verticalAlignment = Alignment.CenterVertically) {
                Text("ثيم التطبيق", color = ui.text, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                // (×) وإذا صار أي تعديل يتحول بالانيميشن إلى (تم)
                DoneCloseButton(
                    done = dirty,
                    closeColor = if (ui.dark) Color(0xFF2C2C2E) else Color(0xFFE3E3E8),
                    doneColor = ui.accent,
                    onDoneColor = onColor(ui.accent),
                    onCloseColor = ui.text
                ) {
                    // "تم": هنا بس تنطبق أيقونة التطبيق الجديدة (لو تغيّرت)
                    pendingIcon?.let { i ->
                        if (i != settings.iconIndex) {
                            settings.updateIcon(i)
                            toast(ctx, "تم تغيير الأيقونة (قد يتطلب الأمر لحظات لتظهر في الشاشة الرئيسية)")
                        }
                    }
                    pendingIcon = null
                    state.close()
                }
            }
        Section(c, ui, footer = "شغّلها للخلفية المنقطة، وطفّها للخلفية السوداء السادة.") {
            IosRow(ui, "الوضع الداكن", icon = R.drawable.ic_row_moon, iconBg = IosColors.Cyan) {
                GlasmioControls(ui) {
                    GlasmioSwitch(
                        checked = pendingDark ?: settings.darkMode,
                        onCheckedChange = { v ->
                            if (themeReveal != null && ctx.findActivity()?.window != null) {
                                pendingDark = v
                            } else {
                                settings.updateDarkMode(v)
                            }
                        },
                        backdrop = rememberCanvasBackdrop(ui.cardBg)
                    )
                }
            }
            IosDivider(ui)
            IosRow(ui, "خلفية منقطة", icon = R.drawable.ic_row_photo, iconBg = IosColors.Indigo) {
                GlasmioControls(ui) {
                    GlasmioSwitch(
                        checked = settings.dotsBackground,
                        onCheckedChange = { settings.updateDotsBackground(it) },
                        backdrop = rememberCanvasBackdrop(ui.cardBg)
                    )
                }
            }
        }

        // حركة الشريط السفلي + عرض توضيحي يبين الحركة
        Section(
            c, ui,
            footer = "يصغّر الشريط السفلي شوي لما تنزل بالصفحة، ويرجع لحجمه الطبيعي لما تطلع. طفّها إذا ما تحبها."
        ) {
            IosRow(ui, "تصغير الشريط السفلي", icon = R.drawable.ic_row_app, iconBg = IosColors.Green) {
                GlasmioControls(ui) {
                    GlasmioSwitch(
                        checked = settings.barShrinkEnabled,
                        onCheckedChange = { settings.updateBarShrink(it) },
                        backdrop = rememberCanvasBackdrop(ui.cardBg)
                    )
                }
            }
            IosDivider(ui)
            BarShrinkDemo(ui, Modifier.padding(16.dp))
        }

        Section(c, ui, footer = "تتحكم بالأزرار والبطاقات الزجاجية، وتشوف التغيير مباشرة وأنت تسحب.") {
            GlassSliderRow(
                ui = ui,
                title = "الشفافية",
                icon = R.drawable.ic_row_palette,
                iconBg = IosColors.Cyan,
                value = settings.transparency,
                onChange = { settings.updateTransparency(it) }
            )
            IosDivider(ui)
            GlassSliderRow(
                ui = ui,
                title = "الضبابية",
                icon = R.drawable.ic_row_photo,
                iconBg = IosColors.Indigo,
                value = settings.blurLevel,
                onChange = { settings.updateBlur(it) }
            )
            IosDivider(ui)
            GlassSliderRow(
                ui = ui,
                title = "الانكسار",
                icon = R.drawable.ic_row_app,
                iconBg = IosColors.Purple,
                value = settings.refraction,
                onChange = { settings.updateRefraction(it) }
            )
            IosDivider(ui)
            IosRow(ui, "إعادة الضبط", onClick = { settings.resetBarControls() }) {
                IosChevron(ui)
            }
        }

        // أيقونة التطبيق: زر عادي يفتح قائمة بانيميشن LiquidMenuMorph فيها الأيقونات الخمس
        Section(c, ui) {
            IosPanelMenuRow(
                ui = ui,
                title = "أيقونة التطبيق",
                contentSize = DpSize(320.dp, 92.dp),
                icon = R.drawable.ic_row_app,
                iconBg = IosColors.Pink,
                anchor = {
                    AppIconThumb(
                        ctx, pendingIcon ?: settings.iconIndex,
                        Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
                    )
                },
                panel = { close ->
                    AppIconGridMenuContent(
                        ui, ctx,
                        selectedIndex = pendingIcon ?: settings.iconIndex,
                        onSelect = { pendingIcon = it },
                        onPicked = close
                    )
                }
            )
        }

        // لون الأزرار + اللون المخصص: زرين عاديين، كل واحد يفتح قائمة بانيميشن LiquidMenuMorph
        Section(c, ui, footer = "اسحب لأي لون تريده، والتغيير ينطبق على التطبيق كله مباشرة.") {
            IosPanelMenuRow(
                ui = ui,
                title = "لون الأزرار",
                contentSize = DpSize(320.dp, 208.dp),
                icon = R.drawable.ic_row_palette,
                iconBg = IosColors.Orange,
                anchor = { AccentDot(ui, AccentColors[settings.accentIndex], selected = !settings.customAccent) },
                panel = { close -> AccentGridMenuContent(ui, settings, onPicked = close) }
            )
            IosDivider(ui)
            IosPanelMenuRow(
                ui = ui,
                title = "لون مخصص",
                contentSize = DpSize(320.dp, 262.dp),
                icon = R.drawable.ic_row_palette,
                iconBg = IosColors.Pink,
                anchor = {
                    AccentDot(
                        ui,
                        hsvColor(settings.accentHue, settings.accentSat, settings.accentVal),
                        selected = settings.customAccent
                    )
                },
                panel = { CustomAccentMenuContent(ui, settings) }
            )
        }

        }
    }
}
