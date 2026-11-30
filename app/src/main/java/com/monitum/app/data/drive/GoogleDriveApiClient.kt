package com.monitum.app.data.drive

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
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

class DriveAuthExpiredException(message: String = "Google Drive 授权令牌已过期或被撤销，请重新授权。") :
    Exception(message)

class DriveTransientNetworkException(message: String, cause: Throwable? = null) :
    Exception(message, cause)

class DriveApiDisabledException(message: String) : Exception(message)

class DriveNotFoundException(message: String) : Exception(message)

class DriveApiException(message: String, val statusCode: Int = -1) : Exception(message)

interface DriveRemoteStorage {
    suspend fun isFolderAccessible(accessToken: String, folderId: String): Boolean
    suspend fun ensureBackupFolder(accessToken: String): String
    suspend fun uploadBackupFile(
        accessToken: String,
        folderId: String,
        fileName: String,
        contentBytes: ByteArray
    ): DriveBackupFile
    suspend fun listBackupFiles(accessToken: String, folderId: String): List<DriveBackupFile>
    suspend fun downloadBackupFile(accessToken: String, fileId: String): ByteArray
    suspend fun deleteBackupFile(accessToken: String, fileId: String)
}

object DriveBackupNaming {
    const val BACKUP_FOLDER_NAME = "MONITUM Backups"
    const val FILE_PREFIX = "MONITUM_Backup_"
    const val FILE_EXTENSION = ".monitum.json"
    private val fileStampFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")

    fun formatBackupFileName(
        epochMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String {
        val dt = LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), zoneId)
        return "$FILE_PREFIX${dt.format(fileStampFormatter)}$FILE_EXTENSION"
    }
}

class HttpGoogleDriveApiClient(
    private val baseApiUrl: String = DEFAULT_DRIVE_FILES_URL,
    private val baseUploadUrl: String = DEFAULT_DRIVE_UPLOAD_URL
) : DriveRemoteStorage {

    private val json = Json {
        ignoreUnknownKeys = true
    }

    companion object {
        const val DEFAULT_DRIVE_FILES_URL = "https://www.googleapis.com/drive/v3/files"
        const val DEFAULT_DRIVE_UPLOAD_URL = "https://www.googleapis.com/upload/drive/v3/files"
        private const val FOLDER_MIME = "application/vnd.google-apps.folder"
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
    }

    override suspend fun isFolderAccessible(accessToken: String, folderId: String): Boolean =
        withContext(Dispatchers.IO) {
            if (folderId.isBlank()) return@withContext false
            try {
                val encodedId = URLEncoder.encode(folderId, "UTF-8")
                val response = executeRequest(
                    url = "$baseApiUrl/$encodedId?fields=id,trashed",
                    method = "GET",
                    accessToken = accessToken
                )
                val dto = json.decodeFromString<DriveFolderProbeDto>(String(response, Charsets.UTF_8))
                dto.id.isNotBlank() && dto.trashed != true
            } catch (e: DriveNotFoundException) {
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
            accessToken = accessToken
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
            body = createMetadata.toByteArray(Charsets.UTF_8)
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
            body = multipartBody
        )
        val dto = json.decodeFromString<DriveFileDto>(String(response, Charsets.UTF_8))
        dto.toModel(fallbackSize = contentBytes.size.toLong())
    }

    override suspend fun listBackupFiles(
        accessToken: String,
        folderId: String
    ): List<DriveBackupFile> = withContext(Dispatchers.IO) {
        val query = "'$folderId' in parents and name contains '${DriveBackupNaming.FILE_PREFIX}' and trashed = false"
        val encodedQ = URLEncoder.encode(query, "UTF-8")
        val url = "$baseApiUrl?q=$encodedQ&spaces=drive&orderBy=createdTime desc&pageSize=100&fields=files(id,name,size,createdTime)"
        val response = executeRequest(
            url = url,
            method = "GET",
            accessToken = accessToken
        )
        val list = json.decodeFromString<DriveFileListResponse>(String(response, Charsets.UTF_8))
        list.files.map { it.toModel() }
            .sortedByDescending { it.createdAtMillis }
    }

    override suspend fun downloadBackupFile(
        accessToken: String,
        fileId: String
    ): ByteArray = withContext(Dispatchers.IO) {
        executeRequest(
            url = "$baseApiUrl/$fileId?alt=media",
            method = "GET",
            accessToken = accessToken
        )
    }

    override suspend fun deleteBackupFile(
        accessToken: String,
        fileId: String
    ) {
        withContext(Dispatchers.IO) {
            executeRequest(
                url = "$baseApiUrl/$fileId",
                method = "DELETE",
                accessToken = accessToken
            )
        }
    }

    private fun executeRequest(
        url: String,
        method: String,
        accessToken: String,
        contentType: String? = null,
        body: ByteArray? = null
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
            val bytes = stream?.use { it.readBytes() } ?: ByteArray(0)
            when (code) {
                in 200..299 -> bytes
                401 -> throw DriveAuthExpiredException()
                404 -> throw DriveNotFoundException("云端备份目录或文件已不存在（404）。")
                403 -> {
                    val text = String(bytes, Charsets.UTF_8)
                    when {
                        text.contains("accessNotConfigured", ignoreCase = true) ||
                            text.contains("SERVICE_DISABLED", ignoreCase = true) ->
                            throw DriveApiDisabledException("Google Cloud 项目尚未启用 Google Drive API，请开启后重试。")
                        text.contains("rateLimitExceeded", ignoreCase = true) ||
                            text.contains("userRateLimitExceeded", ignoreCase = true) ->
                            throw DriveTransientNetworkException("Google Drive 请求频率受限，稍后将自动重试。")
                        else ->
                            throw DriveApiException("Google Drive 权限不足或文件未授权访问（403）。", 403)
                    }
                }
                429, in 500..599 -> throw DriveTransientNetworkException("Google Drive 服务暂时不可用（HTTP $code），将稍后重试。")
                else -> throw DriveApiException("Google Drive 接口请求失败（HTTP $code）。", code)
            }
        } catch (e: DriveAuthExpiredException) {
            throw e
        } catch (e: DriveTransientNetworkException) {
            throw e
        } catch (e: DriveApiDisabledException) {
            throw e
        } catch (e: DriveNotFoundException) {
            throw e
        } catch (e: DriveApiException) {
            throw e
        } catch (e: IOException) {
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
private data class DriveFolderProbeDto(
    val id: String = "",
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
