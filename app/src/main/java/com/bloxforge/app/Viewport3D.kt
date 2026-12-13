package com.bloxforge.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class Viewport3D(ctx: Context) : View(ctx) {
    var yaw = 0.8f; var pitch = 0.5f; var dist = 30f
    var onPick: (() -> Unit)? = null

    private class Poly(val item: Item, val xs: FloatArray, val ys: FloatArray, val depth: Float, val color: Int)
    private val drawn = ArrayList<Poly>()
    private val path = Path()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f; color = 0x66000000 }
    private val sel = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4f; color = 0xFFFFEB3B.toInt() }

    private val scaler = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            dist = (dist / d.scaleFactor).coerceIn(3f, 300f); invalidate(); return true
        }
    })
    private var lx = 0f; private var ly = 0f; private var dx0 = 0f; private var dy0 = 0f; private var moved = false

    override fun onDraw(c: Canvas) {
        c.drawColor(0xFF1B2330.toInt())
        val w = width.toFloat(); val h = height.toFloat()
        val cx = dist * cos(pitch) * sin(yaw); val cy = 2f + dist * sin(pitch); val cz = dist * cos(pitch) * cos(yaw)
        var fx = -cx; var fy = 2f - cy; var fz = -cz
        val fl = sqrt(fx * fx + fy * fy + fz * fz); fx /= fl; fy /= fl; fz /= fl
        var rx = -fz; var rz = fx
        val rl = sqrt(rx * rx + rz * rz); rx /= rl; rz /= rl
        val ux = -rz * fy; val uy = rz * fx - rx * fz; val uz = rx * fy
        val focal = h * 0.9f
        drawn.clear()
        for (it0 in Project.items) {
            val m = Project.geometry(it0) ?: continue
            val n = m.verts.size / 3
            val wx = FloatArray(n); val wy = FloatArray(n); val wz = FloatArray(n)
            val sxs = FloatArray(n); val sys = FloatArray(n); val zs = FloatArray(n)
            val rad = Math.toRadians(it0.ry.toDouble()); val co = cos(rad).toFloat(); val si = sin(rad).toFloat()
            for (k in 0 until n) {
                val lx0 = m.verts[3 * k] * it0.sx; val ly0 = m.verts[3 * k + 1] * it0.sy; val lz0 = m.verts[3 * k + 2] * it0.sz
                wx[k] = it0.x + lx0 * co + lz0 * si; wy[k] = it0.y + ly0; wz[k] = it0.z - lx0 * si + lz0 * co
                val dx = wx[k] - cx; val dy = wy[k] - cy; val dz = wz[k] - cz
                val vx = dx * rx + dz * rz; val vy = dx * ux + dy * uy + dz * uz; val vz = dx * fx + dy * fy + dz * fz
                zs[k] = vz; sxs[k] = w / 2 + vx / vz * focal; sys[k] = h / 2 - vy / vz * focal
            }
            for (f in m.faces) {
                if (f.size < 3) continue
                var behind = false
                for (i in f) if (zs[i] < 0.3f) behind = true
                if (behind) continue
                val a = f[0]; val b = f[1]; val d = f[2]
                val e1x = wx[b] - wx[a]; val e1y = wy[b] - wy[a]; val e1z = wz[b] - wz[a]
                val e2x = wx[d] - wx[a]; val e2y = wy[d] - wy[a]; val e2z = wz[d] - wz[a]
                val nx = e1y * e2z - e1z * e2y; val ny = e1z * e2x - e1x * e2z; val nz = e1x * e2y - e1y * e2x
                val nl = sqrt(nx * nx + ny * ny + nz * nz)
                if (nl < 1e-6f) continue
                val sh = 0.4f + 0.6f * abs((nx * 0.35f + ny * 0.8f + nz * 0.45f) / nl)
                val col = Color.rgb(
                    (Color.red(it0.color) * sh).toInt().coerceIn(0, 255),
                    (Color.green(it0.color) * sh).toInt().coerceIn(0, 255),
                    (Color.blue(it0.color) * sh).toInt().coerceIn(0, 255))
                var dep = 0f
                for (i in f) dep += zs[i]
                dep /= f.size
                drawn.add(Poly(it0, FloatArray(f.size) { sxs[f[it]] }, FloatArray(f.size) { sys[f[it]] }, dep, col))
            }
        }
        drawn.sortByDescending { it.depth }
        for (p in drawn) {
            path.reset()
            path.moveTo(p.xs[0], p.ys[0])
            for (i in 1 until p.xs.size) path.lineTo(p.xs[i], p.ys[i])
            path.close()
            fill.color = p.color
            c.drawPath(path, fill); c.drawPath(path, line)
            if (p.item === Project.selected) c.drawPath(path, sel)
        }
    }

    private fun inside(p: Poly, x: Float, y: Float): Boolean {
        var res = false; var j = p.xs.size - 1
        for (i in p.xs.indices) {
            if ((p.ys[i] > y) != (p.ys[j] > y) &&
                x < (p.xs[j] - p.xs[i]) * (y - p.ys[i]) / (p.ys[j] - p.ys[i]) + p.xs[i]) res = !res
            j = i
        }
        return res
    }

    private fun pick(x: Float, y: Float) {
        var hit: Item? = null
        for (i in drawn.indices.reversed()) if (inside(drawn[i], x, y)) { hit = drawn[i].item; break }
        Project.selected = hit
        onPick?.invoke(); invalidate()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        scaler.onTouchEvent(e)
        if (scaler.isInProgress) { moved = true; return true }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { lx = e.x; ly = e.y; dx0 = e.x; dy0 = e.y; moved = false }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> { moved = true; lx = e.x; ly = e.y }
            MotionEvent.ACTION_MOVE -> if (e.pointerCount == 1) {
                if (abs(e.x - dx0) + abs(e.y - dy0) > 12f) moved = true
                yaw -= (e.x - lx) * 0.008f
                pitch = (pitch + (e.y - ly) * 0.008f).coerceIn(-1.4f, 1.5f)
                lx = e.x; ly = e.y; invalidate()
            }
            MotionEvent.ACTION_UP -> if (!moved) pick(e.x, e.y)
        }
        return true
    }
}
