package com.swoft.androidmc.ui

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import com.swoft.androidmc.R
import java.io.File
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

private enum class SkinPart {
    HEAD,
    TORSO,
    RIGHT_ARM,
    LEFT_ARM,
    RIGHT_LEG,
    LEFT_LEG,
    PHONE
}

private data class Vec3(val x: Float, val y: Float, val z: Float)

private class SkinFace(
    val bitmap: Bitmap,
    val corners: Array<Vec3>,
    val normal: Vec3,
    val isOuter: Boolean,
    val part: SkinPart
)

private class SkinModel3D(val faces: List<SkinFace>) {
    fun recycle() {
        faces.forEach { if (!it.bitmap.isRecycled) it.bitmap.recycle() }
    }
}

private data class BoxSpec(
    val x0: Float,
    val y0: Float,
    val z0: Float,
    val x1: Float,
    val y1: Float,
    val z1: Float,
    val u: Int,
    val v: Int,
    val w: Int,
    val h: Int,
    val d: Int,
    val isOuter: Boolean,
    val mirror: Boolean = false
)

private fun hasVisiblePixels(bmp: Bitmap): Boolean {
    val w = bmp.width
    val h = bmp.height
    for (y in 0 until h) {
        for (x in 0 until w) {
            if ((bmp.getPixel(x, y) ushr 24) > 8) return true
        }
    }
    return false
}

private fun extractFace(src: Bitmap, unit: Int, sx: Int, sy: Int, sw: Int, sh: Int, mirror: Boolean): Bitmap {
    val pw = (sw * unit).coerceAtLeast(1)
    val ph = (sh * unit).coerceAtLeast(1)
    val out = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888)
    val c = Canvas(out)
    val paint = Paint().apply {
        isFilterBitmap = false
        isAntiAlias = false
    }
    if (mirror) {
        c.save()
        c.scale(-1f, 1f, pw / 2f, ph / 2f)
    }
    val srcRect = Rect(sx * unit, sy * unit, (sx + sw) * unit, (sy + sh) * unit)
    val dstRect = Rect(0, 0, pw, ph)
    c.drawBitmap(src, srcRect, dstRect, paint)
    if (mirror) {
        c.restore()
    }
    return out
}

private fun appendBoxFaces(out: MutableList<SkinFace>, src: Bitmap, unit: Int, spec: BoxSpec, part: SkinPart) {
    val x0 = spec.x0
    val y0 = spec.y0
    val z0 = spec.z0
    val x1 = spec.x1
    val y1 = spec.y1
    val z1 = spec.z1
    val u = spec.u
    val v = spec.v
    val w = spec.w
    val h = spec.h
    val d = spec.d

    val rawDefs = arrayOf(
        Triple(
            intArrayOf(u + d, v + d, w, h),
            arrayOf(Vec3(x0, y1, z1), Vec3(x1, y1, z1), Vec3(x1, y0, z1), Vec3(x0, y0, z1)),
            Vec3(0f, 0f, 1f)
        ),
        Triple(
            intArrayOf(u + 2 * d + w, v + d, w, h),
            arrayOf(Vec3(x1, y1, z0), Vec3(x0, y1, z0), Vec3(x0, y0, z0), Vec3(x1, y0, z0)),
            Vec3(0f, 0f, -1f)
        ),
        Triple(
            intArrayOf(if (spec.mirror) u + d + w else u, v + d, d, h),
            arrayOf(Vec3(x0, y1, z0), Vec3(x0, y1, z1), Vec3(x0, y0, z1), Vec3(x0, y0, z0)),
            Vec3(-1f, 0f, 0f)
        ),
        Triple(
            intArrayOf(if (spec.mirror) u else u + d + w, v + d, d, h),
            arrayOf(Vec3(x1, y1, z1), Vec3(x1, y1, z0), Vec3(x1, y0, z0), Vec3(x1, y0, z1)),
            Vec3(1f, 0f, 0f)
        ),
        Triple(
            intArrayOf(u + d, v, w, d),
            arrayOf(Vec3(x0, y1, z0), Vec3(x1, y1, z0), Vec3(x1, y1, z1), Vec3(x0, y1, z1)),
            Vec3(0f, 1f, 0f)
        ),
        Triple(
            intArrayOf(u + d + w, v, w, d),
            arrayOf(Vec3(x0, y0, z1), Vec3(x1, y0, z1), Vec3(x1, y0, z0), Vec3(x0, y0, z0)),
            Vec3(0f, -1f, 0f)
        )
    )

    for (def in rawDefs) {
        val uv = def.first
        val bmp = extractFace(src, unit, uv[0], uv[1], uv[2], uv[3], spec.mirror)
        if (spec.isOuter && !hasVisiblePixels(bmp)) {
            bmp.recycle()
            continue
        }
        out.add(SkinFace(bmp, def.second, def.third, spec.isOuter, part))
    }
}

private fun fillRectColor(bmp: Bitmap, x0: Int, y0: Int, w: Int, h: Int, color: Int) {
    for (y in y0 until (y0 + h)) {
        for (x in x0 until (x0 + w)) {
            bmp.setPixel(x, y, color)
        }
    }
}

private fun buildProceduralDefaultSkin(): Bitmap {
    val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
    val skin = 0xFFC59674.toInt()
    val skinDark = 0xFFB08261.toInt()
    val hair = 0xFF3E2A1E.toInt()
    val shirt = 0xFF2D9C9C.toInt()
    val shirtDark = 0xFF227B7B.toInt()
    val pants = 0xFF424A9E.toInt()
    val pantsDark = 0xFF32397D.toInt()
    val shoes = 0xFF555555.toInt()
    val eyeWhite = 0xFFF2F2F2.toInt()
    val eyeIris = 0xFF3F48B8.toInt()

    fillRectColor(bmp, 8, 0, 8, 8, hair)
    fillRectColor(bmp, 16, 0, 8, 8, skinDark)
    fillRectColor(bmp, 0, 8, 8, 8, skin)
    fillRectColor(bmp, 0, 8, 8, 2, hair)
    fillRectColor(bmp, 16, 8, 8, 8, skin)
    fillRectColor(bmp, 16, 8, 8, 2, hair)
    fillRectColor(bmp, 24, 8, 8, 8, hair)
    fillRectColor(bmp, 8, 8, 8, 8, skin)
    fillRectColor(bmp, 8, 8, 8, 2, hair)
    fillRectColor(bmp, 8, 10, 1, 1, hair)
    fillRectColor(bmp, 15, 10, 1, 1, hair)
    fillRectColor(bmp, 9, 12, 1, 1, eyeWhite)
    fillRectColor(bmp, 10, 12, 1, 1, eyeIris)
    fillRectColor(bmp, 13, 12, 1, 1, eyeIris)
    fillRectColor(bmp, 14, 12, 1, 1, eyeWhite)
    fillRectColor(bmp, 11, 13, 2, 1, skinDark)
    fillRectColor(bmp, 10, 14, 4, 1, hair)

    fillRectColor(bmp, 20, 16, 8, 4, shirtDark)
    fillRectColor(bmp, 28, 16, 8, 4, shirtDark)
    fillRectColor(bmp, 16, 20, 24, 12, shirt)
    fillRectColor(bmp, 20, 20, 8, 1, shirtDark)

    fillRectColor(bmp, 44, 16, 4, 4, shirtDark)
    fillRectColor(bmp, 48, 16, 4, 4, skinDark)
    fillRectColor(bmp, 40, 20, 16, 4, shirt)
    fillRectColor(bmp, 40, 24, 16, 8, skin)

    fillRectColor(bmp, 36, 48, 4, 4, shirtDark)
    fillRectColor(bmp, 40, 48, 4, 4, skinDark)
    fillRectColor(bmp, 32, 52, 16, 4, shirt)
    fillRectColor(bmp, 32, 56, 16, 8, skin)

    fillRectColor(bmp, 4, 16, 4, 4, pantsDark)
    fillRectColor(bmp, 8, 16, 4, 4, shoes)
    fillRectColor(bmp, 0, 20, 16, 10, pants)
    fillRectColor(bmp, 0, 30, 16, 2, shoes)

    fillRectColor(bmp, 20, 48, 4, 4, pantsDark)
    fillRectColor(bmp, 24, 48, 4, 4, shoes)
    fillRectColor(bmp, 16, 52, 16, 10, pants)
    fillRectColor(bmp, 16, 62, 16, 2, shoes)

    return bmp
}

private fun buildSkinModel3DFromBitmap(src: Bitmap, slim: Boolean): SkinModel3D {
    val unit = (src.width / 64).coerceAtLeast(1)
    val hasModern = src.height >= src.width
    val armW = if (slim) 3 else 4
    val faces = ArrayList<SkinFace>(48)

    appendBoxFaces(faces, src, unit, BoxSpec(-4f, 24f, -4f, 4f, 32f, 4f, 0, 0, 8, 8, 8, false), SkinPart.HEAD)
    appendBoxFaces(faces, src, unit, BoxSpec(-4.5f, 23.5f, -4.5f, 4.5f, 32.5f, 4.5f, 32, 0, 8, 8, 8, true), SkinPart.HEAD)

    appendBoxFaces(faces, src, unit, BoxSpec(-4f, 12f, -2f, 4f, 24f, 2f, 16, 16, 8, 12, 4, false), SkinPart.TORSO)
    if (hasModern) {
        appendBoxFaces(faces, src, unit, BoxSpec(-4.25f, 11.75f, -2.25f, 4.25f, 24.25f, 2.25f, 16, 32, 8, 12, 4, true), SkinPart.TORSO)
    }

    appendBoxFaces(faces, src, unit, BoxSpec(-4.02f - armW, 12f, -2f, -4.02f, 24f, 2f, 40, 16, armW, 12, 4, false), SkinPart.RIGHT_ARM)
    if (hasModern) {
        appendBoxFaces(faces, src, unit, BoxSpec(-4.27f - armW, 11.75f, -2.25f, -4.02f, 24.25f, 2.25f, 40, 32, armW, 12, 4, true), SkinPart.RIGHT_ARM)
        appendBoxFaces(faces, src, unit, BoxSpec(4.02f, 12f, -2f, 4.02f + armW, 24f, 2f, 32, 48, armW, 12, 4, false), SkinPart.LEFT_ARM)
        appendBoxFaces(faces, src, unit, BoxSpec(4.02f, 11.75f, -2.25f, 4.27f + armW, 24.25f, 2.25f, 48, 48, armW, 12, 4, true), SkinPart.LEFT_ARM)
    } else {
        appendBoxFaces(faces, src, unit, BoxSpec(4.02f, 12f, -2f, 4.02f + armW, 24f, 2f, 40, 16, armW, 12, 4, false, mirror = true), SkinPart.LEFT_ARM)
    }

    appendBoxFaces(faces, src, unit, BoxSpec(-4f, 0f, -2f, -0.02f, 12f, 2f, 0, 16, 4, 12, 4, false), SkinPart.RIGHT_LEG)
    if (hasModern) {
        appendBoxFaces(faces, src, unit, BoxSpec(-4.25f, -0.25f, -2.25f, -0.02f, 12.25f, 2.25f, 0, 32, 4, 12, 4, true), SkinPart.RIGHT_LEG)
        appendBoxFaces(faces, src, unit, BoxSpec(0.02f, 0f, -2f, 4f, 12f, 2f, 16, 48, 4, 12, 4, false), SkinPart.LEFT_LEG)
        appendBoxFaces(faces, src, unit, BoxSpec(0.02f, -0.25f, -2.25f, 4.25f, 12.25f, 2.25f, 0, 48, 4, 12, 4, true), SkinPart.LEFT_LEG)
    } else {
        appendBoxFaces(faces, src, unit, BoxSpec(0.02f, 0f, -2f, 4f, 12f, 2f, 0, 16, 4, 12, 4, false, mirror = true), SkinPart.LEFT_LEG)
    }

    return SkinModel3D(faces)
}

private fun buildSkinModel3D(res: Resources, skinPath: String, slim: Boolean): SkinModel3D {
    val file = skinPath.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.isFile }
    val loaded = if (file != null) {
        val opts = BitmapFactory.Options().apply { inScaled = false }
        BitmapFactory.decodeFile(file.absolutePath, opts)
    } else null
    if (loaded != null && loaded.width >= 64 && loaded.height >= 32) {
        try {
            return buildSkinModel3DFromBitmap(loaded, slim)
        } finally {
            loaded.recycle()
        }
    }
    loaded?.recycle()
    return buildSkinModel3DFromResource(res, R.drawable.setup_mascot_skin, false)
}

private fun buildSkinModel3DFromResource(res: Resources, resId: Int, slim: Boolean): SkinModel3D {
    val opts = BitmapFactory.Options().apply { inScaled = false }
    val loaded = BitmapFactory.decodeResource(res, resId, opts)
    val src = if (loaded != null && loaded.width >= 64 && loaded.height >= 32) {
        loaded
    } else {
        loaded?.recycle()
        buildProceduralDefaultSkin()
    }
    try {
        return buildSkinModel3DFromBitmap(src, slim)
    } finally {
        src.recycle()
    }
}

private class ProjectedFace(
    val face: SkinFace,
    val dstPts: FloatArray,
    val avgZ: Float,
    val shade: Float,
    val partZ: Float = avgZ
)

