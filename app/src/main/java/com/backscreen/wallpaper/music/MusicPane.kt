package com.backscreen.wallpaper.music

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.media.session.PlaybackState
import android.text.Layout
import android.text.format.DateUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import com.backscreen.wallpaper.R

internal class MusicPane(context: Context, controls: RearMusic) : FrameLayout(context) {
    private val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val title = TextView(context).apply {
        typeface = Typeface.DEFAULT_BOLD
        maxLines = 2
    }
    private val lyric = TextView(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        setLineSpacing(0f, 1.14f)
        breakStrategy = Layout.BREAK_STRATEGY_HIGH_QUALITY
        hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
    }
    private val scroll = ScrollView(context).apply {
        isFillViewport = true
        isVerticalScrollBarEnabled = false
        addView(lyric, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }
    private val progress = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000 }
    private val time = TextView(context).apply { gravity = Gravity.END }
    private val mediaButtons = LinearLayout(context).apply { gravity = Gravity.CENTER }
    private val previous = button(android.R.drawable.ic_media_previous, R.string.music_previous, controls::previous)
    private val toggle = button(android.R.drawable.ic_media_play, R.string.music_play, controls::toggle)
    private val next = button(android.R.drawable.ic_media_next, R.string.music_next, controls::next)
    private var modelVisible = false
    private var currentText: CharSequence? = null
    private var currentLineStart: Long? = null
    private var palette = 0

    init {
        setBackgroundColor(0xff0a101b.toInt())
        addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        column.addView(title, LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        column.addView(scroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        column.addView(progress, LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        column.addView(time, LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        column.addView(mediaButtons, LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        time.setTextColor(0xffb9c7da.toInt())
        setAccent(0xffa9defb.toInt())
    }

    private fun button(icon: Int, label: Int, action: () -> Unit) = ImageButton(context).apply {
        setImageResource(icon)
        contentDescription = resources.getText(label)
        scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
        val style = TypedValue()
        context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, style, true)
        if (style.resourceId != 0) setBackgroundResource(style.resourceId)
        setOnClickListener { action() }
        mediaButtons.addView(this, LinearLayout.LayoutParams(48, 48))
    }

    fun geometry(showModel: Boolean) {
        if (modelVisible == showModel) return
        modelVisible = showModel
        sizeColumn()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        sizeColumn()
    }

    private fun sizeColumn() {
        val w = width - paddingLeft - paddingRight
        val h = height - paddingTop - paddingBottom
        if (w <= 0 || h <= 0) return
        val margin = (w * .055f).toInt()
        column.setPadding(if (modelVisible) (w * .43f).toInt() else margin, (h * .07f).toInt(), margin, (h * .05f).toInt())
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX, h * .039f)
        lyric.setTextSize(TypedValue.COMPLEX_UNIT_PX, h * .058f)
        time.setTextSize(TypedValue.COMPLEX_UNIT_PX, h * .028f)
        val buttonSize = (h * .115f).toInt()
        for (button in listOf(previous, toggle, next)) {
            button.layoutParams = LinearLayout.LayoutParams(buttonSize, buttonSize).apply {
                marginStart = (buttonSize * .18f).toInt()
                marginEnd = marginStart
            }
        }
    }

    fun setAccent(color: Int) {
        if (palette == color) return
        palette = color
        title.setTextColor(color)
        lyric.setTextColor(androidx.core.graphics.ColorUtils.blendARGB(color, Color.WHITE, .33f))
        progress.progressTintList = ColorStateList.valueOf(color)
        progress.progressBackgroundTintList = ColorStateList.valueOf(androidx.core.graphics.ColorUtils.setAlphaComponent(color, 60))
        for (button in listOf(previous, toggle, next)) {
            button.imageTintList = ColorStateList.valueOf(color)
        }
    }

    fun show(song: PlayingSong) {
        if (title.text.toString() != song.title) title.text = song.title
        val cue = song.cue
        val line = cue?.text()?.takeIf(String::isNotBlank) ?: context.getText(R.string.music_waiting_lyrics)
        val newLine = line != currentText || cue?.start() != currentLineStart
        if (newLine) {
            currentText = line
            currentLineStart = cue?.start()
            lyric.text = line
            scroll.scrollTo(0, 0)
            lyric.animate().cancel()
            lyric.alpha = .52f
            lyric.translationY = height * .025f
            lyric.animate().alpha(1f).translationY(0f).setDuration(220).start()
        } else if (song.playing && cue != null && cue.end() > cue.start()) {
            val excess = (lyric.height - scroll.height).coerceAtLeast(0)
            val travel = ((song.position - cue.start()).toFloat() / (cue.end() - cue.start())).coerceIn(0f, 1f)
            val y = (excess * travel).toInt()
            if (excess > 0 && y != scroll.scrollY) scroll.smoothScrollTo(0, y)
        }
        progress.setProgress(if (song.duration > 0) (1000 * song.position / song.duration).toInt().coerceIn(0, 1000) else 0, true)
        time.text = context.getString(R.string.music_position,
            DateUtils.formatElapsedTime(song.position / 1000),
            if (song.duration > 0) DateUtils.formatElapsedTime(song.duration / 1000) else "–")
        toggle.setImageResource(if (song.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play)
        toggle.contentDescription = context.getText(if (song.playing) R.string.music_pause else R.string.music_play)
        setAction(previous, song.actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L)
        setAction(next, song.actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L)
        setAction(toggle, song.actions and (PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE) != 0L)
    }

    private fun setAction(button: View, available: Boolean) {
        button.isEnabled = available
        button.alpha = if (available) 1f else .35f
    }
}
