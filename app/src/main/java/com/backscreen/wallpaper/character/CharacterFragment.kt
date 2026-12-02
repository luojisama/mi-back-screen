package com.backscreen.wallpaper.character

import android.icu.text.Transliterator
import android.os.Bundle
import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.ProgressBar
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Toast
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
import com.google.android.material.dialog.MaterialAlertDialogBuilder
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
    private lateinit var groupButton: MaterialButton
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
        groupButton = view.findViewById(R.id.characterGroup)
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
        groupButton.setOnClickListener { chooseGroup() }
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
        val group = CharacterModels.selectedGroup(context)
        groupButton.isEnabled = enabled && state.downloading == null
        groupButton.text = if (group == null) getString(R.string.character_group_choose)
            else getString(R.string.character_group_current, groupName(group))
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
            state.selected !in saved && group == null -> R.string.character_needs_model
            !WallpaperSettings.isEnabled(context) -> R.string.character_needs_wallpaper
            group != null -> R.string.character_group_ready
            else -> R.string.character_ready
        })
    }

    private fun groupName(group: CharacterGroup): String {
        val chinese = resources.configuration.locales[0].language == "zh"
        if (!group.available) return if (chinese) group.name else group.nameEn
        return group.members.joinToString(" + ") { model ->
            val name = if (chinese) model.name else model.nameEn
            val variant = if (chinese) model.variantZh else model.variant
            if (model.variant == "Default") name else "$name ($variant)"
        }
    }

    private fun chooseGroup() {
        val context = requireContext()
        val options = CharacterModels.groups(context).map { it to groupName(it) }
        val search = EditText(context).apply {
            setSingleLine()
            setHint(R.string.character_search)
        }
        val results = ListView(context)
        val rows = ArrayAdapter<String>(context, android.R.layout.simple_list_item_1)
        results.adapter = rows
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val inset = (20 * resources.displayMetrics.density).toInt()
            setPadding(inset, 0, inset, 0)
            addView(search)
            addView(results, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            minimumHeight = (260 * resources.displayMetrics.density).toInt()
        }
        var visible = options
        fun filter(query: String) {
            val tokens = query.trim().split(Regex("\\s+")).filter(String::isNotEmpty)
            visible = options.filter { (group, title) ->
                val keywords = "$title ${group.name} ${group.nameEn}" + group.members.joinToString(" ", prefix = " ") {
                    "${it.name} ${it.nameEn} ${it.variant} ${it.aliases.joinToString(" ")} ${it.variantAliases.joinToString(" ")}"
                }
                tokens.all { keywords.contains(it, ignoreCase = true) }
            }
            rows.clear()
            rows.addAll(visible.map { (group, title) ->
                if (group.available) title else getString(R.string.character_group_unavailable, title)
            })
        }
        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.character_group_choose)
            .setView(content)
            .setNeutralButton(R.string.character_group_single) { _, _ ->
                CharacterSettings.setGroup(context, null)
                RearHostActivity.swipesChanged()
                refresh()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        results.setOnItemClickListener { _, _, index, _ ->
            val group = visible[index].first
            if (!group.available) return@setOnItemClickListener
            dialog.dismiss()
            val app = context.applicationContext
            CharacterModels.prepareGroup(app, group) { success ->
                if (success) {
                    CharacterSettings.setGroup(app, group.id)
                    RearHostActivity.swipesChanged()
                } else {
                    Toast.makeText(app, R.string.character_download_failed, Toast.LENGTH_SHORT).show()
                }
                refresh()
            }
            refresh()
        }
        filter("")
        search.doAfterTextChanged { filter(it?.toString().orEmpty()) }
        dialog.show()
        dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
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