@Composable
fun Skin3DViewer(
    skinPath: String,
    slim: Boolean,
    skinVersion: Long,
    modifier: Modifier = Modifier
) {
    val resources = LocalContext.current.resources
    val model = remember(skinPath, slim, skinVersion) {
        buildSkinModel3D(resources, skinPath, slim)
    }
    DisposableEffect(model) {
        onDispose { model.recycle() }
    }

    var yawDeg by remember { mutableFloatStateOf(-24f) }
    var pitchDeg by remember { mutableFloatStateOf(12f) }
    var dragging by remember { mutableStateOf(false) }
    var lastInteractMs by remember { mutableLongStateOf(0L) }

    LaunchedEffect(Unit) {
        var prevNanos = withFrameNanos { it }
        while (true) {
            val nowNanos = withFrameNanos { it }
            val dt = ((nowNanos - prevNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
            prevNanos = nowNanos
            val nowMs = System.currentTimeMillis()
            if (!dragging && nowMs - lastInteractMs > 2500L) {
                yawDeg = (yawDeg + dt * 18f)
                if (yawDeg > 180f) yawDeg -= 360f
            }
        }
    }

    val polyMatrix = remember { Matrix() }
    val paint = remember {
        Paint().apply {
            isFilterBitmap = false
            isAntiAlias = false
        }
    }
    val srcPts = remember { FloatArray(8) }
    val lightDir = remember {
        val lx = 0.25f
        val ly = 0.45f
        val lz = 0.86f
        val len = sqrt(lx * lx + ly * ly + lz * lz)
        Vec3(lx / len, ly / len, lz / len)
    }

    Canvas(
        modifier = modifier
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        yawDeg = -24f
                        pitchDeg = 12f
                        lastInteractMs = System.currentTimeMillis()
                    }
                )
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = {
                        dragging = true
                        lastInteractMs = System.currentTimeMillis()
                    },
                    onDragEnd = {
                        dragging = false
                        lastInteractMs = System.currentTimeMillis()
                    },
                    onDragCancel = {
                        dragging = false
                        lastInteractMs = System.currentTimeMillis()
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        yawDeg += dragAmount.x * 0.55f
                        if (yawDeg > 180f) yawDeg -= 360f
                        if (yawDeg < -180f) yawDeg += 360f
                        pitchDeg = (pitchDeg + dragAmount.y * 0.45f).coerceIn(-55f, 55f)
                        lastInteractMs = System.currentTimeMillis()
                    }
                )
            }
    ) {
        val cw = size.width
        val ch = size.height
        if (cw <= 1f || ch <= 1f) return@Canvas

        val cx = cw * 0.5f
        val cy = ch * 0.52f
        val scale = min(cw / 22f, ch / 38f)
        val camDist = 76f

        val yawRad = Math.toRadians(yawDeg.toDouble()).toFloat()
        val pitchRad = Math.toRadians(pitchDeg.toDouble()).toFloat()
        val cosY = cos(yawRad)
        val sinY = sin(yawRad)
        val cosP = cos(pitchRad)
        val sinP = sin(pitchRad)

        val visible = ArrayList<ProjectedFace>(model.faces.size)
        for (face in model.faces) {
            val dst = FloatArray(8)
            var zSum = 0f
            for (i in 0 until 4) {
                val p = face.corners[i]
                val rx = p.x * cosY + p.z * sinY
                val rz0 = -p.x * sinY + p.z * cosY
                val py = p.y - 16f
                val ry = py * cosP - rz0 * sinP
                val rz = py * sinP + rz0 * cosP
                val denom = (camDist - rz).coerceAtLeast(10f)
                val factor = scale * camDist / denom
                dst[i * 2] = cx + rx * factor
                dst[i * 2 + 1] = cy - ry * factor
                zSum += rz
            }
            val ax = dst[2] - dst[0]
            val ay = dst[3] - dst[1]
            val bx = dst[6] - dst[0]
            val by = dst[7] - dst[1]
            val cross = ax * by - ay * bx
            if (cross <= 0.1f) continue

            val n = face.normal
            val nx = n.x * cosY + n.z * sinY
            val nz0 = -n.x * sinY + n.z * cosY
            val ny = n.y * cosP - nz0 * sinP
            val nz = n.y * sinP + nz0 * cosP
            val dot = (nx * lightDir.x + ny * lightDir.y + nz * lightDir.z).coerceIn(0f, 1f)
            val shade = 0.70f + 0.30f * dot
            visible.add(ProjectedFace(face, dst, zSum * 0.25f, shade))
        }

        visible.sortWith(
            compareBy<ProjectedFace> { it.avgZ }.thenBy { if (it.face.isOuter) 1 else 0 }
        )

        drawIntoCanvas { canvas ->
            val nc = canvas.nativeCanvas
            for (pf in visible) {
                val bmp = pf.face.bitmap
                if (bmp.isRecycled) continue
                val bw = bmp.width.toFloat()
                val bh = bmp.height.toFloat()
                srcPts[0] = 0f
                srcPts[1] = 0f
                srcPts[2] = bw
                srcPts[3] = 0f
                srcPts[4] = bw
                srcPts[5] = bh
                srcPts[6] = 0f
                srcPts[7] = bh
                if (!polyMatrix.setPolyToPoly(srcPts, 0, pf.dstPts, 0, 4)) continue
                val s = pf.shade
                paint.colorFilter = if (s < 0.995f) {
                    val cm = ColorMatrix().apply { setScale(s, s, s, 1f) }
                    ColorMatrixColorFilter(cm)
                } else {
                    null
                }
                nc.drawBitmap(bmp, polyMatrix, paint)
            }
        }
    }
}

private fun buildPhoneModel(): SkinModel3D {
    val x0 = -3.95f
    val y0 = -2.18f
    val z0 = -0.35f
    val x1 = 3.95f
    val y1 = 2.18f
    val z1 = 0.35f

    val edgeBmp = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).apply {
        eraseColor(0xFF2B303B.toInt())
    }
    val edgeTop = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).apply {
        eraseColor(0xFF3A404D.toInt())
    }
    val backBmp = Bitmap.createBitmap(16, 10, Bitmap.Config.ARGB_8888).apply {
        eraseColor(0xFF1F232C.toInt())
        fillRectColor(this, 2, 1, 3, 8, 0xFF363C49.toInt())
        fillRectColor(this, 3, 2, 1, 2, 0xFF111318.toInt())
        fillRectColor(this, 3, 5, 1, 2, 0xFF111318.toInt())
        fillRectColor(this, 9, 4, 2, 2, 0xFF3E4552.toInt())
    }
    val screenBmp = Bitmap.createBitmap(16, 10, Bitmap.Config.ARGB_8888).apply {
        eraseColor(0xFF1A1D24.toInt())
        fillRectColor(this, 1, 1, 14, 8, 0xFF282D38.toInt())
        fillRectColor(this, 1, 1, 14, 2, 0xFF135227.toInt())
        fillRectColor(this, 6, 3, 4, 4, 0xFF81D891.toInt())
        fillRectColor(this, 7, 4, 2, 2, 0xFF135227.toInt())
        fillRectColor(this, 2, 7, 5, 1, 0xFFC5B9F5.toInt())
    }

    val faces = listOf(
        SkinFace(
            backBmp,
            arrayOf(Vec3(x0, y1, z1), Vec3(x1, y1, z1), Vec3(x1, y0, z1), Vec3(x0, y0, z1)),
            Vec3(0f, 0f, 1f),
            false,
            SkinPart.PHONE
        ),
        SkinFace(
            screenBmp,
            arrayOf(Vec3(x1, y1, z0), Vec3(x0, y1, z0), Vec3(x0, y0, z0), Vec3(x1, y0, z0)),
            Vec3(0f, 0f, -1f),
            false,
            SkinPart.PHONE
        ),
        SkinFace(
            edgeBmp,
            arrayOf(Vec3(x0, y1, z0), Vec3(x0, y1, z1), Vec3(x0, y0, z1), Vec3(x0, y0, z0)),
            Vec3(-1f, 0f, 0f),
            false,
            SkinPart.PHONE
        ),
        SkinFace(
            edgeBmp.copy(Bitmap.Config.ARGB_8888, false),
            arrayOf(Vec3(x1, y1, z1), Vec3(x1, y1, z0), Vec3(x1, y0, z0), Vec3(x1, y0, z1)),
            Vec3(1f, 0f, 0f),
            false,
            SkinPart.PHONE
        ),
        SkinFace(
            edgeTop,
            arrayOf(Vec3(x0, y1, z0), Vec3(x1, y1, z0), Vec3(x1, y1, z1), Vec3(x0, y1, z1)),
            Vec3(0f, 1f, 0f),
            false,
            SkinPart.PHONE
        ),
        SkinFace(
            edgeTop.copy(Bitmap.Config.ARGB_8888, false),
            arrayOf(Vec3(x0, y0, z1), Vec3(x1, y0, z1), Vec3(x1, y0, z0), Vec3(x0, y0, z0)),
            Vec3(0f, -1f, 0f),
            false,
            SkinPart.PHONE
        )
    )
    return SkinModel3D(faces)
}

private enum class PreviewPhoneVariant {
    CLASSIC,
    PIXEL_6,
    PIXEL_6_PRO,
    PIXEL_6A,
    PIXEL_7,
    PIXEL_7_PRO,
    PIXEL_7A,
    PIXEL_8,
    PIXEL_8_PRO,
    PIXEL_8A,
    PIXEL_9,
    PIXEL_9_PRO,
    PIXEL_9A,
    PIXEL_10,
    PIXEL_10_PRO,
    PIXEL_10A,
    PIXEL_11,
    PIXEL_11_PRO,
    FOLD_CLASSIC,
    FOLD_PRO,
    FOLD_10_PRO,
    FOLD_11_PRO,
    TABLET
}

private fun isFoldVariant(variant: PreviewPhoneVariant): Boolean {
    return variant == PreviewPhoneVariant.FOLD_CLASSIC ||
        variant == PreviewPhoneVariant.FOLD_PRO ||
        variant == PreviewPhoneVariant.FOLD_10_PRO ||
        variant == PreviewPhoneVariant.FOLD_11_PRO
}

private fun isPolishedRailVariant(variant: PreviewPhoneVariant): Boolean {
    return variant == PreviewPhoneVariant.PIXEL_6_PRO ||
        variant == PreviewPhoneVariant.PIXEL_7_PRO ||
        variant == PreviewPhoneVariant.PIXEL_8_PRO ||
        variant == PreviewPhoneVariant.PIXEL_9_PRO ||
        variant == PreviewPhoneVariant.PIXEL_10_PRO ||
        variant == PreviewPhoneVariant.PIXEL_11_PRO
}

private data class PreviewPhoneSpec(
    val variant: PreviewPhoneVariant,
    val width: Float,
    val height: Float,
    val depth: Float,
    val texW: Int,
    val texH: Int,
    val railPx: Int,
    val scaleW: Float,
    val scaleH: Float,
    val shadowBaseRx: Float,
    val shadowSpanRx: Float,
    val shadowOffsetY: Float,
    val hasGlow: Boolean = false,
    val glowCenterX: Float = 0f,
    val glowCenterY: Float = 0f,
    val glowLeds: Array<IntArray> = emptyArray(),
    val glowHaloMul: Float = 1.35f
)

private fun resolvePreviewPhoneVariant(deviceModel: String): PreviewPhoneVariant {
    val m = deviceModel.lowercase()
    return when {
        m.contains("tablet") -> PreviewPhoneVariant.TABLET
        m.contains("pixel 11 pro") && m.contains("fold") -> PreviewPhoneVariant.FOLD_11_PRO
        m.contains("pixel 10 pro") && m.contains("fold") -> PreviewPhoneVariant.FOLD_10_PRO
        m.contains("fold") && m.contains("pro") -> PreviewPhoneVariant.FOLD_PRO
        m.contains("fold") -> PreviewPhoneVariant.FOLD_CLASSIC
        m.contains("pixel 11 pro") -> PreviewPhoneVariant.PIXEL_11_PRO
        m.contains("pixel 11") -> PreviewPhoneVariant.PIXEL_11
        m.contains("pixel 10 pro") -> PreviewPhoneVariant.PIXEL_10_PRO
        m.contains("pixel 10a") -> PreviewPhoneVariant.PIXEL_10A
        m.contains("pixel 10") -> PreviewPhoneVariant.PIXEL_10
        m.contains("pixel 9 pro") -> PreviewPhoneVariant.PIXEL_9_PRO
        m.contains("pixel 9a") -> PreviewPhoneVariant.PIXEL_9A
        m.contains("pixel 9") -> PreviewPhoneVariant.PIXEL_9
        m.contains("pixel 8 pro") -> PreviewPhoneVariant.PIXEL_8_PRO
        m.contains("pixel 8a") -> PreviewPhoneVariant.PIXEL_8A
        m.contains("pixel 8") -> PreviewPhoneVariant.PIXEL_8
        m.contains("pixel 7 pro") -> PreviewPhoneVariant.PIXEL_7_PRO
        m.contains("pixel 7a") -> PreviewPhoneVariant.PIXEL_7A
        m.contains("pixel 7") -> PreviewPhoneVariant.PIXEL_7
        m.contains("pixel 6 pro") -> PreviewPhoneVariant.PIXEL_6_PRO
        m.contains("pixel 6a") -> PreviewPhoneVariant.PIXEL_6A
        m.contains("pixel 6") -> PreviewPhoneVariant.PIXEL_6
        else -> PreviewPhoneVariant.CLASSIC
    }
}

private val PHONE_GLOW_LEDS = arrayOf(
    intArrayOf(15, 6),
    intArrayOf(16, 7),
    intArrayOf(17, 8),
    intArrayOf(16, 9),
    intArrayOf(15, 10),
    intArrayOf(14, 9),
    intArrayOf(13, 8),
    intArrayOf(14, 7)
)

private val FOLD_GLOW_LEDS = arrayOf(
    intArrayOf(20, 5),
    intArrayOf(19, 6),
    intArrayOf(18, 7),
    intArrayOf(19, 8),
    intArrayOf(20, 9),
    intArrayOf(21, 8),
    intArrayOf(22, 7),
    intArrayOf(21, 6)
)

private fun previewSpecFor(variant: PreviewPhoneVariant): PreviewPhoneSpec {
    return when (variant) {
        PreviewPhoneVariant.CLASSIC,
        PreviewPhoneVariant.PIXEL_11 -> PreviewPhoneSpec(
            variant = variant,
            width = 4.20f,
            height = 9.00f,
            depth = 0.60f,
            texW = 21,
            texH = 45,
            railPx = 3,
            scaleW = 5.4f,
            scaleH = 10.6f,
            shadowBaseRx = 1.2f,
            shadowSpanRx = 1.1f,
            shadowOffsetY = 4.95f
        )
        PreviewPhoneVariant.PIXEL_11_PRO -> PreviewPhoneSpec(
            variant = variant,
            width = 4.20f,
            height = 9.00f,
            depth = 0.60f,
            texW = 21,
            texH = 45,
            railPx = 3,
            scaleW = 5.4f,
            scaleH = 10.6f,
            shadowBaseRx = 1.2f,
            shadowSpanRx = 1.1f,
            shadowOffsetY = 4.95f,
            hasGlow = true,
            glowCenterX = 15.5f,
            glowCenterY = 8.5f,
            glowLeds = PHONE_GLOW_LEDS,
            glowHaloMul = 1.35f
        )
        PreviewPhoneVariant.FOLD_CLASSIC,
        PreviewPhoneVariant.FOLD_PRO,
        PreviewPhoneVariant.FOLD_10_PRO -> PreviewPhoneSpec(
            variant = variant,
            width = 6.20f,
            height = 6.60f,
            depth = 0.42f,
            texW = 31,
            texH = 33,
            railPx = 2,
            scaleW = 7.9f,
            scaleH = 9.0f,
            shadowBaseRx = 1.4f,
            shadowSpanRx = 1.9f,
            shadowOffsetY = 3.78f
        )
        PreviewPhoneVariant.FOLD_11_PRO -> PreviewPhoneSpec(
            variant = variant,
            width = 6.20f,
            height = 6.60f,
            depth = 0.42f,
            texW = 31,
            texH = 33,
            railPx = 2,
            scaleW = 7.9f,
            scaleH = 9.0f,
            shadowBaseRx = 1.4f,
            shadowSpanRx = 1.9f,
            shadowOffsetY = 3.78f,
            hasGlow = true,
            glowCenterX = 20.5f,
            glowCenterY = 7.5f,
            glowLeds = FOLD_GLOW_LEDS,
            glowHaloMul = 1.45f
        )
        PreviewPhoneVariant.TABLET -> PreviewPhoneSpec(
            variant = variant,
            width = 8.40f,
            height = 5.40f,
            depth = 0.44f,
            texW = 42,
            texH = 27,
            railPx = 2,
            scaleW = 10.2f,
            scaleH = 8.0f,
            shadowBaseRx = 1.6f,
            shadowSpanRx = 2.7f,
            shadowOffsetY = 3.18f
        )
        else -> PreviewPhoneSpec(
            variant = variant,
            width = 4.20f,
            height = 9.00f,
            depth = 0.60f,
            texW = 21,
            texH = 45,
            railPx = 3,
            scaleW = 5.4f,
            scaleH = 10.6f,
            shadowBaseRx = 1.2f,
            shadowSpanRx = 1.1f,
            shadowOffsetY = 4.95f
        )
    }
}

private val PIXEL_GLOW_COLORS = intArrayOf(
    0xFF4285F4.toInt(),
    0xFF66B2FF.toInt(),
    0xFF9B72CB.toInt(),
    0xFFD96570.toInt(),
    0xFFF4B400.toInt(),
    0xFF5BB974.toInt()
)

private fun lerpArgb(c0: Int, c1: Int, t: Float): Int {
    val f = t.coerceIn(0f, 1f)
    val a0 = (c0 ushr 24) and 0xFF
    val r0 = (c0 ushr 16) and 0xFF
    val g0 = (c0 ushr 8) and 0xFF
    val b0 = c0 and 0xFF
    val a1 = (c1 ushr 24) and 0xFF
    val r1 = (c1 ushr 16) and 0xFF
    val g1 = (c1 ushr 8) and 0xFF
    val b1 = c1 and 0xFF
    return ((a0 + ((a1 - a0) * f).toInt()) shl 24) or
        ((r0 + ((r1 - r0) * f).toInt()) shl 16) or
        ((g0 + ((g1 - g0) * f).toInt()) shl 8) or
        (b0 + ((b1 - b0) * f).toInt())
}

