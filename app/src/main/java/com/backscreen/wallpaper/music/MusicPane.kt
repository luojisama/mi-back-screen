package com.backscreen.wallpaper.music

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.media.session.PlaybackState
import android.text.Layout
import android.text.TextUtils
import android.text.format.DateUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.backscreen.wallpaper.R
import com.backscreen.wallpaper.rear.Swipes
import kotlin.math.roundToInt

internal class MusicPane(context: Context, controls: RearMusic) : FrameLayout(context) {
    private val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val title = TextView(context).apply {
        typeface = Typeface.DEFAULT_BOLD
        setSingleLine()
        ellipsize = TextUtils.TruncateAt.END
    }
    private val previousLine = LyricRow(context)
    private val currentLine = LyricRow(context)
    private val nextLine = LyricRow(context)
    private val timeline = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
    private val progress = PlaybackMeter(context)
    private val time = TextView(context).apply {
        setSingleLine()
        typeface = Typeface.MONOSPACE
    }
    private val mediaButtons = LinearLayout(context).apply { gravity = Gravity.CENTER }
    private val previous = button(R.drawable.music_previous, R.string.music_previous, controls::previous)
    private val toggle = button(R.drawable.music_play, R.string.music_play, controls::toggle)
    private val next = button(R.drawable.music_next, R.string.music_next, controls::next)
    private val buttons = listOf(previous, toggle, next)
    private var modelVisible = false
    private var sizedModelVisible = false
    private var sizedWidth = 0
    private var sizedHeight = 0
    private var currentLineStart: Long? = null
    private var currentSong: String? = null
    private var playing = false
    private var palette = 0

