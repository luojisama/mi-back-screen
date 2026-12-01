package com.backscreen.wallpaper.wallpaper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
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
    private val block = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val card = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cardBounds = RectF(1f, 198f, WIDTH - 1f, HEIGHT - 1f)
    private var time = ""
    private val date = DotLine(2f, 163f, end = 231f)
    private val weather = DotLine(56f, 235f, fontSize = 15f, end = 223f)
    private val location = DotLine(56f, 265f, dotSize = 1.55f, fontSize = 11f, end = 220f)
    private val battery = DotLine(235f, 265f, dotSize = 1.7f, fontSize = 13f, end = 294f)
    private val period = DotLine(235f, 163f, dotSize = 1.65f, fontSize = 12f)
    private var kind: WeatherKind? = null
    private var ink = 0xFFE9F2FF.toInt()
    private var accent = ink

    fun show(time: String, date: String, weather: String, kind: WeatherKind?, battery: String,
             period: String = "", location: String = ""): Boolean {
        val changed = this.date.set(date) or this.weather.set(weather) or this.location.set(location) or
            this.battery.set(battery) or this.period.set(period)
        if (!changed && this.time == time && this.kind == kind) return false
        this.time = time
        this.kind = kind
        contentDescription = listOf(listOf(time, period).filter(String::isNotEmpty).joinToString(" "),
            date, weather, location, battery).joinToString("\n")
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
        block.color = accent
        canvas.drawRect(2f, 5f, 38f, 9f, block)
        var x = 14f
        for (character in time) {
            val digit = character.digitToIntOrNull()
            if (digit != null) {
                pattern(canvas, DIGITS[digit], x, 53f, DigitGrid, ink)
                x += 62f
            } else if (character == ':') {
                block.color = accent
                canvas.drawCircle(x + 4f, 78f, 4f, block)
                canvas.drawCircle(x + 4f, 100f, 4f, block)
                x += 24f
            }
        }
        date.draw(canvas, ink)
        period.draw(canvas, accent)
        drawCard(canvas)
        pattern(canvas, (kind ?: WeatherKind.UNKNOWN).rows, 17f, 227f, IconGrid, accent)
        weather.draw(canvas, ink)
        location.draw(canvas, ColorUtils.blendARGB(ink, accent, 0.55f))
        pattern(canvas, BATTERY, 246f, 217f, BatteryGrid, accent)
        battery.draw(canvas, accent)
        canvas.restore()
    }

    private fun drawCard(canvas: Canvas) {
        card.style = Paint.Style.FILL
        card.color = if (ColorUtils.calculateLuminance(ink) > 0.4) 0xE6101D2C.toInt() else 0xEEF6F8FC.toInt()
        canvas.drawRoundRect(cardBounds, 14f, 14f, card)
        card.style = Paint.Style.STROKE
        card.strokeWidth = 1f
        card.color = ColorUtils.setAlphaComponent(accent, 96)
        canvas.drawRoundRect(cardBounds, 14f, 14f, card)
        canvas.drawLine(229f, 215f, 229f, 269f, card)
    }

    private fun pattern(canvas: Canvas, rows: Array<out String>, x: Float, y: Float, grid: Grid, color: Int) {
        block.color = color
        rows.forEachIndexed { row, pixels ->
            pixels.forEachIndexed { column, pixel ->
                if (pixel == '#') {
                    val left = x + column * grid.x
                    val top = y + row * grid.y
                    canvas.drawCircle(left + grid.radius, top + grid.radius, grid.radius, block)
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

    private data class Grid(val x: Float, val y: Float, val radius: Float)

    companion object {
        const val WIDTH = 307f
        const val HEIGHT = 285f
        private const val TEXT_PITCH = 2.2f
        private val DigitGrid = Grid(10.6f, 11f, 4.25f)
        private val IconGrid = Grid(4.8f, 4.8f, 1.8f)
        private val BatteryGrid = Grid(4.2f, 3.8f, 1.4f)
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
