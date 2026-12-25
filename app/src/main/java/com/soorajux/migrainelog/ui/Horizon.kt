package com.soorajux.migrainelog.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.soorajux.migrainelog.logic.DayStatus

/*
 * The app's one picture: a horizon, the same as in its icon. Each day is a piece of the
 * line. Logged days join up; a day nobody logged is only dotted, so a gap in the record
 * looks like a gap and never like a good day. On a headache day a low sun sits on it.
 */
fun DrawScope.horizon(s: DayStatus, line: Color, sun: Color, faint: Color) {
    val y = size.height - 4.dp.toPx()
    val thick = 2.5.dp.toPx()
    val r = minOf(size.width * .36f, y - thick)
    val middle = size.width / 2
    if (s == DayStatus.NOT_LOGGED) {
        for (i in 0..2) drawCircle(faint, 1.25.dp.toPx(), Offset(size.width * (i + .5f) / 3, y))
        return
    }
    val box = Offset(middle - r, y - r) to Size(2 * r, 2 * r)
    if (s == DayStatus.HEADACHE) drawArc(sun, 180f, 180f, true, box.first, box.second)
    if (s == DayStatus.TREATED_EARLY) {
        val w = 2.dp.toPx()
        drawArc(sun, 180f, 180f, false, Offset(middle - r + w / 2, y - r + w / 2), Size(2 * r - w, 2 * r - w), style = Stroke(w))
    }
    drawLine(line, Offset(0f, y), Offset(size.width, y), thick)
}

@Composable
fun DayMark(s: DayStatus, modifier: Modifier) {
    val line = MaterialTheme.colorScheme.primary
    val sun = MaterialTheme.colorScheme.tertiary
    val faint = MaterialTheme.colorScheme.outline
    Canvas(modifier) { horizon(s, line, sun, faint) }
}

@Composable
fun HorizonStrip(days: List<DayStatus>, modifier: Modifier = Modifier) = Row(modifier.fillMaxWidth()) {
    for (s in days) DayMark(s, Modifier.weight(1f).height(26.dp))
}

/** Icons for the bottom bar, all drawn with the same 2 dp line. */
@Composable
fun TabMark(key: String, modifier: Modifier) {
    val c = LocalContentColor.current
    Canvas(modifier) {
        val w = size.width; val t = 2.dp.toPx()
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(c, Offset(w * x1, w * y1), Offset(w * x2, w * y2), t, StrokeCap.Round)
        when (key) {
            "today" -> { drawArc(c, 180f, 180f, true, Offset(w * .24f, w * .32f), Size(w * .52f, w * .52f)); line(.08f, .7f, .92f, .7f) }
            "history" -> {
                drawRoundRect(c, Offset(w * .12f, w * .18f), Size(w * .76f, w * .7f), CornerRadius(w * .1f), Stroke(t))
                line(.12f, .42f, .88f, .42f); line(.34f, .08f, .34f, .24f); line(.66f, .08f, .66f, .24f)
            }
            else -> for ((y, x) in listOf(.24f to .66f, .52f to .32f, .8f to .58f)) { line(.1f, y, .9f, y); drawCircle(c, w * .11f, Offset(w * x, w * y)) }
        }
    }
}
