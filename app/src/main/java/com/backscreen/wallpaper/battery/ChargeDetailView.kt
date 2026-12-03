package com.backscreen.wallpaper.battery

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import android.util.LruCache
import android.view.View
import androidx.core.graphics.ColorUtils
import com.backscreen.wallpaper.R
import com.backscreen.wallpaper.character.CharacterPalette
import com.backscreen.wallpaper.wallpaper.WallpaperSettings
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** One drawing surface keeps the typography and chart aligned at the rear panel's pixel density. */
internal class ChargeDetailView(context: Context) : View(context) {
    private var fields = BatterySettings.detailFields(context)
    private var style = BatterySettings.detailStyle(context)
    private var data: ChargeDetails? = null
    private var accent = defaultAccent(context)
    private val ink = Color.rgb(240, 245, 252)
    private val muted = Color.rgb(169, 187, 209)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val curve = Path()
    private val fill = Path()
    private val dots = LruCache<Glyph, FloatArray>(96)

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    fun configure(color: Int) {
        val nextStyle = BatterySettings.detailStyle(context)
        val nextFields = BatterySettings.detailFields(context)
        val nextColor = if (ColorUtils.calculateContrast(color, PANEL) >= 4.5) color
            else ColorUtils.blendARGB(color, Color.WHITE, .61f)
        if (nextColor == accent && nextStyle == style && nextFields == fields) return
        accent = nextColor
        style = nextStyle
        fields = nextFields
        describe()
        invalidate()
    }

    fun show(details: ChargeDetails?) {
        if (data == details) return
        data = details
        describe()
        invalidate()
    }

    private fun describe() {
        val description = buildList {
            add(label(R.string.charge_details))
            add(status())
            for (field in fields) {
                if (field == ChargeField.CURVE) add(label(field.label))
                else add("${label(field.label)} ${value(field)}")
            }
        }.joinToString(" · ")
        if (contentDescription != description) contentDescription = description
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(BACKGROUND)
        val availableWidth = width - paddingLeft - paddingRight
        val availableHeight = height - paddingTop - paddingBottom
        val scale = min(availableWidth / WIDTH, availableHeight / HEIGHT)
        if (scale <= 0f) return
        canvas.save()
        canvas.translate(paddingLeft + (availableWidth - WIDTH * scale) / 2,
            paddingTop + (availableHeight - HEIGHT * scale) / 2)
        canvas.scale(scale, scale)
        drawHeader(canvas)

        val showPower = ChargeField.POWER in fields
        val showCurve = ChargeField.CURVE in fields
        val grid = fields.filter { it != ChargeField.LEVEL && it != ChargeField.POWER && it != ChargeField.CURVE }
        val hasHero = showPower || showCurve
        val heroBottom = if (grid.isEmpty()) 438f else 228f
        if (hasHero) {
            if (showPower) drawPrimary(canvas, ChargeField.POWER, if (showCurve) 254f else 620f, heroBottom)
            if (showCurve) drawChart(canvas, if (showPower) 270f else 20f, heroBottom)
        }
        if (grid.isNotEmpty()) drawGrid(canvas, grid, if (hasHero) heroBottom + GAP else 70f)
        if (!hasHero && grid.isEmpty()) {
            if (ChargeField.LEVEL in fields) drawPrimary(canvas, ChargeField.LEVEL, 620f, 438f)
            else text(canvas, label(R.string.charge_detail_empty), 34f, 171f, 26f, muted, 570f)
        }
        paint.color = withAlpha(accent, 102)
        canvas.drawRect(20f, 447f, 620f, 448f, paint)
        text(canvas, label(R.string.charge_detail_back), 20f, 475f, 19f, muted, 600f, center = true)
        canvas.restore()
    }

