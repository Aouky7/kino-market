package com.github.tvbox.osc.mobile.ext.nodeprojects.model

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONArray
import org.json.JSONObject

/** Durable registry. An unsuccessful write never truncates the previous registry. */
class ProjectStore(val root: File) {
    constructor(context: Context) : this(File(context.applicationContext.filesDir, "nodeprojects"))

    val projectsRoot: File = File(root, "projects")
    private val registry = File(root, "projects.json")
    private val lock = locks.getOrPut(root.canonicalPath) { Any() }

    init {
        check(root.isDirectory || root.mkdirs()) { "无法创建项目存储目录：${root.absolutePath}" }
        check(projectsRoot.isDirectory || projectsRoot.mkdirs()) { "无法创建项目目录" }
    }

    fun list(): List<ProjectRecord> = synchronized(lock) { readRecords() }

    fun get(id: String): ProjectRecord? = synchronized(lock) { readRecords().firstOrNull { it.id == id } }

    fun save(record: ProjectRecord): ProjectRecord = synchronized(lock) {
        validate(record)
        val records = readRecords().toMutableList()
        val index = records.indexOfFirst { it.id == record.id }
        if (index < 0) records.add(record) else {
            requireSameLocation(records[index], record)
            records[index] = record
        }
        writeRecords(records)
        record
    }

    /** Register an original directory once, even when two pickers finish at the same time. */
    fun registerLinked(record: ProjectRecord): ProjectRecord = synchronized(lock) {
        require(record.storageMode == ProjectStorageMode.LINKED) { "关联项目必须使用原目录模式" }
        validate(record)
        val records = readRecords()
        records.firstOrNull { File(it.directory).canonicalFile == File(record.directory).canonicalFile }
            ?: run {
                require(records.none { it.id == record.id }) { "项目 ID 已存在" }
                writeRecords(records + record)
                record
            }
    }

    /** Explicit migration keeps the old copy intact and merges the most recently saved configuration. */
    fun migrateToLinked(id: String, directory: File, packageInfo: PackageInfo): ProjectRecord = synchronized(lock) {
        val records = readRecords().toMutableList()
        val index = records.indexOfFirst { it.id == id }
        require(index >= 0) { "项目不存在：$id" }
        val previous = records[index]
        if (previous.storageMode == ProjectStorageMode.LINKED) return@synchronized previous
        require(previous.runtimeState !in setOf(RuntimeState.PREPARING, RuntimeState.STARTING, RuntimeState.RUNNING, RuntimeState.STOPPING) &&
            previous.dependencyState != DependencyState.INSTALLING) { "请先停止旧项目任务，再关联原目录" }
        val original = directory.canonicalFile
        require(records.none { it.id != id && File(it.directory).canonicalFile == original }) { "原目录已在项目列表中，请使用已有项目；旧副本保留" }
        val updated = previous.copy(
            directory = original.absolutePath, storageMode = ProjectStorageMode.LINKED,
            name = packageInfo.name?.takeIf(String::isNotBlank) ?: original.name.ifBlank { previous.name },
            packageInfo = packageInfo, config = previous.config.copy(autoInstall = false),
            dependencyState = when {
                packageInfo.parseError != null -> DependencyState.UNKNOWN
                !packageInfo.hasDependencies -> DependencyState.NOT_REQUIRED
                File(original, "node_modules").isDirectory -> DependencyState.INSTALLED
                else -> DependencyState.MISSING
            }, runtimeState = RuntimeState.STOPPED, taskId = null, pid = null, ports = emptyList(),
            lastError = packageInfo.parseError, operationStartedAt = null,
            operationMessage = "已切换为原目录，旧副本已保留；点击启动直接执行现有脚本"
        )
        validate(updated)
        records[index] = updated
        writeRecords(records)
        updated
    }

    fun update(id: String, transform: (ProjectRecord) -> ProjectRecord): ProjectRecord = synchronized(lock) {
        val records = readRecords().toMutableList()
        val index = records.indexOfFirst { it.id == id }
        require(index >= 0) { "项目不存在：$id" }
        val updated = transform(records[index])
        require(updated.id == id) { "更新项目时不能更改项目 ID" }
        requireSameLocation(records[index], updated)
        validate(updated)
        records[index] = updated
        writeRecords(records)
        updated
    }

    /** Remove only the registry entry. Use deleteManagedProject to also remove its managed copy. */
    fun remove(id: String) = synchronized(lock) { writeRecords(readRecords().filterNot { it.id == id }) }

