package com.github.tvbox.osc.mobile.ext.nodeprojects.model

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.CancellationException

/** New imports run in their original filesystem directory. The old copy worker supports existing clients. */
class ProjectImporter(context: Context, private val store: ProjectStore) {
    private val context = context.applicationContext
    private val resolver = context.applicationContext.contentResolver

    fun importLinked(
        uri: Uri,
        onProgress: (ImportProgress) -> Unit = {},
        isCancelled: () -> Boolean = { false }
    ): ProjectRecord {
        onProgress(ImportProgress("正在解析原目录", uri.toString()))
        if (isCancelled()) throw CancellationException("项目导入已取消")
        val directory = SafDirectoryResolver(context).resolve(uri)
        return ProjectLinkWorker(store).link(directory, uri.toString(), onProgress, isCancelled)
    }

    fun migrateToLinked(
        id: String,
        onProgress: (ImportProgress) -> Unit = {},
        isCancelled: () -> Boolean = { false }
    ): ProjectRecord {
        val record = store.get(id) ?: throw IllegalArgumentException("项目不存在：$id")
        if (record.storageMode == ProjectStorageMode.LINKED) return record
        val sourceUri = record.sourceUri?.takeIf(String::isNotBlank)
            ?: throw IllegalArgumentException("旧项目未记录原目录，请重新选择项目目录；保留的旧副本不会自动启动")
        onProgress(ImportProgress("正在定位旧项目的原目录", sourceUri))
        if (isCancelled()) throw CancellationException("项目迁移已取消")
        return ProjectLinkWorker(store).migrate(id, SafDirectoryResolver(context).resolve(Uri.parse(sourceUri)), onProgress, isCancelled)
    }

    fun importProject(
        uri: Uri,
        onProgress: (ImportProgress) -> Unit = {},
        isCancelled: () -> Boolean = { false }
    ): ProjectRecord {
        require(DocumentsContract.isTreeUri(uri)) { "请选择项目目录，不能选择单个文件" }
        val rootUri = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
        val source = SafProjectSource.read(resolver, rootUri)
        return ProjectImportWorker(store).import(source, uri.toString(), onProgress, isCancelled)
    }
}

/** Register metadata only; never copies or changes files in the selected directory. */
internal class ProjectLinkWorker(private val store: ProjectStore) {
    fun link(
        directory: File,
        sourceUri: String? = null,
        onProgress: (ImportProgress) -> Unit = {},
        isCancelled: () -> Boolean = { false }
    ): ProjectRecord {
        val (root, info) = inspect(directory, onProgress, isCancelled)
        val record = ProjectRecord(
            id = UUID.randomUUID().toString(), name = info.name?.takeIf(String::isNotBlank) ?: root.name.ifBlank { "未命名项目" },
            directory = root.absolutePath, sourceUri = sourceUri, packageInfo = info,
            config = ProjectConfig(script = if (info.scripts.containsKey("start")) "start" else null),
            dependencyState = when {
                info.parseError != null -> DependencyState.UNKNOWN
                !info.hasDependencies -> DependencyState.NOT_REQUIRED
                File(root, "node_modules").isDirectory -> DependencyState.INSTALLED
                else -> DependencyState.MISSING
            }, lastError = info.parseError,
            operationMessage = if (info.parseError != null) "已关联原目录，请修复 package.json 后重新扫描" else "原目录已关联，可直接启动",
            storageMode = ProjectStorageMode.LINKED
        )
        val registered = store.registerLinked(record)
        onProgress(ImportProgress(if (registered.id == record.id) "导入完成" else "此目录已在项目列表中", root.absolutePath))
        return registered
    }

    fun migrate(
        id: String,
        directory: File,
        onProgress: (ImportProgress) -> Unit = {},
        isCancelled: () -> Boolean = { false }
    ): ProjectRecord {
        val (root, info) = inspect(directory, onProgress, isCancelled)
        return store.migrateToLinked(id, root, info).also { onProgress(ImportProgress("已切换为原目录，旧副本已保留", root.absolutePath)) }
    }

    private fun inspect(directory: File, onProgress: (ImportProgress) -> Unit, isCancelled: () -> Boolean): Pair<File, PackageInfo> {
        fun checkCancelled() {
            if (isCancelled() || Thread.currentThread().isInterrupted) throw CancellationException("项目导入已取消")
        }
        checkCancelled()
        val root = directory.canonicalFile
        require(root.exists()) { "所选目录不存在或应用无法访问：${root.absolutePath}。请检查文件访问权限并重新选择原目录。" }
        require(root.isDirectory) { "选择的项目不是目录：${root.absolutePath}" }
        require(root.canRead() && root.list() != null) { "应用无法直接读取所选目录：${root.absolutePath}。请授予文件访问权限后重新选择目录；仅文件选择器授权可能不足以运行本地 Node 项目。" }
        onProgress(ImportProgress("正在识别原目录项目", root.absolutePath))
        val info = PackageInspector.inspect(root)
        checkCancelled()
        return root to info
    }
}

/** Small source boundary keeps the copy transaction testable without an Android device. */
internal interface ProjectSource {
    val name: String
    val isDirectory: Boolean
    fun children(): List<ProjectSource>
    fun open(): InputStream
}

