package com.backscreen.wallpaper.character

import android.content.Context
import android.util.AtomicFile
import com.backscreen.wallpaper.core.BackScreen
import com.backscreen.wallpaper.core.FeatureSettings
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
    val variant: String,
    val variantZh: String,
    val path: String,
    val bytes: Long,
    val sha256: String,
)

internal object CharacterSettings : FeatureSettings("character") {
    fun selected(context: Context): String? = prefs(context).getString("model", null)

    fun select(context: Context, model: CharacterModel) {
        prefs(context).edit().putString("model", model.id).apply()
    }
}

internal object CharacterModels {
    private const val REVISION = "06bb8e91b0b93ce9f8bf26c80ee94046fd1cb734"
    private val sources = listOf(
        "https://cdn.jsdelivr.net/gh/lihaohong6/BlueArchiveModels@$REVISION/",
        "https://raw.githubusercontent.com/lihaohong6/BlueArchiveModels/$REVISION/",
    )
    private val worker = Executors.newSingleThreadExecutor()
    private var catalog: List<CharacterModel>? = null

    @Volatile var downloading: String? = null
        private set
    @Volatile var failed: String? = null
        private set

    fun catalog(context: Context): List<CharacterModel> {
        catalog?.let { return it }
        val json = context.assets.open("character/models.json").bufferedReader().use { JSONArray(it.readText()) }
        return List(json.length()) { index ->
            val item = json.getJSONObject(index)
            CharacterModel(
                item.getString("id"), item.getString("name"), item.getString("variant"),
                item.getString("variantZh"), item.getString("path"), item.getLong("bytes"), item.getString("sha256"),
            )
        }.also { catalog = it }
    }

    fun selected(context: Context) =
        catalog(context).firstOrNull { it.id == CharacterSettings.selected(context) && installed(context, it) }

    fun installed(context: Context, model: CharacterModel) = file(context, model).length() == model.bytes

    fun file(context: Context, model: CharacterModel) =
        File(context.filesDir, "character-models/${model.id}.glb")

    @Synchronized
    fun download(context: Context, model: CharacterModel, onSelected: () -> Unit) {
        if (downloading != null) return
        val app = context.applicationContext
        downloading = model.id
        failed = null
        worker.execute {
            val success = sources.any { source ->
                try {
                    fetch(app, model, source)
                    true
                } catch (e: IOException) {
                    BackScreen.log("Character download ${model.id}: ${e.message}")
                    false
                }
            }
            BackScreen.mainHandler.post {
                if (success) CharacterSettings.select(app, model) else failed = model.id
                downloading = null
                if (success) onSelected()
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
                val digest = MessageDigest.getInstance("SHA-256")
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
                    }
                }
                val hash = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
                if (bytes != model.bytes || hash != model.sha256) throw IOException("Model integrity check failed")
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