    fun projectDirectory(id: String): File {
        validateId(id)
        require(!Files.isSymbolicLink(File(projectsRoot, id).toPath())) { "项目目录不能是符号链接" }
        return ProjectPaths.resolveWithin(projectsRoot, id)
    }

    fun deleteManagedProject(id: String) = synchronized(lock) {
        val record = readRecords().firstOrNull { it.id == id } ?: return@synchronized
        require(record.runtimeState !in setOf(RuntimeState.PREPARING, RuntimeState.STARTING, RuntimeState.RUNNING, RuntimeState.STOPPING) &&
            record.dependencyState != DependencyState.INSTALLING) { "请先停止项目和依赖安装任务" }
        validate(record)
        if (record.storageMode == ProjectStorageMode.MANAGED) ProjectPaths.deleteTree(projectDirectory(id))
        writeRecords(readRecords().filterNot { it.id == id })
    }

    /** Only this project's node_modules is removed; symlinks are unlinked, never followed. */
    fun deleteDependencies(id: String) = synchronized(lock) {
        val record = readRecords().firstOrNull { it.id == id } ?: throw IllegalArgumentException("项目不存在：$id")
        require(record.runtimeState !in setOf(RuntimeState.STARTING, RuntimeState.RUNNING, RuntimeState.STOPPING) &&
            record.dependencyState != DependencyState.INSTALLING) { "请先停止项目和依赖安装任务" }
        val directory = File(record.directory)
        val boundary = directory.canonicalFile
        require(directory.absoluteFile.toPath().normalize() == boundary.toPath()) { "项目目录已被替换为符号链接，请重新选择目录" }
        require(boundary.isDirectory) { "项目目录不存在或无法访问：${record.directory}" }
        ProjectPaths.deleteTree(File(boundary, "node_modules"))
    }

    private fun validate(record: ProjectRecord) {
        validateId(record.id)
        require(record.directory.indexOf('\u0000') < 0 && File(record.directory).isAbsolute) { "项目目录必须是有效的绝对路径" }
        if (record.storageMode == ProjectStorageMode.MANAGED) {
            require(File(record.directory).canonicalFile == projectDirectory(record.id)) { "项目目录不属于此管理器" }
        }
    }

    private fun validateId(id: String) {
        require(Regex("[A-Za-z0-9_-]{1,100}").matches(id)) { "项目 ID 无效" }
    }

    private fun requireSameLocation(previous: ProjectRecord, updated: ProjectRecord) {
        require(previous.directory == updated.directory && previous.storageMode == updated.storageMode) { "已登记项目不能更改目录或存储模式，请重新导入" }
    }

    private fun readRecords(): List<ProjectRecord> {
        if (!registry.exists()) return emptyList()
        try {
            val json = JSONObject(registry.readText(Charsets.UTF_8))
            require(json.getInt("schema") == 1) { "不支持的项目存储版本" }
            val array = json.getJSONArray("projects")
            val records = (0 until array.length()).map { ProjectCodec.decode(array.getJSONObject(it)) }
            require(records.map { it.id }.distinct().size == records.size) { "项目存储包含重复 ID" }
            records.forEach(::validate)
            return records
        } catch (error: Exception) {
            throw IllegalStateException("无法读取项目列表，原文件已保留：${error.message}", error)
        }
    }

