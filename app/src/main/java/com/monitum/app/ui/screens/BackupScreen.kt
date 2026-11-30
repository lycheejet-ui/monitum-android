package com.monitum.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.monitum.app.data.backup.BackupManager
import com.monitum.app.data.backup.BackupPreview
import com.monitum.app.data.backup.BackupValidationResult
import com.monitum.app.data.backup.ImportMode
import com.monitum.app.util.DateTimeUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

class BackupViewModel(
    private val backupManager: BackupManager
) : ViewModel() {
    private val _pendingPreview = MutableStateFlow<BackupPreview?>(null)
    val pendingPreview = _pendingPreview.asStateFlow()

    private val _messages = MutableSharedFlow<String>()
    val messages = _messages.asSharedFlow()

    fun exportToUri(context: android.content.Context, uri: Uri) {
        viewModelScope.launch {
            runCatching {
                val json = withContext(Dispatchers.IO) { backupManager.exportBackupJson() }
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    } ?: error("无法写入目标文件")
                }
            }.onSuccess {
                _messages.emit("JSON 备份导出成功")
            }.onFailure {
                _messages.emit("导出失败：${it.localizedMessage ?: "未知错误"}")
            }
        }
    }

    fun inspectImportUri(context: android.content.Context, uri: Uri) {
        viewModelScope.launch {
            runCatching {
                val raw = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                        it.readText()
                    } ?: error("无法读取备份文件")
                }
                withContext(Dispatchers.IO) { backupManager.parseAndValidateBackup(raw) }
            }.onSuccess { result ->
                when (result) {
                    is BackupValidationResult.Valid -> _pendingPreview.value = result.preview
                    is BackupValidationResult.Invalid -> _messages.emit(result.reason)
                }
            }.onFailure {
                _messages.emit("读取失败：${it.localizedMessage ?: "未知错误"}")
            }
        }
    }

    fun dismissPreview() {
        _pendingPreview.value = null
    }

    fun confirmImport(mode: ImportMode) {
        val preview = _pendingPreview.value ?: return
        viewModelScope.launch {
            _pendingPreview.value = null
            runCatching {
                withContext(Dispatchers.IO) {
                    backupManager.importBackup(preview.document, mode)
                }
            }.onSuccess { summary ->
                _messages.emit(
                    "导入完成：分组 ${summary.importedGroups} · 清单 ${summary.importedLists} · 任务 ${summary.importedTasks} · 步骤 ${summary.importedSubtasks}"
                )
            }.onFailure {
                _messages.emit("导入失败：${it.localizedMessage ?: "事务已回滚"}")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupScreen(
    viewModel: BackupViewModel,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val preview by viewModel.pendingPreview.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    var confirmReplaceAll by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            viewModel.exportToUri(context, uri)
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.inspectImportUri(context, uri)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
                    }
                },
                title = { Text("数据安全与备份恢复") }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "本地 SQLCipher + Android Keystore 加密已启用",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "所有分组、案件清单、任务与备注均在本地数据库静态加密存储，不上传任何第三方服务器或云端服务。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            item {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("标准 JSON 导出", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "导出包含版本号与 SHA-256 完整性校验码的全量四层数据结构，便于迁移或离线归档。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = {
                                val stamp = LocalDateTime.now()
                                    .format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm"))
                                exportLauncher.launch("monitum-backup-$stamp.json")
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Outlined.Upload, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("导出 JSON 备份文件")
                        }
                    }
                }
            }

            item {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("校验与导入恢复", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "导入前自动校验 JSON 结构、SHA-256 校验和与四层引用完整性，绝不会静默覆盖现有数据。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Outlined.Download, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("选择 JSON 备份文件导入")
                        }
                    }
                }
            }
        }
    }

    preview?.let { info ->
        AlertDialog(
            onDismissRequest = { viewModel.dismissPreview() },
            title = { Text("备份校验通过 · 导入预览") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("导出时间：${DateTimeUtils.formatEpochMillis(info.document.exportedAt)}")
                    Text("备份版本：Schema v${info.document.schemaVersion} (App ${info.document.appVersion})")
                    Text("包含内容：${info.groupCount} 分组 · ${info.listCount} 清单 · ${info.taskCount} 任务 · ${info.subtaskCount} 子任务")
                    if (info.conflictingIdsCount > 0) {
                        Text(
                            text = "检测到 ${info.conflictingIdsCount} 条记录与本地 ID 重合。",
                            color = MaterialTheme.colorScheme.secondary,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Text(
                        text = "「合并导入」仅补充本地不存在的记录；「覆盖恢复」将清空本地现状并替换为备份内容。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(onClick = { viewModel.confirmImport(ImportMode.MERGE_KEEP_EXISTING) }) {
                    Text("合并导入")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = { confirmReplaceAll = true }
                    ) {
                        Text("覆盖恢复", color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = { viewModel.dismissPreview() }) {
                        Text("取消")
                    }
                }
            }
        )
    }

    if (confirmReplaceAll && preview != null) {
        AlertDialog(
            onDismissRequest = { confirmReplaceAll = false },
            title = { Text("二次确认：覆盖当前全部数据？") },
            text = {
                Text("系统将在事务替换前自动保留本地安全快照，但当前界面中的全部现有数据将被替换为所选备份内容。")
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        confirmReplaceAll = false
                        viewModel.confirmImport(ImportMode.REPLACE_ALL)
                    }
                ) {
                    Text("确认覆盖恢复")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmReplaceAll = false }) { Text("取消") }
            }
        )
    }
}
