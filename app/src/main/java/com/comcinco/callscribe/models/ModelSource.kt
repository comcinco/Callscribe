// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe.models

import com.comcinco.callscribe.R
import com.comcinco.callscribe.Problem
import androidx.annotation.StringRes
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.zip.GZIPInputStream

/** Un archivo por descargar. [version] cambia cuando el publicador lo sustituye. */
data class RemoteFile(val url: String, val version: String, val bytes: Long, val sha256: String? = null)

data class Remote(val files: List<RemoteFile>) {
    val version get() = files.joinToString("|") { it.version }
    val bytes get() = files.sumOf { it.bytes }
}

enum class ModelId(
    @param:StringRes val title: Int, @param:StringRes val about: Int, val approxBytes: Long, val files: List<String>,
    /** Sin él no se puede transcribir. */
    val required: Boolean = true,
) {
    TEXT(
        R.string.m_text, R.string.m_text_about, 34_138_702L,
        listOf("en-es-it-pt.tzf", "silero_vad.onnx"),
    ),
    VOICES(
        R.string.m_voices, R.string.m_voices_about, 67_813_246L,
        listOf("nemotron-3-diarization.int8.onnx"),
    ),
    SUMMARY(
        R.string.m_summary, R.string.m_summary_about, 2_620_370_976L,
        listOf("gemma-4-e2b.gguf"), required = false,
    ),
}

/**
 * De dónde salen los modelos: los repositorios públicos de GitHub que los publican y, el de resúmenes, el catálogo de
 * modelos de Docker Hub, que da el tamaño y la suma SHA-256 de cada versión.
 * No depende de Android para poder probarlo en el PC.
 */
