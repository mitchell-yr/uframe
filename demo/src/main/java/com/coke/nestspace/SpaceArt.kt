package com.coke.nestspace

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.view.View
import kotlin.math.min

internal fun Context.heroSurface() = GradientDrawable(
    GradientDrawable.Orientation.TL_BR,
    intArrayOf(0xff3937bc.toInt(), 0xff5254df.toInt(), 0xff7677f8.toInt())
).apply { cornerRadius = dp(24).toFloat() }

internal class SpaceArt(context: Context) : View(context) {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tile = Path().apply {
        moveTo(9f, -31f)
        lineTo(56f, -7f)
        quadTo(69f, 0f, 56f, 7f)
        lineTo(9f, 31f)
        quadTo(0f, 36f, -9f, 31f)
        lineTo(-56f, 7f)
        quadTo(-69f, 0f, -56f, -7f)
        lineTo(-9f, -31f)
        quadTo(0f, -36f, 9f, -31f)
        close()
    }
    private val dashes = DashPathEffect(floatArrayOf(3f, 5f), 0f)
    private val surfaces = listOf(
        gradient(0xaa7fadff.toInt(), 0xa13c39bd.toInt()),
        gradient(0xd6d0e5ff.toInt(), 0xd7657af7.toInt()),
        gradient(Color.WHITE, 0xffbdccff.toInt())
    )
    private val mark = requireNotNull(context.getDrawable(dev.uframe.lite.R.drawable.brand))

    private fun gradient(start: Int, end: Int) =
        LinearGradient(-34f, -29f, 37f, 35f, start, end, Shader.TileMode.CLAMP)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val ratio = min(width / 166f, height / 152f)
        canvas.translate(width / 2f, height / 2f)
        canvas.scale(ratio, ratio)
        canvas.save()
        canvas.rotate(-28f)
        pen.style = Paint.Style.STROKE
        pen.strokeWidth = 1f
        pen.color = 0x33ffffff
        canvas.drawOval(-108f, -60f, 108f, 60f, pen)
        pen.pathEffect = dashes
        canvas.drawOval(-93f, -48f, 93f, 48f, pen)
        pen.pathEffect = null
        pen.style = Paint.Style.FILL
        pen.color = 0x99c8fdff.toInt()
        canvas.drawCircle(-85f, -37f, 3.5f, pen)
        canvas.drawCircle(77f, 42f, 2f, pen)
        canvas.restore()
        for (index in 0..2) {
            canvas.save()
            canvas.translate(0f, 25f - index * 26f)
            pen.color = if (index == 2) 0xff888efc.toInt() else 0x774142cc
            canvas.translate(0f, 6f)
            canvas.drawPath(tile, pen)
            canvas.translate(0f, -6f)
            pen.color = Color.WHITE
            pen.shader = surfaces[index]
            canvas.drawPath(tile, pen)
            pen.shader = null
            pen.style = Paint.Style.STROKE
            pen.strokeWidth = 1.2f
            pen.color = 0x99efffff.toInt()
            canvas.drawPath(tile, pen)
            pen.style = Paint.Style.FILL
            canvas.restore()
        }
        canvas.save()
        canvas.translate(0f, -28f)
        canvas.scale(1f, 0.54f)
        canvas.rotate(45f)
        mark.setBounds(-24, -24, 24, 24)
        mark.draw(canvas)
        canvas.restore()
        star(canvas, 55f, -54f, 7f)
        star(canvas, -57f, 46f, 5f)
        star(canvas, 40f, 58f, 3f)
    }

    private fun star(canvas: Canvas, left: Float, top: Float, radius: Float) {
        pen.color = Color.WHITE
        pen.strokeCap = Paint.Cap.ROUND
        pen.strokeWidth = 1.7f
        canvas.drawLine(left - radius, top, left + radius, top, pen)
        canvas.drawLine(left, top - radius, left, top + radius, pen)
    }
}