private fun samplePixelGlowColor(phase: Float): Int {
    val n = PIXEL_GLOW_COLORS.size
    val p = ((phase % 1f) + 1f) % 1f
    val scaled = p * n
    val idx = scaled.toInt() % n
    val next = (idx + 1) % n
    return lerpArgb(PIXEL_GLOW_COLORS[idx], PIXEL_GLOW_COLORS[next], scaled - scaled.toInt())
}

private fun buildPreviewFrontBitmap(spec: PreviewPhoneSpec): Bitmap {
    val w = spec.texW
    val h = spec.texH
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    bmp.eraseColor(0xFF2B303B.toInt())
    fillRectColor(bmp, 0, 0, w, 1, 0xFF3E4554.toInt())
    fillRectColor(bmp, 0, 0, 1, h, 0xFF363C49.toInt())

    when (spec.variant) {
        PreviewPhoneVariant.TABLET -> {
            fillRectColor(bmp, 1, 1, w - 2, h - 2, 0xFF0C0E13.toInt())
            fillRectColor(bmp, 3, 3, w - 6, h - 6, 0xFF141820.toInt())
            bmp.setPixel(w / 2, 1, 0xFF232A38.toInt())
            bmp.setPixel(w / 2, 2, 0xFF080A0E.toInt())
        }
        PreviewPhoneVariant.FOLD_CLASSIC,
        PreviewPhoneVariant.FOLD_PRO,
        PreviewPhoneVariant.FOLD_10_PRO,
        PreviewPhoneVariant.FOLD_11_PRO -> {
            fillRectColor(bmp, 1, 1, w - 2, h - 2, 0xFF0C0E13.toInt())
            fillRectColor(bmp, 2, 2, w - 4, h - 4, 0xFF141820.toInt())
            fillRectColor(bmp, w / 2, 2, 1, h - 4, 0xFF191E28.toInt())
            bmp.setPixel(w / 2, 0, 0xFF4B5364.toInt())
            bmp.setPixel(w / 2, 1, 0xFF2E3440.toInt())
            bmp.setPixel(w / 2, h - 2, 0xFF2E3440.toInt())
            bmp.setPixel(w / 2, h - 1, 0xFF4B5364.toInt())
            bmp.setPixel(w - 4, 3, 0xFF080A0E.toInt())
        }
        else -> {
            fillRectColor(bmp, 1, 1, w - 2, h - 2, 0xFF0D0F14.toInt())
            fillRectColor(bmp, 2, 2, w - 4, h - 4, 0xFF141820.toInt())
            bmp.setPixel(w / 2, 3, 0xFF080A0E.toInt())
        }
    }
    return bmp
}

