package com.backscreen.wallpaper.character

import android.content.Context
import android.util.AtomicFile
import com.backscreen.wallpaper.core.BackScreen
import com.backscreen.wallpaper.core.FeatureSettings
import org.json.JSONObject
import org.json.JSONArray
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.Executors

internal data class CharacterModel(
    val id: String,
    val name: String,
    val nameEn: String,
    val variant: String,
    val variantZh: String,
    val path: String,
    val bytes: Long,
    val gitBlob: String,
    val revision: String,
    val aliases: List<String>,
    val variantAliases: List<String>,
)

internal object CharacterSettings : FeatureSettings("character") {
    var selectionVersion = 0
        private set
    fun selected(context: Context): String? = prefs(context).getString("model", null)
    fun group(context: Context): String? = prefs(context).getString("interaction_group", null)

    fun setGroup(context: Context, id: String?) {
        prefs(context).edit().putString("interaction_group", id).apply()
    }

    fun select(context: Context, model: CharacterModel) {
        selectionVersion++
        prefs(context).edit().putString("model", model.id).apply()
    }
}

internal data class CharacterGroup(
    val id: String,
    val members: List<CharacterModel>,
    val name: String,
    val nameEn: String,
) {
    val available get() = members.size > 1
}

internal object CharacterModels {
    private val worker = Executors.newSingleThreadExecutor()
    private var catalog: List<CharacterModel>? = null
    private var groups: List<CharacterGroup>? = null

    @Volatile var downloading: String? = null
        private set
    @Volatile var failed: String? = null
        private set
    @Volatile var downloadedBytes: Long = 0
        private set

    fun catalog(context: Context): List<CharacterModel> {
        catalog?.let { return it }
        val document = context.assets.open("character/models.json").bufferedReader().use { JSONObject(it.readText()) }
        val revision = document.getString("revision")
        val json = document.getJSONArray("models")
        return List(json.length()) { index ->
            val item = json.getJSONObject(index)
            CharacterModel(
                item.getString("id"), item.getString("name"), item.getString("nameEn"),
                item.getString("variant"), item.getString("variantZh"), item.getString("path"),
                item.getLong("bytes"), item.getString("gitBlob"), revision,
                item.strings("aliases"), item.strings("variantAliases"),
            )
        }.also { catalog = it }
    }

    private fun JSONObject.strings(key: String): List<String> {
        val array = getJSONArray(key)
        return List(array.length(), array::getString)
    }

    fun selected(context: Context) =
        catalog(context).firstOrNull { it.id == CharacterSettings.selected(context) && installed(context, it) }

    fun groups(context: Context): List<CharacterGroup> {
        groups?.let { return it }
        val byId = catalog(context).associateBy { it.id }
        val rows = context.assets.open("character/groups.json").bufferedReader().use { JSONArray(it.readText()) }
        return List(rows.length()) { index ->
            val row = rows.getJSONObject(index)
            CharacterGroup(row.getString("id"), row.strings("members").map(byId::getValue),
                row.optString("name"), row.optString("nameEn"))
        }.also { groups = it }
    }

    fun selectedGroup(context: Context): CharacterGroup? {
        val id = CharacterSettings.group(context) ?: return null
        return groups(context).firstOrNull { it.id == id && it.available }
            ?.takeIf { group -> group.members.all { installed(context, it) } }
    }

    fun prepareGroup(context: Context, group: CharacterGroup, onComplete: (Boolean) -> Unit) {
        val missing = group.members.firstOrNull { !installed(context, it) }
        if (missing == null) onComplete(true)
        else download(context, missing) { success ->
            if (success) prepareGroup(context, group, onComplete) else onComplete(false)
        }
    }

    fun installed(context: Context, model: CharacterModel) = file(context, model).length() == model.bytes

    fun installedIds(context: Context): Set<String> {
        val saved = File(context.filesDir, "character-models").listFiles().orEmpty()
            .filter { it.isFile && it.extension == "glb" }
            .associate { it.nameWithoutExtension to it.length() }
        return catalog(context).filter { saved[it.id] == it.bytes }.mapTo(mutableSetOf()) { it.id }
    }

    fun file(context: Context, model: CharacterModel) =
        File(context.filesDir, "character-models/${model.id}.glb")

    @Synchronized
    fun download(context: Context, model: CharacterModel, onComplete: (Boolean) -> Unit) {
        if (downloading != null) return
        val app = context.applicationContext
        downloading = model.id
        downloadedBytes = 0
        failed = null
        worker.execute {
            val sources = listOf(
                "https://cdn.jsdelivr.net/gh/lihaohong6/BlueArchiveModels@${model.revision}/",
                "https://raw.githubusercontent.com/lihaohong6/BlueArchiveModels/${model.revision}/",
            )
            val success = sources.any { source ->
                downloadedBytes = 0
                try {
                    fetch(app, model, source)
                    true
                } catch (e: IOException) {
                    BackScreen.log("Character download ${model.id}: ${e.message}")
                    false
                }
            }
            BackScreen.mainHandler.post {
                if (!success) failed = model.id
                downloading = null
                onComplete(success)
            }
        }
    }

    private fun fetch(context: Context, model: CharacterModel, source: String) {
        val connection = URI.create(source + model.path).toURL().openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 12_000
            connection.readTimeout = 20_000
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("HTTP ${connection.responseCode}")
            if (connection.contentLengthLong >= 0 && connection.contentLengthLong != model.bytes) {
                throw IOException("Unexpected model size")
            }
            val target = AtomicFile(file(context, model))
            val output = target.startWrite()
            try {
                // Git hashes the blob header followed by the exact file contents.
                val digest = MessageDigest.getInstance("SHA-1")
                digest.update("blob ${model.bytes}\u0000".toByteArray(Charsets.UTF_8))
                var bytes = 0L
                connection.inputStream.use { input ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        bytes += count
                        if (bytes > model.bytes) throw IOException("Model exceeds expected size")
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                        downloadedBytes = bytes
                    }
                }
                val hash = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
                if (bytes != model.bytes || hash != model.gitBlob) throw IOException("Model integrity check failed")
                target.finishWrite(output)
            } catch (e: IOException) {
                target.failWrite(output)
                throw e
            }
        } finally {
            connection.disconnect()
        }
    }
}