    init {
        setBackgroundColor(0xff0a101b.toInt())
        addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        column.addView(title)
        column.addView(previousLine)
        column.addView(currentLine, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        column.addView(nextLine)
        column.addView(timeline)
        column.addView(mediaButtons)
        timeline.addView(progress, LinearLayout.LayoutParams(0, 1, 1f))
        timeline.addView(time, LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        setAccent(0xffa9defb.toInt())
    }

    private fun button(icon: Int, label: Int, action: () -> Unit) = ImageButton(context).apply {
        setImageResource(icon)
        contentDescription = resources.getText(label)
        scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        val style = TypedValue()
        context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, style, true)
        if (style.resourceId != 0) setBackgroundResource(style.resourceId)
        minimumWidth = 0
        minimumHeight = 0
        setOnClickListener { action() }
        mediaButtons.addView(this, LinearLayout.LayoutParams(48, 48))
    }

    fun geometry(showModel: Boolean) {
        if (modelVisible == showModel) return
        modelVisible = showModel
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        val w = width - paddingLeft - paddingRight
        val h = height - paddingTop - paddingBottom
        if (w > 0 && h > 0 && (w != sizedWidth || h != sizedHeight || modelVisible != sizedModelVisible)) {
            sizedWidth = w
            sizedHeight = h
            sizedModelVisible = modelVisible
            sizeColumn(w, h, (height * Swipes.HOME_STRIP).roundToInt())
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun sizeColumn(w: Int, h: Int, homeStrip: Int) {
        val margin = (w * .055f).toInt()
        val left = if (modelVisible) (w * .43f).toInt() else margin
        val bottom = (homeStrip - paddingBottom).coerceAtLeast(0) + (h * .02f).roundToInt()
        column.setPadding(left, (h * .045f).roundToInt(), margin, bottom)
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX, h * .043f)
        title.layoutParams.height = (h * .084f).roundToInt()
        for (line in listOf(previousLine, nextLine)) {
            line.layoutParams.height = (h * .105f).roundToInt()
            line.label.setTextSize(TypedValue.COMPLEX_UNIT_PX, h * .035f)
            line.setFadingEdgeLength((h * .018f).roundToInt())
        }
        currentLine.label.setTextSize(TypedValue.COMPLEX_UNIT_PX, h * .053f)
        currentLine.setFadingEdgeLength((h * .018f).roundToInt())
        timeline.layoutParams.height = (h * .065f).roundToInt()
        progress.layoutParams.height = (h * .011f).roundToInt().coerceAtLeast(2)
        time.setTextSize(TypedValue.COMPLEX_UNIT_PX, h * .029f)
        time.setPadding((h * .023f).roundToInt(), 0, 0, 0)
        val rowHeight = (h * .122f).roundToInt()
        mediaButtons.layoutParams.height = rowHeight
        for (button in buttons) {
            button.layoutParams = LinearLayout.LayoutParams(0, rowHeight, 1f)
            val inset = (rowHeight * .20f).roundToInt()
            button.setPadding(inset, inset, inset, inset)
        }
    }

    fun setAccent(color: Int) {
        if (palette == color) return
        palette = color
        val muted = ColorUtils.blendARGB(color, 0xff0a101b.toInt(), .28f)
        title.setTextColor(color)
        currentLine.label.setTextColor(ColorUtils.blendARGB(color, Color.WHITE, .40f))
        previousLine.label.setTextColor(muted)
        nextLine.label.setTextColor(muted)
        time.setTextColor(muted)
        progress.accent = color
        val tint = ColorStateList.valueOf(color)
        for (button in buttons) button.imageTintList = tint
    }

    fun show(song: PlayingSong) {
        if (title.text != song.title) title.text = song.title
        previousLine.show(song.previousCue?.text().orEmpty())
        nextLine.show(song.nextCue?.text().orEmpty())
        val cue = song.cue
        val line = cue?.text()?.takeIf(String::isNotBlank) ?: context.getText(R.string.music_waiting_lyrics)
        if (currentLine.label.text != line || cue?.start() != currentLineStart || song.key != currentSong) {
            currentSong = song.key
            currentLineStart = cue?.start()
            currentLine.show(line)
            currentLine.scrollTo(0, 0)
            currentLine.animate().cancel()
            currentLine.alpha = .55f
            currentLine.animate().alpha(1f).setDuration(180).start()
        } else if (song.playing && cue != null) {
            // Leave each end of a wrapped lyric on screen briefly.
            val end = song.nextCue?.start()?.let { minOf(it, cue.end()) } ?: cue.end()
            if (end > cue.start()) {
                val fraction = (song.position - cue.start()).toFloat() / (end - cue.start())
                currentLine.follow(((fraction - .10f) / .80f).coerceIn(0f, 1f))
            }
        }
        progress.fraction = if (song.duration > 0) (song.position.toFloat() / song.duration).coerceIn(0f, 1f) else 0f
        val position = context.getString(R.string.music_position,
            DateUtils.formatElapsedTime(song.position / 1000),
            if (song.duration > 0) DateUtils.formatElapsedTime(song.duration / 1000) else "–")
        if (time.text != position) time.text = position
        if (playing != song.playing) {
            playing = song.playing
            toggle.setImageResource(if (playing) R.drawable.music_pause else R.drawable.music_play)
            toggle.contentDescription = context.getText(if (playing) R.string.music_pause else R.string.music_play)
        }
        setAction(previous, song.actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L)
        setAction(next, song.actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L)
        val playOrPause = if (song.playing) PlaybackState.ACTION_PAUSE else PlaybackState.ACTION_PLAY
        setAction(toggle, song.actions and (playOrPause or PlaybackState.ACTION_PLAY_PAUSE) != 0L)
    }

    private fun setAction(button: View, available: Boolean) {
        button.isEnabled = available
        button.alpha = if (available) 1f else .55f
    }

    private class LyricRow(context: Context) : ScrollView(context) {
        val label = TextView(context).apply {
            setSingleLine(false)
            setHorizontallyScrolling(false)
            ellipsize = null
            gravity = Gravity.CENTER_VERTICAL
            setLineSpacing(0f, 1.11f)
            breakStrategy = Layout.BREAK_STRATEGY_HIGH_QUALITY
            hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
        }

        init {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            isVerticalFadingEdgeEnabled = true
            overScrollMode = OVER_SCROLL_NEVER
            addView(label, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }

        fun show(text: CharSequence) {
            if (label.text == text) return
            label.text = text
            scrollTo(0, 0)
        }

        fun follow(fraction: Float) {
            val overflow = (label.height - height).coerceAtLeast(0)
            val y = (overflow * fraction).roundToInt()
            if (y != scrollY) smoothScrollTo(0, y)
        }
    }

    private class PlaybackMeter(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        var accent: Int = Color.WHITE
            set(value) {
                field = value
                invalidate()
            }
        var fraction = 0f
            set(value) {
                if (field == value) return
                field = value
                invalidate()
            }

        override fun onDraw(canvas: Canvas) {
            val radius = height / 2f
            paint.color = ColorUtils.setAlphaComponent(accent, 65)
            canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radius, radius, paint)
            paint.color = accent
            canvas.drawRoundRect(0f, 0f, width * fraction, height.toFloat(), radius, radius, paint)
        }
    }
}