    private fun drawHeader(canvas: Canvas) {
        paint.color = accent
        canvas.drawRoundRect(20f, 16f, 25f, 48f, 2.5f, 2.5f, paint)
        text(canvas, label(R.string.charge_details), 35f, 42f, 31f, ink, 252f, bold = true)
        val battery = ChargeField.LEVEL in fields && fields.size > 1
        text(canvas, status(), 298f, 43f, 21f, accent, if (battery) 177f else 322f)
        if (battery) {
            val level = data?.readings?.level
            paint.color = withAlpha(accent, 44)
            canvas.drawRoundRect(493f, 15f, 620f, 52f, 10f, 10f, paint)
            if (level != null) {
                paint.color = accent
                canvas.drawRoundRect(500f, 43f, 500f + 113f * level / 100, 46f, 1.5f, 1.5f, paint)
            }
            text(canvas, value(ChargeField.LEVEL), 499f, 38f, 24f, ink, 114f, bold = true, center = true)
        }
    }

    private fun drawPrimary(canvas: Canvas, field: ChargeField, right: Float, bottom: Float) {
        card(canvas, 20f, 65f, right, bottom, true)
        val contentWidth = right - 60f
        paint.color = accent
        canvas.drawRoundRect(35f, 86f, 43f, 112f, 4f, 4f, paint)
        text(canvas, label(field.label), 54f, 107f, 23f, accent, contentWidth - 14)
        val centerY = (65f + bottom) / 2
        text(canvas, value(field), 38f, centerY + 49f, if (right > 400f) 85f else 58f,
            accent, right - 53f, bold = true)
    }

    private fun drawGrid(canvas: Canvas, grid: List<ChargeField>, top: Float) {
        val rows = (grid.size + 2) / 3
        val rowHeight = (438f - top - GAP * (rows - 1)) / rows
        var index = 0
        for (row in 0 until rows) {
            val columns = (grid.size - index + (rows - row - 1)) / (rows - row)
            val cellWidth = (600f - (columns - 1) * GAP) / columns
            val y = top + row * (rowHeight + GAP)
            repeat(columns) { column ->
                val x = 20f + column * (cellWidth + GAP)
                val field = grid[index++]
                card(canvas, x, y, x + cellWidth, y + rowHeight)
                val tint = when (field) {
                    ChargeField.CURRENT -> CURRENT
                    ChargeField.VOLTAGE -> VOLTAGE
                    ChargeField.TEMPERATURE -> TEMPERATURE
                    ChargeField.PEAK, ChargeField.AVERAGE, ChargeField.REMAINING -> accent
                    else -> ink
                }
                val middle = y + rowHeight / 2
                val spacious = rowHeight >= 120f
                val titleSize = if (spacious) 24f else 19f
                val valueSize = if (spacious) min(58f, rowHeight * .43f) else if (columns == 3) 27f else 31f
                text(canvas, label(field.label), x + 13f, middle - valueSize * .22f, titleSize, muted, cellWidth - 26f)
                text(canvas, value(field), x + 13f, middle + valueSize * .75f, valueSize,
                    tint, cellWidth - 26f, bold = true)
            }
        }
    }

