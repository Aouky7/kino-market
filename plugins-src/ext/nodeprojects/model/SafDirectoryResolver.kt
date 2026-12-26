package com.github.tvbox.osc.mobile.ext.nodeprojects.model

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.MediaStore
import java.io.File

/** SAF grants are document access, not filesystem paths; only known local providers are mapped. */
internal class SafDirectoryResolver(private val context: Context) {
    fun resolve(uri: Uri): File {
        require(uri.scheme == "content" && DocumentsContract.isTreeUri(uri)) { "请选择本机项目目录，不能选择单个文件" }
        val authority = uri.authority ?: throw IllegalArgumentException("目录地址缺少文件提供方")
        val documentId = DocumentsContract.getTreeDocumentId(uri)
        val primary = Environment.getExternalStorageDirectory()
        val documentUri = DocumentsContract.buildDocumentUriUsingTree(uri, documentId)
        return LocalDocumentDirectory.resolve(authority, documentId, primary, storageRoots()) { id ->
            val candidates = mutableListOf(documentUri)
            when {
                id.startsWith("msd:") || id.startsWith("msf:") -> id.substringAfter(':').toLongOrNull()?.let { row ->
                    candidates += ContentUris.withAppendedId(MediaStore.Files.getContentUri("external"), row)
                }
                id.toLongOrNull() != null -> candidates += ContentUris.withAppendedId(Uri.parse("content://downloads/public_downloads"), id.toLong())
            }
            candidates.firstNotNullOfOrNull(::queryDataPath)
        }
    }

    private fun storageRoots(): Map<String, File> {
        val manager = context.getSystemService(StorageManager::class.java)
        val roots = linkedMapOf<String, File>()
        for (volume in manager.storageVolumes) {
            if (volume.isPrimary) continue
            val uuid = volume.uuid ?: continue
            val directory = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) volume.directory else {
                // On API 26–29, derive only from a framework-provided app directory on this exact volume.
                context.getExternalFilesDirs(null).filterNotNull().firstOrNull {
                    manager.getStorageVolume(it)?.uuid.equals(uuid, ignoreCase = true)
                }?.let { external ->
                    val root = external.parentFile?.parentFile?.parentFile?.parentFile
                    root?.takeIf { File(it, "Android/data/${context.packageName}/files").canonicalFile == external.canonicalFile }
                }
            }
            if (directory != null) roots[uuid] = directory
        }
        return roots
    }

    private fun queryDataPath(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf("_data"), null, null, null)?.use { cursor ->
            val column = cursor.getColumnIndex("_data")
            if (column >= 0 && cursor.moveToFirst() && !cursor.isNull(column)) cursor.getString(column) else null
        }
    }.getOrNull()
}

/** Provider mapping is kept pure so opaque IDs and path traversal are covered on the JVM. */
internal object LocalDocumentDirectory {
    const val EXTERNAL_STORAGE = "com.android.externalstorage.documents"
    const val DOWNLOADS = "com.android.providers.downloads.documents"

    fun resolve(
        authority: String,
        documentId: String,
        primary: File,
        volumes: Map<String, File> = emptyMap(),
        dataPath: (String) -> String? = { null }
    ): File {
        require(documentId.isNotBlank() && !documentId.contains('\u0000')) { "文件提供方返回了无效的目录 ID" }
        return when (authority) {
            EXTERNAL_STORAGE -> {
                require(documentId.contains(':')) { "无法识别本机存储目录 ID：$documentId" }
                val volume = documentId.substringBefore(':')
                val relative = documentId.substringAfter(':')
                val root = if (volume.equals("primary", ignoreCase = true)) primary
                    else volumes.entries.firstOrNull { it.key.equals(volume, ignoreCase = true) }?.value
                        ?: throw IllegalArgumentException("存储卷 $volume 未挂载或无法访问，请重新选择本机可读目录")
                ProjectPaths.resolveWithin(root, relative.ifEmpty { "." }, allowRoot = true)
            }
            DOWNLOADS -> when {
                documentId == "downloads" -> File(primary, "Download").canonicalFile
                documentId.startsWith("raw:") -> absolutePath(documentId.removePrefix("raw:"))
                documentId.startsWith("msd:") || documentId.startsWith("msf:") || documentId.toLongOrNull() != null -> {
                    require(documentId.substringAfter(':').toLongOrNull()?.let { it >= 0 } == true) { "下载目录 ID 无效：$documentId" }
                    val path = dataPath(documentId)?.takeIf(String::isNotBlank)
                        ?: throw IllegalArgumentException("下载提供方未开放此目录的本机路径（$documentId）。请从文件选择器的内部存储或 SD 卡入口重新选择同一目录。")
                    absolutePath(path)
                }
                else -> throw IllegalArgumentException("无法解析此下载目录的本机路径（$documentId）。请从内部存储或 SD 卡入口重新选择，应用不会复制项目。")
            }
            else -> throw IllegalArgumentException("文件提供方 $authority 未提供受支持的本机目录路径。云盘和虚拟目录不能直接运行，请选择内部存储或 SD 卡中的项目；应用不会复制项目。")
        }
    }

    private fun absolutePath(path: String): File {
        require(path.isNotBlank() && !path.contains('\u0000') && File(path).isAbsolute) { "文件提供方返回了无效的本机绝对路径" }
        return File(path).canonicalFile
    }
}
