package applet

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*

/** Small generated pictures for quiet states. They are decoration and stand for nothing real. */
enum class Art { Orbit, Hills, Bars, Arcs, Waves, Bloom, Bands, Bottle, Peaks }

private class Tones(val top: Color, val foot: Color, val ink: List<Color>)

private val palettes = listOf(
    Tones(Color(0xfff2d0bb), Color(0xffe87639), listOf(Color(0xff6d1a3e), Color(0xffae382d), Color(0xffe87639), Color(0xff1f0c20))),
    Tones(Color(0xfff7efe2), Color(0xffecc6a0), listOf(Color(0xff8c3a22), Color(0xffd6a546), Color(0xffe2744a), Color(0xff2b1a1c))),
    Tones(Color(0xff6d1a3e), Color(0xffae382d), listOf(Color(0xffe87639), Color(0xfff6b47c), Color(0xffae382d), Color(0xff3c1031))),
    Tones(Color(0xffe9e1d1), Color(0xffc9b89c), listOf(Color(0xff4a1814), Color(0xff8a5a14), Color(0xffa0322f), Color(0xff231a1d))),
)

@Composable
fun Illustration(art: Art, modifier: Modifier = Modifier, round: Boolean = false, seed: Int = 0) {
    Canvas(modifier.clip(if (round) CircleShape else Square)) { picture(art, palettes[seed.mod(palettes.size)], seed) }
}

private fun DrawScope.picture(art: Art, tones: Tones, seed: Int) {
    val w = size.width; val h = size.height; val short = size.minDimension
    val ink = tones.ink
    drawRect(Brush.verticalGradient(listOf(tones.top, tones.foot)))
    when (art) {
        Art.Orbit -> {
            val c = Offset(w * .54f, h * .56f)
            val far = h * .54f
            for (ring in 0..2) drawCircle(ink[2 - ring], far * (1f - ring * .25f), c, style = Stroke(h * (.018f - ring * .003f)))
            drawCircle(ink[0], h * .155f, c)
            drawCircle(ink[3], h * .055f, Offset(c.x + far * .53f, c.y - far * .53f))
        }
        Art.Hills -> {
            drawCircle(tones.top, short * .16f, Offset(w * .64f, h * .32f))
            for (row in 0..3) {
                val y = h * (.52f + row * .13f); val lift = h * .07f * if (row % 2 == 0) 1 else -1
                drawPath(Path().apply {
                    moveTo(0f, y); cubicTo(w * .25f, y - lift * 2, w * .4f, y + lift * 1.4f, w * .6f, y); cubicTo(w * .75f, y - lift, w * .9f, y - lift, w, y + lift * .4f)
                    lineTo(w, h); lineTo(0f, h); close()
                }, ink[(row + 2) % 4])
            }
        }
        Art.Bars -> for (bar in 0..6) {
            val level = .3f + ((bar * 37 + seed * 13).mod(50)) / 100f
            drawRect(ink[bar % 3], Offset(w * bar / 7f, h * (1f - level)), Size(w / 7.4f, h * level))
        }
        Art.Arcs -> for (arc in 0..4) {
            val wide = w * (.46f - arc * .085f); val top = h * (.12f + arc * .15f)
            drawRoundRect(if (arc == 4) tones.top else ink[(arc + 2) % 4], Offset(w / 2 - wide, top), Size(wide * 2, h * 2), androidx.compose.ui.geometry.CornerRadius(wide))
        }
        Art.Waves -> for (line in 0..7) {
            val y = h * (.06f + line * .135f); val lift = h * .07f
            drawPath(Path().apply { moveTo(0f, y); cubicTo(w * .3f, y - lift * 2, w * .45f, y + lift * 2, w * .7f, y); cubicTo(w * .82f, y - lift, w * .92f, y - lift * .6f, w, y) },
                ink[line % 4], style = Stroke(h * (.035f + (line * 5 + seed).mod(3) * .015f)))
        }
        Art.Bloom -> {
            val c = Offset(w / 2, h / 2)
            for (leaf in 0..8) rotate(leaf * 40f, c) { drawOval(ink[leaf % 3].copy(alpha = .8f), Offset(c.x - short * .085f, c.y - short * .43f), Size(short * .17f, short * .36f)) }
            drawCircle(ink[3], short * .085f, c)
        }
        Art.Bands -> {
            val cuts = floatArrayOf(0f, .15f, .3f, .55f, .72f, .86f, 1f)
            for (band in 0..5) drawRect(ink[(band + seed).mod(4)], Offset(0f, h * cuts[band]), Size(w, h * (cuts[band + 1] - cuts[band]) + 1))
            drawCircle(tones.top, short * .2f, Offset(w / 2, h * .5f))
        }
        Art.Peaks -> {
            drawCircle(ink[2], short * .11f, Offset(w * .56f, h * .27f))
            for ((shade, points) in listOf(ink[1] to listOf(.0f, 1f, .32f, .5f, .48f, .68f, .7f, .33f, 1f, .78f, 1f, 1f), ink[0] to listOf(0f, 1f, .3f, .74f, .48f, .88f, .72f, .66f, 1f, .92f, 1f, 1f)))
                drawPath(Path().apply {
                    moveTo(w * points[0], h * points[1])
                    for (at in 2 until points.size step 2) lineTo(w * points[at], h * points[at + 1])
                    close()
                }, shade)
        }
        Art.Bottle -> {
            drawRect(ink[2], Offset(0f, h * .68f), Size(w, h * .32f))
            drawRoundRect(ink[0], Offset(w * .36f, h * .4f), Size(w * .24f, h * .4f), androidx.compose.ui.geometry.CornerRadius(short * .07f))
            drawRect(ink[0], Offset(w * .43f, h * .24f), Size(w * .1f, h * .2f))
            drawCircle(ink[1], short * .09f, Offset(w * .72f, h * .71f))
        }
    }
}