private fun buildPreviewBackBitmap(spec: PreviewPhoneSpec): Bitmap {
    val w = spec.texW
    val h = spec.texH
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    bmp.eraseColor(0xFF1F232C.toInt())
    fillRectColor(bmp, 0, 0, w, 1, 0xFF3A404D.toInt())
    fillRectColor(bmp, 0, h - 1, w, 1, 0xFF181B22.toInt())
    fillRectColor(bmp, 0, 0, 1, h, 0xFF2E3440.toInt())
    fillRectColor(bmp, w - 1, 0, 1, h, 0xFF262B36.toInt())

    when (spec.variant) {
        PreviewPhoneVariant.CLASSIC -> {
            fillRectColor(bmp, 9, 22, 3, 3, 0xFF2D3340.toInt())
            bmp.setPixel(10, 23, 0xFF1F232C.toInt())
            fillRectColor(bmp, 2, 5, 17, 7, 0xFF3B414F.toInt())
            fillRectColor(bmp, 3, 6, 15, 5, 0xFF111318.toInt())
            fillRectColor(bmp, 4, 7, 3, 3, 0xFF06070A.toInt())
            bmp.setPixel(5, 7, 0xFF3B5178.toInt())
            fillRectColor(bmp, 8, 7, 3, 3, 0xFF06070A.toInt())
            bmp.setPixel(9, 7, 0xFF3B5178.toInt())
            fillRectColor(bmp, 12, 7, 2, 3, 0xFF06070A.toInt())
            bmp.setPixel(12, 7, 0xFF3B5178.toInt())
            bmp.setPixel(16, 7, 0xFFE6DFCC.toInt())
            bmp.setPixel(16, 9, 0xFF232833.toInt())
        }
        PreviewPhoneVariant.PIXEL_6 -> {
            fillRectColor(bmp, 1, 1, w - 2, 5, 0xFF3A4250.toInt())
            fillRectColor(bmp, 1, 12, w - 2, h - 13, 0xFF1B1F27.toInt())
            fillRectColor(bmp, 9, 23, 3, 3, 0xFF2B313D.toInt())
            bmp.setPixel(10, 24, 0xFF1B1F27.toInt())
            fillRectColor(bmp, 0, 6, w, 6, 0xFF3E4553.toInt())
            fillRectColor(bmp, 0, 7, w, 4, 0xFF0A0C10.toInt())
            fillRectColor(bmp, 4, 8, 2, 2, 0xFF040507.toInt())
            bmp.setPixel(4, 8, 0xFF425A86.toInt())
            fillRectColor(bmp, 8, 8, 2, 2, 0xFF040507.toInt())
            bmp.setPixel(8, 8, 0xFF425A86.toInt())
            bmp.setPixel(14, 9, 0xFF242934.toInt())
            bmp.setPixel(16, 8, 0xFFEAE2CE.toInt())
        }
        PreviewPhoneVariant.PIXEL_6_PRO -> {
            fillRectColor(bmp, 1, 1, w - 2, 4, 0xFF4B5465.toInt())
            fillRectColor(bmp, 1, 13, w - 2, h - 14, 0xFF1D212A.toInt())
            fillRectColor(bmp, 9, 23, 3, 3, 0xFF2E3542.toInt())
            bmp.setPixel(10, 24, 0xFF1D212A.toInt())
            fillRectColor(bmp, 0, 5, w, 8, 0xFF8F98A8.toInt())
            fillRectColor(bmp, 0, 6, w, 6, 0xFF090B0F.toInt())
            fillRectColor(bmp, 3, 7, 2, 3, 0xFF030406.toInt())
            bmp.setPixel(3, 7, 0xFF48669A.toInt())
            fillRectColor(bmp, 7, 8, 2, 2, 0xFF030406.toInt())
            bmp.setPixel(7, 8, 0xFF48669A.toInt())
            fillRectColor(bmp, 11, 7, 3, 3, 0xFF030406.toInt())
            bmp.setPixel(11, 7, 0xFF48669A.toInt())
            bmp.setPixel(12, 8, 0xFF1A2233.toInt())
            bmp.setPixel(17, 7, 0xFFEAE2CE.toInt())
            bmp.setPixel(17, 10, 0xFF232833.toInt())
        }
        PreviewPhoneVariant.PIXEL_6A -> {
            fillRectColor(bmp, 1, 1, w - 2, h - 2, 0xFF242933.toInt())
            fillRectColor(bmp, 9, 22, 3, 3, 0xFF333946.toInt())
            bmp.setPixel(10, 23, 0xFF242933.toInt())
            fillRectColor(bmp, 0, 6, w, 5, 0xFF393F4C.toInt())
            fillRectColor(bmp, 0, 7, w, 3, 0xFF0B0D12.toInt())
            fillRectColor(bmp, 4, 7, 2, 2, 0xFF040507.toInt())
            bmp.setPixel(4, 7, 0xFF425A86.toInt())
            fillRectColor(bmp, 8, 7, 2, 2, 0xFF040507.toInt())
            bmp.setPixel(8, 7, 0xFF425A86.toInt())
            bmp.setPixel(16, 8, 0xFFEAE2CE.toInt())
        }
        PreviewPhoneVariant.PIXEL_7 -> {
            fillRectColor(bmp, 9, 22, 3, 3, 0xFF2D3340.toInt())
            bmp.setPixel(10, 23, 0xFF1F232C.toInt())
            fillRectColor(bmp, 0, 6, w, 6, 0xFF7B8392.toInt())
            fillRectColor(bmp, 0, 6, w, 1, 0xFF969EAD.toInt())
            fillRectColor(bmp, 0, 11, w, 1, 0xFF5E6573.toInt())
            fillRectColor(bmp, 2, 7, 10, 4, 0xFF0B0D12.toInt())
            bmp.setPixel(2, 7, 0xFF7B8392.toInt())
            bmp.setPixel(11, 7, 0xFF7B8392.toInt())
            bmp.setPixel(2, 10, 0xFF7B8392.toInt())
            bmp.setPixel(11, 10, 0xFF7B8392.toInt())
            fillRectColor(bmp, 3, 8, 3, 2, 0xFF040507.toInt())
            bmp.setPixel(4, 8, 0xFF425A86.toInt())
            fillRectColor(bmp, 8, 8, 3, 2, 0xFF040507.toInt())
            bmp.setPixel(9, 8, 0xFF425A86.toInt())
            bmp.setPixel(16, 8, 0xFFEAE2CE.toInt())
            bmp.setPixel(14, 9, 0xFF2C313B.toInt())
        }
        PreviewPhoneVariant.PIXEL_7_PRO -> {
            fillRectColor(bmp, 9, 22, 3, 3, 0xFF2D3340.toInt())
            bmp.setPixel(10, 23, 0xFF1F232C.toInt())
            fillRectColor(bmp, 0, 6, w, 7, 0xFFA3ACB9.toInt())
            fillRectColor(bmp, 0, 6, w, 1, 0xFFC1C9D6.toInt())
            fillRectColor(bmp, 0, 12, w, 1, 0xFF7A8291.toInt())
            fillRectColor(bmp, 2, 7, 8, 5, 0xFF0B0D12.toInt())
            bmp.setPixel(2, 7, 0xFFA3ACB9.toInt())
            bmp.setPixel(9, 7, 0xFFA3ACB9.toInt())
            bmp.setPixel(2, 11, 0xFFA3ACB9.toInt())
            bmp.setPixel(9, 11, 0xFFA3ACB9.toInt())
            fillRectColor(bmp, 3, 8, 2, 3, 0xFF040507.toInt())
            bmp.setPixel(3, 8, 0xFF48669A.toInt())
            fillRectColor(bmp, 6, 8, 2, 3, 0xFF040507.toInt())
            bmp.setPixel(6, 8, 0xFF48669A.toInt())
            fillRectColor(bmp, 11, 7, 4, 5, 0xFF0B0D12.toInt())
            bmp.setPixel(11, 7, 0xFFA3ACB9.toInt())
            bmp.setPixel(14, 7, 0xFFA3ACB9.toInt())
            bmp.setPixel(11, 11, 0xFFA3ACB9.toInt())
            bmp.setPixel(14, 11, 0xFFA3ACB9.toInt())
            fillRectColor(bmp, 12, 8, 2, 3, 0xFF040507.toInt())
            bmp.setPixel(12, 8, 0xFF48669A.toInt())
            bmp.setPixel(17, 9, 0xFFEAE2CE.toInt())
            bmp.setPixel(17, 7, 0xFF14171F.toInt())
        }
        PreviewPhoneVariant.PIXEL_7A -> {
            fillRectColor(bmp, 1, 1, w - 2, h - 2, 0xFF222630.toInt())
            fillRectColor(bmp, 9, 22, 3, 3, 0xFF313745.toInt())
            bmp.setPixel(10, 23, 0xFF222630.toInt())
            fillRectColor(bmp, 0, 7, w, 5, 0xFF6D7584.toInt())
            fillRectColor(bmp, 0, 7, 1, 5, 0xFF4D5361.toInt())
            fillRectColor(bmp, 20, 7, 1, 5, 0xFF4D5361.toInt())
            fillRectColor(bmp, 3, 8, 9, 3, 0xFF0B0D12.toInt())
            fillRectColor(bmp, 4, 8, 2, 3, 0xFF040507.toInt())
            bmp.setPixel(4, 8, 0xFF425A86.toInt())
            fillRectColor(bmp, 8, 8, 2, 3, 0xFF040507.toInt())
            bmp.setPixel(8, 8, 0xFF425A86.toInt())
            bmp.setPixel(16, 9, 0xFFEAE2CE.toInt())
        }
        PreviewPhoneVariant.PIXEL_8 -> {
            fillRectColor(bmp, 9, 22, 3, 3, 0xFF2D3340.toInt())
            bmp.setPixel(10, 23, 0xFF1F232C.toInt())
            fillRectColor(bmp, 0, 6, w, 6, 0xFF767E8D.toInt())
            fillRectColor(bmp, 0, 6, w, 1, 0xFF8E97A8.toInt())
            fillRectColor(bmp, 0, 11, w, 1, 0xFF5B6270.toInt())
            fillRectColor(bmp, 3, 7, 4, 4, 0xFF0B0D12.toInt())
            bmp.setPixel(3, 7, 0xFF767E8D.toInt())
            bmp.setPixel(6, 7, 0xFF767E8D.toInt())
            bmp.setPixel(3, 10, 0xFF767E8D.toInt())
            bmp.setPixel(6, 10, 0xFF767E8D.toInt())
            fillRectColor(bmp, 4, 8, 2, 2, 0xFF040507.toInt())
            bmp.setPixel(4, 8, 0xFF45608E.toInt())
            fillRectColor(bmp, 8, 7, 4, 4, 0xFF0B0D12.toInt())
            bmp.setPixel(8, 7, 0xFF767E8D.toInt())
            bmp.setPixel(11, 7, 0xFF767E8D.toInt())
            bmp.setPixel(8, 10, 0xFF767E8D.toInt())
            bmp.setPixel(11, 10, 0xFF767E8D.toInt())
            fillRectColor(bmp, 9, 8, 2, 2, 0xFF040507.toInt())
            bmp.setPixel(9, 8, 0xFF45608E.toInt())
            bmp.setPixel(16, 8, 0xFFEAE2CE.toInt())
            bmp.setPixel(18, 9, 0xFF1A1E28.toInt())
        }
        PreviewPhoneVariant.PIXEL_8_PRO -> {
            fillRectColor(bmp, 9, 22, 3, 3, 0xFF2D3340.toInt())
            bmp.setPixel(10, 23, 0xFF1F232C.toInt())
            fillRectColor(bmp, 0, 5, w, 7, 0xFFA4ADB9.toInt())
            fillRectColor(bmp, 0, 5, w, 1, 0xFFC2CAD6.toInt())
            fillRectColor(bmp, 0, 11, w, 1, 0xFF7B8392.toInt())
            fillRectColor(bmp, 2, 6, 12, 5, 0xFF0A0C10.toInt())
            bmp.setPixel(2, 6, 0xFFA4ADB9.toInt())
            bmp.setPixel(13, 6, 0xFFA4ADB9.toInt())
            bmp.setPixel(2, 10, 0xFFA4ADB9.toInt())
            bmp.setPixel(13, 10, 0xFFA4ADB9.toInt())
            fillRectColor(bmp, 3, 7, 2, 3, 0xFF040507.toInt())
            bmp.setPixel(3, 7, 0xFF48669A.toInt())
            fillRectColor(bmp, 7, 7, 2, 3, 0xFF040507.toInt())
            bmp.setPixel(7, 7, 0xFF48669A.toInt())
            fillRectColor(bmp, 11, 7, 2, 3, 0xFF040507.toInt())
            bmp.setPixel(11, 7, 0xFF48669A.toInt())
            bmp.setPixel(16, 7, 0xFFEAE2CE.toInt())
            bmp.setPixel(16, 9, 0xFF2E3440.toInt())
        }
        PreviewPhoneVariant.PIXEL_8A -> {
            fillRectColor(bmp, 1, 1, w - 2, h - 2, 0xFF232731.toInt())
            bmp.setPixel(0, 0, 0xFF1A1E26.toInt())
            bmp.setPixel(w - 1, 0, 0xFF1A1E26.toInt())
            bmp.setPixel(0, h - 1, 0xFF1A1E26.toInt())
            bmp.setPixel(w - 1, h - 1, 0xFF1A1E26.toInt())
            fillRectColor(bmp, 9, 22, 3, 3, 0xFF323846.toInt())
            bmp.setPixel(10, 23, 0xFF232731.toInt())
            fillRectColor(bmp, 0, 6, w, 6, 0xFF646B7A.toInt())
            fillRectColor(bmp, 3, 7, 4, 4, 0xFF0B0D12.toInt())
            bmp.setPixel(3, 7, 0xFF646B7A.toInt())
            bmp.setPixel(6, 7, 0xFF646B7A.toInt())
            bmp.setPixel(3, 10, 0xFF646B7A.toInt())
            bmp.setPixel(6, 10, 0xFF646B7A.toInt())
            fillRectColor(bmp, 4, 8, 2, 2, 0xFF040507.toInt())
            bmp.setPixel(4, 8, 0xFF45608E.toInt())
            fillRectColor(bmp, 8, 7, 4, 4, 0xFF0B0D12.toInt())
            bmp.setPixel(8, 7, 0xFF646B7A.toInt())
            bmp.setPixel(11, 7, 0xFF646B7A.toInt())
            bmp.setPixel(8, 10, 0xFF646B7A.toInt())
            bmp.setPixel(11, 10, 0xFF646B7A.toInt())
            fillRectColor(bmp, 9, 8, 2, 2, 0xFF040507.toInt())
            bmp.setPixel(9, 8, 0xFF45608E.toInt())
            bmp.setPixel(16, 8, 0xFFEAE2CE.toInt())
        }
        PreviewPhoneVariant.PIXEL_9 -> {
            fillRectColor(bmp, 9, 22, 3, 3, 0xFF2D3340.toInt())
            bmp.setPixel(10, 23, 0xFF1F232C.toInt())
            fillRectColor(bmp, 2, 5, 17, 7, 0xFF808899.toInt())
            fillRectColor(bmp, 3, 5, 15, 1, 0xFF9AA2B3.toInt())
            bmp.setPixel(2, 5, 0xFF1F232C.toInt())
            bmp.setPixel(18, 5, 0xFF1F232C.toInt())
            bmp.setPixel(2, 11, 0xFF1F232C.toInt())
            bmp.setPixel(18, 11, 0xFF1F232C.toInt())
            fillRectColor(bmp, 3, 6, 11, 5, 0xFF0A0C10.toInt())
            bmp.setPixel(3, 6, 0xFF808899.toInt())
            bmp.setPixel(13, 6, 0xFF808899.toInt())
            bmp.setPixel(3, 10, 0xFF808899.toInt())
            bmp.setPixel(13, 10, 0xFF808899.toInt())
            fillRectColor(bmp, 5, 7, 2, 3, 0xFF040507.toInt())
            bmp.setPixel(5, 7, 0xFF45608E.toInt())
            fillRectColor(bmp, 10, 7, 2, 3, 0xFF040507.toInt())
            bmp.setPixel(10, 7, 0xFF45608E.toInt())
            bmp.setPixel(16, 8, 0xFFEAE2CE.toInt())
        }
        PreviewPhoneVariant.PIXEL_9_PRO -> {
            fillRectColor(bmp, 9, 22, 3, 3, 0xFF2D3340.toInt())
            bmp.setPixel(10, 23, 0xFF1F232C.toInt())
            fillRectColor(bmp, 1, 5, 19, 7, 0xFFA9B2C2.toInt())
            fillRectColor(bmp, 2, 5, 17, 1, 0xFFC9D1DE.toInt())
            bmp.setPixel(1, 5, 0xFF1F232C.toInt())
            bmp.setPixel(19, 5, 0xFF1F232C.toInt())
            bmp.setPixel(1, 11, 0xFF1F232C.toInt())
            bmp.setPixel(19, 11, 0xFF1F232C.toInt())
            fillRectColor(bmp, 2, 6, 13, 5, 0xFF090B0F.toInt())
            bmp.setPixel(2, 6, 0xFFA9B2C2.toInt())
            bmp.setPixel(14, 6, 0xFFA9B2C2.toInt())
            bmp.setPixel(2, 10, 0xFFA9B2C2.toInt())
            bmp.setPixel(14, 10, 0xFFA9B2C2.toInt())
            fillRectColor(bmp, 3, 7, 2, 3, 0xFF030406.toInt())
            bmp.setPixel(3, 7, 0xFF48669A.toInt())
            fillRectColor(bmp, 7, 7, 2, 3, 0xFF030406.toInt())
            bmp.setPixel(7, 7, 0xFF48669A.toInt())
            fillRectColor(bmp, 11, 7, 2, 3, 0xFF030406.toInt())
            bmp.setPixel(11, 7, 0xFF48669A.toInt())
            bmp.setPixel(16, 7, 0xFFEAE2CE.toInt())
            bmp.setPixel(16, 9, 0xFF2E3440.toInt())
        }
        PreviewPhoneVariant.PIXEL_9A -> {
            fillRectColor(bmp, 1, 1, w - 2, h - 2, 0xFF242832.toInt())
            fillRectColor(bmp, 9, 22, 3, 3, 0xFF323846.toInt())
            bmp.setPixel(10, 23, 0xFF242832.toInt())
            fillRectColor(bmp, 2, 3, 8, 4, 0xFF464D5B.toInt())
            bmp.setPixel(2, 3, 0xFF242832.toInt())
            bmp.setPixel(9, 3, 0xFF242832.toInt())
            bmp.setPixel(2, 6, 0xFF242832.toInt())
            bmp.setPixel(9, 6, 0xFF242832.toInt())
            fillRectColor(bmp, 3, 4, 6, 2, 0xFF0B0D12.toInt())
            fillRectColor(bmp, 4, 4, 1, 2, 0xFF040507.toInt())
            bmp.setPixel(4, 4, 0xFF45608E.toInt())
            fillRectColor(bmp, 7, 4, 1, 2, 0xFF040507.toInt())
            bmp.setPixel(7, 4, 0xFF45608E.toInt())
            bmp.setPixel(11, 5, 0xFFEAE2CE.toInt())
        }
        PreviewPhoneVariant.PIXEL_10 -> {
            fillRectColor(bmp, 1, 1, w - 2, h - 2, 0xFF1F242E.toInt())
            fillRectColor(bmp, 9, 22, 3, 3, 0xFF303746.toInt())
            bmp.setPixel(10, 23, 0xFF1F242E.toInt())
            fillRectColor(bmp, 1, 5, 19, 7, 0xFF7D8798.toInt())
            fillRectColor(bmp, 2, 5, 17, 1, 0xFF9AA4B5.toInt())
            bmp.setPixel(1, 5, 0xFF1F242E.toInt())
            bmp.setPixel(19, 5, 0xFF1F242E.toInt())
            bmp.setPixel(1, 11, 0xFF1F242E.toInt())
            bmp.setPixel(19, 11, 0xFF1F242E.toInt())
            fillRectColor(bmp, 2, 6, 13, 5, 0xFF0A0C10.toInt())
            bmp.setPixel(2, 6, 0xFF7D8798.toInt())
            bmp.setPixel(14, 6, 0xFF7D8798.toInt())
            bmp.setPixel(2, 10, 0xFF7D8798.toInt())
            bmp.setPixel(14, 10, 0xFF7D8798.toInt())
            fillRectColor(bmp, 3, 7, 2, 3, 0xFF040507.toInt())
            bmp.setPixel(3, 7, 0xFF45608E.toInt())
            fillRectColor(bmp, 7, 7, 2, 3, 0xFF040507.toInt())
            bmp.setPixel(7, 7, 0xFF45608E.toInt())
            fillRectColor(bmp, 11, 7, 2, 3, 0xFF040507.toInt())
            bmp.setPixel(11, 7, 0xFF45608E.toInt())
            bmp.setPixel(16, 8, 0xFFEAE2CE.toInt())
        }
        PreviewPhoneVariant.PIXEL_10_PRO -> {
            fillRectColor(bmp, 1, 1, w - 2, h - 2, 0xFF212630.toInt())
            fillRectColor(bmp, 9, 22, 3, 3, 0xFF333B4A.toInt())
            bmp.setPixel(10, 23, 0xFF212630.toInt())
            fillRectColor(bmp, 1, 5, 19, 7, 0xFFAEB8C8.toInt())
            fillRectColor(bmp, 2, 5, 17, 1, 0xFFCFD7E4.toInt())
            bmp.setPixel(1, 5, 0xFF212630.toInt())
            bmp.setPixel(19, 5, 0xFF212630.toInt())
            bmp.setPixel(1, 11, 0xFF212630.toInt())
            bmp.setPixel(19, 11, 0xFF212630.toInt())
            fillRectColor(bmp, 2, 6, 13, 5, 0xFF090B0F.toInt())
            bmp.setPixel(2, 6, 0xFFAEB8C8.toInt())
            bmp.setPixel(14, 6, 0xFFAEB8C8.toInt())
            bmp.setPixel(2, 10, 0xFFAEB8C8.toInt())
            bmp.setPixel(14, 10, 0xFFAEB8C8.toInt())
            fillRectColor(bmp, 3, 7, 2, 3, 0xFF030406.toInt())
            bmp.setPixel(3, 7, 0xFF4F70A8.toInt())
            fillRectColor(bmp, 7, 7, 2, 3, 0xFF030406.toInt())
            bmp.setPixel(7, 7, 0xFF4F70A8.toInt())
            fillRectColor(bmp, 11, 7, 2, 3, 0xFF030406.toInt())
            bmp.setPixel(11, 7, 0xFF4F70A8.toInt())
            bmp.setPixel(16, 7, 0xFFEAE2CE.toInt())
            bmp.setPixel(16, 9, 0xFF2E3440.toInt())
        }
        PreviewPhoneVariant.PIXEL_10A -> {
            fillRectColor(bmp, 1, 1, w - 2, h - 2, 0xFF252A35.toInt())
            fillRectColor(bmp, 9, 22, 3, 3, 0xFF333948.toInt())
            bmp.setPixel(10, 23, 0xFF252A35.toInt())
            fillRectColor(bmp, 2, 3, 8, 4, 0xFF383F4D.toInt())
            bmp.setPixel(2, 3, 0xFF252A35.toInt())
            bmp.setPixel(9, 3, 0xFF252A35.toInt())
            bmp.setPixel(2, 6, 0xFF252A35.toInt())
            bmp.setPixel(9, 6, 0xFF252A35.toInt())
            fillRectColor(bmp, 3, 4, 6, 2, 0xFF0B0D12.toInt())
            fillRectColor(bmp, 4, 4, 1, 2, 0xFF040507.toInt())
            bmp.setPixel(4, 4, 0xFF45608E.toInt())
            fillRectColor(bmp, 7, 4, 1, 2, 0xFF040507.toInt())
            bmp.setPixel(7, 4, 0xFF45608E.toInt())
            bmp.setPixel(11, 5, 0xFFEAE2CE.toInt())
        }
        PreviewPhoneVariant.PIXEL_11 -> {
            fillRectColor(bmp, 1, 1, w - 2, h - 2, 0xFF1F242E.toInt())
            fillRectColor(bmp, 9, 22, 3, 3, 0xFF303746.toInt())
            bmp.setPixel(10, 23, 0xFF1F242E.toInt())
            fillRectColor(bmp, 1, 5, 19, 7, 0xFF7D8798.toInt())
            fillRectColor(bmp, 2, 5, 17, 1, 0xFF9AA4B5.toInt())
            bmp.setPixel(1, 5, 0xFF1F242E.toInt())
            bmp.setPixel(19, 5, 0xFF1F242E.toInt())
            bmp.setPixel(1, 11, 0xFF1F242E.toInt())
            bmp.setPixel(19, 11, 0xFF1F242E.toInt())
            fillRectColor(bmp, 2, 6, 13, 5, 0xFF0A0C10.toInt())
            bmp.setPixel(2, 6, 0xFF7D8798.toInt())
            bmp.setPixel(14, 6, 0xFF7D8798.toInt())
            bmp.setPixel(2, 10, 0xFF7D8798.toInt())
            bmp.setPixel(14, 10, 0xFF7D8798.toInt())
            fillRectColor(bmp, 3, 7, 2, 3, 0xFF040507.toInt())
            bmp.setPixel(3, 7, 0xFF45608E.toInt())
            fillRectColor(bmp, 7, 7, 2, 3, 0xFF040507.toInt())
            bmp.setPixel(7, 7, 0xFF45608E.toInt())
            fillRectColor(bmp, 11, 7, 2, 3, 0xFF040507.toInt())
            bmp.setPixel(11, 7, 0xFF45608E.toInt())
            bmp.setPixel(16, 8, 0xFFEAE2CE.toInt())
        }
        PreviewPhoneVariant.PIXEL_11_PRO -> {
            fillRectColor(bmp, 1, 1, w - 2, h - 2, 0xFF212630.toInt())
            fillRectColor(bmp, 9, 22, 3, 3, 0xFF333B4A.toInt())
            bmp.setPixel(10, 23, 0xFF212630.toInt())
            fillRectColor(bmp, 1, 5, 19, 7, 0xFFAEB8C8.toInt())
            fillRectColor(bmp, 2, 5, 17, 1, 0xFFCFD7E4.toInt())
            bmp.setPixel(1, 5, 0xFF212630.toInt())
            bmp.setPixel(19, 5, 0xFF212630.toInt())
            bmp.setPixel(1, 11, 0xFF212630.toInt())
            bmp.setPixel(19, 11, 0xFF212630.toInt())
            fillRectColor(bmp, 2, 6, 10, 5, 0xFF090B0F.toInt())
            bmp.setPixel(2, 6, 0xFFAEB8C8.toInt())
            bmp.setPixel(11, 6, 0xFFAEB8C8.toInt())
            bmp.setPixel(2, 10, 0xFFAEB8C8.toInt())
            bmp.setPixel(11, 10, 0xFFAEB8C8.toInt())
            fillRectColor(bmp, 3, 7, 2, 3, 0xFF030406.toInt())
            bmp.setPixel(3, 7, 0xFF4F70A8.toInt())
            fillRectColor(bmp, 6, 7, 2, 3, 0xFF030406.toInt())
            bmp.setPixel(6, 7, 0xFF4F70A8.toInt())
            fillRectColor(bmp, 9, 7, 2, 3, 0xFF030406.toInt())
            bmp.setPixel(9, 7, 0xFF4F70A8.toInt())
            fillRectColor(bmp, 13, 6, 5, 5, 0xFF0E1117.toInt())
            bmp.setPixel(13, 6, 0xFFAEB8C8.toInt())
            bmp.setPixel(17, 6, 0xFFAEB8C8.toInt())
            bmp.setPixel(13, 10, 0xFFAEB8C8.toInt())
            bmp.setPixel(17, 10, 0xFFAEB8C8.toInt())
            bmp.setPixel(15, 8, 0xFFEAE2CE.toInt())
            bmp.setPixel(15, 7, 0xFF1E222B.toInt())
            bmp.setPixel(15, 9, 0xFF1E222B.toInt())
            bmp.setPixel(14, 8, 0xFF1E222B.toInt())
            bmp.setPixel(16, 8, 0xFF1E222B.toInt())
        }
        PreviewPhoneVariant.FOLD_CLASSIC -> {
            fillRectColor(bmp, 16, 1, 14, h - 2, 0xFF0D0F14.toInt())
            fillRectColor(bmp, 17, 2, 12, h - 4, 0xFF141820.toInt())
            bmp.setPixel(23, 3, 0xFF080A0E.toInt())
            fillRectColor(bmp, 14, 0, 1, h, 0xFF14171D.toInt())
            fillRectColor(bmp, 15, 0, 1, h, 0xFF4D5566.toInt())
            fillRectColor(bmp, 16, 0, 1, h, 0xFF14171D.toInt())
            fillRectColor(bmp, 6, 17, 3, 3, 0xFF2D3340.toInt())
            bmp.setPixel(7, 18, 0xFF1F232C.toInt())
            fillRectColor(bmp, 2, 4, 11, 6, 0xFF3B414F.toInt())
            fillRectColor(bmp, 3, 5, 9, 4, 0xFF111318.toInt())
            fillRectColor(bmp, 3, 6, 2, 2, 0xFF06070A.toInt())
            bmp.setPixel(3, 6, 0xFF3B5178.toInt())
            fillRectColor(bmp, 6, 6, 2, 2, 0xFF06070A.toInt())
            bmp.setPixel(6, 6, 0xFF3B5178.toInt())
            bmp.setPixel(10, 6, 0xFFE6DFCC.toInt())
        }
        PreviewPhoneVariant.FOLD_PRO -> {
            fillRectColor(bmp, 16, 1, 14, h - 2, 0xFF0D0F14.toInt())
            fillRectColor(bmp, 17, 2, 12, h - 4, 0xFF141820.toInt())
            bmp.setPixel(23, 3, 0xFF080A0E.toInt())
            fillRectColor(bmp, 14, 0, 1, h, 0xFF14171D.toInt())
            fillRectColor(bmp, 15, 0, 1, h, 0xFF4D5566.toInt())
            fillRectColor(bmp, 16, 0, 1, h, 0xFF14171D.toInt())
            fillRectColor(bmp, 6, 17, 3, 3, 0xFF2D3340.toInt())
            bmp.setPixel(7, 18, 0xFF1F232C.toInt())
            fillRectColor(bmp, 2, 3, 10, 9, 0xFF3F4655.toInt())
            bmp.setPixel(2, 3, 0xFF1F232C.toInt())
            bmp.setPixel(11, 3, 0xFF1F232C.toInt())
            bmp.setPixel(2, 11, 0xFF1F232C.toInt())
            bmp.setPixel(11, 11, 0xFF1F232C.toInt())
            fillRectColor(bmp, 3, 4, 8, 3, 0xFF111318.toInt())
            fillRectColor(bmp, 3, 8, 8, 3, 0xFF111318.toInt())
            fillRectColor(bmp, 4, 4, 2, 2, 0xFF06070A.toInt())
            bmp.setPixel(4, 4, 0xFF3B5178.toInt())
            fillRectColor(bmp, 7, 4, 2, 2, 0xFF06070A.toInt())
            bmp.setPixel(7, 4, 0xFF3B5178.toInt())
            fillRectColor(bmp, 4, 8, 2, 2, 0xFF06070A.toInt())
            bmp.setPixel(4, 8, 0xFF3B5178.toInt())
            bmp.setPixel(9, 9, 0xFFE6DFCC.toInt())
        }
        PreviewPhoneVariant.FOLD_10_PRO -> {
            fillRectColor(bmp, 1, 1, 14, h - 2, 0xFF222833.toInt())
            fillRectColor(bmp, 16, 1, 14, h - 2, 0xFF0D0F14.toInt())
            fillRectColor(bmp, 17, 2, 12, h - 4, 0xFF141820.toInt())
            bmp.setPixel(23, 3, 0xFF080A0E.toInt())
            fillRectColor(bmp, 14, 0, 1, h, 0xFF141820.toInt())
            fillRectColor(bmp, 15, 0, 1, h, 0xFF566173.toInt())
            fillRectColor(bmp, 16, 0, 1, h, 0xFF141820.toInt())
            fillRectColor(bmp, 6, 17, 3, 3, 0xFF333B4B.toInt())
            bmp.setPixel(7, 18, 0xFF222833.toInt())
            fillRectColor(bmp, 2, 3, 10, 9, 0xFF4C5667.toInt())
            bmp.setPixel(2, 3, 0xFF222833.toInt())
            bmp.setPixel(11, 3, 0xFF222833.toInt())
            bmp.setPixel(2, 11, 0xFF222833.toInt())
            bmp.setPixel(11, 11, 0xFF222833.toInt())
            fillRectColor(bmp, 3, 4, 8, 3, 0xFF101319.toInt())
            fillRectColor(bmp, 3, 8, 8, 3, 0xFF101319.toInt())
            fillRectColor(bmp, 4, 4, 2, 2, 0xFF050609.toInt())
            bmp.setPixel(4, 4, 0xFF4A699E.toInt())
            fillRectColor(bmp, 7, 4, 2, 2, 0xFF050609.toInt())
            bmp.setPixel(7, 4, 0xFF4A699E.toInt())
            fillRectColor(bmp, 4, 8, 2, 2, 0xFF050609.toInt())
            bmp.setPixel(4, 8, 0xFF4A699E.toInt())
            bmp.setPixel(9, 9, 0xFFEAE2CE.toInt())
        }
        PreviewPhoneVariant.FOLD_11_PRO -> {
            fillRectColor(bmp, 1, 1, 14, h - 2, 0xFF1D2129.toInt())
            fillRectColor(bmp, 1, 1, 1, h - 2, 0xFF292E39.toInt())
            fillRectColor(bmp, 16, 1, 14, h - 2, 0xFF0D0F14.toInt())
            fillRectColor(bmp, 17, 2, 12, h - 4, 0xFF141820.toInt())
            bmp.setPixel(23, 3, 0xFF080A0E.toInt())
            fillRectColor(bmp, 14, 0, 1, h, 0xFF12151B.toInt())
            fillRectColor(bmp, 15, 0, 1, h, 0xFF424958.toInt())
            fillRectColor(bmp, 16, 0, 1, h, 0xFF12151B.toInt())
            fillRectColor(bmp, 6, 17, 3, 3, 0xFF2D3340.toInt())
            bmp.setPixel(7, 18, 0xFF1D2129.toInt())
            fillRectColor(bmp, 1, 3, 12, 9, 0xFF464E5E.toInt())
            bmp.setPixel(1, 3, 0xFF1D2129.toInt())
            bmp.setPixel(12, 3, 0xFF1D2129.toInt())
            bmp.setPixel(1, 11, 0xFF1D2129.toInt())
            bmp.setPixel(12, 11, 0xFF1D2129.toInt())
            fillRectColor(bmp, 2, 4, 5, 7, 0xFF0C0E13.toInt())
            fillRectColor(bmp, 3, 4, 2, 2, 0xFF040507.toInt())
            bmp.setPixel(3, 4, 0xFF4F70A8.toInt())
            fillRectColor(bmp, 3, 7, 2, 2, 0xFF040507.toInt())
            bmp.setPixel(3, 7, 0xFF4F70A8.toInt())
            bmp.setPixel(5, 9, 0xFF040507.toInt())
            bmp.setPixel(5, 9, 0xFF4F70A8.toInt())
            fillRectColor(bmp, 8, 5, 5, 5, 0xFF0E1117.toInt())
            bmp.setPixel(8, 5, 0xFF464E5E.toInt())
            bmp.setPixel(12, 5, 0xFF464E5E.toInt())
            bmp.setPixel(8, 9, 0xFF464E5E.toInt())
            bmp.setPixel(12, 9, 0xFF464E5E.toInt())
            bmp.setPixel(10, 7, 0xFFEAE2CE.toInt())
            bmp.setPixel(10, 6, 0xFF1E222B.toInt())
            bmp.setPixel(10, 8, 0xFF1E222B.toInt())
            bmp.setPixel(9, 7, 0xFF1E222B.toInt())
            bmp.setPixel(11, 7, 0xFF1E222B.toInt())
        }
        PreviewPhoneVariant.TABLET -> {
            bmp.eraseColor(0xFF474E49.toInt())
            fillRectColor(bmp, 1, 1, w - 2, h - 2, 0xFF5C645E.toInt())
            fillRectColor(bmp, 1, 1, w - 2, 1, 0xFF6E7770.toInt())
            fillRectColor(bmp, 1, 1, 1, h - 2, 0xFF666F68.toInt())
            bmp.setPixel(0, 0, 0xFF3E4440.toInt())
            bmp.setPixel(w - 1, 0, 0xFF3E4440.toInt())
            bmp.setPixel(0, h - 1, 0xFF3E4440.toInt())
            bmp.setPixel(w - 1, h - 1, 0xFF3E4440.toInt())
            fillRectColor(bmp, 19, 11, 4, 3, 0xFF4A514C.toInt())
            fillRectColor(bmp, 20, 12, 2, 1, 0xFF5C645E.toInt())
            fillRectColor(bmp, 2, 2, 5, 5, 0xFF383E3A.toInt())
            bmp.setPixel(2, 2, 0xFF5C645E.toInt())
            bmp.setPixel(6, 2, 0xFF5C645E.toInt())
            bmp.setPixel(2, 6, 0xFF5C645E.toInt())
            bmp.setPixel(6, 6, 0xFF5C645E.toInt())
            fillRectColor(bmp, 3, 3, 3, 3, 0xFF06070A.toInt())
            bmp.setPixel(4, 3, 0xFF4A699E.toInt())
            fillRectColor(bmp, 16, 20, 10, 3, 0xFF4E5550.toInt())
            bmp.setPixel(17, 21, 0xFFC7BA96.toInt())
            bmp.setPixel(19, 21, 0xFFC7BA96.toInt())
            bmp.setPixel(22, 21, 0xFFC7BA96.toInt())
            bmp.setPixel(24, 21, 0xFFC7BA96.toInt())
        }
    }
    if (isFoldVariant(spec.variant)) {
        return mirrorBitmapHorizontal(bmp)
    }
    return bmp
}

