// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe

import com.comcinco.callscribe.models.ModelId
import com.comcinco.callscribe.models.ModelSource
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.CancellationException
import java.util.zip.GZIPOutputStream
import kotlin.random.Random

class ModelSourceTest {
    @get:Rule val tmp = TemporaryFolder()
    private val files = mutableMapOf<String, ByteArray>()
    private val etags = mutableMapOf<String, String>()
    private val ranges = mutableListOf<String?>()
    private lateinit var server: MockWebServer
    private lateinit var source: ModelSource
    private val model = Random(1).nextBytes(500_000)

    @Before fun start() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path!!.startsWith("/reg/") && request.getHeader("Authorization") != "Bearer pase")
                    return MockResponse().setResponseCode(401)
                if (request.path == "/cdn" && request.getHeader("Authorization") != null) return MockResponse().setResponseCode(400)
                if (request.path!!.startsWith("/reg/blobs/")) return MockResponse().setResponseCode(307).setHeader("Location", server.url("/cdn"))
                val body = files[request.path] ?: return MockResponse().setResponseCode(404)
                val r = MockResponse().setHeader("ETag", "\"${etags[request.path] ?: "v1"}\"")
                if (request.method == "HEAD") return r.setHeader("Content-Length", body.size)
                val range = request.getHeader("Range")
                ranges += range
                val from = range?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
                return r.setResponseCode(if (from > 0) 206 else 200).setBody(Buffer().write(body, from, body.size - from))
            }
        }
        server.start()
        val base = server.url("/").toString().removeSuffix("/")
        source = ModelSource("$base/raw", "$base/rel", "$base/api", "$base/reg", "$base/auth")
        files["/auth"] = """{"token":"pase"}""".toByteArray()
        gemma(model)
        files["/raw/en-es-it-pt.tzf.gz"] = gz(model)
        files["/raw/silero_vad.onnx.gz"] = gz(byteArrayOf(1, 2, 3))
        files["/rel/$OLD"] = tar("carpeta/nemotron-3-diarization.int8.onnx", model)
        files["/api"] = """{"assets":[{"name":"$OLD"},{"name":"otro.tar.bz2"}]}""".toByteArray()
    }

    private fun sha(b: ByteArray) = java.security.MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun gemma(b: ByteArray, digest: String = sha(b)) {
        fun layer(name: String, d: String, size: Int) =
            """{"digest":"sha256:$d","size":$size,"annotations":{"org.cncf.model.filepath":"$name"}}"""
        files["/reg/manifests/e2b-qat"] =
            """{"layers":[${layer("mmproj-F16.gguf", "00", 9)},${layer("gemma.gguf", digest, b.size)}]}""".toByteArray()
        files["/reg/blobs/sha256:$digest"] = ByteArray(0)
        files["/cdn"] = b
    }

    @After fun stop() = server.shutdown()

    private fun gz(b: ByteArray) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()
    private fun tar(name: String, b: ByteArray) = ByteArrayOutputStream().also { o ->
        TarArchiveOutputStream(BZip2CompressorOutputStream(o)).use {
            it.putArchiveEntry(TarArchiveEntry(name).apply { size = b.size.toLong() }); it.write(b); it.closeArchiveEntry()
        }
    }.toByteArray()

    private val out get() = File(tmp.root, "out")
    private val part get() = File(tmp.root, "part")

    @Test fun descargaLosDos() {
        for (id in ModelId.entries) {
            val seen = mutableListOf<Float>()
            source.download(id, source.latest(id), out, part) { seen += it; true }
            assertArrayEquals(model, File(out, id.files[0]).readBytes())
            assertEquals(seen.sorted(), seen)
            assertTrue(part.list()!!.isEmpty())
        }
        assertArrayEquals(byteArrayOf(1, 2, 3), File(out, "silero_vad.onnx").readBytes())
    }

    @Test fun detectaVersionesNuevas() {
        val text = source.latest(ModelId.TEXT).version
        assertEquals(text, source.latest(ModelId.TEXT).version)
        etags["/raw/en-es-it-pt.tzf.gz"] = "v2"
        assertNotEquals(text, source.latest(ModelId.TEXT).version)

        val voices = source.latest(ModelId.VOICES).version
        val new = OLD.replace("2026-12-21", "2027-02-01")
        files["/rel/$new"] = files.getValue("/rel/$OLD")
        files["/api"] = """{"assets":[{"name":"$new"},{"name":"$OLD"}]}""".toByteArray()
        assertNotEquals(voices, source.latest(ModelId.VOICES).version)
        assertTrue(source.latest(ModelId.VOICES).files.single().url.endsWith(new))
        files.remove("/api") // sin la lista, la versión conocida
        assertEquals(voices, source.latest(ModelId.VOICES).version)
        // Para decir que hay una actualización no vale suponerla.
        assertThrows(IOException::class.java) { source.latest(ModelId.VOICES, sure = true) }
    }

    @Test fun resumenes() {
        val r = source.latest(ModelId.SUMMARY)
        assertEquals(model.size.toLong(), r.bytes)
        assertThrows(CancellationException::class.java) { source.download(ModelId.SUMMARY, r, out, part) { it < 0.3f } }
        val had = part.listFiles()!!.single().length()
        source.download(ModelId.SUMMARY, r, out, part) { true }
        assertEquals("bytes=$had-", ranges.last())
        assertArrayEquals(model, File(out, ModelId.SUMMARY.files[0]).readBytes())
        // Llega algo distinto de lo que anuncia el catálogo.
        gemma(model, "ab".repeat(32))
        val bad = source.latest(ModelId.SUMMARY)
        assertNotEquals(r.version, bad.version)
        assertThrows(IOException::class.java) { source.download(ModelId.SUMMARY, bad, out, part) { true } }
        assertTrue(part.list()!!.isEmpty())
    }

    @Test fun sigueDondeSeCorto() {
        val r = source.latest(ModelId.VOICES)
        assertThrows(CancellationException::class.java) { source.download(ModelId.VOICES, r, out, part) { it < 0.3f } }
        val had = part.listFiles()!!.single().length()
        assertTrue(had > 0)
        source.download(ModelId.VOICES, r, out, part) { true }
        assertEquals("bytes=$had-", ranges.last())
        assertArrayEquals(model, File(out, ModelId.VOICES.files[0]).readBytes())
    }

    @Test fun rechazaArchivosDanados() {
        val path = "/raw/en-es-it-pt.tzf.gz"
        files[path] = files.getValue(path).copyOf().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }
        assertThrows(IOException::class.java) { source.download(ModelId.TEXT, source.latest(ModelId.TEXT), out, part) { true } }
        assertTrue(part.list()!!.isEmpty())
        files["/rel/$OLD"] = tar("otra-cosa.onnx", model)
        assertThrows(IOException::class.java) { source.download(ModelId.VOICES, source.latest(ModelId.VOICES), out, part) { true } }
        assertFalse(File(out, "otra-cosa.onnx").exists())
    }

    /** Contra GitHub de verdad: MODELS_LIVE=carpeta gradle testDebugUnitTest --tests '*deVerdad*' */
    @Test fun deVerdad() {
        val dir = System.getenv("MODELS_LIVE")
        assumeTrue(dir != null)
        for (id in ModelId.entries) {
            val r = ModelSource().latest(id)
            println("$id ${r.version} ${r.bytes}")
            ModelSource().download(id, r, File(dir!!), part) { true }
        }
    }

    private companion object { const val OLD = "sherpa-onnx-nemotron-3-diarization-int8-2026-12-21.tar.bz2" }
}
