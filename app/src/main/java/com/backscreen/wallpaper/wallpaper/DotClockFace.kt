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
    AMBER(R.string.dot_theme_amber, 0xFFFFCE87.toInt(), 0xFF74440C.toInt()),
    CUSTOM(R.string.dot_theme_custom, 0xFF9CB9FF.toInt(), 0xFF2E437B.toInt());

    fun accent(ink: Int, rgb: Int? = null): Int {
        val lightInk = ColorUtils.calculateLuminance(ink) > 0.4
        if (this != CUSTOM || rgb == null) return if (lightInk) onDark else onLight
        val card = if (lightInk) 0xFF101D2C.toInt() else 0xFFF6F8FC.toInt()
        for (step in 0..10) {
            val candidate = ColorUtils.blendARGB(rgb, ink, step / 10f)
            if (ColorUtils.calculateContrast(candidate, card) >= 3.0) return candidate
        }
        return ink
    }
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
    private val cardBounds = RectF(1f, 247f, WIDTH - 1f, HEIGHT - 1f)
    private var time = ""
    private val date = DotLine(2f, 197f, end = 231f)
    private val weather = DotLine(66f, 303f, fontSize = 15f, end = 218f)
    private val location = DotLine(66f, 337f, dotSize = 1.65f, fontSize = 12f, end = 218f)
    private val battery = DotLine(233f, 338f, dotSize = 1.8f, fontSize = 14f, end = 298f, centered = true)
    private val period = DotLine(235f, 197f, dotSize = 1.65f, fontSize = 12f)
    private var batteryLevel: Int? = null
    private var kind: WeatherKind? = null
    private var ink = 0xFFE9F2FF.toInt()
    private var accent = ink

    fun show(time: String, date: String, weather: String, kind: WeatherKind?, batteryLevel: Int?,
             period: String = "", location: String = ""): Boolean {
        val battery = batteryLevel?.let { context.getString(R.string.percent, it) } ?: "—"
        val changed = this.date.set(date) or this.weather.set(weather) or this.location.set(location) or
            this.battery.set(battery) or this.period.set(period)
        if (!changed && this.time == time && this.kind == kind && this.batteryLevel == batteryLevel) return false
        this.time = time
        this.kind = kind
        this.batteryLevel = batteryLevel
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
                pattern(canvas, DIGITS[digit], x, 69f, DigitGrid, ink)
                x += 62f
            } else if (character == ':') {
                block.color = accent
                canvas.drawCircle(x + 4f, 94f, 4f, block)
                canvas.drawCircle(x + 4f, 116f, 4f, block)
                x += 24f
            }
        }
        date.draw(canvas, ink)
        period.draw(canvas, accent)
        drawCard(canvas)
        pattern(canvas, (kind ?: WeatherKind.UNKNOWN).rows, 13f, 286f, IconGrid, accent)
        weather.draw(canvas, ink)
        location.draw(canvas, ColorUtils.blendARGB(ink, accent, 0.55f))
        drawBattery(canvas)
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
        canvas.drawLine(225f, 270f, 225f, 342f, card)
    }

    private fun drawBattery(canvas: Canvas) {
        val left = 241f
        val top = 278f
        pattern(canvas, BATTERY, left, top, IconGrid, accent)
        val filled = ((batteryLevel ?: 0) * 9 + 50) / 100
        for (column in 0 until 9) {
            block.color = if (column < filled) accent else ColorUtils.setAlphaComponent(accent, 55)
            val x = left + (3 + column) * IconGrid.x + IconGrid.radius
            for (row in 2..6) {
                val y = top + row * IconGrid.y + IconGrid.radius
                canvas.drawCircle(x, y, IconGrid.radius, block)
            }
        }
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
        private val centered: Boolean = false,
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
            val offset = if (centered) (columns - text.measureText(value)) / 2f else 0f
            Canvas(image).drawText(value, offset, 16f, text)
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
        const val HEIGHT = 367f
        private const val TEXT_PITCH = 2.2f
        private val DigitGrid = Grid(10.6f, 11f, 4.25f)
        private val IconGrid = Grid(3.35f, 3.35f, 1.26f)
        private val BATTERY = arrayOf(
            ".############...", "##..........##..", "#............#..",
            "#............###", "#............#.#", "#............###",
            "#............#..", "##..........##..", ".############...",
        )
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