private fun mirrorBitmapHorizontal(src: Bitmap): Bitmap {
    val m = Matrix().apply { postScale(-1f, 1f) }
    val out = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, false)
    src.recycle()
    return out
}

private fun buildPreviewRail(
    spec: PreviewPhoneSpec,
    vertical: Boolean,
    isRight: Boolean = false,
    isBottom: Boolean = false,
    isTop: Boolean = false
): Bitmap {
    val w = if (vertical) spec.railPx else spec.texW
    val h = if (vertical) spec.texH else spec.railPx
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val isPolished = isPolishedRailVariant(spec.variant)
    val isTablet = spec.variant == PreviewPhoneVariant.TABLET
    val railBase = when {
        isTablet -> 0xFF545C56.toInt()
        isPolished -> 0xFF5D6575.toInt()
        else -> 0xFF2B303B.toInt()
    }
    val railHighlight = when {
        isTablet -> 0xFF6E7770.toInt()
        isPolished -> 0xFF9EA7B8.toInt()
        else -> 0xFF3A404D.toInt()
    }
    bmp.eraseColor(railBase)
    if (vertical) {
        val mid = (w / 2).coerceAtMost(w - 1)
        fillRectColor(bmp, mid, 0, 1, h, railHighlight)
        if (isRight) {
            fillRectColor(bmp, mid, (h * 0.24f).toInt(), 1, (h * 0.09f).toInt().coerceAtLeast(2), if (isPolished) 0xFFB8C0CE.toInt() else 0xFF565E70.toInt())
            fillRectColor(bmp, mid, (h * 0.37f).toInt(), 1, (h * 0.14f).toInt().coerceAtLeast(3), if (isPolished) 0xFFB8C0CE.toInt() else 0xFF565E70.toInt())
        }
    } else {
        val mid = (h / 2).coerceAtMost(h - 1)
        fillRectColor(bmp, 0, mid, w, 1, railHighlight)
        val isFold = isFoldVariant(spec.variant)
        if (isFold) {
            fillRectColor(bmp, w / 2 - 1, 0, 3, h, 0xFF4F5768.toInt())
        }
        if (isBottom) {
            if (spec.variant == PreviewPhoneVariant.TABLET) {
                fillRectColor(bmp, w / 2 - 2, mid, 4, 1, 0xFF101217.toInt())
                fillRectColor(bmp, 5, mid, 4, 1, 0xFF101217.toInt())
                fillRectColor(bmp, w - 9, mid, 4, 1, 0xFF101217.toInt())
            } else if (isFold) {
                fillRectColor(bmp, 6, mid, 3, 1, 0xFF101217.toInt())
                fillRectColor(bmp, w - 10, mid, 3, 1, 0xFF101217.toInt())
            } else {
                fillRectColor(bmp, w / 2 - 1, mid, 3, 1, 0xFF101217.toInt())
                bmp.setPixel(5, mid, 0xFF101217.toInt())
                bmp.setPixel(w - 6, mid, 0xFF101217.toInt())
            }
        }
        if (isTop) {
            if (spec.variant == PreviewPhoneVariant.TABLET) {
                fillRectColor(bmp, 6, mid, 4, 1, 0xFF565E70.toInt())
                fillRectColor(bmp, 12, mid, 6, 1, 0xFF565E70.toInt())
                fillRectColor(bmp, w - 10, mid, 4, 1, 0xFF101217.toInt())
            } else if (!isFold) {
                bmp.setPixel(7, mid, 0xFF101217.toInt())
                fillRectColor(bmp, 12, mid, 3, 1, 0xFF222630.toInt())
            }
        }
    }
    return bmp
}

private data class PreviewPhoneBundle(
    val model: SkinModel3D,
    val width: Float,
    val height: Float,
    val depth: Float,
    val texW: Int,
    val texH: Int,
    val glowCenterX: Float,
    val glowCenterY: Float,
    val glowLeds: Array<IntArray>
)

private fun buildPreviewPhoneModel(spec: PreviewPhoneSpec): PreviewPhoneBundle {
    val isFold = isFoldVariant(spec.variant)

    val width = if (isFold) spec.height else spec.width
    val height = if (isFold) spec.width else spec.height
    val depth = spec.depth
    val texW = if (isFold) spec.texH else spec.texW
    val texH = if (isFold) spec.texW else spec.texH
    val glowCx = if (isFold) spec.glowCenterY else spec.glowCenterX
    val glowCy = if (isFold) spec.texW.toFloat() - spec.glowCenterX else spec.glowCenterY
    val glowLeds = if (isFold) {
        spec.glowLeds.map { intArrayOf(it[1], spec.texW - 1 - it[0]) }.toTypedArray()
    } else {
        spec.glowLeds
    }

    val hw = width * 0.5f
    val hh = height * 0.5f
    val hd = depth * 0.5f
    val x0 = -hw
    val y0 = -hh
    val z0 = -hd
    val x1 = hw
    val y1 = hh
    val z1 = hd

    val frontBmp = if (isFold) rotateBitmapCcw90(buildPreviewFrontBitmap(spec)) else buildPreviewFrontBitmap(spec)
    val backBmp = if (isFold) rotateBitmapCcw90(buildPreviewBackBitmap(spec)) else buildPreviewBackBitmap(spec)
    val leftRail = if (isFold) {
        rotateBitmapCcw90(buildPreviewRail(spec, vertical = false, isTop = true))
    } else {
        buildPreviewRail(spec, vertical = true)
    }
    val rightRail = if (isFold) {
        rotateBitmapCcw90(buildPreviewRail(spec, vertical = false, isBottom = true))
    } else {
        buildPreviewRail(spec, vertical = true, isRight = true)
    }
    val topRail = if (isFold) {
        rotateBitmapCcw90(buildPreviewRail(spec, vertical = true, isRight = true))
    } else {
        buildPreviewRail(spec, vertical = false, isTop = true)
    }
    val bottomRail = if (isFold) {
        rotateBitmapCcw90(buildPreviewRail(spec, vertical = true))
    } else {
        buildPreviewRail(spec, vertical = false, isBottom = true)
    }

    val faces = listOf(
        SkinFace(
            frontBmp,
            arrayOf(Vec3(x0, y1, z1), Vec3(x1, y1, z1), Vec3(x1, y0, z1), Vec3(x0, y0, z1)),
            Vec3(0f, 0f, 1f),
            false,
            SkinPart.PHONE
        ),
        SkinFace(
            backBmp,
            arrayOf(Vec3(x1, y1, z0), Vec3(x0, y1, z0), Vec3(x0, y0, z0), Vec3(x1, y0, z0)),
            Vec3(0f, 0f, -1f),
            true,
            SkinPart.PHONE
        ),
        SkinFace(
            leftRail,
            arrayOf(Vec3(x0, y1, z0), Vec3(x0, y1, z1), Vec3(x0, y0, z1), Vec3(x0, y0, z0)),
            Vec3(-1f, 0f, 0f),
            false,
            SkinPart.PHONE
        ),
        SkinFace(
            rightRail,
            arrayOf(Vec3(x1, y1, z1), Vec3(x1, y1, z0), Vec3(x1, y0, z0), Vec3(x1, y0, z1)),
            Vec3(1f, 0f, 0f),
            false,
            SkinPart.PHONE
        ),
        SkinFace(
            topRail,
            arrayOf(Vec3(x0, y1, z0), Vec3(x1, y1, z0), Vec3(x1, y1, z1), Vec3(x0, y1, z1)),
            Vec3(0f, 1f, 0f),
            false,
            SkinPart.PHONE
        ),
        SkinFace(
            bottomRail,
            arrayOf(Vec3(x0, y0, z1), Vec3(x1, y0, z1), Vec3(x1, y0, z0), Vec3(x0, y0, z0)),
            Vec3(0f, -1f, 0f),
            false,
            SkinPart.PHONE
        )
    )
    return PreviewPhoneBundle(
        model = SkinModel3D(faces),
        width = width,
        height = height,
        depth = depth,
        texW = texW,
        texH = texH,
        glowCenterX = glowCx,
        glowCenterY = glowCy,
        glowLeds = glowLeds
    )
}

