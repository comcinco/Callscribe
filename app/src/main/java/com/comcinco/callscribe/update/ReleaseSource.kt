// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe.update

import com.comcinco.callscribe.Problem
import com.comcinco.callscribe.R
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.CancellationException

/** Una versión publicada de la app. [notes] es lo que se escribió al publicarla. */
data class Release(val version: String, val notes: String, val url: String, val bytes: Long, val sha256: String?)

/** 1.10 es más nueva que 1.9, y 1.5 igual que 1.5.0. */
fun isNewer(version: String, than: String): Boolean {
    fun parts(s: String) = s.split('.').map { p -> p.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
    val a = parts(version)
    val b = parts(than)
    for (i in 0 until maxOf(a.size, b.size)) {
        val d = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }
        if (d != 0) return d > 0
    }
    return false
}

/** La última versión publicada en GitHub. No depende de Android para poder probarlo en el PC. */
class ReleaseSource(private val api: String = "https://api.github.com/repos/comcinco/Callscribe/releases/latest") {
    /** null si la última versión publicada todavía no tiene APK. */
    fun latest(): Release? {
        val c = open(api)
        val json = try {
            c.inputStream.use { String(it.readBytes()) }
        } finally {
            c.disconnect()
        }
        try {
            val o = JSONObject(json)
            val assets = o.getJSONArray("assets")
            val apk = List(assets.length()) { assets.getJSONObject(it) }
                .firstOrNull { it.getString("name").endsWith(".apk") && it.optString("state", "uploaded") == "uploaded" } ?: return null
            return Release(
                o.getString("tag_name").removePrefix("v"), if (o.isNull("body")) "" else o.optString("body").trim(),
                apk.getString("browser_download_url"), apk.getLong("size"),
                if (apk.isNull("digest")) null else apk.optString("digest").substringAfter("sha256:", "").ifEmpty { null },
            )
        } catch (e: JSONException) {
            throw Problem(R.string.e_server, cause = e)
        }
    }

    /** Deja el APK en [to] solo cuando está entero. [onProgress] recibe 0..1 y devuelve false para parar. */
    fun download(r: Release, to: File, onProgress: (Float) -> Boolean) {
        val part = File(to.path + ".part")
        val sum = MessageDigest.getInstance("SHA-256")
        val c = open(r.url)
        try {
            var done = 0L
            c.inputStream.use { input ->
                part.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        sum.update(buffer, 0, n)
                        done += n
                        if (done > r.bytes) throw Problem(R.string.e_damaged)
                        if (!onProgress(done.toFloat() / r.bytes)) throw CancellationException()
                    }
                }
            }
            if (done < r.bytes) throw Problem(R.string.e_cut)
            if (r.sha256 != null && sum.digest().joinToString("") { "%02x".format(it) } != r.sha256) throw Problem(R.string.e_damaged)
            if (!part.renameTo(to)) throw IOException("$to")
        } finally {
            c.disconnect()
            part.delete()
        }
    }

    private fun open(url: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.setRequestProperty("Accept-Encoding", "identity")
        c.setRequestProperty("User-Agent", "Callscribe")
        if (c.responseCode != 200) {
            c.disconnect()
            throw Problem(R.string.e_server)
        }
        return c
    }
}
