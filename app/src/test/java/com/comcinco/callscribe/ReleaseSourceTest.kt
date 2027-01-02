// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe

import com.comcinco.callscribe.update.ReleaseSource
import com.comcinco.callscribe.update.isNewer
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import kotlin.random.Random

class ReleaseSourceTest {
    @get:Rule val tmp = TemporaryFolder()
    private val server = MockWebServer()
    private val apk = Random(1).nextBytes(300_000)
    private val sha = MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }
    private lateinit var source: ReleaseSource

    @Before fun start() { server.start(); source = ReleaseSource(server.url("/latest").toString()) }
    @After fun stop() = server.shutdown()

    private fun publish(digest: String = "\"sha256:$sha\"", name: String = "Callscribe-1.5.apk") = server.enqueue(
        MockResponse().setBody(
            """{"tag_name":"v1.5.0","body":"- Novedad","assets":[{"name":"notas.txt","size":1,"browser_download_url":"x"},
            {"name":"$name","size":${apk.size},"digest":$digest,"state":"uploaded","browser_download_url":"${server.url("/apk")}"}]}"""
        )
    )
    private fun serve(b: ByteArray) = server.enqueue(MockResponse().setBody(Buffer().write(b)))

    @Test fun versiones() {
        assertTrue(isNewer("1.5.0", "1.4.0"))
        assertTrue(isNewer("1.10", "1.9.3"))
        assertTrue(isNewer("2", "1.99"))
        for ((a, b) in listOf("1.5" to "1.5.0", "1.4.9" to "1.5.0", "1.5.0" to "1.5.0", "" to "1.0", "beta" to "1.0")) assertFalse("$a $b", isNewer(a, b))
    }

    @Test fun descargaYComprueba() {
        publish()
        val r = source.latest()!!
        assertEquals(listOf("1.5.0", "- Novedad", sha), listOf(r.version, r.notes, r.sha256))
        serve(apk)
        val to = File(tmp.root, "a.apk")
        var last = 0f
        source.download(r, to) { last = it; true }
        assertArrayEquals(apk, to.readBytes())
        assertEquals(1f, last)
        assertEquals(listOf("a.apk"), tmp.root.list()!!.toList())
    }

    @Test fun loDanadoOCortadoNoSeGuarda() {
        publish()
        val r = source.latest()!!
        for (b in listOf(apk.copyOf().also { it[9]++ }, apk.copyOf(1000), apk + 1)) {
            serve(b)
            assertThrows(IOException::class.java) { source.download(r, File(tmp.root, "a.apk")) { true } }
            assertEquals(0, tmp.root.list()!!.size)
        }
        serve(apk)
        assertThrows(CancellationException::class.java) { source.download(r, File(tmp.root, "a.apk")) { false } }
        assertEquals(0, tmp.root.list()!!.size)
    }

    @Test fun sinApkOConErrores() {
        publish(name = "codigo.zip")
        assertNull(source.latest())
        publish(digest = "null")
        assertNull(source.latest()!!.sha256)
        server.enqueue(MockResponse().setResponseCode(403))
        assertThrows(IOException::class.java) { source.latest() }
        server.enqueue(MockResponse().setBody("<html>"))
        assertThrows(IOException::class.java) { source.latest() }
    }
}