@Composable
fun PixelPhone3DPreview(
    deviceModel: String = "",
    modifier: Modifier = Modifier
) {
    val variant = remember(deviceModel) { resolvePreviewPhoneVariant(deviceModel) }
    val spec = remember(variant) { previewSpecFor(variant) }
    val hasGlow = spec.hasGlow
    val bundle = remember(spec) { buildPreviewPhoneModel(spec) }
    val model = bundle.model
    val glowOverlay = remember(bundle) {
        if (hasGlow) Bitmap.createBitmap(bundle.texW, bundle.texH, Bitmap.Config.ARGB_8888) else null
    }
    DisposableEffect(bundle, glowOverlay) {
        onDispose {
            bundle.model.recycle()
            if (glowOverlay != null && !glowOverlay.isRecycled) glowOverlay.recycle()
        }
    }

    val initialYaw = when {
        hasGlow -> 158f
        isFoldVariant(variant) || variant == PreviewPhoneVariant.TABLET -> -24f
        else -> -22f
    }

    var yawDeg by remember(variant) { mutableFloatStateOf(initialYaw) }
    var pitchDeg by remember(variant) { mutableFloatStateOf(10f) }
    var dragging by remember { mutableStateOf(false) }
    var lastInteractMs by remember { mutableLongStateOf(0L) }
    var glowElapsed by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(Unit) {
        var prevNanos = withFrameNanos { it }
        while (true) {
            val nowNanos = withFrameNanos { it }
            val dt = ((nowNanos - prevNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
            prevNanos = nowNanos
            glowElapsed += dt
            val nowMs = System.currentTimeMillis()
            if (!dragging && nowMs - lastInteractMs > 2500L) {
                yawDeg += dt * 26f
                if (yawDeg > 180f) yawDeg -= 360f
            }
        }
    }

    val polyMatrix = remember { Matrix() }
    val paint = remember {
        Paint().apply {
            isFilterBitmap = false
            isAntiAlias = false
        }
    }
    val glowPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
    }
    val ledPaint = remember {
        Paint().apply {
            isFilterBitmap = false
            isAntiAlias = false
        }
    }
    val shadowPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = android.graphics.Color.argb(46, 0, 0, 0)
        }
    }
    val srcPts = remember { FloatArray(8) }
    val lightDir = remember {
        val lx = 0.25f
        val ly = 0.45f
        val lz = 0.86f
        val len = sqrt(lx * lx + ly * ly + lz * lz)
        Vec3(lx / len, ly / len, lz / len)
    }

    Canvas(
        modifier = modifier
            .pointerInput(variant) {
                detectTapGestures(
                    onDoubleTap = {
                        yawDeg = initialYaw
                        pitchDeg = 10f
                        lastInteractMs = System.currentTimeMillis()
                    }
                )
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = {
                        dragging = true
                        lastInteractMs = System.currentTimeMillis()
                    },
                    onDragEnd = {
                        dragging = false
                        lastInteractMs = System.currentTimeMillis()
                    },
                    onDragCancel = {
                        dragging = false
                        lastInteractMs = System.currentTimeMillis()
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        yawDeg += dragAmount.x * 0.65f
                        if (yawDeg > 180f) yawDeg -= 360f
                        if (yawDeg < -180f) yawDeg += 360f
                        pitchDeg = (pitchDeg + dragAmount.y * 0.45f).coerceIn(-55f, 55f)
                        lastInteractMs = System.currentTimeMillis()
                    }
                )
            }
    ) {
        val cw = size.width
        val ch = size.height
        if (cw <= 1f || ch <= 1f) return@Canvas

        val cx = cw * 0.5f
        val cy = ch * 0.48f
        val scale = min(cw / spec.scaleW, ch / spec.scaleH)
        val camDist = 28f

        val yawRad = Math.toRadians(yawDeg.toDouble()).toFloat()
        val pitchRad = Math.toRadians(pitchDeg.toDouble()).toFloat()
        val cosY = cos(yawRad)
        val sinY = sin(yawRad)
        val cosP = cos(pitchRad)
        val sinP = sin(pitchRad)

        val visible = ArrayList<ProjectedFace>(model.faces.size)
        var backFaceProjected: ProjectedFace? = null
        var backFacingNz = 0f

        for (face in model.faces) {
            val dst = FloatArray(8)
            var zSum = 0f
            for (i in 0 until 4) {
                val p = face.corners[i]
                val rx = p.x * cosY + p.z * sinY
                val rz0 = -p.x * sinY + p.z * cosY
                val ry = p.y * cosP - rz0 * sinP
                val rz = p.y * sinP + rz0 * cosP
                val denom = (camDist - rz).coerceAtLeast(4f)
                val factor = scale * camDist / denom
                dst[i * 2] = cx + rx * factor
                dst[i * 2 + 1] = cy - ry * factor
                zSum += rz
            }
            val ax = dst[2] - dst[0]
            val ay = dst[3] - dst[1]
            val bx = dst[6] - dst[0]
            val by = dst[7] - dst[1]
            if (ax * by - ay * bx <= 0.1f) continue

            val n = face.normal
            val nx = n.x * cosY + n.z * sinY
            val nz0 = -n.x * sinY + n.z * cosY
            val ny = n.y * cosP - nz0 * sinP
            val nz = n.y * sinP + nz0 * cosP
            val dot = (nx * lightDir.x + ny * lightDir.y + nz * lightDir.z).coerceIn(0f, 1f)
            val shade = 0.72f + 0.28f * dot
            val pf = ProjectedFace(face, dst, zSum * 0.25f, shade)
            if (face.isOuter) {
                backFaceProjected = pf
                backFacingNz = nz
            }
            visible.add(pf)
        }

        visible.sortBy { it.avgZ }

        val timeSec = glowElapsed
        if (hasGlow && glowOverlay != null && !glowOverlay.isRecycled && backFaceProjected != null) {
            glowOverlay.eraseColor(0)
            val pulse = 0.76f + 0.24f * sin(timeSec * 3.1f)
            val sweep = timeSec * 0.38f
            val leds = bundle.glowLeds
            for (i in leds.indices) {
                val led = leds[i]
                val baseColor = samplePixelGlowColor(sweep + i / leds.size.toFloat())
                val a = (255f * pulse).toInt().coerceIn(0, 255)
                val col = (a shl 24) or (baseColor and 0x00FFFFFF)
                glowOverlay.setPixel(led[0], led[1], col)
            }
        }

        drawIntoCanvas { canvas ->
            val nc = canvas.nativeCanvas
            val shadowRx = scale * (spec.shadowBaseRx + kotlin.math.abs(cosY) * spec.shadowSpanRx)
            val shadowRy = scale * 0.34f
            val shadowCy = cy + scale * spec.shadowOffsetY
            nc.drawOval(cx - shadowRx, shadowCy - shadowRy, cx + shadowRx, shadowCy + shadowRy, shadowPaint)

            for (pf in visible) {
                val bmp = pf.face.bitmap
                if (bmp.isRecycled) continue
                val bw = bmp.width.toFloat()
                val bh = bmp.height.toFloat()
                srcPts[0] = 0f
                srcPts[1] = 0f
                srcPts[2] = bw
                srcPts[3] = 0f
                srcPts[4] = bw
                srcPts[5] = bh
                srcPts[6] = 0f
                srcPts[7] = bh
                if (!polyMatrix.setPolyToPoly(srcPts, 0, pf.dstPts, 0, 4)) continue
                val s = pf.shade
                paint.colorFilter = if (s < 0.995f) {
                    val cm = ColorMatrix().apply { setScale(s, s, s, 1f) }
                    ColorMatrixColorFilter(cm)
                } else {
                    null
                }
                nc.drawBitmap(bmp, polyMatrix, paint)
            }

            if (hasGlow && glowOverlay != null && !glowOverlay.isRecycled && backFaceProjected != null) {
                val bf = backFaceProjected
                val hw = bundle.width * 0.5f
                val hh = bundle.height * 0.5f
                val hd = bundle.depth * 0.5f
                val u = bundle.glowCenterX / bundle.texW.toFloat()
                val v = bundle.glowCenterY / bundle.texH.toFloat()
                val gx = hw + (-hw - hw) * u
                val gy = hh + (-hh - hh) * v
                val gz = -hd
                val grx = gx * cosY + gz * sinY
                val grz0 = -gx * sinY + gz * cosY
                val gry = gy * cosP - grz0 * sinP
                val grz = gy * sinP + grz0 * cosP
                val gDenom = (camDist - grz).coerceAtLeast(4f)
                val gFactor = scale * camDist / gDenom
                val hx = cx + grx * gFactor
                val hy = cy - gry * gFactor
                val haloVisibility = backFacingNz.coerceIn(0f, 1f)
                val pulse = 0.72f + 0.28f * sin(timeSec * 3.1f)
                val haloColor = samplePixelGlowColor(timeSec * 0.38f)
                val haloRadius = scale * (spec.glowHaloMul + 0.22f * pulse)
                val haloAlpha = (145f * pulse * haloVisibility).toInt().coerceIn(0, 255)
                if (haloAlpha > 4) {
                    glowPaint.shader = RadialGradient(
                        hx, hy, haloRadius,
                        intArrayOf(
                            (haloAlpha shl 24) or (haloColor and 0x00FFFFFF),
                            ((haloAlpha / 3) shl 24) or (haloColor and 0x00FFFFFF),
                            0x00000000
                        ),
                        floatArrayOf(0f, 0.52f, 1f),
                        Shader.TileMode.CLAMP
                    )
                    nc.drawCircle(hx, hy, haloRadius, glowPaint)
                    glowPaint.shader = null
                }

                val gw = bundle.texW.toFloat()
                val gh = bundle.texH.toFloat()
                srcPts[0] = 0f
                srcPts[1] = 0f
                srcPts[2] = gw
                srcPts[3] = 0f
                srcPts[4] = gw
                srcPts[5] = gh
                srcPts[6] = 0f
                srcPts[7] = gh
                if (polyMatrix.setPolyToPoly(srcPts, 0, bf.dstPts, 0, 4)) {
                    nc.drawBitmap(glowOverlay, polyMatrix, ledPaint)
                }
            }
        }
    }
}

enum class SkinMascotMode {
    JUMP,
    DANCE,
    CALM,
    SIT_PHONE
}

private fun rotateVecX(v: Vec3, rad: Float): Vec3 {
    if (rad == 0f) return v
    val c = cos(rad)
    val s = sin(rad)
    return Vec3(v.x, v.y * c - v.z * s, v.y * s + v.z * c)
}

private fun rotateVecZ(v: Vec3, rad: Float): Vec3 {
    if (rad == 0f) return v
    val c = cos(rad)
    val s = sin(rad)
    return Vec3(v.x * c - v.y * s, v.x * s + v.y * c, v.z)
}

private fun rotateAroundPivotXZ(p: Vec3, pivot: Vec3, rotX: Float, rotZ: Float): Vec3 {
    var rel = Vec3(p.x - pivot.x, p.y - pivot.y, p.z - pivot.z)
    rel = rotateVecX(rel, rotX)
    rel = rotateVecZ(rel, rotZ)
    return Vec3(rel.x + pivot.x, rel.y + pivot.y, rel.z + pivot.z)
}

private fun deg(v: Float): Float = Math.toRadians(v.toDouble()).toFloat()

private class MascotPose {
    var initialized = false
    var bodyX = 0f
    var bodyY = 0f
    var bodyYaw = -8f
    var bodyPitch = 6f
    var torsoRoll = 0f
    var headX = 0f
    var headZ = 0f
    var rArmX = 0f
    var lArmX = 0f
    var rArmZ = -7f
    var lArmZ = 7f
    var rArmOutShift = 0f
    var lArmOutShift = 0f
    var rLegX = 0f
    var lLegX = 0f
    var rLegZ = 0f
    var lLegZ = 0f
    var cyFrac = 0.61f
    var shadowCyMul = 16f
    var shadowRxMul = 6.8f
    var shadowRyMul = 1.9f

    fun blendTo(
        k: Float,
        tBodyX: Float,
        tBodyY: Float,
        tBodyYaw: Float,
        tBodyPitch: Float,
        tTorsoRoll: Float,
        tHeadX: Float,
        tHeadZ: Float,
        tRArmX: Float,
        tLArmX: Float,
        tRArmZ: Float,
        tLArmZ: Float,
        tRArmOutShift: Float,
        tLArmOutShift: Float,
        tRLegX: Float,
        tLLegX: Float,
        tRLegZ: Float,
        tLLegZ: Float,
        tCyFrac: Float,
        tShadowCyMul: Float,
        tShadowRxMul: Float,
        tShadowRyMul: Float
    ) {
        val f = if (!initialized) 1f else k
        initialized = true
        bodyX += (tBodyX - bodyX) * f
        bodyY += (tBodyY - bodyY) * f
        bodyYaw += (tBodyYaw - bodyYaw) * f
        bodyPitch += (tBodyPitch - bodyPitch) * f
        torsoRoll += (tTorsoRoll - torsoRoll) * f
        headX += (tHeadX - headX) * f
        headZ += (tHeadZ - headZ) * f
        rArmX += (tRArmX - rArmX) * f
        lArmX += (tLArmX - lArmX) * f
        rArmZ += (tRArmZ - rArmZ) * f
        lArmZ += (tLArmZ - lArmZ) * f
        rArmOutShift += (tRArmOutShift - rArmOutShift) * f
        lArmOutShift += (tLArmOutShift - lArmOutShift) * f
        rLegX += (tRLegX - rLegX) * f
        lLegX += (tLLegX - lLegX) * f
        rLegZ += (tRLegZ - rLegZ) * f
        lLegZ += (tLLegZ - lLegZ) * f
        cyFrac += (tCyFrac - cyFrac) * f
        shadowCyMul += (tShadowCyMul - shadowCyMul) * f
        shadowRxMul += (tShadowRxMul - shadowRxMul) * f
        shadowRyMul += (tShadowRyMul - shadowRyMul) * f
    }
}

private fun rotateBitmapCcw90(src: Bitmap): Bitmap {
    val m = Matrix().apply { postRotate(-90f) }
    val out = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, false)
    src.recycle()
    return out
}

private data class MascotDeviceBundle(
    val model: SkinModel3D,
    val width: Float,
    val height: Float,
    val depth: Float,
    val posY: Float,
    val posZ: Float,
    val pitchDeg: Float,
    val armOutShift: Float,
    val hasGlow: Boolean,
    val glowW: Int,
    val glowH: Int,
    val glowCenterX: Float,
    val glowCenterY: Float,
    val glowLeds: Array<IntArray>,
    val glowHaloMul: Float
)

