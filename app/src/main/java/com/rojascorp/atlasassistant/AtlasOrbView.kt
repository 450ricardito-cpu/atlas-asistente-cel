package com.rojascorp.atlasassistant

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class AtlasOrbView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = Color.argb(55, 255, 255, 255)
    }
    private val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = Color.argb(65, 255, 255, 255)
        pathEffect = DashPathEffect(floatArrayOf(4f, 10f), 0f)
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(55, 255, 255, 255)
    }

    private val spherePts = ArrayList<Triple<Float, Float, Float>>()
    private var phase = 0f
    var speaking: Boolean = false

    init {
        val n = 95
        val golden = PI * (3.0 - sqrt(5.0))
        for (i in 0 until n) {
            val y = 1f - (i / (n - 1).toFloat()) * 2f
            val r = sqrt(maxOf(0f, 1f - y * y))
            val theta = golden * i
            spherePts.add(Triple((cos(theta) * r).toFloat(), y, (sin(theta) * r).toFloat()))
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val base = minOf(width, height) * 0.40f
        val pulse = 1f + if (speaking) 0.08f * sin(phase * 3f) else 0.02f * sin(phase)

        val rOuter = base * 1.00f
        val rMid = base * 0.80f
        val rTicks = base * 0.56f
        val rCore = base * 0.41f * pulse

        canvas.drawCircle(cx, cy, rOuter, ringPaint)
        canvas.drawCircle(cx, cy, rMid, dashPaint)

        for (i in 0 until 64) {
            val ang = (2f * PI.toFloat() * i / 64f) + phase * 0.25f
            tickPaint.color = Color.argb(if (i % 4 == 0) 110 else 55, 255, 255, 255)
            canvas.drawLine(
                cx + cos(ang) * (rTicks * 0.90f),
                cy + sin(ang) * (rTicks * 0.90f),
                cx + cos(ang) * rTicks,
                cy + sin(ang) * rTicks,
                tickPaint
            )
        }

        val rot = phase * 0.8f
        val cR = cos(rot)
        val sR = sin(rot)
        for ((px, py, pz) in spherePts) {
            val rx = px * cR - pz * sR
            val rz = px * sR + pz * cR
            val alpha = (70 + (185 * ((rz + 1f) * 0.5f)).toInt()).coerceIn(40, 255)
            val rad = (2.3f + 2.2f * ((rz + 1f) * 0.5f)) * (if (speaking) 1.15f else 1f)
            dotPaint.color = Color.argb(alpha, 255, 255, 255)
            canvas.drawCircle(cx + rx * rCore, cy + py * rCore, rad, dotPaint)
        }

        val orbits = listOf(
            floatArrayOf(rOuter, 0.7f, 0f, 8f),
            floatArrayOf(rOuter, 0.7f, 2.2f, 6f),
            floatArrayOf(rMid, -0.9f, 1.1f, 7f),
            floatArrayOf(rMid, -0.9f, 4.3f, 5f)
        )
        dotPaint.color = Color.WHITE
        for (o in orbits) {
            val ang = phase * o[1] + o[2]
            val nx = cx + cos(ang) * o[0]
            val ny = cy + sin(ang) * o[0]
            canvas.drawCircle(nx, ny, o[3] * 2.3f, haloPaint)
            canvas.drawCircle(nx, ny, o[3], dotPaint)
        }

        phase += if (speaking) 0.08f else 0.025f
        postInvalidateOnAnimation()
    }
}
