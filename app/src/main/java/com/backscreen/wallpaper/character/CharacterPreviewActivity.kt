package com.backscreen.wallpaper.character

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.backscreen.wallpaper.R
import com.google.android.material.appbar.MaterialToolbar

/** A hardware-accelerated window for the offline preview, with a measured model viewport. */
class CharacterPreviewActivity : AppCompatActivity() {
    private var layer: CharacterLayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val model = CharacterModels.catalog(this).firstOrNull {
            it.id == intent.getStringExtra(MODEL_ID) && CharacterModels.installed(this, it)
        }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            insets
        }
        val toolbar = MaterialToolbar(this).apply {
            val chinese = resources.configuration.locales[0].language == "zh"
            title = when {
                model == null -> getText(R.string.character_preview)
                chinese -> "${model.name} · ${model.variantZh}"
                else -> "${model.nameEn} · ${model.variant}"
            }
            setNavigationIcon(R.drawable.ic_back)
            setNavigationContentDescription(R.string.character_preview_back)
            setNavigationOnClickListener { finish() }
        }
        root.addView(toolbar, MATCH_PARENT, WRAP_CONTENT)
        val viewport = LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)
        if (model == null) {
            root.addView(TextView(this).apply {
                gravity = Gravity.CENTER
                setText(R.string.character_preview_missing)
            }, viewport)
            return
        }
        val viewer = CharacterLayer(this)
        layer = viewer
        root.addView(viewer, viewport)
        viewer.setExpanded(true)
        viewer.show(model)
        toolbar.menu.add(R.string.character_preview_reload).setOnMenuItemClickListener {
            viewer.reload()
            true
        }
    }

    override fun onResume() {
        super.onResume()
        layer?.setPlaying(true)
    }

    override fun onPause() {
        layer?.setPlaying(false)
        super.onPause()
    }

    override fun onDestroy() {
        layer?.close()
        super.onDestroy()
    }

    companion object {
        private const val MODEL_ID = "model"

        internal fun intent(context: Context, model: CharacterModel) =
            Intent(context, CharacterPreviewActivity::class.java).putExtra(MODEL_ID, model.id)
    }
}
