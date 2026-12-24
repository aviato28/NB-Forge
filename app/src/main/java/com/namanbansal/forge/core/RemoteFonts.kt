package com.namanbansal.forge.core

import android.content.Context
import android.graphics.Typeface
import com.namanbansal.forge.ForgeApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.security.MessageDigest

/**
 * The signature / handwriting fonts are not in the APK: each is fetched once from the latest GitHub release (the CI attaches
 * `fonts-remote/` to it), checked against its SHA-256 and kept in app storage. Until then, or offline on first use, the
 * system "cursive" family stands in, so nothing is ever blocked on the network.
 */
object RemoteFonts {
    enum class Font(val label: String, val file: String, val sha256: String) {
        DANCING("Dancing Script", "sig_dancing_script.ttf", "21808625578fe8d8cd10cb684be546dca077b27cd03a53a2f1ec11dc743c924c"),
        CAVEAT("Caveat", "sig_caveat.ttf", "0bdb6b660482d31531b3945849fba5916b3ef8695da7024a9e6b9ee3c4157988"),
        SACRAMENTO("Sacramento", "sig_sacramento.ttf", "9341fda10adbfeb7efc94302b34507a3e227d7e7f5c432df3f5ac8753ff73d24"),
    }

    const val BASE_URL = "https://github.com/aviato28/NB-Forge/releases/latest/download/"

    private fun dir(context: Context) = File(context.filesDir, "fonts")

    fun cached(context: Context, font: Font): File? = File(dir(context), font.file).takeIf { it.isFile }

    /** The downloaded face, or null when it is not on this phone yet. */
    fun downloaded(context: Context, font: Font): Typeface? = cached(context, font)?.let { runCatching { Typeface.createFromFile(it) }.getOrNull() }

    fun typeface(context: Context, font: Font): Typeface = downloaded(context, font) ?: Typeface.create("cursive", Typeface.NORMAL)

    /** Fetches any missing font. Returns true if something new arrived (redraw). Never throws. */
    suspend fun ensure(
        context: Context,
        fonts: List<Font> = Font.entries,
        fetch: (String) -> ByteArray = { url -> httpGet(context, url) },
    ): Boolean = withContext(Dispatchers.IO) {
        var added = false
        for (f in fonts) {
            if (cached(context, f) != null) continue
            try {
                val bytes = fetch(BASE_URL + f.file)
                val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
                if (digest != f.sha256) continue
                val folder = dir(context).apply { mkdirs() }
                val tmp = File(folder, f.file + ".tmp").apply { writeBytes(bytes) }
                if (tmp.renameTo(File(folder, f.file))) added = true else tmp.delete()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // offline or not published yet: the fallback face is used
            }
        }
        added
    }

    private fun httpGet(context: Context, url: String): ByteArray =
        ForgeApp.from(context).http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
            val body = r.body ?: throw java.io.IOException("Empty")
            body.bytes().also { if (it.size > 2_000_000) throw java.io.IOException("Too big") }
        }
}