    private fun drawChart(canvas: Canvas, left: Float, bottom: Float) {
        card(canvas, left, 65f, 620f, bottom)
        text(canvas, label(ChargeField.CURVE.label), left + 15f, 97f, 22f, ink, 589f - left, bold = true)
        val points = data?.curve.orEmpty()
        val valid = points.filter { it.watts != null }
        if (valid.isEmpty()) {
            text(canvas, label(R.string.charge_detail_no_samples), left + 15f, (65f + bottom) / 2 + 14f,
                22f, muted, 590f - left, center = true)
            return
        }
        val top = 111f
        val base = bottom - 31f
        val start = left + 60f
        val end = 601f
        val highest = max(5.0, ceil(valid.maxOf { it.watts!! } / 5.0) * 5.0)
        val lowest = min(0.0, -ceil(-valid.minOf { it.watts!! } / 5.0) * 5.0)
        val first = points.first().at
        val last = points.last().at
        val span = max(last - first, ChargeSession.SAMPLE_MS)
        val zero = top + (highest / (highest - lowest)).toFloat() * (base - top)
        fun y(w: Double) = top + ((highest - w) / (highest - lowest)).toFloat() * (base - top)
        for (tick in listOf(highest, lowest)) {
            paint.color = withAlpha(muted, 51)
            canvas.drawRect(start, y(tick), end, y(tick) + 1f, paint)
            text(canvas, format("%.0f W", tick), left + 8f, y(tick) + 5f, 15f, muted, 46f)
        }
        if (lowest < 0) {
            paint.color = withAlpha(muted, 76)
            canvas.drawRect(start, zero, end, zero + 1f, paint)
        }
        curve.rewind()
        fill.rewind()
        var previousAt: Long? = null
        var continuous = false
        var lastX = 0f
        var lastY = 0f
        for (point in points) {
            val watts = point.watts
            if (watts == null) {
                continuous = false
                continue
            }
            val x = if (valid.size == 1) end else start + (end - start) * (point.at - first).toFloat() / span
            val y = y(watts)
            if (continuous && previousAt?.let { point.at - it <= 35_000L } == true) {
                curve.lineTo(x, y)
                fill.lineTo(x, y)
            } else {
                if (previousAt != null) {
                    fill.lineTo(lastX, zero)
                    fill.close()
                }
                curve.moveTo(x, y)
                fill.moveTo(x, zero)
                fill.lineTo(x, y)
                paint.color = accent
                canvas.drawCircle(x, y, 2f, paint)
            }
            previousAt = point.at
            continuous = true
            lastX = x
            lastY = y
        }
        fill.lineTo(lastX, zero)
        fill.close()
        paint.shader = LinearGradient(0f, top, 0f, base,
            withAlpha(accent, 75), withAlpha(accent, 6), Shader.TileMode.CLAMP)
        canvas.drawPath(fill, paint)
        paint.shader = null
        paint.color = accent
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        canvas.drawPath(curve, paint)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(lastX, lastY, 4f, paint)
        if (last > first) text(canvas, "−${duration(span, seconds = true)}", start, bottom - 9f, 15f, muted, 126f)
        text(canvas, label(R.string.charge_detail_now), end - 54f, bottom - 9f, 15f, muted, 54f, right = true)
    }