private fun buildMascotDeviceBundle(variant: PreviewPhoneVariant): MascotDeviceBundle {
    val spec = previewSpecFor(variant)
    val isFold = isFoldVariant(variant)
    val isTablet = variant == PreviewPhoneVariant.TABLET

    val width: Float
    val height: Float
    val depth: Float
    val posY: Float
    val posZ: Float
    val pitchDeg: Float
    val armOutShift: Float
    val frontBmp: Bitmap
    val backBmp: Bitmap
    val leftRail: Bitmap
    val rightRail: Bitmap
    val topRail: Bitmap
    val bottomRail: Bitmap
    val glowW: Int
    val glowH: Int
    val glowCx: Float
    val glowCy: Float
    val glowLeds: Array<IntArray>
    val glowHaloMul: Float

    if (isFold) {
        width = 8.08f
        height = 7.60f
        depth = 0.44f
        posY = 17.2f
        posZ = 10.2f
        pitchDeg = 22f
        armOutShift = 0.55f
        frontBmp = rotateBitmapCcw90(buildPreviewFrontBitmap(spec))
        backBmp = rotateBitmapCcw90(buildPreviewBackBitmap(spec))
        leftRail = rotateBitmapCcw90(buildPreviewRail(spec, vertical = false, isTop = true))
        rightRail = rotateBitmapCcw90(buildPreviewRail(spec, vertical = false, isBottom = true))
        topRail = rotateBitmapCcw90(buildPreviewRail(spec, vertical = true, isRight = true))
        bottomRail = rotateBitmapCcw90(buildPreviewRail(spec, vertical = true))
        glowW = spec.texH
        glowH = spec.texW
        glowCx = spec.glowCenterY
        glowCy = spec.texW.toFloat() - spec.glowCenterX
        glowLeds = spec.glowLeds.map { intArrayOf(it[1], spec.texW - 1 - it[0]) }.toTypedArray()
        glowHaloMul = 2.1f
    } else if (isTablet) {
        width = 10.40f
        height = 6.68f
        depth = 0.46f
        posY = 17.5f
        posZ = 10.4f
        pitchDeg = 24f
        armOutShift = 1.15f
        frontBmp = buildPreviewFrontBitmap(spec)
        backBmp = buildPreviewBackBitmap(spec)
        leftRail = buildPreviewRail(spec, vertical = true)
        rightRail = buildPreviewRail(spec, vertical = true, isRight = true)
        topRail = buildPreviewRail(spec, vertical = false, isTop = true)
        bottomRail = buildPreviewRail(spec, vertical = false, isBottom = true)
        glowW = 0
        glowH = 0
        glowCx = 0f
        glowCy = 0f
        glowLeds = emptyArray()
        glowHaloMul = 1f
    } else {
        width = 7.90f
        height = 3.69f
        depth = 0.56f
        posY = 17.3f
        posZ = 9.2f
        pitchDeg = 28f
        armOutShift = 0.12f
        frontBmp = rotateBitmapCcw90(buildPreviewFrontBitmap(spec))
        backBmp = rotateBitmapCcw90(buildPreviewBackBitmap(spec))
        leftRail = rotateBitmapCcw90(buildPreviewRail(spec, vertical = false, isTop = true))
        rightRail = rotateBitmapCcw90(buildPreviewRail(spec, vertical = false, isBottom = true))
        topRail = rotateBitmapCcw90(buildPreviewRail(spec, vertical = true, isRight = true))
        bottomRail = rotateBitmapCcw90(buildPreviewRail(spec, vertical = true))
        glowW = spec.texH
        glowH = spec.texW
        glowCx = spec.glowCenterY
        glowCy = spec.texW.toFloat() - spec.glowCenterX
        glowLeds = spec.glowLeds.map { intArrayOf(it[1], spec.texW - 1 - it[0]) }.toTypedArray()
        glowHaloMul = 2.0f
    }

    val hw = width * 0.5f
    val hh = height * 0.5f
    val hd = depth * 0.5f
    val faces = listOf(
        SkinFace(
            backBmp,
            arrayOf(Vec3(-hw, hh, hd), Vec3(hw, hh, hd), Vec3(hw, -hh, hd), Vec3(-hw, -hh, hd)),
            Vec3(0f, 0f, 1f),
            true,
            SkinPart.PHONE
        ),
        SkinFace(
            frontBmp,
            arrayOf(Vec3(hw, hh, -hd), Vec3(-hw, hh, -hd), Vec3(-hw, -hh, -hd), Vec3(hw, -hh, -hd)),
            Vec3(0f, 0f, -1f),
            false,
            SkinPart.PHONE
        ),
        SkinFace(
            leftRail,
            arrayOf(Vec3(-hw, hh, -hd), Vec3(-hw, hh, hd), Vec3(-hw, -hh, hd), Vec3(-hw, -hh, -hd)),
            Vec3(-1f, 0f, 0f),
            false,
            SkinPart.PHONE
        ),
        SkinFace(
            rightRail,
            arrayOf(Vec3(hw, hh, hd), Vec3(hw, hh, -hd), Vec3(hw, -hh, -hd), Vec3(hw, -hh, hd)),
            Vec3(1f, 0f, 0f),
            false,
            SkinPart.PHONE
        ),
        SkinFace(
            topRail,
            arrayOf(Vec3(-hw, hh, -hd), Vec3(hw, hh, -hd), Vec3(hw, hh, hd), Vec3(-hw, hh, hd)),
            Vec3(0f, 1f, 0f),
            false,
            SkinPart.PHONE
        ),
        SkinFace(
            bottomRail,
            arrayOf(Vec3(-hw, -hh, hd), Vec3(hw, -hh, hd), Vec3(hw, -hh, -hd), Vec3(-hw, -hh, -hd)),
            Vec3(0f, -1f, 0f),
            false,
            SkinPart.PHONE
        )
    )
    return MascotDeviceBundle(
        model = SkinModel3D(faces),
        width = width,
        height = height,
        depth = depth,
        posY = posY,
        posZ = posZ,
        pitchDeg = pitchDeg,
        armOutShift = armOutShift,
        hasGlow = spec.hasGlow,
        glowW = glowW,
        glowH = glowH,
        glowCenterX = glowCx,
        glowCenterY = glowCy,
        glowLeds = glowLeds,
        glowHaloMul = glowHaloMul
    )
}

private fun buildSkinModel3DFromPathOrResource(
    res: Resources,
    skinPath: String,
    resId: Int,
    slim: Boolean
): Pair<SkinModel3D, Boolean> {
    val file = skinPath.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.isFile }
    val loadedFile = if (file != null) {
        val opts = BitmapFactory.Options().apply { inScaled = false }
        BitmapFactory.decodeFile(file.absolutePath, opts)
    } else null
    if (loadedFile != null && loadedFile.width >= 64 && loadedFile.height >= 32) {
        try {
            return buildSkinModel3DFromBitmap(loadedFile, slim) to true
        } finally {
            loadedFile.recycle()
        }
    }
    loadedFile?.recycle()
    return buildSkinModel3DFromResource(res, resId, false) to false
}

