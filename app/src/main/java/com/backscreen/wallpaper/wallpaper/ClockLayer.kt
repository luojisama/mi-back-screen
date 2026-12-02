package com.backscreen.wallpaper.wallpaper

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.format.DateFormat
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.backscreen.wallpaper.R
import com.backscreen.wallpaper.battery.ChargingStatus
import com.backscreen.wallpaper.core.BackScreen
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The looks the clock can have, and where each sits until it's moved (see [ClockSettings]). */
enum class ClockStyle(val label: Int, val x: Float, val y: Float) {
    CLASSIC(R.string.clock_classic, 0.5f, 0.5f),
    LIGHT(R.string.clock_light, 0f, 1f),
    STACKED(R.string.clock_stacked, 1f, 0.5f),
    DIGITAL(R.string.clock_digital, 1f, 1f),
    SERIF(R.string.clock_serif, 0.5f, 0f),
    DOT(R.string.clock_dot, 0f, 0.42f),
}

/**
 * How the clock looks. [x] and [y] place it in the space it can move in: 0 is the left or top
 * edge, 1 the right or bottom. A null colour is picked to stand out from the image.
 */
data class ClockSettings(
    val style: ClockStyle = ClockStyle.CLASSIC,
    val x: Float = style.x,
    val y: Float = style.y,
    val color: Int? = null,
    val bgColor: Int? = null,
    val bgOpacity: Int = 0,
    val dotTheme: DotTheme = DotTheme.AUTO,
    val dotCustomColor: Int? = null,
    val dotTimeFormat: DotTimeFormat = DotTimeFormat.SYSTEM,
)

/**
 * The colours of what's drawn over the wallpaper: the notification banner and list, and the
 * charging animation. The clock's, so they match the wallpaper, with a background from the image
 * under the clock as it is now ([ClockLayer.freshBgColor]); light on dark without a clock.
 */
data class OverlayColors(val text: Int, val background: Int) {
    companion object {
        /** From [clock], or light on dark if there's none showing. */
        fun of(clock: ClockLayer?) =
            if (clock == null) OverlayColors(Color.WHITE, Color.BLACK) else OverlayColors(clock.textColor, clock.freshBgColor())
    }
}

/**
 * The time and date, drawn over the wallpaper. Everything is sized as a share of the layer's
 * height, so the app's small preview looks just like the rear display. Keep it clear of the
 * camera with padding.
 *
 * Plain text views that [ClockTicker] keeps up to date, not TextClocks: a TextClock counts to
 * its next tick in uptime and stops ticking while its window is hidden, so on a back screen
 * that stays visible while the phone sleeps it fell minutes behind.
 */
class ClockLayer @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : FrameLayout(context, attrs), ClockTicker.Listener {

    var settings = ClockSettings()
        set(value) {
            val old = field
            field = value
            if (value.style != old.style) {
                build()
            } else {
                applyLook()
                if (value.dotTimeFormat != old.dotTimeFormat) updateTime()
            }
            requestLayout()
        }

    /** What the clock is drawn over, read to pick automatic colours. Same bounds as this. */
    var backdrop: View? = null
        set(value) {
            field = value
            backdropChanged()
        }

    /** Set to let the clock be dragged; called with its new place when let go. */
    var onMoved: ((x: Float, y: Float) -> Unit)? = null

    /** Called when the automatic colours change, e.g. for a new image. */
    var onColorsChanged: (() -> Unit)? = null

    /** Called when the time or date shown changes. */
    var onTextChanged: (() -> Unit)? = null

    /** Called when the time and date move or change size ([boxBounds]). */
    var onPlaced: (() -> Unit)? = null
    private val placed = Rect()

