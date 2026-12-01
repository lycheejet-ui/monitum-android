package com.monitum.app.data.drive

import com.monitum.app.util.MonitumLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

data class DriveBackupFile(
    val id: String,
    val name: String,
    val sizeBytes: Long,
    val createdAtMillis: Long
)

class DriveAuthExpiredException(message: String = "Google Drive 授权令牌已过期或无效（HTTP 401），请重新授权。") :
    Exception(message)

class DriveTransientNetworkException(message: String, cause: Throwable? = null) :
    Exception(message, cause)

class DriveInsufficientScopeException(message: String) : Exception(message)

class DriveApiDisabledException(message: String) : Exception(message)

class DriveNotFoundException(message: String) : Exception(message)

class DriveApiException(message: String, val statusCode: Int = -1) : Exception(message)

interface DriveRemoteStorage {
    suspend fun verifyDriveAccess(accessToken: String) {}
    suspend fun fetchAuthenticatedEmail(accessToken: String): String? = null
    suspend fun isFolderAccessible(accessToken: String, folderId: String): Boolean
    suspend fun ensureBackupFolder(accessToken: String): String
    suspend fun uploadBackupFile(
        accessToken: String,
        folderId: String,
        fileName: String,
        contentBytes: ByteArray
    ): DriveBackupFile
    suspend fun verifyUploadedFile(
        accessToken: String,
        fileId: String,
        expectedMinBytes: Long
    ): Boolean = fileId.isNotBlank()
    suspend fun listBackupFiles(accessToken: String, folderId: String): List<DriveBackupFile>
    suspend fun downloadBackupFile(accessToken: String, fileId: String): ByteArray
    suspend fun deleteBackupFile(accessToken: String, fileId: String)
}

enum class BackupTriggerKind(val suffixTag: String, val labelZh: String) {
    AUTO("_auto", "自动同步"),
    MANUAL("_manual", "手动备份"),
    SAFETY("_safety", "安全快照")
}

object DriveBackupNaming {
    const val BACKUP_FOLDER_NAME = "MONITUM Backups"
    const val FILE_PREFIX = "MONITUM_Backup_"
    const val FILE_EXTENSION = ".monitum.json"
    private val fileStampFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")

    fun formatBackupFileName(
        epochMillis: Long,
        trigger: BackupTriggerKind = BackupTriggerKind.MANUAL,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String {
        val dt = LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), zoneId)
        val tag = if (trigger == BackupTriggerKind.MANUAL) "" else trigger.suffixTag
        return "$FILE_PREFIX${dt.format(fileStampFormatter)}$tag$FILE_EXTENSION"
    }

    fun parseTriggerKind(fileName: String): BackupTriggerKind = when {
        fileName.contains("_safety$FILE_EXTENSION") -> BackupTriggerKind.SAFETY
        fileName.contains("_auto$FILE_EXTENSION") -> BackupTriggerKind.AUTO
        else -> BackupTriggerKind.MANUAL
    }
}