class ModelSource(
    private val raw: String = "https://raw.githubusercontent.com/dkaraush/tinyasr/main/models",
    private val releases: String = "https://github.com/k2-fsa/sherpa-onnx/releases/download/speaker-segmentation-models",
    private val api: String = "https://api.github.com/repos/k2-fsa/sherpa-onnx/releases/tags/speaker-segmentation-models",
    private val registry: String = "https://registry-1.docker.io/v2/ai/gemma4",
    private val registryAuth: String = "https://auth.docker.io/token?service=registry.docker.io&scope=repository:ai/gemma4:pull",
) {
    /** Con [sure], si no se puede saber cuál es la última da error en vez de suponer que es la conocida. */
    fun latest(id: ModelId, sure: Boolean = false): Remote = Remote(
        when (id) {
            ModelId.TEXT -> id.files.map { head("$raw/$it.gz") }
            ModelId.VOICES -> listOf(head("$releases/${newestVoices(sure) ?: KNOWN_VOICES}"))
            ModelId.SUMMARY -> listOf(weights())
        }
    )

    /** Las versiones nuevas se publican con otra fecha en el nombre. Sin la lista, vale la que ya se conoce. */
    private fun newestVoices(sure: Boolean): String? = try {
        VOICES_NAME.findAll(text(api)).map { it.value }.maxOrNull()
    } catch (e: IOException) {
        if (sure) throw e
        null
    }

    /** Pase anónimo de Docker Hub; caduca a los pocos minutos. */
    private fun pass(): String = JSONObject(text(registryAuth)).getString("token")

    private fun weights(): RemoteFile = try {
        val m = JSONObject(text("$registry/manifests/$SUMMARY_TAG", mapOf("Authorization" to "Bearer ${pass()}", "Accept" to MANIFEST)))
        val layers = m.getJSONArray("layers").let { a -> List(a.length()) { a.getJSONObject(it) } }
        // La otra capa grande (mmproj) es para imágenes.
        val w = layers.first {
            val name = it.optJSONObject("annotations")?.optString("org.cncf.model.filepath").orEmpty()
            name.endsWith(".gguf") && !name.startsWith("mmproj")
        }
        val digest = w.getString("digest")
        RemoteFile("$registry/blobs/$digest", digest, w.getLong("size"), digest.removePrefix("sha256:"))
    } catch (e: RuntimeException) { // JSON distinto del esperado
        throw Problem(R.string.e_server, cause = e)
    }

    private fun text(url: String, headers: Map<String, String> = emptyMap()): String {
        val c = open(url, "GET", headers = headers)
        try {
            return c.inputStream.use { String(it.readBytes()) }
        } finally {
            c.disconnect()
        }
    }

    private fun head(url: String): RemoteFile {
        val c = open(url, "HEAD")
        try {
            val tag = c.getHeaderField("ETag") ?: c.getHeaderField("Last-Modified")
                ?: throw Problem(R.string.e_server)
            return RemoteFile(url, url.substringAfterLast('/') + "@" + tag.removePrefix("W/").trim('"'), c.contentLengthLong)
        } finally {
            c.disconnect()
        }
    }

    /**
     * Descarga y descomprime [remote] en [dir]. Si se corta, el siguiente intento de la misma versión sigue
     * donde se quedó. Un archivo dañado da error: los gz y bz2 llevan suma de comprobación y el resto trae su SHA-256.
     */
    fun download(id: ModelId, remote: Remote, dir: File, partial: File, progress: (Float) -> Boolean) {
        partial.mkdirs()
        val total = remote.bytes.coerceAtLeast(1)
        val names = remote.files.map { Integer.toHexString(it.version.hashCode()) + ".part" }
        partial.listFiles()?.filter { it.name !in names }?.forEach { it.delete() }
        var before = 0L
        val parts = remote.files.mapIndexed { i, f ->
            File(partial, names[i]).also { part ->
                fetch(f, part) { if (!progress((before + it) * 0.9f / total)) throw CancellationException() }
                before += f.bytes
            }
        }
        dir.mkdirs()
        try {
            parts.forEachIndexed { i, part ->
                val check = { if (!progress(0.9f + 0.1f * i / parts.size)) throw CancellationException() }
                val sha = remote.files[i].sha256
                if (sha != null) {
                    // Ya viene sin comprimir: se mueve, para no ocupar el doble.
                    if (digest(part, check) != sha) throw Problem(R.string.e_damaged)
                    if (!part.renameTo(File(dir, id.files[i]))) throw Problem(R.string.e_store)
                } else part.inputStream().buffered(1 shl 16).use { raw ->
                    if (remote.files[i].url.endsWith(".gz")) copy(GZIPInputStream(raw), File(dir, id.files[i]), check)
                    else untar(raw, id.files, dir, check)
                }
            }
        } catch (e: IOException) {
            parts.forEach { it.delete() } // dañado: la próxima vez, desde cero
            throw e
        }
        id.files.firstOrNull { !File(dir, it).isFile }?.let {
            parts.forEach { p -> p.delete() }
            throw Problem(R.string.e_damaged)
        }
        parts.forEach { it.delete() }
    }

    private fun fetch(f: RemoteFile, part: File, onBytes: (Long) -> Unit) {
        if (f.bytes > 0 && part.length() > f.bytes) part.delete()
        val room = part.absoluteFile.parentFile?.usableSpace ?: Long.MAX_VALUE
        if (f.bytes - part.length() > room - SPARE) {
            throw Problem(R.string.e_space, (f.bytes - part.length() + SPARE) / 1_000_000)
        }
        if (f.bytes <= 0 || part.length() < f.bytes) {
            // El pase es solo para el registro: a la dirección final a la que manda no se le envía.
            val url = if (f.url.startsWith(registry)) location(f.url) else f.url
            val c = open(url, "GET", part.length())
            try {
                val append = c.responseCode == HttpURLConnection.HTTP_PARTIAL
                var done = if (append) part.length() else 0L
                c.inputStream.use { input ->
                    FileOutputStream(part, append).use { out ->
                        val buf = ByteArray(1 shl 16)
                        while (true) {
                            onBytes(done)
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                        }
                    }
                }
            } finally {
                c.disconnect()
            }
        }
        if (f.bytes > 0 && part.length() != f.bytes) throw Problem(R.string.e_cut)
        onBytes(part.length())
    }

    private fun location(url: String): String {
        val c = open(url, "GET", headers = mapOf("Authorization" to "Bearer ${pass()}"), follow = false)
        try {
            return c.getHeaderField("Location") ?: throw Problem(R.string.e_server)
        } finally {
            c.disconnect()
        }
    }

    private fun digest(f: File, check: () -> Unit): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buf = ByteArray(1 shl 18)
            while (true) {
                check()
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun untar(raw: InputStream, wanted: List<String>, dir: File, check: () -> Unit) {
        TarArchiveInputStream(BZip2CompressorInputStream(raw)).use { tar ->
            while (true) {
                val e = tar.nextEntry ?: break
                // Solo se compara el nombre final: ninguna ruta del archivo decide dónde se escribe.
                val name = wanted.firstOrNull { it == e.name.substringAfterLast('/') } ?: continue
                if (e.isFile) copy(tar, File(dir, name), check)
            }
        }
    }

    private fun copy(input: InputStream, to: File, check: () -> Unit) = to.outputStream().use { out ->
        val buf = ByteArray(1 shl 16)
        while (true) {
            check()
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
        }
    }

    private fun open(
        url: String, method: String, from: Long = 0, headers: Map<String, String> = emptyMap(), follow: Boolean = true,
    ): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.setRequestProperty("Accept-Encoding", "identity")
        c.setRequestProperty("User-Agent", "Callscribe")
        headers.forEach(c::setRequestProperty)
        c.instanceFollowRedirects = follow
        if (from > 0) c.setRequestProperty("Range", "bytes=$from-")
        val code = c.responseCode
        if (code !in 200..(if (follow) 299 else 399)) {
            c.disconnect()
            throw Problem(R.string.e_server)
        }
        return c
    }

    private companion object {
        const val KNOWN_VOICES = "sherpa-onnx-nemotron-3-diarization-int8-2026-12-21.tar.bz2"
        const val SUMMARY_TAG = "e2b-qat"
        const val MANIFEST = "application/vnd.oci.image.manifest.v1+json"
        const val SPARE = 300_000_000L
        val VOICES_NAME = Regex("""sherpa-onnx-nemotron-3-diarization-int8-\d{4}-\d{2}-\d{2}\.tar\.bz2""")
    }
}