    /** The colours Auto gives right now, and the colours in use. */
    val autoTextColor get() = if (lightText) shadeLight else shadeDark
    val textColor: Int
        get() {
            if (settings.style != ClockStyle.DOT) {
                val base = settings.color ?: autoTextColor
                return characterAccent?.let { ColorUtils.blendARGB(base, it, .28f) } ?: base
            }
            val base = autoTextColor
            return ColorUtils.blendARGB(base, dotAccent, 0.28f)
        }
    var characterAccent: Int? = null
        set(value) {
            if (field == value) return
            field = value
            applyColors()
        }
    private val dotAccent get() = characterAccent ?: settings.dotTheme.accent(autoTextColor, settings.dotCustomColor)
    val autoBgColor get() = if (isLight(textColor)) shadeDark else shadeLight
    val bgColor get() = settings.bgColor ?: autoBgColor

    private val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    /** One line of the clock: its formats, and its size as a share of the height. */
    private class Field(val view: TextView, val size: Float, val format12: String, val format24: String)

    private val fields = mutableListOf<Field>()
    private var dotFace: DotClockFace? = null
    private var dotDatePattern = ""
    private val weatherChanged: () -> Unit = { if (isShown) updateTime() }

    // The date formats depend on the language, so they're rebuilt when it changes.
    private var builtFor: Locale? = null

    // Automatic colours: a light and a dark shade of the image under the clock; the text gets
    // whichever stands out more, and the background the other.
    private var shadeLight = Color.WHITE
    private var shadeDark = Color.BLACK
    private var lightText = true
    private val sampled = Rect()

    // A change of automatic colours while the image pans fades in, from these colours.
    private var fadeFrom: Look? = null
    private var fadeAmount = 1f
    private var fade: ValueAnimator? = null

