package com.example.fotografduzenleyici.scan

import android.content.Context
import android.graphics.Bitmap
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.math.sqrt

/**
 * MobileFaceNet (112x112 RGB -> 192 boyutlu embedding).
 * Önişleme: (piksel - 128) / 128. Çıktı L2-normalize edilir, böylece iki yüzün
 * benzerliği (kosinüs) basit bir nokta çarpımına eşit olur.
 */
class FaceEmbedder(context: Context) : AutoCloseable {

    private val interpreter: Interpreter
    private val input = ByteBuffer.allocateDirect(SIZE * SIZE * 3 * 4).order(ByteOrder.nativeOrder())
    private val pixels = IntArray(SIZE * SIZE)

    init {
        val fd = context.assets.openFd(MODEL_FILE)
        val model = FileInputStream(fd.fileDescriptor).channel.map(
            FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength
        )
        interpreter = Interpreter(model, Interpreter.Options().setNumThreads(4))
    }

    /** [face] tam olarak 112x112 olmalı. */
    @Synchronized
    fun embed(face: Bitmap): FloatArray {
        require(face.width == SIZE && face.height == SIZE) { "Yüz 112x112 olmalı" }
        face.getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
        input.rewind()
        for (p in pixels) {
            input.putFloat((((p shr 16) and 0xFF) - 128f) / 128f)
            input.putFloat((((p shr 8) and 0xFF) - 128f) / 128f)
            input.putFloat(((p and 0xFF) - 128f) / 128f)
        }
        input.rewind()
        val output = Array(1) { FloatArray(DIM) }
        interpreter.run(input, output)
        return l2Normalize(output[0])
    }

    override fun close() = interpreter.close()

    companion object {
        const val SIZE = 112
        const val DIM = 192
        private const val MODEL_FILE = "mobilefacenet.tflite"

        fun l2Normalize(v: FloatArray): FloatArray {
            var sum = 0f
            for (x in v) sum += x * x
            val norm = sqrt(sum).coerceAtLeast(1e-10f)
            return FloatArray(v.size) { v[it] / norm }
        }
    }
}