    private fun card(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float, primary: Boolean = false) {
        paint.color = if (primary) ColorUtils.blendARGB(PANEL, accent, .10f) else PANEL
        canvas.drawRoundRect(left, top, right, bottom, 14f, 14f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.25f
        paint.color = if (primary) withAlpha(accent, 150) else withAlpha(muted, 55)
        canvas.drawRoundRect(left, top, right, bottom, 14f, 14f, paint)
        paint.style = Paint.Style.FILL
    }

    private fun status(): String {
        val reading = data?.readings ?: return label(R.string.charge_detail_no_samples)
        return label(if (reading.phase == ChargePhase.CHARGING && reading.wireless) R.string.charging_wireless
            else reading.phase.label)
    }

    private fun value(field: ChargeField): String {
        val details = data ?: return DASH
        val readings = details.readings
        return when (field) {
            ChargeField.LEVEL -> readings.level?.let { "$it%" }
            ChargeField.POWER -> readings.power?.let { format("%.1f W", it) }
            ChargeField.CURRENT -> readings.current?.let { format("%.2f A", it) }
            ChargeField.VOLTAGE -> readings.voltage?.let { format("%.2f V", it) }
            ChargeField.TEMPERATURE -> readings.temperature?.let { format("%.1f °C", it) }
            ChargeField.PEAK -> details.peak?.let { format("%.1f W", it) }
            ChargeField.AVERAGE -> details.average?.let { format("%.1f W", it) }
            ChargeField.ELAPSED -> details.elapsedMs?.let { duration(it, seconds = true) }
            ChargeField.REMAINING -> if (readings.phase == ChargePhase.FULL) label(R.string.charged)
                else readings.remainingMs?.let { "≈ ${duration(it.coerceAtLeast(1_000L), seconds = it < 60_000L)}" }
            ChargeField.CURVE -> null
        } ?: DASH
    }

    private fun duration(ms: Long, seconds: Boolean = false): String {
        val minutes = ms / 60_000
        return when {
            minutes >= 60 -> context.getString(R.string.charge_detail_hours_minutes, minutes / 60, minutes % 60)
            !seconds -> context.getString(R.string.charge_detail_minutes, minutes)
            minutes >= 1 -> context.getString(R.string.charge_detail_minutes_seconds, minutes, ms / 1000 % 60)
            else -> context.getString(R.string.charge_detail_seconds, ms / 1000)
        }
    }

    private fun label(id: Int) = context.getString(id)

    private fun format(pattern: String, vararg values: Any) =
        String.format(resources.configuration.locales[0] ?: Locale.getDefault(), pattern, *values)

    private data class Glyph(val text: String, val pixels: Int, val bold: Boolean)

    private fun text(
        canvas: Canvas, content: String, x: Float, baseline: Float, size: Float, color: Int, width: Float,
        bold: Boolean = false, center: Boolean = false, right: Boolean = false,
    ) {
        textPaint.typeface = if (bold) medium else Typeface.DEFAULT
        textPaint.textSize = size
        val measured = textPaint.measureText(content)
        if (measured > width) textPaint.textSize = size * width / measured
        val fitted = textPaint.textSize
        val space = width - textPaint.measureText(content)
        val left = x + when { center -> space / 2; right -> space; else -> 0f }
        if (style == ChargeDetailStyle.PLAIN) {
            textPaint.color = color
            canvas.drawText(content, left, baseline, textPaint)
            return
        }
        val key = Glyph(content, if (fitted >= 32f) 20 else 15, bold)
        val mask = dots[key] ?: makeDots(key).also { dots.put(key, it) }
        val pitch = fitted / key.pixels
        val radius = pitch * .35f
        paint.color = color
        for (i in mask.indices step 2) {
            canvas.drawCircle(left + (mask[i] + .5f) * pitch, baseline + (mask[i + 1] + .5f) * pitch, radius, paint)
        }
    }

    private fun makeDots(key: Glyph): FloatArray {
        textPaint.textSize = key.pixels.toFloat()
        textPaint.color = Color.WHITE
        val ascent = ceil(-textPaint.ascent()).toInt()
        val w = ceil(textPaint.measureText(key.text)).toInt().coerceAtLeast(1) + 1
        val h = ascent + ceil(textPaint.descent()).toInt() + 1
        val image = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(image).drawText(key.text, 0f, ascent.toFloat(), textPaint)
        val pixels = IntArray(w * h)
        image.getPixels(pixels, 0, w, 0, 0, w, h)
        image.recycle()
        val result = FloatArray(pixels.count { Color.alpha(it) >= 85 } * 2)
        var cursor = 0
        for (index in pixels.indices) if (Color.alpha(pixels[index]) >= 85) {
            result[cursor++] = (index % w).toFloat()
            result[cursor++] = (index / w - ascent).toFloat()
        }
        return result
    }

    companion object {
        private const val WIDTH = 640f
        private const val HEIGHT = 486f
        private const val GAP = 9f
        private const val DASH = "—"
        private val BACKGROUND = Color.rgb(9, 15, 25)
        private val PANEL = Color.rgb(17, 27, 42)
        private val CURRENT = Color.rgb(139, 232, 219)
        private val VOLTAGE = Color.rgb(182, 198, 255)
        private val TEMPERATURE = Color.rgb(255, 208, 155)

        fun defaultAccent(context: Context): Int {
            val clock = WallpaperSettings.clockSettings(context)
            return CharacterPalette.accent(context) ?: BatterySettings.color(context)
                ?: clock.dotTheme.accent(Color.WHITE, clock.dotCustomColor)
        }

        private fun withAlpha(color: Int, alpha: Int) = ColorUtils.setAlphaComponent(color, alpha)
    }
}
