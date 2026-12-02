package com.backscreen.wallpaper.character

import android.icu.text.Transliterator
import android.os.Bundle
import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.ProgressBar
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.backscreen.wallpaper.R
import com.backscreen.wallpaper.rear.RearHostActivity
import com.backscreen.wallpaper.music.MusicSettings
import com.backscreen.wallpaper.notifications.NotificationAccess
import com.backscreen.wallpaper.notifications.NotificationSettings
import com.backscreen.wallpaper.notifications.RearNotificationListener
import com.backscreen.wallpaper.ui.MainSwitchBar
import com.backscreen.wallpaper.ui.Refreshable
import com.backscreen.wallpaper.wallpaper.WallpaperSettings
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText

class CharacterFragment : Fragment(R.layout.fragment_character), Refreshable {
    private lateinit var searchIndex: CharacterSearch
    private lateinit var mainSwitch: MainSwitchBar
    private lateinit var search: TextInputEditText
    private lateinit var localOnly: Chip
    private lateinit var results: RecyclerView
    private lateinit var resultCount: TextView
    private lateinit var empty: TextView
    private lateinit var progress: ProgressBar
    private lateinit var downloadStatus: TextView
    private lateinit var musicStatus: TextView
    private lateinit var adapter: ModelAdapter
    private var lastState: CatalogState? = null
    private var saved = emptySet<String>()

