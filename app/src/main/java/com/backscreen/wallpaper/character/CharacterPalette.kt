package com.backscreen.wallpaper.character

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import com.backscreen.wallpaper.core.BackScreen
import com.backscreen.wallpaper.rear.RearHostActivity
import org.json.JSONObject
import java.io.RandomAccessFile
import java.util.concurrent.Executors
import kotlin.math.max

internal object CharacterPalette {
    val defaultAccent = 0xffa9defb.toInt()
    private val worker = Executors.newSingleThreadExecutor()
    private val pending = mutableSetOf<String>()

    private fun prefs(context: Context) = context.getSharedPreferences("character_palette", Context.MODE_PRIVATE)
    private fun key(model: CharacterModel) = model.id + "_" + model.gitBlob.take(8)

    fun accent(context: Context): Int? {
        val model = CharacterModels.selected(context) ?: return null
        val value = prefs(context).getInt(key(model), 0)
        return value.takeUnless { it == 0 }
    }

    fun prepare(context: Context) {
        val model = CharacterModels.selected(context) ?: return
        val key = key(model)
        if (prefs(context).contains(key) || !pending.add(key)) return
        val app = context.applicationContext
        worker.execute {
            val color = runCatching { sample(app, model) }.getOrNull() ?: defaultAccent
            BackScreen.mainHandler.post {
                pending.remove(key)
                prefs(app).edit().putInt(key, color).apply()
                RearHostActivity.paletteChanged()
            }
        }
    }

    private fun sample(context: Context, model: CharacterModel): Int? =
        RandomAccessFile(CharacterModels.file(context, model), "r").use { file ->
            fun littleInt() = Integer.reverseBytes(file.readInt())
            if (file.readInt() != 0x676c5446 || littleInt() != 2) return null
            if (littleInt().toLong() != file.length()) return null
            val length = littleInt()
            if (file.readInt() != 0x4a534f4e || length !in 1..(4 * 1024 * 1024)) return null
            val json = JSONObject(ByteArray(length).also(file::readFully).toString(Charsets.UTF_8).trim())
            val binLength = littleInt().toLong()
            if (file.readInt() != 0x42494e00 || binLength <= 0) return null
            val start = file.filePointer
            val images = json.optJSONArray("images") ?: return null
            val views = json.optJSONArray("bufferViews") ?: return null
            val histogram = FloatArray(24)
            val hsv = FloatArray(3)
            for (i in 0 until minOf(images.length(), 10)) {
                val image = images.optJSONObject(i) ?: continue
                val view = views.optJSONObject(image.optInt("bufferView", -1)) ?: continue
                val offset = view.optLong("byteOffset", 0)
                val size = view.optInt("byteLength", -1)
                if (offset < 0 || size !in 1..(8 * 1024 * 1024) || offset + size > binLength) continue
                file.seek(start + offset)
                val data = ByteArray(size).also(file::readFully)
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(data, 0, size, options)
                options.inSampleSize = max(1, max(options.outWidth, options.outHeight) / 56)
                options.inJustDecodeBounds = false
                val bitmap = BitmapFactory.decodeByteArray(data, 0, size, options) ?: continue
                try {
                    for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) {
                        val pixel = bitmap.getPixel(x, y)
                        if (Color.alpha(pixel) < 200) continue
                        Color.colorToHSV(pixel, hsv)
                        val (hue, saturation, value) = hsv
                        if (saturation < .26f || value < .30f || (hue in 12f..44f && saturation < .59f)) continue
                        histogram[(hue / 15).toInt().coerceIn(0, 23)] += saturation * saturation * value
                    }
                } finally {
                    bitmap.recycle()
                }
            }
            val bin = histogram.indices.maxBy { histogram[it] + .4f * (histogram[(it + 23) % 24] + histogram[(it + 1) % 24]) }
            if (histogram[bin] <= 0f) return null
            Color.HSVToColor(floatArrayOf(bin * 15f + 7.5f, .54f, .98f))
        }
}