    private fun writeRecords(records: List<ProjectRecord>) {
        val content = JSONObject().put("schema", 1).put("projects", JSONArray().apply {
            records.forEach { put(ProjectCodec.encode(it)) }
        }).toString(2)
        val temporary = File(root, "projects.json.tmp")
        try {
            FileOutputStream(temporary).use { stream ->
                stream.write(content.toByteArray(Charsets.UTF_8))
                stream.fd.sync()
            }
            try {
                Files.move(temporary.toPath(), registry.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                // Same-directory rename remains the only fallback; never write over the live file.
                Files.move(temporary.toPath(), registry.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            temporary.delete()
        }
    }

    companion object {
        private val locks = ConcurrentHashMap<String, Any>()
    }
}

internal object ProjectCodec {
    fun encode(record: ProjectRecord): JSONObject = JSONObject().apply {
        put("id", record.id); put("name", record.name); put("directory", record.directory)
        put("storageMode", record.storageMode.name)
        putNullable("sourceUri", record.sourceUri)
        put("packageInfo", JSONObject().apply {
            val pkg = record.packageInfo
            putNullable("name", pkg.name); putNullable("version", pkg.version); putNullable("main", pkg.main)
            put("scripts", JSONObject(pkg.scripts)); put("dependencies", JSONObject(pkg.dependencies))
            put("devDependencies", JSONObject(pkg.devDependencies)); put("exists", pkg.exists)
            putNullable("parseError", pkg.parseError); putNullable("detectedEntry", pkg.detectedEntry)
            put("hasLockfile", pkg.hasLockfile); put("warnings", JSONArray(pkg.warnings))
        })
        put("config", JSONObject().apply {
            val config = record.config
            putNullable("script", config.script); putNullable("entry", config.entry)
            put("args", JSONArray(config.args)); put("cwd", config.cwd); put("env", JSONObject(config.env))
            putNullable("port", config.port); put("serviceMode", config.serviceMode)
            put("autoRestart", config.autoRestart); put("autoInstall", config.autoInstall); put("autoStart", config.autoStart); put("ignoreScripts", config.ignoreScripts)
        })
        put("dependencyState", record.dependencyState.name); put("runtimeState", record.runtimeState.name)
        put("createdAt", record.createdAt); putNullable("lastStartedAt", record.lastStartedAt)
        putNullable("lastExitCode", record.lastExitCode); putNullable("lastError", record.lastError)
        putNullable("taskId", record.taskId); putNullable("pid", record.pid); put("ports", JSONArray(record.ports))
        putNullable("operationStartedAt", record.operationStartedAt); putNullable("operationMessage", record.operationMessage)
        putNullable("installExitCode", record.installExitCode); putNullable("installDurationMs", record.installDurationMs)
    }

    fun decode(json: JSONObject): ProjectRecord {
        val pkg = json.getJSONObject("packageInfo")
        val config = json.getJSONObject("config")
        return ProjectRecord(
            id = json.getString("id"), name = json.getString("name"), directory = json.getString("directory"),
            sourceUri = json.nullableString("sourceUri"), packageInfo = PackageInfo(
                name = pkg.nullableString("name"), version = pkg.nullableString("version"), main = pkg.nullableString("main"),
                scripts = pkg.map("scripts"), dependencies = pkg.map("dependencies"), devDependencies = pkg.map("devDependencies"),
                exists = pkg.optBoolean("exists"), parseError = pkg.nullableString("parseError"),
                detectedEntry = pkg.nullableString("detectedEntry"), hasLockfile = pkg.optBoolean("hasLockfile"), warnings = pkg.strings("warnings")
            ), config = ProjectConfig(
                script = config.nullableString("script"), entry = config.nullableString("entry"), args = config.strings("args"),
                cwd = config.optString("cwd", "."), env = config.map("env"), port = config.nullableInt("port"),
                serviceMode = config.optBoolean("serviceMode", true), autoRestart = config.optBoolean("autoRestart", false),
                autoInstall = config.optBoolean("autoInstall", false), autoStart = config.optBoolean("autoStart", false), ignoreScripts = config.optBoolean("ignoreScripts", false)
            ), dependencyState = DependencyState.valueOf(json.getString("dependencyState")),
            runtimeState = RuntimeState.valueOf(json.getString("runtimeState")), createdAt = json.getLong("createdAt"),
            lastStartedAt = json.nullableLong("lastStartedAt"), lastExitCode = json.nullableInt("lastExitCode"),
            lastError = json.nullableString("lastError"), taskId = json.nullableString("taskId"), pid = json.nullableInt("pid"),
            ports = json.optJSONArray("ports")?.let { values -> (0 until values.length()).map(values::getInt) } ?: emptyList(),
            operationStartedAt = json.nullableLong("operationStartedAt"), operationMessage = json.nullableString("operationMessage"),
            installExitCode = json.nullableInt("installExitCode"), installDurationMs = json.nullableLong("installDurationMs"),
            storageMode = ProjectStorageMode.valueOf(json.optString("storageMode", ProjectStorageMode.MANAGED.name))
        )
    }

    private fun JSONObject.putNullable(name: String, value: Any?) { put(name, value ?: JSONObject.NULL) }
    private fun JSONObject.nullableString(name: String): String? = if (!has(name) || isNull(name)) null else getString(name)
    private fun JSONObject.nullableLong(name: String): Long? = if (!has(name) || isNull(name)) null else getLong(name)
    private fun JSONObject.nullableInt(name: String): Int? = if (!has(name) || isNull(name)) null else getInt(name)
    private fun JSONObject.map(name: String): Map<String, String> = with(PackageInspector) { stringMap(name) }
    private fun JSONObject.strings(name: String): List<String> = optJSONArray(name)?.let { array ->
        (0 until array.length()).map(array::getString)
    } ?: emptyList()
}
