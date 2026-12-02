package com.backscreen.wallpaper.character

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import com.backscreen.wallpaper.R
import java.io.ByteArrayInputStream
import java.io.IOException

/** One local WebView, allocated only while the character page is open. */
internal class CharacterLayer(context: Context) : FrameLayout(context) {
    private var web: WebView? = null
    private var shownModel: CharacterModel? = null
    private var playing = true
    private var ambient = false
    private var pendingAmbientDraw: WebView? = null
    private var expanded = false
    private var accent: Int? = null

    @SuppressLint("SetJavaScriptEnabled")
    fun show(model: CharacterModel) {
        if (shownModel?.id == model.id) return
        close()
        val view = WebView(context)
        web = view
        shownModel = model
        view.setBackgroundColor(SURFACE)
        view.overScrollMode = OVER_SCROLL_NEVER
        view.isHapticFeedbackEnabled = false
        view.settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            useWideViewPort = true
            cacheMode = WebSettings.LOAD_NO_CACHE
        }
        val modelFile = CharacterModels.file(context, model)
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                !request.isForMainFrame || request.url.toString() != ENTRY

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                return try {
                    when (request.url.toString()) {
                        ENTRY -> WebResourceResponse("text/html", "utf-8", context.assets.open("character/viewer.html"))
                        SCRIPT -> WebResourceResponse("text/javascript", "utf-8", context.assets.open("character/viewer.js"))
                        MODEL -> WebResourceResponse("model/gltf-binary", null, 200, "OK",
                            mapOf("Cache-Control" to "no-store", "Content-Length" to modelFile.length().toString()),
                            modelFile.inputStream())
                        else -> blocked()
                    }
                } catch (_: IOException) {
                    blocked()
                }
            }

            override fun onPageFinished(view: WebView, url: String) {
                if (web === view) {
                    applyPresentation()
                    applyPlayback()
                }
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                if (web === view) {
                    web = null
                    pendingAmbientDraw = null
                    removeView(view)
                    view.destroy()
                    val retry = Button(context).apply {
                        setText(R.string.character_render_retry)
                        setOnClickListener { reload() }
                    }
                    addView(retry, LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
                }
                return true
            }
        }
        addView(view, MATCH_PARENT, MATCH_PARENT)
        view.loadUrl(ENTRY)
        applyPresentation()
        applyPlayback()
    }

    fun reload() {
        val model = shownModel ?: return
        shownModel = null
        show(model)
    }

    fun setExpanded(value: Boolean) {
        if (expanded == value) return
        expanded = value
        setBackgroundColor(if (value) SURFACE else Color.TRANSPARENT)
        applyPresentation()
    }

    fun setAccent(color: Int?) {
        if (accent == color) return
        accent = color
        applyPresentation()
    }

    private fun applyPresentation() {
        val glow = accent?.let { "rgba(${Color.red(it)},${Color.green(it)},${Color.blue(it)},0.17)" }
            ?: "#1d2a42"
        web?.evaluateJavascript(
            "document.documentElement?.style.setProperty('--stage-glow','$glow');" +
                "window.characterExpanded = $expanded; window.setCharacterExpanded?.($expanded);",
            null,
        )
    }

    fun setPlaying(value: Boolean, ambient: Boolean = false) {
        if (playing == value && this.ambient == ambient) return
        playing = value
        this.ambient = ambient
        applyPlayback()
    }

    fun drawAmbient(drawn: () -> Unit) {
        val view = web ?: return
        if (!ambient || pendingAmbientDraw == view) return
        pendingAmbientDraw = view
        view.evaluateJavascript("window.drawAmbientCharacter?.()") {
            if (pendingAmbientDraw == view) pendingAmbientDraw = null
            if (ambient && web == view) drawn()
        }
    }

    private fun applyPlayback() {
        val view = web ?: return
        if (playing || ambient) view.onResume()
        view.evaluateJavascript("window.characterPlaying = $playing; window.setCharacterPlaying?.($playing);", null)
        if (!playing && !ambient) view.onPause()
    }

    fun close() {
        val view = web
        web = null
        pendingAmbientDraw = null
        shownModel = null
        removeAllViews()
        view?.destroy()
    }

    private companion object {
        val SURFACE = Color.rgb(10, 16, 27)
        const val ORIGIN = "https://appassets.androidplatform.net"
        const val ENTRY = "$ORIGIN/character/index.html"
        const val SCRIPT = "$ORIGIN/character/viewer.js"
        const val MODEL = "$ORIGIN/character/model.glb"

        fun blocked() = WebResourceResponse(
            "text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)),
        )
    }
}