internal class ProjectImportWorker(private val store: ProjectStore) {
    fun import(
        source: ProjectSource,
        sourceUri: String? = null,
        onProgress: (ImportProgress) -> Unit = {},
        isCancelled: () -> Boolean = { false }
    ): ProjectRecord {
        require(source.isDirectory) { "选择的项目不是目录" }
        val id = UUID.randomUUID().toString()
        val staging = File(store.root, "imports/$id")
        val destination = store.projectDirectory(id)
        var files = 0
        var bytes = 0L
        var currentPath = ""
        var committed = false
        fun checkCancelled() {
            if (isCancelled() || Thread.currentThread().isInterrupted) throw CancellationException("项目导入已取消，可重新选择目录重试")
        }
        fun progress(stage: String) = onProgress(ImportProgress(stage, currentPath, files, bytes))
        fun copyDirectory(folder: ProjectSource, output: File, relative: String, depth: Int) {
            checkCancelled()
            require(depth <= 100) { "目录嵌套超过 100 层：$relative" }
            check(output.isDirectory || output.mkdirs()) { "无法创建目录：$relative" }
            currentPath = relative
            progress("正在扫描目录")
            for (child in folder.children()) {
                checkCancelled()
                ProjectPaths.requireChildName(child.name)
                if (child.isDirectory && child.name in excludedDirectories) continue
                currentPath = if (relative.isBlank()) child.name else "$relative/${child.name}"
                val target = ProjectPaths.resolveWithin(staging, currentPath)
                require(!target.exists()) { "目录包含重复文件名：$currentPath" }
                if (child.isDirectory) {
                    copyDirectory(child, target, currentPath, depth + 1)
                } else {
                    progress("正在复制文件")
                    child.open().use { input ->
                        target.outputStream().use { outputStream ->
                            val buffer = ByteArray(64 * 1024)
                            var lastProgress = System.nanoTime()
                            while (true) {
                                checkCancelled()
                                val count = input.read(buffer)
                                if (count < 0) break
                                outputStream.write(buffer, 0, count)
                                bytes += count
                                val now = System.nanoTime()
                                if (now - lastProgress >= 100_000_000L) {
                                    progress("正在复制文件")
                                    lastProgress = now
                                }
                            }
                        }
                    }
                    files++
                    progress("正在复制文件")
                }
            }
        }
        try {
            checkCancelled()
            progress("正在导入")
            copyDirectory(source, staging, "", 0)
            checkCancelled()
            currentPath = "package.json"
            progress("正在识别项目")
            val info = PackageInspector.inspect(staging)
            val name = info.name?.takeIf(String::isNotBlank) ?: source.name.ifBlank { "未命名项目" }
            checkCancelled()
            check(staging.renameTo(destination)) { "无法将导入项目移动到管理目录" }
            val record = ProjectRecord(
                id = id, name = name, directory = destination.absolutePath, sourceUri = sourceUri,
                packageInfo = info, config = ProjectConfig(script = if (info.scripts.containsKey("start")) "start" else null),
                dependencyState = when {
                    info.parseError != null -> DependencyState.UNKNOWN
                    info.hasDependencies -> DependencyState.MISSING
                    else -> DependencyState.NOT_REQUIRED
                }, lastError = info.parseError,
                operationMessage = if (info.parseError != null) "已导入，请修复 package.json 后重新扫描" else "导入完成"
            )
            store.save(record)
            committed = true
            currentPath = ""
            progress("导入完成")
            return record
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            throw IOException("导入失败${currentPath.takeIf(String::isNotBlank)?.let { "（$it）" } ?: ""}：${error.message}", error)
        } finally {
            // A cancellation/failure is retryable and never registers a partially copied project.
            runCatching { ProjectPaths.deleteTree(staging) }
            if (!committed) runCatching { ProjectPaths.deleteTree(destination) }
        }
    }

    companion object {
        val excludedDirectories: Set<String> = setOf(".git", ".gradle", "node_modules", ".cache")
    }
}

private class SafProjectSource(
    private val resolver: ContentResolver,
    private val uri: Uri,
    override val name: String,
    override val isDirectory: Boolean
) : ProjectSource {
    override fun children(): List<ProjectSource> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(uri, DocumentsContract.getDocumentId(uri))
        val cursor = resolver.query(childrenUri, projection, null, null, null)
            ?: throw IOException("文件提供方无法读取目录：$name")
        return cursor.use {
            val result = mutableListOf<ProjectSource>()
            while (it.moveToNext()) {
                val childUri = DocumentsContract.buildDocumentUriUsingTree(uri, it.getString(0))
                result += SafProjectSource(resolver, childUri, it.getString(1) ?: "", it.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR)
            }
            result
        }
    }

    override fun open(): InputStream = resolver.openInputStream(uri) ?: throw IOException("无法打开文件：$name")

    companion object {
        private val projection = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE)

        fun read(resolver: ContentResolver, uri: Uri): SafProjectSource {
            val cursor = resolver.query(uri, projection, null, null, null)
                ?: throw IOException("文件提供方无法读取所选目录")
            return cursor.use {
                require(it.moveToFirst()) { "所选目录不存在或无权访问" }
                SafProjectSource(resolver, uri, it.getString(1) ?: "", it.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR)
            }
        }
    }
}
