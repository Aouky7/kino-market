package com.github.tvbox.osc.mobile.ext.nodeprojects.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

/** Native Node requires a filesystem directory; the SAF grant alone cannot authorize it. */
@Composable
internal fun rememberProjectDirectoryPicker(onPicked: (Uri) -> Unit): () -> Unit {
    val context = LocalContext.current
    var showPermission by remember { mutableStateOf(false) }
    var permissionError by remember { mutableStateOf<String?>(null) }
    fun hasAccess(): Boolean {
        val legacy = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        return if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager() || (Environment.isExternalStorageLegacy() && legacy)
            else legacy
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            onPicked(uri)
        }
    }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (hasAccess()) { showPermission = false; picker.launch(null) }
        else permissionError = "尚未获得文件访问权限。开启后才能直接在原目录运行 Node.js。"
    }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasAccess()) { showPermission = false; picker.launch(null) }
        else permissionError = "需要读写存储权限，才能使用原目录中的源码、配置和依赖。"
    }
    if (showPermission) {
        AlertDialog(onDismissRequest = { showPermission = false }, title = { Text("允许直接访问项目目录") },
            text = { Text(permissionError ?: "Node.js 将直接读取你选择的项目目录，npm 会把依赖写入该目录。请在系统设置中允许文件访问，然后选择本地项目。") },
            confirmButton = { TextButton(onClick = {
                permissionError = null
                if (Build.VERSION.SDK_INT >= 30) {
                    runCatching { settings.launch(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:${context.packageName}"))) }
                        .recoverCatching { settings.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                        .onFailure { permissionError = "无法打开权限页面，请到系统设置中为此应用开启所有文件访问权限。" }
                } else permissions.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE))
            }) { Text("去授权") } },
            dismissButton = { TextButton(onClick = { showPermission = false }) { Text("取消") } })
    }
    return { if (hasAccess()) picker.launch(null) else { permissionError = null; showPermission = true } }
}
