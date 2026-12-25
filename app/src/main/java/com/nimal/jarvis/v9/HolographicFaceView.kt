package com.nimal.jarvis.v9

import android.content.Context
import android.graphics.*
import android.view.View
import kotlin.math.*

class HolographicFaceView(context: Context) : View(context) {

    private var isSpeaking = false
    private var phase = 0f

    private data class Point3D(val x: Float, val y: Float, val z: Float, val isFeature: Boolean = false)

    private val nodes = mutableListOf<Point3D>()
    private val edges = mutableListOf<Pair<Int, Int>>()

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val nodePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        maskFilter = BlurMaskFilter(14f, BlurMaskFilter.Blur.NORMAL)
    }
    private val mouthPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val bgGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
        buildNeuralFaceMesh()
    }

    fun setSpeaking(speaking: Boolean) {
        isSpeaking = speaking
        invalidate()
    }

    private fun buildNeuralFaceMesh() {
        nodes.clear()
        edges.clear()

        // Horizontal contours defining a realistic 3D human face silhouette
        val rows = 13
        val cols = 11
        val grid = Array(rows) { IntArray(cols) { -1 } }

        for (r in 0 until rows) {
            val ny = (r.toFloat() / (rows - 1)) * 2f - 1f // -1 (forehead) to +1 (chin)

            // Face width tapers at forehead and chin
            val widthFactor = when {
                ny < -0.5f -> 0.72f + (ny + 1f) * 0.45f
                ny < 0.25f -> 0.94f - abs(ny) * 0.08f
                else -> (1f - (ny - 0.25f) / 0.85f).coerceAtLeast(0.28f) * 0.92f
            }

            for (c in 0 until cols) {
                val nx = (c.toFloat() / (cols - 1)) * 2f - 1f // -1 (left) to +1 (right)
                val x = nx * widthFactor * 0.82f
                val y = ny * 1.05f

                // 3D depth (Z): rounded cranium, cheekbones, nose bridge, recessed eye sockets
                var z = cos(nx * (PI.toFloat() / 2.1f)) * 0.65f
                z *= (1f - (ny * ny) * 0.35f)

                // Subtle nose ridge
                if (abs(nx) < 0.22f && ny in -0.25f..0.28f) {
                    val noseProfile = 1f - abs(nx) / 0.22f
                    val noseHeight = if (ny > 0.1f) (0.28f - ny) / 0.18f else (ny + 0.25f) / 0.35f
                    z += noseProfile * noseHeight.coerceAtLeast(0f) * 0.26f
                }

                // Subtle eye socket depression
                val leftEyeDist = hypot(nx + 0.38f, ny + 0.22f)
                val rightEyeDist = hypot(nx - 0.38f, ny + 0.22f)
                if (leftEyeDist < 0.24f || rightEyeDist < 0.24f) {
                    z -= 0.09f
                }

                // Cheekbone lift
                val leftCheek = hypot(nx + 0.48f, ny - 0.05f)
                val rightCheek = hypot(nx - 0.48f, ny - 0.05f)
                if (leftCheek < 0.28f || rightCheek < 0.28f) {
                    z += 0.07f
                }

                val isFeature = (abs(nx) < 0.15f && ny in -0.2f..0.25f) ||
                        leftEyeDist < 0.18f || rightEyeDist < 0.18f ||
                        (abs(nx) < 0.35f && ny in 0.38f..0.52f)

                grid[r][c] = nodes.size
                nodes.add(Point3D(x, y, z, isFeature))
            }
        }

        // Connect neighboring nodes to form triangulated neural mesh
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val curr = grid[r][c]
                if (c + 1 < cols) edges.add(curr to grid[r][c + 1])
                if (r + 1 < rows) edges.add(curr to grid[r + 1][c])
                if (r + 1 < rows && c + 1 < cols && (r + c) % 2 == 0) {
                    edges.add(curr to grid[r + 1][c + 1])
                }
                if (r + 1 < rows && c - 1 >= 0 && (r + c) % 2 == 1) {
                    edges.add(curr to grid[r + 1][c - 1])
                }
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val scale = minOf(width, height) * 0.39f

        phase += if (isSpeaking) 0.11f else 0.035f

        // Subtle ambient holographic aura behind face
        bgGlowPaint.shader = RadialGradient(
            cx, cy, scale * 1.25f,
            intArrayOf(
                Color.argb(if (isSpeaking) 70 else 40, 0, 229, 255),
                Color.argb(15, 0, 119, 255),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, scale * 1.25f, bgGlowPaint)

        // Gentle 3D head rotation (yaw + slight breathing pitch)
        val yaw = sin(phase * 0.45f) * 0.22f
        val pitch = cos(phase * 0.3f) * 0.06f
        val cosY = cos(yaw)
        val sinY = sin(yaw)
        val cosP = cos(pitch)
        val sinP = sin(pitch)

        val projected = Array(nodes.size) { FloatArray(3) } // x, y, depth(0..1)
        for (i in nodes.indices) {
            val p = nodes[i]
            // Rotate around Y axis
            val rx = p.x * cosY + p.z * sinY
            val rz1 = -p.x * sinY + p.z * cosY
            // Rotate around X axis
            val ry = p.y * cosP - rz1 * sinP
            val rz = p.y * sinP + rz1 * cosP

            // Perspective projection
            val persp = 2.6f / (2.6f - rz * 0.65f)
            projected[i][0] = cx + rx * scale * persp
            projected[i][1] = cy + ry * scale * persp
            projected[i][2] = ((rz + 0.8f) / 1.6f).coerceIn(0.15f, 1f)
        }

        // Draw Neural Mesh Connections
        for ((a, b) in edges) {
            val p1 = projected[a]
            val p2 = projected[b]
            val depth = (p1[2] + p2[2]) * 0.5f

            val wave = if (isSpeaking) {
                (sin(phase * 1.8f - (nodes[a].y * 3f)) * 0.5f + 0.5f)
            } else {
                (sin(phase * 0.9f - (nodes[a].y * 2f)) * 0.3f + 0.7f)
            }

            val alpha = ((depth * (if (isSpeaking) 175 else 110)) * wave).toInt().coerceIn(22, 220)
            linePaint.color = if (isSpeaking && wave > 0.72f) {
                Color.argb(alpha, 128, 245, 255)
            } else {
                Color.argb(alpha, 0, 180, 255)
            }
            linePaint.strokeWidth = 0.8f + depth * 1.1f
            canvas.drawLine(p1[0], p1[1], p2[0], p2[1], linePaint)
        }

        // Draw Glowing Neural Nodes
        for (i in nodes.indices) {
            val p = projected[i]
            val depth = p[2]
            val node = nodes[i]
            val r = (if (node.isFeature) 2.2f else 1.4f) + depth * 1.8f
            val alpha = (depth * (if (node.isFeature) 245 else 185)).toInt().coerceIn(35, 255)

            nodePaint.color = if (node.isFeature) {
                Color.argb(alpha, 160, 250, 255)
            } else {
                Color.argb(alpha, 0, 210, 255)
            }
            canvas.drawCircle(p[0], p[1], r, nodePaint)
        }

        // Draw Eyes (3D-projected iris glow)
        drawHoloEye(canvas, cx, cy, scale, -0.34f, -0.20f, 0.45f, cosY, sinY, cosP, sinP)
        drawHoloEye(canvas, cx, cy, scale, 0.34f, -0.20f, 0.45f, cosY, sinY, cosP, sinP)

        // Draw Speaking Mouth Waveform
        val mouthBaseX = cx + (0f * cosY + 0.56f * sinY) * scale
        val mouthBaseY = cy + (0.43f * cosP - 0.56f * sinP) * scale
        val mouthHalfW = scale * 0.25f

        val mouthPath = Path()
        val steps = 20
        for (i in 0..steps) {
            val t = i.toFloat() / steps
            val mx = mouthBaseX - mouthHalfW + t * (mouthHalfW * 2f)
            val env = sin(t * PI.toFloat())
            val amp = if (isSpeaking) {
                (sin(phase * 3.5f + t * 14f) * 0.5f + sin(phase * 2.2f + t * 8f) * 0.5f) * (scale * 0.09f) * env
            } else {
                sin(phase * 0.8f + t * 5f) * (scale * 0.012f) * env
            }
            if (i == 0) mouthPath.moveTo(mx, mouthBaseY + amp)
            else mouthPath.lineTo(mx, mouthBaseY + amp)
        }

        // Outer soft glow for mouth wave
        mouthPaint.color = Color.argb(if (isSpeaking) 140 else 70, 0, 229, 255)
        mouthPaint.strokeWidth = if (isSpeaking) 12f else 6f
        canvas.drawPath(mouthPath, mouthPaint)

        // Sharp glowing core line
        mouthPaint.color = Color.argb(255, 190, 252, 255)
        mouthPaint.strokeWidth = if (isSpeaking) 4f else 2.5f
        canvas.drawPath(mouthPath, mouthPaint)

        postInvalidateDelayed(32)
    }

    private fun drawHoloEye(
        canvas: Canvas, cx: Float, cy: Float, scale: Float,
        ex: Float, ey: Float, ez: Float,
        cosY: Float, sinY: Float, cosP: Float, sinP: Float
    ) {
        val rx = ex * cosY + ez * sinY
        val rz1 = -ex * sinY + ez * cosY
        val ry = ey * cosP - rz1 * sinP
        val rz = ey * sinP + rz1 * cosP
        val persp = 2.6f / (2.6f - rz * 0.65f)
        val px = cx + rx * scale * persp
        val py = cy + ry * scale * persp

        // Outer iris halo
        glowPaint.color = Color.argb(if (isSpeaking) 190 else 130, 0, 229, 255)
        canvas.drawCircle(px, py, scale * 0.075f, glowPaint)

        // Crisp iris ring
        linePaint.color = Color.argb(220, 128, 245, 255)
        linePaint.strokeWidth = 2.2f
        canvas.drawCircle(px, py, scale * 0.055f, linePaint)

        // Bright pupil core
        nodePaint.color = Color.WHITE
        canvas.drawCircle(px, py, scale * 0.022f, nodePaint)
    }
}