    private var dragging = false
    private var grabX = 0f
    private var grabY = 0f
    private var snapped = false
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeWidth = resources.displayMetrics.density * 1.5f
        pathEffect = DashPathEffect(floatArrayOf(12f, 8f), 0f)
    }
    private val scratch = RectF()
    private val dotDecor = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private var backgroundDots = FloatArray(0)

    init {
        addView(box, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        setWillNotDraw(false)
        build()
    }

    private fun build() {
        box.removeAllViews()
        fields.clear()
        dotFace = null
        builtFor = Locale.getDefault()
        when (settings.style) {
            ClockStyle.CLASSIC -> {
                addTime(0.30f, "sans-serif-medium")
                addDate("EEEEdMMMM", 0.075f, "sans-serif")
            }
            ClockStyle.LIGHT -> {
                addTime(0.30f, "sans-serif-thin")
                addDate("EEEEdMMMM", 0.07f, "sans-serif-light")
            }
            ClockStyle.STACKED -> {
                add("hh", "HH", 0.29f, "sans-serif-black")
                add("mm", "mm", 0.29f, "sans-serif-black")
                addDate("EEEdMMM", 0.065f, "sans-serif-medium")
            }
            ClockStyle.DIGITAL -> {
                addTime(0.20f, "monospace")
                addDate("EEEdMMM", 0.06f, "monospace")
            }
            ClockStyle.SERIF -> {
                addDate("EEEEdMMMM", 0.05f, "serif") { isAllCaps = true; letterSpacing = 0.2f }
                addTime(0.28f, "serif")
            }
            ClockStyle.DOT -> {
                dotDatePattern = if (builtFor?.language == "zh") "M月d日 EEE"
                    else DateFormat.getBestDateTimePattern(Locale.getDefault(), "MMMdEEE")
                dotFace = DotClockFace(context).also { box.addView(it, LinearLayout.LayoutParams(0, 0)) }
            }
        }
        applyLook()
        updateTime()
    }

    /** A line showing the time or date in [format12] or [format24], as the phone's 12/24-hour setting says. */
    private fun add(format12: String, format24: String, size: Float, font: String, style: TextView.() -> Unit = {}) {
        val text = TextView(context).apply {
            typeface = Typeface.create(font, Typeface.NORMAL)
            includeFontPadding = false
            style()
        }
        box.addView(text)
        fields += Field(text, size, format12, format24)
    }

    private fun addTime(size: Float, font: String) = add("h:mm", "HH:mm", size, font)

    /** The date the way the phone's region writes it, from a [skeleton] like "EEEEdMMMM". */
    private fun addDate(skeleton: String, size: Float, font: String, style: TextView.() -> Unit = {}) {
        val pattern = DateFormat.getBestDateTimePattern(Locale.getDefault(), skeleton)
        add(pattern, pattern, size, font, style)
    }

    /**
     * Shows the time now, in the phone's 12 or 24-hour style. Cheap when nothing has changed,
     * so call it whenever the phone may have slept.
     */
    fun updateTime() {
        if (Locale.getDefault() != builtFor) return build()
        val now = Calendar.getInstance()
        val is24 = DateFormat.is24HourFormat(context)
        dotFace?.let { face ->
            val showing = isAttachedToWindow && isShown && windowVisibility == VISIBLE
            if (showing && hasWindowFocus()) DotWeather.locate(context)
            val city = DotWeather.city(context)
            val weather = city?.let {
                DotWeather.reading(context, it, refresh = showing)
            }
            val conditions = when {
                city == null -> context.getString(DotWeather.locationMessage(context))
                weather != null -> context.getString(R.string.weather_reading, weather.celsius, context.getString(weather.kind.label))
                DotWeather.isLoading(city) -> context.getString(R.string.weather_loading)
                else -> context.getString(R.string.weather_unavailable)
            }
            val location = if (city == null && !DotWeather.isEnabled(context)) {
                context.getString(R.string.weather_in_app)
            } else if (city == null) {
                ""
            } else {
                city.label.ifBlank { context.getString(R.string.weather_current_location) }
            }
            val battery = ChargingStatus.read(context)?.level
            val dot24 = when (settings.dotTimeFormat) {
                DotTimeFormat.SYSTEM -> is24
                DotTimeFormat.TWELVE -> false
                DotTimeFormat.TWENTY_FOUR -> true
            }
            val time = DateFormat.format(if (dot24) "HH:mm" else "h:mm", now).toString()
            val period = if (dot24) "" else DateFormat.format("a", now).toString()
            val date = DateFormat.format(dotDatePattern, now).toString()
            if (face.show(time, date, conditions, weather?.kind, battery, period, location)) onTextChanged?.invoke()
            return
        }
        var changed = false
        for (field in fields) {
            val text = DateFormat.format(if (is24) field.format24 else field.format12, now).toString()
            // Only a real change, so checking again doesn't re-measure or redraw anything.
            if (field.view.text.toString() != text) {
                field.view.text = text
                changed = true
            }
        }
        if (changed) onTextChanged?.invoke()
    }

    override fun onTimeChanged() {
        if (isShown) updateTime()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        ClockTicker.add(context, this)
        DotWeather.addListener(weatherChanged)
        updateTime()
    }

    override fun onDetachedFromWindow() {
        ClockTicker.remove(this)
        DotWeather.removeListener(weatherChanged)
        stopFade()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        // Shown again, perhaps after a long time hidden, with the image panned on under it.
        if (isVisible) {
            updateTime()
            backdropChanged()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val pitch = (h * 0.02f).roundToInt().coerceAtLeast(3)
        val columns = w / pitch
        backgroundDots = FloatArray(columns * (h / pitch) * 2) { index ->
            val dot = index / 2
            (if (index % 2 == 0) dot % columns else dot / columns) * pitch + pitch * 0.5f
        }
        // Changing sizes during layout needs another pass, so do it just after.
        post { applyLook() }
    }

    /** Sizes, colours and background, from [settings] and the layer's height. */
    private fun applyLook() {
        val h = height
        for (field in fields) {
            if (h > 0) field.view.setTextSize(TypedValue.COMPLEX_UNIT_PX, field.size * h)
        }
        box.gravity = when {
            settings.x < 1 / 3f -> Gravity.START
            settings.x > 2 / 3f -> Gravity.END
            else -> Gravity.CENTER_HORIZONTAL
        }
        val face = dotFace
        if (bgAlpha() > 0) {
            val pad = ((if (face != null) 0.015f else 0.035f) * h).toInt()
            val side = if (face != null) pad else pad * 2
            box.setPadding(side, pad, side, pad)
            box.background = GradientDrawable().apply { cornerRadius = 0.05f * h }
        } else {
            box.setPadding(0, 0, 0, 0)
            box.background = null
        }
        if (face != null) {
            val padding = box.paddingLeft + box.paddingRight
            val width = (min((0.513f * h).roundToInt(), area().width()) - padding).coerceAtLeast(0)
            val height = (width * DotClockFace.HEIGHT / DotClockFace.WIDTH).roundToInt()
            val params = face.layoutParams
            if (params.width != width || params.height != height) {
                params.width = width
                params.height = height
                face.layoutParams = params
            }
        }
        applyColors()
    }

    /** The colours of the text, the background behind it, and the text's shadow. */
    private class Look(val text: Int, val bg: Int, val shadow: Int)

    private fun bgAlpha() = settings.bgOpacity.coerceIn(0, 100) * 255 / 100

    /** The colours the settings and the image call for. */
    private fun look(): Look {
        val text = textColor
        val bgAlpha = bgAlpha()
        // A shadow helps the text stand out, unless there's a solid background doing that.
        val shadow = when {
            bgAlpha > 100 -> Color.TRANSPARENT
            isLight(text) -> 0x99000000.toInt()
            else -> 0x66FFFFFF
        }
        return Look(text, ColorUtils.setAlphaComponent(bgColor, bgAlpha), shadow)
    }

    /** The colours on screen: part way from the old ones while a change fades in. */
    private fun shownLook(): Look {
        val to = look()
        val from = fadeFrom ?: return to
        return Look(
            ColorUtils.blendARGB(from.text, to.text, fadeAmount),
            ColorUtils.blendARGB(from.bg, to.bg, fadeAmount),
            ColorUtils.blendARGB(from.shadow, to.shadow, fadeAmount),
        )
    }

    private fun applyColors() {
        val h = height
        val look = shownLook()
        dotFace?.tint(look.text, dotAccent)
        if (dotFace != null) invalidate()
        for (field in fields) {
            field.view.setTextColor(look.text)
            field.view.setShadowLayer(max(0.02f * h, 0.01f), 0f, 0.005f * h, look.shadow)
        }
        (box.background as? GradientDrawable)?.setColor(look.bg)
    }

    /** Changes the colours gradually, from [from] to what they should be now. */
    private fun fadeColors(from: Look) {
        stopFade()
        fadeFrom = from
        fadeAmount = 0f
        fade = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = COLOR_FADE_MS
            addUpdateListener {
                fadeAmount = it.animatedValue as Float
                applyColors()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (fade !== animation) return
                    fade = null
                    fadeFrom = null
                    applyColors()
                }
            })
            start()
        }
    }

    private fun stopFade() {
        val running = fade ?: return
        fade = null
        fadeFrom = null
        running.cancel()
    }

    /**
     * Where the time and date are, in this layer's coordinates, into [out]: the charging
     * animation's Minimal style sits just below. False while they aren't laid out.
     */
    fun boxBounds(out: Rect): Boolean {
        if (box.width == 0) return false
        out.set(box.left, box.top, box.right, box.bottom)
        return true
    }

    /** The space the clock can move in: inside the padding, less a margin. */
    private fun area(): Rect {
        val margin = ((if (dotFace != null) 0.03f else MARGIN) * height).toInt()
        return Rect(
            paddingLeft + margin, paddingTop + margin,
            max(paddingLeft + margin, width - paddingRight - margin),
            max(paddingTop + margin, height - paddingBottom - margin)
        )
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val area = area()
        val w = box.measuredWidth
        val h = box.measuredHeight
        val x = area.left + (max(0, area.width() - w) * settings.x).roundToInt()
        val y = area.top + (max(0, area.height() - h) * settings.y).roundToInt()
        box.layout(x, y, x + w, y + h)
        if (!placed.equals(x, y, x + w, y + h)) {
            placed.set(x, y, x + w, y + h)
            onPlaced?.invoke()
        }
        // Moved onto a different part of the image.
        if (!dragging && !sampled.equals(x, y, x + w, y + h)) post { sampleBackdrop() }
    }

    private fun Rect.equals(l: Int, t: Int, r: Int, b: Int) = left == l && top == t && right == r && bottom == b

    /** The image under the clock changed; pick new automatic colours. */
    fun backdropChanged() {
        sampled.setEmpty()
        post { sampleBackdrop() }
    }

    /**
     * The image under the clock moved, as it pans. Checks the automatic colours again, but only
     * changes them when the text should flip between light and dark, and then fades: a clock
     * changing tint every few seconds would be distracting.
     */
    fun backdropMoved() {
        if (!isShown || dragging) return
        // Both colours chosen, so there's nothing automatic to keep up with.
        if (dotFace == null && settings.color != null && (settings.bgColor != null || settings.bgOpacity == 0)) return
        sampleBackdrop(moving = true)
    }

    /**
     * The background colour Auto gives for the image under the clock as it is now. While the
     * image pans, the clock's own colours change only when its text should flip between light and
     * dark (and not at all with both colours chosen), so they can be behind; what's drawn over the
     * wallpaper (the banner, the list, the charging animation) takes this as it shows. One small
     * sample of the image.
     */
    fun freshBgColor(): Int {
        val src = backdrop?.takeIf { box.width > 0 && it.width > 0 } ?: return autoBgColor
        val shades = shades(src) ?: return autoBgColor
        return if (isLight(textColor)) shades.dark else shades.light
    }

    /** A light and a dark shade of the image under the clock, and whether light text stands out more on it. */
    private data class Shades(val light: Int, val dark: Int, val lightText: Boolean)

    /** [Shades] from the average colour under the clock in [src], or null if it can't be read. */
    private fun shades(src: View): Shades? {
        // Where the clock is, in the image's own coordinates (they're side by side in one frame).
        val region = Rect(box.left, box.top, box.right, box.bottom)
            .apply { offset(this@ClockLayer.left - src.left, this@ClockLayer.top - src.top) }
        val average = averageColor(src, region) ?: return null
        val hsl = FloatArray(3).also { ColorUtils.colorToHSL(average, it) }
        // A tint of the image's colour, not so strong that it's hard to read.
        val saturation = min(hsl[1], 0.45f)
        val light = ColorUtils.HSLToColor(floatArrayOf(hsl[0], saturation, 0.95f))
        val dark = ColorUtils.HSLToColor(floatArrayOf(hsl[0], saturation, 0.12f))
        return Shades(light, dark, ColorUtils.calculateContrast(light, average) >= ColorUtils.calculateContrast(dark, average))
    }

    /** Works out the automatic colours from the average colour under the clock. */
    private fun sampleBackdrop(moving: Boolean = false) {
        val src = backdrop ?: return
        if (box.width == 0 || src.width == 0) return
        sampled.set(box.left, box.top, box.right, box.bottom)
        val (light, dark, useLight) = shades(src) ?: return
        if (moving && useLight == lightText) return
        if (light == shadeLight && dark == shadeDark && useLight == lightText) return
        val shown = shownLook()
        shadeLight = light
        shadeDark = dark
        lightText = useLight
        if (moving) {
            fadeColors(from = shown)
        } else {
            stopFade()
            applyLook()
        }
        onColorsChanged?.invoke()
    }

    /** The average colour of [region] of [src], over black like the back screen. */
    private fun averageColor(src: View, region: Rect): Int? {
        if (!region.intersect(0, 0, src.width, src.height)) return Color.BLACK
        // A small copy is plenty for an average.
        val scale = min(1f, SAMPLE_SIZE / max(region.width(), region.height()))
        val bitmap = Bitmap.createBitmap(
            max(1, (region.width() * scale).roundToInt()), max(1, (region.height() * scale).roundToInt()),
            Bitmap.Config.ARGB_8888
        )
        try {
            Canvas(bitmap).apply {
                scale(scale, scale)
                translate(-region.left.toFloat(), -region.top.toFloat())
                src.draw(this)
            }
        } catch (e: RuntimeException) {
            // e.g. an image kept in graphics memory, which can't be read back here.
            BackScreen.log("Couldn't read image colours: ${e.message}")
            bitmap.recycle()
            return null
        }
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        bitmap.recycle()
        var r = 0L
        var g = 0L
        var b = 0L
        for (p in pixels) {
            val a = Color.alpha(p)
            r += Color.red(p) * a / 255
            g += Color.green(p) * a / 255
            b += Color.blue(p) * a / 255
        }
        val n = pixels.size
        return Color.rgb((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
    }

    private fun isLight(color: Int) = ColorUtils.calculateLuminance(color) > 0.4

    // A drag target, not a button: there's no click to perform. The Position buttons are how to
    // move it with TalkBack.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val onMoved = onMoved ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // Only the clock itself; a tap elsewhere goes to the preview.
                val slop = (12 * resources.displayMetrics.density).toInt()
                val hit = Rect(box.left - slop, box.top - slop, box.right + slop, box.bottom + slop)
                if (visibility != VISIBLE || !hit.contains(event.x.toInt(), event.y.toInt())) return false
                dragging = true
                snapped = true
                grabX = event.x - box.left
                grabY = event.y - box.top
                parent?.requestDisallowInterceptTouchEvent(true)
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> if (dragging) {
                val area = area()
                val x = snap((event.x - grabX - area.left) / max(1, area.width() - box.width))
                val y = snap((event.y - grabY - area.top) / max(1, area.height() - box.height))
                // A tick as it lines up with an edge or the middle.
                val nowSnapped = x.isSnapPoint() || y.isSnapPoint()
                if (nowSnapped && !snapped) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                snapped = nowSnapped
                settings = settings.copy(x = x, y = y)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                dragging = false
                invalidate()
                sampleBackdrop()
                onMoved(settings.x, settings.y)
            }
        }
        return true
    }

    /** Pulls [value] onto an edge or the middle when close, and keeps it in 0..1. */
    private fun snap(value: Float): Float {
        val v = value.coerceIn(0f, 1f)
        return SNAP_POINTS.firstOrNull { abs(it - v) < SNAP_DISTANCE } ?: v
    }

    private fun Float.isSnapPoint() = this in SNAP_POINTS

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (dotFace == null || height == 0) return
        val accent = dotAccent
        dotDecor.color = ColorUtils.setAlphaComponent(accent, 38)
        dotDecor.strokeWidth = height * 0.0027f
        canvas.drawPoints(backgroundDots, dotDecor)

        val left = width * 0.632f
        val right = width * 0.966f
        val top = height * 0.086f
        val bottom = height * 0.79f
        val arm = height * 0.034f
        dotDecor.color = ColorUtils.setAlphaComponent(accent, 155)
        dotDecor.strokeWidth = height * 0.0028f
        canvas.drawLine(left, top, left + arm, top, dotDecor)
        canvas.drawLine(left, top, left, top + arm, dotDecor)
        canvas.drawLine(right, top, right - arm, top, dotDecor)
        canvas.drawLine(right, top, right, top + arm, dotDecor)
        canvas.drawLine(left, bottom, left + arm, bottom, dotDecor)
        canvas.drawLine(left, bottom, left, bottom - arm, dotDecor)
        canvas.drawLine(right, bottom, right - arm, bottom, dotDecor)
        canvas.drawLine(right, bottom, right, bottom - arm, dotDecor)
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (!dragging) return
        val inset = outline.strokeWidth * 2
        scratch.set(box.left - inset, box.top - inset, box.right + inset, box.bottom + inset)
        val corner = 8 * resources.displayMetrics.density
        canvas.drawRoundRect(scratch, corner, corner, outline)
    }

    companion object {
        /** How far the clock keeps from the edges of the space inside the padding, as a share of the height. */
        const val MARGIN = 0.07f

        private const val SAMPLE_SIZE = 48f
        private const val COLOR_FADE_MS = 600L
        private const val SNAP_DISTANCE = 0.04f
        private val SNAP_POINTS = listOf(0f, 0.5f, 1f)
    }
}
