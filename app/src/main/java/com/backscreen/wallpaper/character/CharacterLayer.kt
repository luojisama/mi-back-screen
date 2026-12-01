package com.backscreen.wallpaper.character

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import java.io.ByteArrayInputStream
import java.io.IOException

/** One local WebView, allocated only while the character page is open. */
internal class CharacterLayer(context: Context) : FrameLayout(context) {
    private var web: WebView? = null
    private var modelId: String? = null
    private var playing = true

    @SuppressLint("SetJavaScriptEnabled")
    fun show(model: CharacterModel) {
        if (modelId == model.id) return
        close()
        val view = WebView(context)
        web = view
        modelId = model.id
        view.setBackgroundColor(Color.TRANSPARENT)
        view.overScrollMode = OVER_SCROLL_NEVER
        view.isHapticFeedbackEnabled = false
        view.settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            useWideViewPort = true
        }
        val modelFile = CharacterModels.file(context, model)
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                return try {
                    when (request.url.toString()) {
                        ENTRY -> WebResourceResponse("text/html", "utf-8", context.assets.open("character/viewer.html"))
                        SCRIPT -> WebResourceResponse("text/javascript", "utf-8", context.assets.open("character/viewer.js"))
                        MODEL -> WebResourceResponse("model/gltf-binary", null, modelFile.inputStream())
                        else -> blocked()
                    }
                } catch (_: IOException) {
                    blocked()
                }
            }

            override fun onPageFinished(view: WebView, url: String) {
                applyPlayback()
            }
        }
        addView(view, MATCH_PARENT, MATCH_PARENT)
        view.loadUrl(ENTRY)
        applyPlayback()
    }

    fun setPlaying(value: Boolean) {
        if (playing == value) return
        playing = value
        applyPlayback()
    }

    private fun applyPlayback() {
        val view = web ?: return
        if (playing) view.onResume()
        view.evaluateJavascript("window.characterPlaying = $playing; window.setCharacterPlaying?.($playing);", null)
        if (!playing) view.onPause()
    }

    fun close() {
        val view = web ?: return
        web = null
        modelId = null
        removeView(view)
        view.destroy()
    }

    private companion object {
        const val ORIGIN = "https://appassets.androidplatform.net"
        const val ENTRY = "$ORIGIN/character/index.html"
        const val SCRIPT = "$ORIGIN/character/viewer.js"
        const val MODEL = "$ORIGIN/character/model.glb"

        fun blocked() = WebResourceResponse(
            "text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)),
        )
    }
}
