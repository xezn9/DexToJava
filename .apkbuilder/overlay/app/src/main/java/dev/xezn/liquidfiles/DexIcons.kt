package dev.xezn.liquidfiles

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** الحزمة داخل الديكس: صندوق ثلاثي الأبعاد */
@Composable
fun PackageIcon() {
    Canvas(Modifier.size(42.dp)) {
        fun at(x: Float, y: Float) = Offset(size.width * x, size.height * y)
        fun face(color: Long, points: List<Offset>) {
            val path = Path().apply {
                moveTo(points[0].x, points[0].y)
                points.drop(1).forEach { lineTo(it.x, it.y) }
                close()
            }
            drawPath(path, Color(color))
        }
        val top = at(.5f, .06f)
        val leftTop = at(.08f, .28f)
        val rightTop = at(.92f, .28f)
        val middle = at(.5f, .50f)
        val leftBottom = at(.08f, .72f)
        val rightBottom = at(.92f, .72f)
        val bottom = at(.5f, .94f)
        face(0xFFFFC56B, listOf(top, rightTop, middle, leftTop))
        face(0xFFE39A38, listOf(leftTop, middle, bottom, leftBottom))
        face(0xFFB8741F, listOf(middle, rightTop, rightBottom, bottom))
        // شريط اللاصق
        drawLine(Color(0xFFFFE7BF), at(.29f, .17f), at(.71f, .39f), 3.5.dp.toPx(), StrokeCap.Butt)
        drawLine(Color(0xFFFFE7BF), at(.71f, .39f), at(.71f, .55f), 3.5.dp.toPx(), StrokeCap.Butt)
    }
}

/** ملف smali: دائرة بيها حرف C (كلاس) */
@Composable
fun ClassIcon() {
    // حجم ثابت حتى ما يكبر ويه خط النظام
    val textSize = with(LocalDensity.current) { 20.dp.toSp() }
    Box(
        Modifier.size(40.dp)
            .background(Brush.verticalGradient(listOf(Color(0xFF9D7BFF), Color(0xFF5B3FD6))), CircleShape)
            .border(1.5.dp, Color(0x55FFFFFF), CircleShape),
        Alignment.Center,
    ) {
        Text("C", color = Color.White, fontSize = textSize, lineHeight = textSize, fontWeight = FontWeight.Black)
    }
}
