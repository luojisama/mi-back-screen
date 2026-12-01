package com.backscreen.wallpaper.wallpaper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View
import androidx.core.graphics.ColorUtils
import com.backscreen.wallpaper.R

enum class DotTheme(val label: Int, private val onDark: Int, private val onLight: Int) {
    AUTO(R.string.colour_auto, 0xFF9CB9FF.toInt(), 0xFF2E437B.toInt()),
    ICE(R.string.dot_theme_ice, 0xFF82DCFF.toInt(), 0xFF00566F.toInt()),
    ROSE(R.string.dot_theme_rose, 0xFFFF9BC8.toInt(), 0xFF892358.toInt()),
    VIOLET(R.string.dot_theme_violet, 0xFFC4ABFF.toInt(), 0xFF52328A.toInt()),
    MINT(R.string.dot_theme_mint, 0xFF8BEBBF.toInt(), 0xFF165B4C.toInt()),
    AMBER(R.string.dot_theme_amber, 0xFFFFCE87.toInt(), 0xFF74440C.toInt());

    fun accent(ink: Int) = if (ColorUtils.calculateLuminance(ink) > 0.4) onDark else onLight
}

enum class DotTimeFormat(val label: Int) {
    SYSTEM(R.string.dot_time_system),
    TWELVE(R.string.dot_time_twelve),
    TWENTY_FOUR(R.string.dot_time_twenty_four),
}

/** Scales the same pixel grid and text together in the wallpaper preview and on the panel. */
internal class DotClockFace(context: Context) : View(context) {
    private val block = Paint()
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private var time = ""
    private val date = DotLine(2f, 136f, end = 217f)
    private val weather = DotLine(40f, 191f)
    private val battery = DotLine(40f, 241f)
    private val period = DotLine(225f, 136f, dotSize = 1.65f, fontSize = 12f)
    private var kind: WeatherKind? = null
    private var ink = 0xFFE9F2FF.toInt()
    private var accent = ink

    fun show(time: String, date: String, weather: String, kind: WeatherKind?, battery: String, period: String = ""): Boolean {
        val changed = this.date.set(date) or this.weather.set(weather) or this.battery.set(battery) or this.period.set(period)
        if (!changed && this.time == time && this.kind == kind) return false
        this.time = time
        this.kind = kind
        contentDescription = listOf(listOf(time, period).filter(String::isNotEmpty).joinToString(" "), date, weather, battery).joinToString("\n")
        invalidate()
        return true
    }

    fun tint(color: Int, highlighted: Int) {
        if (ink == color && accent == highlighted) return
        ink = color
        accent = highlighted
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.save()
        canvas.scale(width / WIDTH, height / HEIGHT)
        var x = 2f
        for (character in time) {
            val digit = character.digitToIntOrNull()
            if (digit != null) {
                pattern(canvas, DIGITS[digit], x, 5f, DigitGrid, ink)
                x += 60f
            } else if (character == ':') {
                block.color = accent
                canvas.drawRect(x, 28f, x + 8f, 36f, block)
                canvas.drawRect(x, 52f, x + 8f, 60f, block)
                x += 20f
            }
        }
        date.draw(canvas, ink)
        period.draw(canvas, accent)
        block.color = ColorUtils.setAlphaComponent(accent, 100)
        for (column in 0 until 44) {
            val left = 2f + column * 6f
            canvas.drawRect(left, 152f, left + 3f, 154f, block)
        }
        pattern(canvas, (kind ?: WeatherKind.UNKNOWN).rows, 2f, 163f, IconGrid, accent)
        weather.draw(canvas, accent)
        pattern(canvas, BATTERY, 2f, 214f, IconGrid, accent)
        battery.draw(canvas, accent)
        canvas.restore()
    }

    private fun pattern(canvas: Canvas, rows: Array<out String>, x: Float, y: Float, grid: Grid, color: Int) {
        block.color = color
        rows.forEachIndexed { row, pixels ->
            pixels.forEachIndexed { column, pixel ->
                if (pixel == '#') {
                    val left = x + column * grid.x
                    val top = y + row * grid.y
                    canvas.drawRect(left, top, left + grid.size, top + grid.size, block)
                }
            }
        }
    }

    /** Rasterise localised text into small, spaced dots whenever the value changes. */
    private inner class DotLine(
        private val x: Float,
        private val baseline: Float,
        private val dotSize: Float = 1.85f,
        private val fontSize: Float = 16f,
        end: Float = WIDTH - 2f,
    ) {
        private val columns = ((end - x) / TEXT_PITCH).toInt()
        private var value = ""
        private var mask = IntArray(0)

        fun set(value: String): Boolean {
            if (this.value == value) return false
            this.value = value
            if (value.isEmpty()) {
                mask = IntArray(0)
                return true
            }
            text.color = Color.WHITE
            text.textSize = fontSize
            val measured = text.measureText(value)
            if (measured > columns - 2) text.textSize *= (columns - 2) / measured
            val image = Bitmap.createBitmap(columns, 22, Bitmap.Config.ARGB_8888)
            Canvas(image).drawText(value, 0f, 16f, text)
            mask = IntArray(image.width * image.height)
            image.getPixels(mask, 0, columns, 0, 0, image.width, image.height)
            image.recycle()
            return true
        }

        fun draw(canvas: Canvas, color: Int) {
            mask.forEachIndexed { index, pixel ->
                val opacity = Color.alpha(pixel)
                if (opacity >= 48) {
                    block.color = ColorUtils.setAlphaComponent(color, (100 + opacity * 155 / 255))
                    val left = x + (index % columns) * TEXT_PITCH
                    val top = baseline + (index / columns - 16) * TEXT_PITCH
                    canvas.drawRect(left, top, left + dotSize, top + dotSize, block)
                }
            }
        }
    }

    private data class Grid(val x: Float, val y: Float, val size: Float)

    companion object {
        const val WIDTH = 280f
        const val HEIGHT = 266f
        private const val TEXT_PITCH = 2.2f
        private val DigitGrid = Grid(10f, 12f, 8.4f)
        private val IconGrid = Grid(4.3f, 4.3f, 3.3f)
        private val BATTERY = arrayOf(".......", "######.", "#....##", "#.##.##", "#....##", "######.", ".......")
        private val DIGITS = arrayOf(
            arrayOf(".###.", "##.##", "##.##", "##.##", "##.##", "##.##", ".###."),
            arrayOf("..##.", ".###.", "..##.", "..##.", "..##.", "..##.", ".####"),
            arrayOf(".###.", "##.##", "...##", "..##.", ".##..", "##...", "#####"),
            arrayOf("####.", "...##", "...##", ".###.", "...##", "...##", "####."),
            arrayOf("...##", "..###", ".####", "##.##", "#####", "...##", "...##"),
            arrayOf("#####", "##...", "##...", "####.", "...##", "##.##", ".###."),
            arrayOf(".###.", "##...", "##...", "####.", "##.##", "##.##", ".###."),
            arrayOf("#####", "...##", "..##.", "..##.", ".##..", ".##..", ".##.."),
            arrayOf(".###.", "##.##", "##.##", ".###.", "##.##", "##.##", ".###."),
            arrayOf(".###.", "##.##", "##.##", ".####", "...##", "...##", ".###."),
        )
    }
}
