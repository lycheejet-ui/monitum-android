package com.monitum.app

import com.monitum.app.data.drive.DriveApiDisabledException
import com.monitum.app.data.drive.DriveAuthExpiredException
import com.monitum.app.data.drive.DriveInsufficientScopeException
import com.monitum.app.data.drive.DriveNotFoundException
import com.monitum.app.data.drive.DriveTransientNetworkException
import com.monitum.app.data.drive.HttpGoogleDriveApiClient
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.net.URI
import kotlin.concurrent.thread

class HttpGoogleDriveApiClientTest {

    private lateinit var serverSocket: ServerSocket
    private lateinit var client: HttpGoogleDriveApiClient
    @Volatile
    private var running = true
    private val receivedAuthHeaders = mutableListOf<String?>()
    private val receivedRawPaths = mutableListOf<String>()
    @Volatile
    private var nextOverrideStatus: Int? = null
    @Volatile
    private var nextOverrideBody: String = ""

    private data class HttpResponseSpec(val status: Int, val body: ByteArray)

    @Before
    fun setup() {
        serverSocket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        val storedFiles = linkedMapOf<String, Pair<String, ByteArray>>()
        var folderCreated = false

        thread(isDaemon = true, name = "mock-drive-http") {
            while (running) {
                val socket = try {
                    serverSocket.accept()
                } catch (_: SocketException) {
                    break
                }
                socket.use { sock ->
                    val input = BufferedInputStream(sock.getInputStream())
                    val headerBuf = ByteArrayOutputStream()
                    var prev3 = 0
                    var prev2 = 0
                    var prev1 = 0
                    while (true) {
                        val b = input.read()
                        if (b == -1) break
                        headerBuf.write(b)
                        if (prev3 == '\r'.code && prev2 == '\n'.code && prev1 == '\r'.code && b == '\n'.code) break
                        prev3 = prev2; prev2 = prev1; prev1 = b
                    }
                    val headerText = headerBuf.toString("UTF-8")
                    val lines = headerText.split("\r\n")
                    val requestLine = lines.firstOrNull().orEmpty()
                    val parts = requestLine.split(" ")
                    if (parts.size < 2) return@use
                    val method = parts[0]
                    val uri = URI(parts[1])
                    val headers = mutableMapOf<String, String>()
                    lines.drop(1).forEach { line ->
                        val idx = line.indexOf(':')
                        if (idx > 0) {
                            headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
                        }
                    }
                    val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
                    val bodyBytes = ByteArray(contentLength)
                    var read = 0
                    while (read < contentLength) {
                        val n = input.read(bodyBytes, read, contentLength - read)
                        if (n <= 0) break
                        read += n
                    }

                    synchronized(receivedAuthHeaders) {
                        receivedAuthHeaders += headers["authorization"]
                    }
                    synchronized(receivedRawPaths) {
                        receivedRawPaths += uri.rawPath
                    }

                    val resp: HttpResponseSpec = run {
                        val override = nextOverrideStatus
                        if (override != null) {
                            nextOverrideStatus = null
                            val b = nextOverrideBody.toByteArray(Charsets.UTF_8)
                            nextOverrideBody = ""
                            return@run HttpResponseSpec(override, b)
                        }

                        val path = uri.path
                        val query = uri.rawQuery.orEmpty()
                        when {
                            method == "GET" && path == "/drive/v3/files" && query.contains("mimeType") -> {
                                val s = if (folderCreated) {
                                    """{"files":[{"id":"folder-1","name":"MONITUM Backups"}]}"""
                                } else {
                                    """{"files":[]}"""
                                }
                                HttpResponseSpec(200, s.toByteArray(Charsets.UTF_8))
                            }

                            method == "GET" && path == "/drive/v3/files" && query.startsWith("pageSize=1&") -> {
                                HttpResponseSpec(200, """{"files":[]}""".toByteArray(Charsets.UTF_8))
                            }

                            method == "GET" && path == "/drive/v3/about" -> {
                                HttpResponseSpec(200, """{"user":{"emailAddress":"owner@example.com"}}""".toByteArray(Charsets.UTF_8))
                            }

                            method == "POST" && path == "/drive/v3/files" -> {
                                folderCreated = true
                                HttpResponseSpec(200, """{"id":"folder-1","name":"MONITUM Backups"}""".toByteArray(Charsets.UTF_8))
                            }

                            method == "GET" && path == "/drive/v3/files/folder-1" ->
                                HttpResponseSpec(200, """{"id":"folder-1","trashed":false}""".toByteArray(Charsets.UTF_8))

                            method == "GET" && path == "/drive/v3/files/folder-trashed" ->
                                HttpResponseSpec(200, """{"id":"folder-trashed","trashed":true}""".toByteArray(Charsets.UTF_8))

                            method == "GET" && path == "/drive/v3/files/folder-missing" ->
                                HttpResponseSpec(404, """{"error":{"code":404,"message":"File not found"}}""".toByteArray(Charsets.UTF_8))

                            method == "POST" && path == "/upload/drive/v3/files" -> {
                                val raw = String(bodyBytes, Charsets.UTF_8)
                                val nameMatch = Regex(""""name":"([^"]+)"""").find(raw)
                                val name = nameMatch?.groupValues?.get(1) ?: "MONITUM_Backup_test.monitum.json"
                                val payloadSection = raw.substringAfter("Content-Type: application/json\r\n\r\n")
                                    .substringBeforeLast("\r\n--monitum_")
                                val payload = payloadSection.toByteArray(Charsets.UTF_8)
                                val fileId = "file-${storedFiles.size + 1}"
                                storedFiles[fileId] = name to payload
                                val json = """{"id":"$fileId","name":"$name","size":"${payload.size}","createdTime":"2026-11-30T05:00:00Z"}"""
                                HttpResponseSpec(200, json.toByteArray(Charsets.UTF_8))
                            }

                            method == "GET" && path == "/drive/v3/files" && query.contains("MONITUM_Backup_") -> {
                                val items = storedFiles.entries.joinToString(",") { (id, pair) ->
                                    """{"id":"$id","name":"${pair.first}","size":"${pair.second.size}","createdTime":"2026-11-30T05:00:00Z"}"""
                                }
                                HttpResponseSpec(200, """{"files":[$items]}""".toByteArray(Charsets.UTF_8))
                            }

                            method == "GET" && path.startsWith("/drive/v3/files/") && query.contains("alt=media") -> {
                                val fileId = path.removePrefix("/drive/v3/files/")
                                val bytes = storedFiles[fileId]?.second
                                if (bytes == null) {
                                    HttpResponseSpec(404, """{"error":{"code":404}}""".toByteArray(Charsets.UTF_8))
                                } else {
                                    HttpResponseSpec(200, bytes)
                                }
                            }

                            method == "DELETE" && path.startsWith("/drive/v3/files/") -> {
                                val fileId = path.removePrefix("/drive/v3/files/")
                                storedFiles.remove(fileId)
                                HttpResponseSpec(204, ByteArray(0))
                            }

                            else -> HttpResponseSpec(404, ByteArray(0))
                        }
                    }

                    val out = sock.getOutputStream()
                    val head = buildString {
                        append("HTTP/1.1 ").append(resp.status).append(" OK\r\n")
                        append("Content-Length: ").append(resp.body.size).append("\r\n")
                        append("Connection: close\r\n\r\n")
                    }.toByteArray(Charsets.US_ASCII)
                    out.write(head)
                    if (resp.body.isNotEmpty()) {
                        out.write(resp.body)
                    }
                    out.flush()
                }
            }
        }

        val port = serverSocket.localPort
        client = HttpGoogleDriveApiClient(
            baseApiUrl = "http://127.0.0.1:$port/drive/v3/files",
            baseUploadUrl = "http://127.0.0.1:$port/upload/drive/v3/files",
            baseAboutUrl = "http://127.0.0.1:$port/drive/v3/about"
        )
    }

    @After
    fun tearDown() {
        running = false
        serverSocket.close()
    }

    @Test
    fun folderProbe_crudRoundTrip_andAuthHeader() = runBlocking {
        assertFalse(client.isFolderAccessible("tok-1", "folder-missing"))
        assertFalse(client.isFolderAccessible("tok-1", "folder-trashed"))

        val createdFolderId = client.ensureBackupFolder("tok-1")
        assertEquals("folder-1", createdFolderId)
        assertTrue(client.isFolderAccessible("tok-1", createdFolderId))
        assertEquals("folder-1", client.ensureBackupFolder("tok-1"))

        val payload = """{"encrypted":true,"schema":3}""".toByteArray(Charsets.UTF_8)
        val uploaded = client.uploadBackupFile(
            "tok-1",
            createdFolderId,
            "MONITUM_Backup_2026-11-30_12-00-00.monitum.json",
            payload
        )
        assertEquals("file-1", uploaded.id)

        val listed = client.listBackupFiles("tok-1", createdFolderId)
        assertEquals(1, listed.size)
        assertEquals(uploaded.name, listed.first().name)

        val downloaded = client.downloadBackupFile("tok-1", uploaded.id)
        assertArrayEquals(payload, downloaded)

        client.deleteBackupFile("tok-1", uploaded.id)
        assertTrue(client.listBackupFiles("tok-1", createdFolderId).isEmpty())
        assertTrue(receivedAuthHeaders.all { it == "Bearer tok-1" })
    }

    @Test
    fun errorMapping_401_403Disabled_404_and_503() = runBlocking {
        nextOverrideStatus = 401
        val r401 = runCatching { client.ensureBackupFolder("expired") }.exceptionOrNull()
        assertTrue(r401 is DriveAuthExpiredException)

        nextOverrideStatus = 403
        nextOverrideBody = """{"error":{"errors":[{"reason":"accessNotConfigured"}],"message":"Drive API not enabled"}}"""
        val r403 = runCatching { client.ensureBackupFolder("tok") }.exceptionOrNull()
        assertTrue(r403 is DriveApiDisabledException)

        nextOverrideStatus = 403
        nextOverrideBody = """{"error":{"errors":[{"reason":"insufficientPermissions"}],"message":"Insufficient scopes"}}"""
        val r403Scope = runCatching { client.verifyDriveAccess("tok") }.exceptionOrNull()
        assertTrue(r403Scope is DriveInsufficientScopeException)

        nextOverrideStatus = 404
        val r404 = runCatching { client.downloadBackupFile("tok", "missing") }.exceptionOrNull()
        assertTrue(r404 is DriveNotFoundException)

        nextOverrideStatus = 503
        val r503 = runCatching { client.listBackupFiles("tok", "folder-1") }.exceptionOrNull()
        assertTrue(r503 is DriveTransientNetworkException)
    }

    @Test
    fun verifyDriveAccess_andFetchAuthenticatedEmail_succeedOnHttp200() = runBlocking {
        client.verifyDriveAccess("tok-live")
        assertEquals("owner@example.com", client.fetchAuthenticatedEmail("tok-live"))
    }

    @Test
    fun pathSegmentEncoding_escapesSpacesAndSpecialChars() = runBlocking {
        receivedRawPaths.clear()
        val unsafeId = "folder id/part?1"
        val expectedRawPath = "/drive/v3/files/folder%20id%2Fpart%3F1"

        assertFalse(client.isFolderAccessible("tok-enc", unsafeId))
        assertFalse(client.verifyUploadedFile("tok-enc", unsafeId, expectedMinBytes = 10L))
        val downloadErr = runCatching { client.downloadBackupFile("tok-enc", unsafeId) }.exceptionOrNull()
        assertTrue(downloadErr is DriveNotFoundException)
        client.deleteBackupFile("tok-enc", unsafeId)

        synchronized(receivedRawPaths) {
            assertEquals(4, receivedRawPaths.size)
            assertTrue(receivedRawPaths.all { it == expectedRawPath })
        }
    }

    @Test
    fun oversizedJsonResponse_isRejectedByBoundedReader() = runBlocking {
        nextOverrideStatus = 200
        nextOverrideBody = "x".repeat(10 * 1024 * 1024 + 128)
        val err = runCatching { client.verifyDriveAccess("tok-big") }.exceptionOrNull()
        assertTrue(err is DriveTransientNetworkException)
        val causeChain = generateSequence(err) { it.cause }
            .mapNotNull { it.message }
            .joinToString(" | ")
        assertTrue("Unexpected cause chain: $causeChain", causeChain.contains("maximum allowed size"))
    }
}