    private data class CatalogState(val selected: String?, val downloading: String?, val failed: String?)
    private data class ModelRow(val model: CharacterModel, val downloaded: Boolean, val active: Boolean, val state: CatalogState)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val context = requireContext()
        val transliterator = Transliterator.getInstance("Han-Latin; Latin-ASCII")
        searchIndex = CharacterSearch(CharacterModels.catalog(context), transliterator::transliterate)
        mainSwitch = view.findViewById(R.id.mainSwitch)
        search = view.findViewById(R.id.characterSearch)
        localOnly = view.findViewById(R.id.characterLocalOnly)
        results = view.findViewById(R.id.characterResults)
        resultCount = view.findViewById(R.id.characterResultCount)
        empty = view.findViewById(R.id.characterEmpty)
        progress = view.findViewById(R.id.characterProgress)
        downloadStatus = view.findViewById(R.id.characterDownloadStatus)
        musicStatus = view.findViewById(R.id.musicAccessHint)
        adapter = ModelAdapter()
        results.layoutManager = LinearLayoutManager(context)
        results.adapter = adapter
        mainSwitch.onCheckedChange = { enabled ->
            CharacterSettings.setEnabled(context, enabled)
            RearHostActivity.swipesChanged()
            refresh()
        }
        view.findViewById<MaterialSwitch>(R.id.musicAutoSwitch).apply {
            isChecked = MusicSettings.isEnabled(context)
            setOnCheckedChangeListener { _, enabled ->
                MusicSettings.setEnabled(context, enabled)
                RearNotificationListener.switched(context, enabled || NotificationSettings.isEnabled(context))
                RearHostActivity.musicSettingsChanged()
                if (enabled && !NotificationAccess.isGranted(context)) NotificationAccess.openSettings(context)
                refresh()
            }
        }
        musicStatus.setOnClickListener { NotificationAccess.openSettings(context) }
        search.doAfterTextChanged { updateList(resetScroll = true) }
        localOnly.setOnCheckedChangeListener { _, _ -> updateList(resetScroll = true) }
        lastState = null
        refresh()
    }

    override fun refresh() {
        val context = view?.context ?: return
        val enabled = CharacterSettings.isEnabled(context)
        musicStatus.isVisible = MusicSettings.isEnabled(context) && !NotificationAccess.isGranted(context)
        val state = CatalogState(
            CharacterSettings.selected(context), CharacterModels.downloading, CharacterModels.failed,
        )
        if (state != lastState) {
            saved = CharacterModels.installedIds(context)
            lastState = state
            updateList()
        }
        val downloading = CharacterModels.catalog(context).firstOrNull { it.id == state.downloading }
        progress.isVisible = downloading != null
        downloadStatus.isVisible = downloading != null
        if (downloading != null) {
            val bytes = CharacterModels.downloadedBytes.coerceIn(0, downloading.bytes)
            progress.progress = (1000 * bytes / downloading.bytes).toInt()
            CharacterPalette.accent(context)?.let { progress.progressTintList = android.content.res.ColorStateList.valueOf(it) }
            downloadStatus.text = getString(R.string.character_progress, displayName(downloading),
                Formatter.formatFileSize(context, bytes), Formatter.formatFileSize(context, downloading.bytes))
        }
        mainSwitch.isChecked = enabled
        mainSwitch.setSummary(when {
            !enabled -> R.string.state_off
            state.selected !in saved -> R.string.character_needs_model
            !WallpaperSettings.isEnabled(context) -> R.string.character_needs_wallpaper
            else -> R.string.character_ready
        })
    }

    private fun updateList(resetScroll: Boolean = false) {
        val state = lastState ?: return
        val input = search.text?.toString().orEmpty()
        val models = searchIndex.find(input)
            .filter { !localOnly.isChecked || it.id in saved }
            .let { if (input.isBlank()) it.sortedBy { model -> model.id != state.selected } else it }
        resultCount.text = getString(R.string.character_result_count, models.size)
        empty.isVisible = models.isEmpty()
        empty.setText(if (localOnly.isChecked && input.isBlank()) R.string.character_no_local else R.string.character_no_results)
        adapter.submitList(models.map { ModelRow(it, it.id in saved, it.id == state.selected && it.id in saved, state) }) {
            if (resetScroll) results.scrollToPosition(0)
        }
    }

    private fun use(model: CharacterModel) {
        val context = requireContext().applicationContext
        val activate = {
            CharacterSettings.select(context, model)
            CharacterPalette.prepare(context)
            RearHostActivity.swipesChanged()
            refresh()
        }
        if (CharacterModels.installed(context, model)) activate()
        else {
            val version = CharacterSettings.selectionVersion
            CharacterModels.download(context, model) { success ->
                if (success && version == CharacterSettings.selectionVersion) activate() else refresh()
            }
        }
        refresh()
    }

    private fun tryPreview(model: CharacterModel) {
        val context = requireContext().applicationContext
        if (CharacterModels.installed(context, model)) showPreview(model)
        else CharacterModels.download(context, model) { success ->
            refresh()
            if (success && isResumed && !isHidden && view != null) showPreview(model)
        }
        refresh()
    }

    private fun displayName(model: CharacterModel): String {
        val chinese = resources.configuration.locales[0].language == "zh"
        return if (chinese) "${model.name} · ${model.variantZh}" else "${model.nameEn} · ${model.variant}"
    }

    private fun showPreview(model: CharacterModel) {
        startActivity(CharacterPreviewActivity.intent(requireContext(), model))
    }

    override fun onDestroyView() {
        results.adapter = null
        lastState = null
        super.onDestroyView()
    }

    private inner class ModelAdapter : ListAdapter<ModelRow, ModelHolder>(modelDiff) {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ModelHolder =
            ModelHolder(LayoutInflater.from(parent.context).inflate(R.layout.item_character_model, parent, false))

        override fun onBindViewHolder(holder: ModelHolder, position: Int) {
            holder.bind(getItem(position))
        }
    }

    private inner class ModelHolder(item: View) : RecyclerView.ViewHolder(item) {
        private val title: TextView = item.findViewById(R.id.characterName)
        private val status: TextView = item.findViewById(R.id.characterStatus)
        private val play: MaterialButton = item.findViewById(R.id.characterPreview)
        private val action: MaterialButton = item.findViewById(R.id.characterDownload)

        fun bind(row: ModelRow) {
            val model = row.model
            val busy = row.state.downloading != null
            val size = Formatter.formatFileSize(itemView.context, model.bytes)
            title.text = displayName(model)
            status.text = when {
                row.state.downloading == model.id -> getString(R.string.character_downloading)
                row.state.failed == model.id && !row.downloaded -> getString(R.string.character_download_failed)
                row.downloaded -> getString(R.string.character_local_info, model.nameEn, size)
                else -> getString(R.string.character_remote_info, model.nameEn, size)
            }
            play.setText(if (row.downloaded) R.string.character_preview else R.string.character_preview_download)
            play.isEnabled = row.downloaded || !busy
            play.setOnClickListener { tryPreview(model) }
            action.setText(when {
                row.active -> R.string.character_using
                row.downloaded -> R.string.character_use
                else -> R.string.character_download
            })
            action.isEnabled = !row.active && (row.downloaded || !busy)
            action.setOnClickListener { use(model) }
        }
    }

    private companion object {
        val modelDiff = object : DiffUtil.ItemCallback<ModelRow>() {
            override fun areItemsTheSame(old: ModelRow, new: ModelRow) = old.model.id == new.model.id
            override fun areContentsTheSame(old: ModelRow, new: ModelRow) = old == new
        }
    }
}