@Composable
fun Skin3DSetupMascot(
    skinResId: Int,
    slim: Boolean,
    mode: SkinMascotMode,
    jumpTrigger: Int,
    phoneSmoking: Boolean = false,
    deviceModel: String = "",
    skinPath: String = "",
    skinVersion: Long = 0L,
    modifier: Modifier = Modifier
) {
    val resources = LocalContext.current.resources
    val (model, usedCustomSkin) = remember(skinResId, skinPath, skinVersion, slim) {
        buildSkinModel3DFromPathOrResource(resources, skinPath, skinResId, slim)
    }
    val effectiveSlim = if (usedCustomSkin) slim else false
    val phoneVariant = remember(deviceModel) { resolvePreviewPhoneVariant(deviceModel) }
    val deviceBundle = remember(phoneVariant) { buildMascotDeviceBundle(phoneVariant) }
    val phoneModel = deviceBundle.model
    val glowOverlay = remember(deviceBundle) {
        if (deviceBundle.hasGlow && deviceBundle.glowW > 0 && deviceBundle.glowH > 0) {
            Bitmap.createBitmap(deviceBundle.glowW, deviceBundle.glowH, Bitmap.Config.ARGB_8888)
        } else null
    }
    DisposableEffect(model) {
        onDispose { model.recycle() }
    }
    DisposableEffect(deviceBundle, glowOverlay) {
        onDispose {
            deviceBundle.model.recycle()
            if (glowOverlay != null && !glowOverlay.isRecycled) glowOverlay.recycle()
        }
    }

    var elapsed by remember { mutableFloatStateOf(0.2f) }
    var lastDt by remember { mutableFloatStateOf(0.016f) }
    var jumpTime by remember { mutableFloatStateOf(-1f) }
    var seenTrigger by remember { mutableLongStateOf(jumpTrigger.toLong()) }
    val pose = remember { MascotPose() }

    LaunchedEffect(jumpTrigger) {
        if (jumpTrigger.toLong() != seenTrigger) {
            seenTrigger = jumpTrigger.toLong()
            jumpTime = 0f
        }
    }

    LaunchedEffect(Unit) {
        var prevNanos = withFrameNanos { it }
        while (true) {
            val nowNanos = withFrameNanos { it }
            val dt = ((nowNanos - prevNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
            prevNanos = nowNanos
            lastDt = dt
            elapsed += dt
            if (jumpTime >= 0f) {
                jumpTime += dt
                if (jumpTime >= 0.55f) {
                    jumpTime = -1f
                }
            }
        }
    }

    val polyMatrix = remember { Matrix() }
    val paint = remember {
        Paint().apply {
            isFilterBitmap = false
            isAntiAlias = false
        }
    }
    val shadowPaint = remember {
        Paint().apply {
            isAntiAlias = true
            style = Paint.Style.FILL
        }
    }
    val glowPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
    }
    val ledPaint = remember {
        Paint().apply {
            isFilterBitmap = false
            isAntiAlias = false
        }
    }
    val srcPts = remember { FloatArray(8) }
    val lightDir = remember {
        val lx = 0.25f
        val ly = 0.45f
        val lz = 0.86f
        val len = sqrt(lx * lx + ly * ly + lz * lz)
        Vec3(lx / len, ly / len, lz / len)
    }

    val armHalf = (if (effectiveSlim) 3f else 4f) * 0.5f
    val headPivot = remember { Vec3(0f, 24f, 0f) }
    val hipPivot = remember { Vec3(0f, 12.25f, 0f) }
    val rightArmPivot = remember(armHalf) { Vec3(-4.02f - armHalf, 22f, 0f) }
    val leftArmPivot = remember(armHalf) { Vec3(4.02f + armHalf, 22f, 0f) }
    val rightLegPivot = remember { Vec3(-2f, 12f, 0f) }
    val leftLegPivot = remember { Vec3(2f, 12f, 0f) }

    val partCenters = remember(armHalf) {
        mapOf(
            SkinPart.HEAD to Vec3(0f, 28f, 0f),
            SkinPart.TORSO to Vec3(0f, 18f, 0f),
            SkinPart.RIGHT_ARM to Vec3(-4.02f - armHalf, 18f, 0f),
            SkinPart.LEFT_ARM to Vec3(4.02f + armHalf, 18f, 0f),
            SkinPart.RIGHT_LEG to Vec3(-2f, 6f, 0f),
            SkinPart.LEFT_LEG to Vec3(2f, 6f, 0f),
            SkinPart.PHONE to Vec3(0f, 0f, 0f)
        )
    }

    Canvas(modifier = modifier) {
        val cw = size.width
        val ch = size.height
        if (cw <= 1f || ch <= 1f) return@Canvas

        val t = elapsed
        val jumpPhase = if (jumpTime >= 0f) (jumpTime / 0.55f).coerceIn(0f, 1f) else 0f
        val jumpArc = if (jumpTime >= 0f) sin(jumpPhase * Math.PI.toFloat()) else 0f
        val jumpY = if (mode == SkinMascotMode.SIT_PHONE) jumpArc * 3.0f else jumpArc * 5.2f

        val beat = t * (Math.PI.toFloat() / 0.65f)
        val side = sin(beat)
        val bounce = kotlin.math.abs(side)

        var tBodyX = 0f
        var tBodyY = jumpY
        var tBodyYaw = -8f
        var tBodyPitch = 6f
        var tTorsoRoll = 0f
        var tHeadX = 0f
        var tHeadZ = 0f
        var tRArmX = 0f
        var tLArmX = 0f
        var tRArmOutOverride: Float? = null
        var tLArmOutOverride: Float? = null
        var tRLegX = 0f
        var tLLegX = 0f
        var tRLegZ = 0f
        var tLLegZ = 0f
        var tRArmOutShift = 0f
        var tLArmOutShift = 0f
        var showPhone = false
        var phoneTap = 0f

        when (mode) {
            SkinMascotMode.JUMP -> {
                val armLift = 16f + bounce * 124f
                tBodyY = (jumpY + bounce * 6.4f).coerceAtMost(8.8f)
                tBodyYaw = -6f + side * 6f
                tHeadX = -bounce * 4f
                tHeadZ = side * 3f
                tLArmX = -armLift
                tRArmX = -armLift
                tLArmOutShift = 0.22f + bounce * 0.18f
                tRArmOutShift = 0.22f + bounce * 0.18f
                tRLegX = side * 10f
                tLLegX = -side * 10f
            }
            SkinMascotMode.DANCE -> {
                val lRaise = side * 0.5f + 0.5f
                val rRaise = 1f - lRaise
                tBodyX = side * 0.9f
                tBodyY = (jumpY + bounce * 2.2f).coerceAtMost(8.8f)
                tBodyYaw = -6f + side * 10f
                tTorsoRoll = side * 2.0f
                tHeadZ = -side * 4.5f
                tHeadX = bounce * 3.5f - 1.5f
                tLArmX = -(24f + lRaise * 116f)
                tRArmX = -(24f + rRaise * 116f)
                tLArmOutShift = 0.26f + lRaise * 0.16f
                tRArmOutShift = 0.26f + rRaise * 0.16f
                tRLegX = side * 14f
                tLLegX = -side * 14f
            }
            SkinMascotMode.CALM -> {
                tBodyY = jumpY + sin(beat * 0.5f) * 0.35f
                tBodyYaw = -8f + sin(beat * 0.25f) * 4f
                tHeadX = sin(beat * 0.5f) * 2.5f
            }
            SkinMascotMode.SIT_PHONE -> {
                showPhone = true
                val speed = if (phoneSmoking) 8.5f else 4.5f
                phoneTap = (sin(t * speed).coerceAtLeast(0f)) * 0.8f
                tBodyY = -5.2f + sin(t * if (phoneSmoking) 3.2f else 1.8f) * 0.25f + jumpArc * 2.6f
                tBodyYaw = -22f + sin(t * 0.6f) * 4f
                tBodyPitch = 10f
                tTorsoRoll = if (phoneSmoking) sin(t * 14f) * 0.9f else 0f
                tHeadX = (if (phoneSmoking) 24f else 22f) + sin(t * if (phoneSmoking) 5.0f else 1.8f) * 2.5f
                tHeadZ = sin(t * if (phoneSmoking) 4.0f else 0.9f) * if (phoneSmoking) 3.0f else 2.0f
                tRLegX = -86f
                tLLegX = -86f
                tRLegZ = -5f
                tLLegZ = 5f
                tRArmX = -58f + phoneTap * 2.0f
                tLArmX = -58f - phoneTap * 2.5f
                tRArmOutOverride = 0f
                tLArmOutOverride = 0f
                tRArmOutShift = deviceBundle.armOutShift
                tLArmOutShift = deviceBundle.armOutShift
            }
        }

        val lCos = cos(deg(tLArmX))
        val rCos = cos(deg(tRArmX))
        val tLArmZ = tLArmOutOverride ?: (if (lCos >= 0f) 7f * lCos else 24f * lCos)
        val tRArmZ = tRArmOutOverride ?: (-(if (rCos >= 0f) 7f * rCos else 24f * rCos))

        val blendK = 1f - exp(-lastDt * 12f)
        pose.blendTo(
            k = blendK,
            tBodyX = tBodyX,
            tBodyY = tBodyY,
            tBodyYaw = tBodyYaw,
            tBodyPitch = tBodyPitch,
            tTorsoRoll = tTorsoRoll,
            tHeadX = tHeadX,
            tHeadZ = tHeadZ,
            tRArmX = tRArmX,
            tLArmX = tLArmX,
            tRArmZ = tRArmZ,
            tLArmZ = tLArmZ,
            tRArmOutShift = tRArmOutShift,
            tLArmOutShift = tLArmOutShift,
            tRLegX = tRLegX,
            tLLegX = tLLegX,
            tRLegZ = tRLegZ,
            tLLegZ = tLLegZ,
            tCyFrac = if (mode == SkinMascotMode.SIT_PHONE) 0.58f else 0.61f,
            tShadowCyMul = if (mode == SkinMascotMode.SIT_PHONE) 14.5f else 16f,
            tShadowRxMul = if (mode == SkinMascotMode.SIT_PHONE) 8.4f else 6.8f,
            tShadowRyMul = if (mode == SkinMascotMode.SIT_PHONE) 2.5f else 1.9f
        )

        val bodyX = pose.bodyX
        val bodyY = pose.bodyY
        val bodyYaw = pose.bodyYaw
        val bodyPitch = pose.bodyPitch
        val torsoRoll = pose.torsoRoll
        val headX = pose.headX
        val headZ = pose.headZ
        val rArmX = pose.rArmX
        val lArmX = pose.lArmX
        val rArmZ = pose.rArmZ
        val lArmZ = pose.lArmZ
        val rArmOutShift = pose.rArmOutShift
        val lArmOutShift = pose.lArmOutShift
        val rLegX = pose.rLegX
        val lLegX = pose.lLegX
        val rLegZ = pose.rLegZ
        val lLegZ = pose.lLegZ

        val cx = cw * 0.5f
        val cy = ch * pose.cyFrac
        val scale = min(cw / 30f, ch / 48f)
        val camDist = 88f

        val shadowFactor = if (mode == SkinMascotMode.SIT_PHONE) {
            0.95f
        } else {
            (1f - bodyY.coerceAtLeast(0f) / 22f).coerceIn(0.45f, 1f)
        }
        val shadowRx = scale * pose.shadowRxMul * shadowFactor
        val shadowRy = scale * pose.shadowRyMul * shadowFactor
        val shadowCx = cx + bodyX * scale
        val shadowCy = cy + pose.shadowCyMul * scale
        shadowPaint.color = android.graphics.Color.argb((76f * shadowFactor).toInt(), 0, 0, 0)

        val yawRad = deg(bodyYaw)
        val pitchRad = deg(bodyPitch)
        val cosY = cos(yawRad)
        val sinY = sin(yawRad)
        val cosP = cos(pitchRad)
        val sinP = sin(pitchRad)

        val torsoRollRad = deg(torsoRoll)
        val headXRad = deg(headX)
        val headZRad = deg(headZ)
        val rArmXRad = deg(rArmX)
        val rArmZRad = deg(rArmZ)
        val lArmXRad = deg(lArmX)
        val lArmZRad = deg(lArmZ)
        val rLegXRad = deg(rLegX)
        val lLegXRad = deg(lLegX)
        val rLegZRad = deg(rLegZ)
        val lLegZRad = deg(lLegZ)
        val phonePitchRad = deg(deviceBundle.pitchDeg)

        val phonePos = Vec3(0f, deviceBundle.posY - phoneTap * 0.12f, deviceBundle.posZ)

        fun transformPoint(p: Vec3, part: SkinPart): Vec3 {
            var q = when (part) {
                SkinPart.HEAD -> {
                    var h = rotateAroundPivotXZ(p, headPivot, headXRad, headZRad)
                    h = rotateAroundPivotXZ(h, hipPivot, 0f, torsoRollRad)
                    h
                }
                SkinPart.TORSO -> rotateAroundPivotXZ(p, hipPivot, 0f, torsoRollRad)
                SkinPart.RIGHT_ARM -> {
                    var a = rotateAroundPivotXZ(p, rightArmPivot, rArmXRad, rArmZRad)
                    a = Vec3(a.x - rArmOutShift, a.y, a.z)
                    a = rotateAroundPivotXZ(a, hipPivot, 0f, torsoRollRad)
                    a
                }
                SkinPart.LEFT_ARM -> {
                    var a = rotateAroundPivotXZ(p, leftArmPivot, lArmXRad, lArmZRad)
                    a = Vec3(a.x + lArmOutShift, a.y, a.z)
                    a = rotateAroundPivotXZ(a, hipPivot, 0f, torsoRollRad)
                    a
                }
                SkinPart.RIGHT_LEG -> rotateAroundPivotXZ(p, rightLegPivot, rLegXRad, rLegZRad)
                SkinPart.LEFT_LEG -> rotateAroundPivotXZ(p, leftLegPivot, lLegXRad, lLegZRad)
                SkinPart.PHONE -> {
                    val pr = rotateVecX(p, phonePitchRad)
                    Vec3(pr.x + phonePos.x, pr.y + phonePos.y, pr.z + phonePos.z)
                }
            }
            q = Vec3(q.x + bodyX, q.y + bodyY, q.z)
            return q
        }

        fun transformNormal(n: Vec3, part: SkinPart): Vec3 {
            return when (part) {
                SkinPart.HEAD -> {
                    var v = rotateVecX(n, headXRad)
                    v = rotateVecZ(v, headZRad)
                    rotateVecZ(v, torsoRollRad)
                }
                SkinPart.TORSO -> rotateVecZ(n, torsoRollRad)
                SkinPart.RIGHT_ARM -> {
                    var v = rotateVecX(n, rArmXRad)
                    v = rotateVecZ(v, rArmZRad)
                    rotateVecZ(v, torsoRollRad)
                }
                SkinPart.LEFT_ARM -> {
                    var v = rotateVecX(n, lArmXRad)
                    v = rotateVecZ(v, lArmZRad)
                    rotateVecZ(v, torsoRollRad)
                }
                SkinPart.RIGHT_LEG -> {
                    val v = rotateVecX(n, rLegXRad)
                    rotateVecZ(v, rLegZRad)
                }
                SkinPart.LEFT_LEG -> {
                    val v = rotateVecX(n, lLegXRad)
                    rotateVecZ(v, lLegZRad)
                }
                SkinPart.PHONE -> rotateVecX(n, phonePitchRad)
            }
        }

        fun projectZ(p: Vec3): Float {
            val rz0 = -p.x * sinY + p.z * cosY
            val py = p.y - 16f
            return py * sinP + rz0 * cosP
        }

        val partDepth = HashMap<SkinPart, Float>(8)
        for ((part, center) in partCenters) {
            if (part == SkinPart.PHONE && !showPhone) continue
            partDepth[part] = projectZ(transformPoint(center, part))
        }

        val totalFaces = model.faces.size + if (showPhone) phoneModel.faces.size else 0
        val visible = ArrayList<ProjectedFace>(totalFaces)
        var phoneBackProjected: ProjectedFace? = null
        var phoneBackNz = 0f

        fun collectFaces(srcFaces: List<SkinFace>) {
            for (face in srcFaces) {
                val dst = FloatArray(8)
                var zSum = 0f
                for (i in 0 until 4) {
                    val p = transformPoint(face.corners[i], face.part)
                    val rx = p.x * cosY + p.z * sinY
                    val rz0 = -p.x * sinY + p.z * cosY
                    val py = p.y - 16f
                    val ry = py * cosP - rz0 * sinP
                    val rz = py * sinP + rz0 * cosP
                    val denom = (camDist - rz).coerceAtLeast(10f)
                    val factor = scale * camDist / denom
                    dst[i * 2] = cx + rx * factor
                    dst[i * 2 + 1] = cy - ry * factor
                    zSum += rz
                }
                val ax = dst[2] - dst[0]
                val ay = dst[3] - dst[1]
                val bx = dst[6] - dst[0]
                val by = dst[7] - dst[1]
                val cross = ax * by - ay * bx
                if (cross <= 0.1f) continue

                val ln = transformNormal(face.normal, face.part)
                val nx = ln.x * cosY + ln.z * sinY
                val nz0 = -ln.x * sinY + ln.z * cosY
                val ny = ln.y * cosP - nz0 * sinP
                val nz = ln.y * sinP + nz0 * cosP
                val dot = (nx * lightDir.x + ny * lightDir.y + nz * lightDir.z).coerceIn(0f, 1f)
                val baseShade = if (face.part == SkinPart.PHONE) 0.85f + 0.15f * dot else 0.72f + 0.28f * dot
                val avgZ = zSum * 0.25f
                val pf = ProjectedFace(face, dst, avgZ, baseShade, partDepth[face.part] ?: avgZ)
                if (face.part == SkinPart.PHONE && face.isOuter) {
                    phoneBackProjected = pf
                    phoneBackNz = nz
                }
                visible.add(pf)
            }
        }

        collectFaces(model.faces)
        if (showPhone) {
            collectFaces(phoneModel.faces)
        }

        visible.sortWith(
            compareBy<ProjectedFace> { it.partZ }
                .thenBy { if (it.face.isOuter) 1 else 0 }
                .thenBy { it.avgZ }
        )

        drawIntoCanvas { canvas ->
            val nc = canvas.nativeCanvas
            nc.drawOval(
                shadowCx - shadowRx,
                shadowCy - shadowRy,
                shadowCx + shadowRx,
                shadowCy + shadowRy,
                shadowPaint
            )
            for (pf in visible) {
                val bmp = pf.face.bitmap
                if (bmp.isRecycled) continue
                val bw = bmp.width.toFloat()
                val bh = bmp.height.toFloat()
                srcPts[0] = 0f
                srcPts[1] = 0f
                srcPts[2] = bw
                srcPts[3] = 0f
                srcPts[4] = bw
                srcPts[5] = bh
                srcPts[6] = 0f
                srcPts[7] = bh
                if (!polyMatrix.setPolyToPoly(srcPts, 0, pf.dstPts, 0, 4)) continue
                val s = pf.shade
                paint.colorFilter = if (s < 0.995f) {
                    val cm = ColorMatrix().apply { setScale(s, s, s, 1f) }
                    ColorMatrixColorFilter(cm)
                } else {
                    null
                }
                nc.drawBitmap(bmp, polyMatrix, paint)
            }
            if (showPhone && deviceBundle.hasGlow && glowOverlay != null && !glowOverlay.isRecycled && phoneBackProjected != null) {
                val bf = phoneBackProjected!!
                glowOverlay.eraseColor(0)
                val pulse = 0.76f + 0.24f * sin(t * 3.1f)
                val sweep = t * 0.38f
                val leds = deviceBundle.glowLeds
                for (i in leds.indices) {
                    val led = leds[i]
                    val baseColor = samplePixelGlowColor(sweep + i / leds.size.toFloat())
                    val a = (255f * pulse).toInt().coerceIn(0, 255)
                    val col = (a shl 24) or (baseColor and 0x00FFFFFF)
                    glowOverlay.setPixel(led[0], led[1], col)
                }

                val hw = deviceBundle.width * 0.5f
                val hh = deviceBundle.height * 0.5f
                val hd = deviceBundle.depth * 0.5f
                val u = deviceBundle.glowCenterX / deviceBundle.glowW.toFloat()
                val v = deviceBundle.glowCenterY / deviceBundle.glowH.toFloat()
                val gp = transformPoint(Vec3(-hw + deviceBundle.width * u, hh - deviceBundle.height * v, hd), SkinPart.PHONE)
                val grx = gp.x * cosY + gp.z * sinY
                val grz0 = -gp.x * sinY + gp.z * cosY
                val gpy = gp.y - 16f
                val gry = gpy * cosP - grz0 * sinP
                val grz = gpy * sinP + grz0 * cosP
                val gFactor = scale * camDist / (camDist - grz).coerceAtLeast(10f)
                val hx = cx + grx * gFactor
                val hy = cy - gry * gFactor
                val haloVisibility = phoneBackNz.coerceIn(0f, 1f)
                val haloColor = samplePixelGlowColor(sweep)
                val haloRadius = scale * (deviceBundle.glowHaloMul + 0.35f * pulse)
                val haloAlpha = (145f * pulse * haloVisibility).toInt().coerceIn(0, 255)
                if (haloAlpha > 4) {
                    glowPaint.shader = RadialGradient(
                        hx, hy, haloRadius,
                        intArrayOf(
                            (haloAlpha shl 24) or (haloColor and 0x00FFFFFF),
                            ((haloAlpha / 3) shl 24) or (haloColor and 0x00FFFFFF),
                            0x00000000
                        ),
                        floatArrayOf(0f, 0.52f, 1f),
                        Shader.TileMode.CLAMP
                    )
                    nc.drawCircle(hx, hy, haloRadius, glowPaint)
                    glowPaint.shader = null
                }

                val gw = deviceBundle.glowW.toFloat()
                val gh = deviceBundle.glowH.toFloat()
                srcPts[0] = 0f
                srcPts[1] = 0f
                srcPts[2] = gw
                srcPts[3] = 0f
                srcPts[4] = gw
                srcPts[5] = gh
                srcPts[6] = 0f
                srcPts[7] = gh
                if (polyMatrix.setPolyToPoly(srcPts, 0, bf.dstPts, 0, 4)) {
                    nc.drawBitmap(glowOverlay, polyMatrix, ledPaint)
                }
            }
            if (showPhone && phoneSmoking) {
                val pCenter = Vec3(phonePos.x + bodyX, phonePos.y + bodyY, phonePos.z)
                val prx = pCenter.x * cosY + pCenter.z * sinY
                val prz0 = -pCenter.x * sinY + pCenter.z * cosY
                val ppy = pCenter.y - 16f
                val pry = ppy * cosP - prz0 * sinP
                val prz = ppy * sinP + prz0 * cosP
                val pFactor = scale * camDist / (camDist - prz).coerceAtLeast(10f)
                val baseX = cx + prx * pFactor
                val baseY = cy - pry * pFactor

                for (i in 0 until 12) {
                    val phase = ((t * 0.72f + i * 0.0833f) % 1f)
                    val sway = sin(t * 3.1f + i * 1.7f) * scale * (1.2f + phase * 2.6f)
                    val sx = baseX + ((i % 3) - 1) * scale * 2.1f + sway
                    val sy = baseY - scale * (1.8f + phase * 15.5f)
                    val halfSize = scale * (0.85f + phase * 1.7f)
                    val alpha = ((1f - phase) * (1f - phase * 0.4f) * 155f).toInt().coerceIn(0, 255)
                    val shade = (155 + (phase * 70).toInt()).coerceIn(0, 235)
                    shadowPaint.color = android.graphics.Color.argb(alpha, shade, shade, shade + 6)
                    nc.drawRect(sx - halfSize, sy - halfSize, sx + halfSize, sy + halfSize, shadowPaint)
                }

                for (i in 0 until 5) {
                    val phase = ((t * 1.15f + i * 0.2f) % 1f)
                    val ex = baseX + sin(t * 6f + i * 2.4f) * scale * 2.6f
                    val ey = baseY - scale * (1.4f + phase * 9.5f)
                    val er = scale * (0.38f * (1f - phase * 0.5f))
                    val alpha = ((1f - phase) * 240f).toInt().coerceIn(0, 255)
                    shadowPaint.color = android.graphics.Color.argb(alpha, 255, 130 + (i * 20).coerceAtMost(90), 30)
                    nc.drawRect(ex - er, ey - er, ex + er, ey + er, shadowPaint)
                }
            }
        }
    }
}
