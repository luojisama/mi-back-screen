package com.backscreen.wallpaper.character

import android.os.Bundle
import android.text.format.Formatter
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Spinner
import android.widget.TextView
import androidx.fragment.app.Fragment
import com.backscreen.wallpaper.R
import com.backscreen.wallpaper.rear.RearHostActivity
import com.backscreen.wallpaper.ui.MainSwitchBar
import com.backscreen.wallpaper.ui.Refreshable
import com.backscreen.wallpaper.wallpaper.WallpaperSettings
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class CharacterFragment : Fragment(R.layout.fragment_character), Refreshable {
    private lateinit var models: List<CharacterModel>
    private lateinit var modelPicker: Spinner
    private lateinit var mainSwitch: MainSwitchBar
    private lateinit var action: MaterialButton
    private lateinit var preview: MaterialButton
    private lateinit var status: TextView

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val context = requireContext()
        models = CharacterModels.catalog(context)
        mainSwitch = view.findViewById(R.id.mainSwitch)
        modelPicker = view.findViewById(R.id.characterPicker)
        action = view.findViewById(R.id.characterDownload)
        preview = view.findViewById(R.id.characterPreview)
        status = view.findViewById(R.id.characterStatus)
        val chinese = resources.configuration.locales[0].language == "zh"
        modelPicker.adapter = ArrayAdapter(
            context, android.R.layout.simple_spinner_item,
            models.map { "${it.name} · ${if (chinese) it.variantZh else it.variant}" },
        ).apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        val current = models.indexOfFirst { it.id == CharacterSettings.selected(context) }
        if (current >= 0) modelPicker.setSelection(current)
        mainSwitch.onCheckedChange = { enabled ->
            CharacterSettings.setEnabled(context, enabled)
            RearHostActivity.swipesChanged()
            refresh()
        }
        action.setOnClickListener {
            val model = models.getOrNull(modelPicker.selectedItemPosition) ?: return@setOnClickListener
            if (CharacterModels.installed(context, model)) {
                CharacterSettings.select(context, model)
                RearHostActivity.swipesChanged()
            } else {
                CharacterModels.download(context, model, RearHostActivity::swipesChanged)
            }
            refresh()
        }
        preview.setOnClickListener {
            val model = models.getOrNull(modelPicker.selectedItemPosition) ?: return@setOnClickListener
            if (!CharacterModels.installed(context, model)) return@setOnClickListener
            val layer = CharacterLayer(context)
            layer.minimumHeight = (330 * resources.displayMetrics.density).toInt()
            layer.show(model)
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.character_preview)
                .setView(layer)
                .setPositiveButton(android.R.string.ok, null)
                .setOnDismissListener { layer.close() }
                .show()
        }
        modelPicker.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, item: View?, position: Int, id: Long) = refresh()
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = refresh()
        }
        refresh()
    }

    override fun refresh() {
        if (view == null) return
        val context = requireContext()
        val enabled = CharacterSettings.isEnabled(context)
        val selected = CharacterModels.selected(context)
        mainSwitch.isChecked = enabled
        mainSwitch.setSummary(when {
            !enabled -> R.string.state_off
            selected == null -> R.string.character_needs_model
            !WallpaperSettings.isEnabled(context) -> R.string.character_needs_wallpaper
            else -> R.string.character_ready
        })
        val candidate = models.getOrNull(modelPicker.selectedItemPosition) ?: return
        val downloaded = CharacterModels.installed(context, candidate)
        val using = candidate == selected
        val downloading = CharacterModels.downloading
        action.isEnabled = downloading == null && !using
        preview.isEnabled = downloaded
        action.setText(when {
            using -> R.string.character_using
            downloaded -> R.string.character_use
            else -> R.string.character_download
        })
        status.text = when {
            downloading == candidate.id -> getString(R.string.character_downloading)
            downloading != null -> getString(R.string.character_other_download)
            CharacterModels.failed == candidate.id -> getString(R.string.character_download_failed)
            downloaded -> getString(R.string.character_downloaded)
            else -> Formatter.formatFileSize(context, candidate.bytes)
        }
    }
}