class HttpGoogleDriveApiClient(
    private val baseApiUrl: String = DEFAULT_DRIVE_FILES_URL,
    private val baseUploadUrl: String = DEFAULT_DRIVE_UPLOAD_URL,
    private val baseAboutUrl: String = DEFAULT_DRIVE_ABOUT_URL,
    private val diagnosticsStore: DriveDiagnosticsStore? = null
) : DriveRemoteStorage {

    private val json = Json {
        ignoreUnknownKeys = true
    }

    companion object {
        const val DEFAULT_DRIVE_FILES_URL = "https://www.googleapis.com/drive/v3/files"
        const val DEFAULT_DRIVE_UPLOAD_URL = "https://www.googleapis.com/upload/drive/v3/files"
        const val DEFAULT_DRIVE_ABOUT_URL = "https://www.googleapis.com/drive/v3/about"
        private const val FOLDER_MIME = "application/vnd.google-apps.folder"
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
        private const val MAX_JSON_RESPONSE_BYTES = 10 * 1024 * 1024
        private const val MAX_BACKUP_DOWNLOAD_BYTES = 64 * 1024 * 1024
        private const val STREAM_BUFFER_BYTES = 8 * 1024
    }

    override suspend fun verifyDriveAccess(accessToken: String): Unit = withContext(Dispatchers.IO) {
        val url = "$baseApiUrl?pageSize=1&spaces=drive&fields=files(id,name)"
        val response = executeRequest(
            url = url,
            method = "GET",
            accessToken = accessToken,
            opName = "verify_drive_files_list"
        )
        json.decodeFromString<DriveFileListResponse>(String(response, Charsets.UTF_8))
    }

    override suspend fun fetchAuthenticatedEmail(accessToken: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val response = executeRequest(
                url = "$baseAboutUrl?fields=user(emailAddress)",
                method = "GET",
                accessToken = accessToken,
                opName = "fetch_about_user"
            )
            json.decodeFromString<DriveAboutDto>(String(response, Charsets.UTF_8))
                .user?.emailAddress?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    override suspend fun isFolderAccessible(accessToken: String, folderId: String): Boolean =
        withContext(Dispatchers.IO) {
            if (folderId.isBlank()) return@withContext false
            try {
                val encodedId = encodePathSegment(folderId)
                val response = executeRequest(
                    url = "$baseApiUrl/$encodedId?fields=id,trashed",
                    method = "GET",
                    accessToken = accessToken,
                    opName = "probe_backup_folder"
                )
                val dto = json.decodeFromString<DriveFolderProbeDto>(String(response, Charsets.UTF_8))
                dto.id.isNotBlank() && dto.trashed != true
            } catch (_: DriveNotFoundException) {
                false
            } catch (e: DriveApiException) {
                if (e.statusCode == 403 || e.statusCode == 404) false else throw e
            }
        }

    override suspend fun ensureBackupFolder(accessToken: String): String = withContext(Dispatchers.IO) {
        val query = "name = '${DriveBackupNaming.BACKUP_FOLDER_NAME}' and mimeType = '$FOLDER_MIME' and 'root' in parents and trashed = false"
        val encodedQ = URLEncoder.encode(query, "UTF-8")
        val listUrl = "$baseApiUrl?q=$encodedQ&spaces=drive&fields=files(id,name)&pageSize=5"

        val listResponse = executeRequest(
            url = listUrl,
            method = "GET",
            accessToken = accessToken,
            opName = "find_backup_folder"
        )
        val parsedList = json.decodeFromString<DriveFileListResponse>(String(listResponse, Charsets.UTF_8))
        val existingId = parsedList.files.firstOrNull()?.id
        if (!existingId.isNullOrBlank()) {
            return@withContext existingId
        }

        val createMetadata = """{"name":"${DriveBackupNaming.BACKUP_FOLDER_NAME}","mimeType":"$FOLDER_MIME","parents":["root"]}"""
        val createResponse = executeRequest(
            url = "$baseApiUrl?fields=id,name",
            method = "POST",
            accessToken = accessToken,
            contentType = "application/json; charset=UTF-8",
            body = createMetadata.toByteArray(Charsets.UTF_8),
            opName = "create_backup_folder"
        )
        val created = json.decodeFromString<DriveFileDto>(String(createResponse, Charsets.UTF_8))
        created.id
    }

    override suspend fun uploadBackupFile(
        accessToken: String,
        folderId: String,
        fileName: String,
        contentBytes: ByteArray
    ): DriveBackupFile = withContext(Dispatchers.IO) {
        val boundary = "monitum_${UUID.randomUUID()}"
        val metadataJson = """{"name":"$fileName","parents":["$folderId"],"mimeType":"application/json"}"""

        val prefix = buildString {
            append("--").append(boundary).append("\r\n")
            append("Content-Type: application/json; charset=UTF-8\r\n\r\n")
            append(metadataJson).append("\r\n")
            append("--").append(boundary).append("\r\n")
            append("Content-Type: application/json\r\n\r\n")
        }.toByteArray(Charsets.UTF_8)
        val suffix = "\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8)
        val multipartBody = prefix + contentBytes + suffix

        val response = executeRequest(
            url = "$baseUploadUrl?uploadType=multipart&fields=id,name,size,createdTime",
            method = "POST",
            accessToken = accessToken,
            contentType = "multipart/related; boundary=$boundary",
            body = multipartBody,
            opName = "upload_backup_multipart"
        )
        val dto = json.decodeFromString<DriveFileDto>(String(response, Charsets.UTF_8))
        dto.toModel(fallbackSize = contentBytes.size.toLong())
    }

    override suspend fun verifyUploadedFile(
        accessToken: String,
        fileId: String,
        expectedMinBytes: Long
    ): Boolean = withContext(Dispatchers.IO) {
        if (fileId.isBlank()) return@withContext false
        try {
            val encodedId = encodePathSegment(fileId)
            val response = executeRequest(
                url = "$baseApiUrl/$encodedId?fields=id,size,trashed",
                method = "GET",
                accessToken = accessToken,
                opName = "verify_uploaded_backup_file"
            )
            val dto = json.decodeFromString<DriveFileProbeDto>(String(response, Charsets.UTF_8))
            val remoteSize = dto.size?.toLongOrNull() ?: 0L
            dto.id.isNotBlank() && dto.trashed != true && remoteSize >= expectedMinBytes
        } catch (_: DriveNotFoundException) {
            false
        }
    }

    override suspend fun listBackupFiles(
        accessToken: String,
        folderId: String
    ): List<DriveBackupFile> = withContext(Dispatchers.IO) {
        val query = "'$folderId' in parents and name contains '${DriveBackupNaming.FILE_PREFIX}' and trashed = false"
        val encodedQ = URLEncoder.encode(query, "UTF-8")
        val url = "$baseApiUrl?q=$encodedQ&spaces=drive&orderBy=createdTime%20desc&pageSize=100&fields=files(id,name,size,createdTime)"
        val response = executeRequest(
            url = url,
            method = "GET",
            accessToken = accessToken,
            opName = "list_backup_files"
        )
        val list = json.decodeFromString<DriveFileListResponse>(String(response, Charsets.UTF_8))
        list.files.map { it.toModel() }
            .sortedByDescending { it.createdAtMillis }
    }

    override suspend fun downloadBackupFile(
        accessToken: String,
        fileId: String
    ): ByteArray = withContext(Dispatchers.IO) {
        val encodedId = encodePathSegment(fileId)
        executeRequest(
            url = "$baseApiUrl/$encodedId?alt=media",
            method = "GET",
            accessToken = accessToken,
            opName = "download_backup_file",
            maxResponseBytes = MAX_BACKUP_DOWNLOAD_BYTES
        )
    }

    override suspend fun deleteBackupFile(
        accessToken: String,
        fileId: String
    ) {
        withContext(Dispatchers.IO) {
            val encodedId = encodePathSegment(fileId)
            executeRequest(
                url = "$baseApiUrl/$encodedId",
                method = "DELETE",
                accessToken = accessToken,
                opName = "delete_backup_file"
            )
        }
    }

    private fun encodePathSegment(segment: String): String =
        URLEncoder.encode(segment, "UTF-8").replace("+", "%20")

    private fun readBoundedBytes(stream: InputStream, maxBytes: Int): ByteArray {
        val buffer = ByteArray(STREAM_BUFFER_BYTES)
        val out = ByteArrayOutputStream()
        var total = 0
        while (true) {
            val read = stream.read(buffer)
            if (read == -1) break
            total += read
            if (total > maxBytes) {
                throw IOException("Response exceeded maximum allowed size ($maxBytes bytes)")
            }
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun executeRequest(
        url: String,
        method: String,
        accessToken: String,
        contentType: String? = null,
        body: ByteArray? = null,
        opName: String = method,
        maxResponseBytes: Int = MAX_JSON_RESPONSE_BYTES
    ): ByteArray {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("Authorization", "Bearer $accessToken")
            if (contentType != null) {
                setRequestProperty("Content-Type", contentType)
            }
            if (body != null) {
                doOutput = true
                setFixedLengthStreamingMode(body.size)
            }
        }

        return try {
            if (body != null) {
                conn.outputStream.use { it.write(body) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val errorCap = minOf(maxResponseBytes, MAX_JSON_RESPONSE_BYTES)
            val cap = if (code in 200..299) maxResponseBytes else errorCap
            val bytes = stream?.use { readBoundedBytes(it, cap) } ?: ByteArray(0)
            MonitumLogger.i("drive_http_response", "op=$opName,method=$method,code=$code")
            diagnosticsStore?.recordDriveHttp(code, "$opName ($method) -> HTTP $code")
            when (code) {
                in 200..299 -> bytes
                401 -> throw DriveAuthExpiredException()
                404 -> throw DriveNotFoundException("云端备份目录或文件已不存在（404）。")
                403 -> {
                    val text = String(bytes, Charsets.UTF_8)
                    when {
                        text.contains("accessNotConfigured", ignoreCase = true) ||
                            text.contains("SERVICE_DISABLED", ignoreCase = true) ->
                            throw DriveApiDisabledException("Google Cloud 项目尚未启用 Google Drive API，请开启后重试（HTTP 403）。")
                        text.contains("insufficientPermissions", ignoreCase = true) ||
                            text.contains("insufficientFilePermissions", ignoreCase = true) ||
                            text.contains("ACCESS_TOKEN_SCOPE_INSUFFICIENT", ignoreCase = true) ->
                            throw DriveInsufficientScopeException("当前访问令牌缺少 drive.file 权限（HTTP 403）。")
                        text.contains("rateLimitExceeded", ignoreCase = true) ||
                            text.contains("userRateLimitExceeded", ignoreCase = true) ->
                            throw DriveTransientNetworkException("Google Drive 请求频率受限（HTTP 403），稍后将自动重试。")
                        else ->
                            throw DriveApiException("Google Drive 权限不足或文件未授权访问（HTTP 403）。", 403)
                    }
                }
                429, in 500..599 -> throw DriveTransientNetworkException("Google Drive 服务暂时不可用（HTTP $code），将稍后重试。")
                else -> throw DriveApiException("Google Drive 接口请求失败（HTTP $code）。", code)
            }
        } catch (e: DriveAuthExpiredException) {
            throw e
        } catch (e: DriveTransientNetworkException) {
            throw e
        } catch (e: DriveInsufficientScopeException) {
            throw e
        } catch (e: DriveApiDisabledException) {
            throw e
        } catch (e: DriveNotFoundException) {
            throw e
        } catch (e: DriveApiException) {
            throw e
        } catch (e: IOException) {
            MonitumLogger.w("drive_http_io_error", "op=$opName,err=${e.javaClass.simpleName}")
            diagnosticsStore?.recordDriveHttp(0, "$opName -> 网络异常 (${e.javaClass.simpleName})")
            throw DriveTransientNetworkException("网络连接中断或超时，无法访问 Google Drive。", e)
        } finally {
            conn.disconnect()
        }
    }
}

@Serializable
private data class DriveFileListResponse(
    val files: List<DriveFileDto> = emptyList()
)

@Serializable
private data class DriveAboutDto(
    val user: DriveAboutUserDto? = null
)

@Serializable
private data class DriveAboutUserDto(
    val emailAddress: String? = null
)

@Serializable
private data class DriveFolderProbeDto(
    val id: String = "",
    val trashed: Boolean? = null
)

@Serializable
private data class DriveFileProbeDto(
    val id: String = "",
    val size: String? = null,
    val trashed: Boolean? = null
)

@Serializable
private data class DriveFileDto(
    val id: String = "",
    val name: String = "",
    val size: String? = null,
    val createdTime: String? = null
) {
    fun toModel(fallbackSize: Long = 0L): DriveBackupFile {
        val parsedCreated = createdTime?.let {
            runCatching { Instant.parse(it).toEpochMilli() }.getOrNull()
        } ?: System.currentTimeMillis()
        return DriveBackupFile(
            id = id,
            name = name,
            sizeBytes = size?.toLongOrNull() ?: fallbackSize,
            createdAtMillis = parsedCreated
        )
    }
}
