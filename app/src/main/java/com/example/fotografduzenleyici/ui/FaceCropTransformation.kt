package com.example.fotografduzenleyici.ui

import android.graphics.Bitmap
import coil.size.Size
import coil.transform.Transformation
import kotlin.math.max

/** Fotoğraftan, normalize (0..1) yüz kutusunun etrafını biraz payla keser. */
class FaceCropTransformation(
    private val left: Float,
    private val top: Float,
    private val right: Float,
    private val bottom: Float,
) : Transformation {

    override val cacheKey: String = "face_crop_${left}_${top}_${right}_$bottom"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val w = input.width.toFloat()
        val h = input.height.toFloat()
        val side = max((right - left) * w, (bottom - top) * h) * 1.5f
        val cx = (left + right) / 2f * w
        val cy = (top + bottom) / 2f * h
        val x0 = (cx - side / 2f).coerceIn(0f, w - 1f)
        val y0 = (cy - side / 2f).coerceIn(0f, h - 1f)
        val x1 = (cx + side / 2f).coerceIn(x0 + 1f, w)
        val y1 = (cy + side / 2f).coerceIn(y0 + 1f, h)
        return Bitmap.createBitmap(input, x0.toInt(), y0.toInt(), (x1 - x0).toInt(), (y1 - y0).toInt())
    }
}
