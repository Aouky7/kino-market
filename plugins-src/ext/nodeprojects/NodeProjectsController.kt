package com.github.tvbox.osc.mobile.ext.nodeprojects

import android.content.Context
import android.net.Uri
import com.github.tvbox.osc.mobile.ext.nodeprojects.model.*
import com.github.tvbox.osc.mobile.ext.nodeprojects.ui.*
import com.github.tvbox.osc.mobile.node.projects.api.*
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/** One owner per application, so navigating away never cancels an installation or process. */
class NodeProjectsController private constructor(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutableState = MutableStateFlow(NodeProjectsUiState())
    val state: StateFlow<NodeProjectsUiState> = mutableState
    private val store by lazy { ProjectStore(context) }
    private val jobs = mutableMapOf<String, Job>()
    private val stopping = mutableSetOf<String>()
    private val controls = ConcurrentHashMap<String, Mutex>()
    private val gate = Any()
    private val logGate = Any()
    private val logSequence = AtomicLong(System.currentTimeMillis())
    private val importCancelled = AtomicBoolean(false)
    private var importJob: Job? = null
    private val runtime: ProjectRuntime get() = NodeProjectRuntime.get()
    /** 首次状态核对完成前，自启不能判断项目是否还在运行 */
    private val initializationReady = CompletableDeferred<Unit>()

    val actions = NodeProjectsActions(
        importProject = ::importProject,
        cancelImport = { importCancelled.set(true) },
        rescan = ::rescan,
        start = ::start,
        stop = ::stop,
        restart = { id -> scope.launch { safely { stopAndWait(id, restartAfter = true) } }; Unit },
        stopAll = { scope.launch { safely { store.list().forEach { stopAndWait(it.id) } } }; Unit },
        delete = { id -> scope.launch { safely { stopAndWait(id, deleteAfter = true) } }; Unit },
        saveConfig = ::saveConfig,
        install = { id, mode -> projectJob(id, "npm") { installDependencies(id, mode) }; Unit },
        cleanDependencies = ::cleanDependencies,
        cancelTask = ::stop,
        clearLogs = ::clearLogs,
        dismissMessage = { mutableState.update { it.copy(message = null, importError = null) } },
        runCommand = ::runCommand,
    )

    init {
        scope.launch {
            try {
                safely {
                    if (store.list().any { it.runtimeState in activeStates || it.dependencyState == DependencyState.INSTALLING }) awaitRuntime(10_000L)
                    val live = if (NodeProjectRuntime.available()) runtime.runningTasks().associateBy { it.projectId } else emptyMap()
                    store.list().forEach { project ->
                        if (project.runtimeState in activeStates || project.dependencyState == DependencyState.INSTALLING) {
                            val task = live[project.id]
                            store.update(project.id) { current ->
                                // 用户已经点过启动的记录不再当作中断处理
                                if (current.runtimeState !in activeStates && current.dependencyState != DependencyState.INSTALLING) current
                                else if (task != null) current.copy(taskId = task.taskId, pid = task.pid, ports = task.ports)
                                else current.copy(runtimeState = RuntimeState.EXITED,
                                    dependencyState = if (current.dependencyState == DependencyState.INSTALLING) DependencyState.FAILED else current.dependencyState,
                                    taskId = null, pid = null, ports = emptyList(), operationStartedAt = null,
                                    operationMessage = "上次任务已中断，可重新启动或安装", lastError = "应用或运行进程已退出，未确认到存活任务")
                            }
                        }
                    }
                    store.list().filter { it.storageMode == ProjectStorageMode.MANAGED && live[it.id] == null }.forEach { project ->
                        runCatching { ensureLinkedProject(project.id) }.onFailure { error ->
                            store.update(project.id) { it.copy(runtimeState = RuntimeState.FAILED,
                                lastError = errorText(error), operationMessage = "无法关联原目录，请重新选择项目目录") }
                        }
                    }
                    refresh()
                    loadHistory()
                    store.list().forEach { loadLogs(it.id) }
                }
            } finally {
                initializationReady.complete(Unit)
            }
            refreshRuntime()
        }
    }

    private suspend fun refreshRuntime() {
        runCatching { runtime.inspect(context) }.onSuccess { info ->
            mutableState.update { it.copy(runtimeAvailable = info.available,
                runtimeStatus = if (info.available) "Node ${info.nodeVersion} · npm ${info.npmVersion} · ${info.abi} · 最多 ${info.maxConcurrentTasks} 个任务"
                else info.message) }
        }.onFailure { error -> mutableState.update { it.copy(runtimeAvailable = false, runtimeStatus = errorText(error)) } }
    }

    private fun importProject(uri: Uri) {
        synchronized(gate) {
            if (importJob?.isActive == true) { message("正在导入另一个项目，请等待完成或取消"); return }
            importCancelled.set(false)
            mutableState.update { it.copy(importProgress = ImportProgress("准备导入"), importError = null) }
            importJob = scope.launch {
                try {
                    val imported = ProjectImporter(context, store).importLinked(uri,
                        onProgress = { progress -> mutableState.update { it.copy(importProgress = progress) } },
                        isCancelled = { importCancelled.get() })
                    log(imported.id, "导入", "已关联原目录 ${imported.directory}，启动与 npm 命令将在此目录执行")
                    refresh()
                } catch (error: Exception) {
                    mutableState.update { it.copy(importError = if (importCancelled.get()) "导入已取消，项目目录未修改" else errorText(error)) }
                } finally { mutableState.update { it.copy(importProgress = null) } }
            }
        }
    }

    private fun rescan() {
        scope.launch { safely {
            store.list().forEach { record ->
                synchronized(gate) { if (!busy(record.id)) scan(record.id) }
            }
            refreshRuntime()
            message("已重新扫描项目目录，启动配置已保留")
        } }
    }

    private fun scan(id: String): ProjectRecord {
        val old = requireProject(id)
        val pkg = PackageInspector.inspect(File(old.directory))
        return update(id) { it.copy(packageInfo = pkg, name = pkg.name ?: it.name,
            dependencyState = when {
                pkg.parseError != null -> DependencyState.UNKNOWN
                !pkg.hasDependencies -> DependencyState.NOT_REQUIRED
                dependenciesCurrent(it.copy(packageInfo = pkg)) -> DependencyState.INSTALLED
                else -> DependencyState.MISSING
            }, lastError = pkg.parseError ?: it.lastError) }
    }

    private fun saveConfig(id: String, config: ProjectConfig) {
        scope.launch { safely {
            // Saving configuration does not own/cancel the running job. Serialize with deletion
            // and merge into the latest record so process events and installation results survive.
            controls.getOrPut(id) { Mutex() }.withLock {
                update(id) { ProjectTaskState.saveConfiguration(it, config) }
                message("启动配置已保存，下次启动生效")
            }
        } }
    }

    /** 打开应用后自动拉起勾了「开软件自启」的项目 */
    fun autoStartProjects() {
        scope.launch {
            // 先等首次状态核对，否则会把刚被判定为中断的项目当成还在运行而跳过
            initializationReady.await()
            if (!awaitRuntime(60_000L)) return@launch
            safely {
                store.list().filter { it.config.autoStart }.forEach { record ->
                    if (record.runtimeState !in setOf(RuntimeState.RUNNING, RuntimeState.STARTING, RuntimeState.PREPARING)) {
                        start(record.id)
                    }
                }
            }
        }
    }

    /** Node 运行时是懒加载的，等它可用再判定 */
    private suspend fun awaitRuntime(timeoutMs: Long): Boolean {
        var waited = 0L
        while (!NodeProjectRuntime.available() && waited < timeoutMs) {
            delay(500L)
            waited += 500L
        }
        return NodeProjectRuntime.available()
    }

    private fun start(id: String) {
        projectJob(id, "启动") {
            ensureLinkedProject(id)
            update(id) { it.copy(runtimeState = RuntimeState.PREPARING, lastError = null,
                operationStartedAt = System.currentTimeMillis(), operationMessage = "正在准备执行启动命令") }
            var record = scan(id)
            val startupConfig = record.config
            if (record.config.autoInstall && record.packageInfo.hasDependencies && !dependenciesCurrent(record)) {
                if (!installDependencies(id, InstallMode.AUTO, startupConfig)) return@projectJob
                // A configuration saved during installation applies to the next requested start.
                record = requireProject(id).copy(config = startupConfig)
            }
            var attempts = 0
            while (currentCoroutineContext().isActive) {
                val command = CommandResolver.resolve(record)
                command.compatibilityWarnings.forEach { log(id, "兼容性", it) }
                val task = UUID.randomUUID().toString()
                update(id) { it.copy(runtimeState = RuntimeState.STARTING, lastError = null,
                    taskId = task, pid = null, ports = emptyList(), lastStartedAt = System.currentTimeMillis(),
                    operationStartedAt = System.currentTimeMillis(), operationMessage = command.description) }
                log(id, "Node 启动", command.description, taskId = task)
                val result = runtime.execute(context, RuntimeRequest(task, id, command.workingDirectory,
                    executable = if (command.kind == CommandKind.NODE) "node" else "npm",
                    arguments = command.arguments, environment = command.environment,
                    serviceMode = record.config.serviceMode, expectedPort = record.config.port, operation = "run",
                    projectDirectory = record.directory)) {
                    event(id, task, "Node", it)
                }
                val failed = applyRunResult(id, result)
                if (!failed || result.stopped || !record.config.autoRestart || attempts >= 3) break
                attempts++
                val delayMs = 1_000L shl (attempts - 1)
                update(id) { it.copy(runtimeState = RuntimeState.PREPARING,
                    operationMessage = "异常退出，${delayMs / 1000} 秒后重启（$attempts/3）") }
                log(id, "自动重启", "${delayMs / 1000} 秒后重试（$attempts/3），错误：${result.error ?: result.exitCode}")
                delay(delayMs)
            }
        }
    }

    private suspend fun installDependencies(id: String, mode: InstallMode, configuration: ProjectConfig? = null): Boolean {
        val current = ensureLinkedProject(id)
        val record = if (configuration == null) current else current.copy(config = configuration)
        val root = File(record.directory)
        val pkg = PackageInspector.inspect(root)
        require(pkg.exists && pkg.parseError == null) { pkg.parseError ?: "项目中没有 package.json，无法执行 npm 安装" }
        if (mode == InstallMode.CI) require(pkg.hasLockfile) { "npm ci 需要 package-lock.json，请选择 npm install" }
        if (mode == InstallMode.REINSTALL) deleteDependencies(record)
        val command = if (mode == InstallMode.CI || (mode != InstallMode.INSTALL && pkg.hasLockfile)) "ci" else "install"
        val task = UUID.randomUUID().toString()
        update(id) { it.copy(packageInfo = pkg, dependencyState = DependencyState.INSTALLING,
            taskId = task, lastError = null, installExitCode = null, installDurationMs = null,
            operationStartedAt = System.currentTimeMillis(), operationMessage = "npm $command · 实时输出见日志") }
        dependencyStamp(id).delete()
        log(id, "npm", "npm $command --no-audit --no-fund${if (record.config.ignoreScripts) " --ignore-scripts" else ""}", taskId = task)
        if (record.config.ignoreScripts) log(id, "兼容性", "兼容模式跳过所有生命周期脚本（包括 preinstall、install、postinstall、prepare）；部分原生依赖可能不可用", taskId = task)
        val result = runtime.execute(context, RuntimeRequest(task, id, root.absolutePath, "npm",
            arguments = listOf(command, "--no-audit", "--no-fund", "--foreground-scripts") + if (record.config.ignoreScripts) listOf("--ignore-scripts") else emptyList(),
            environment = record.config.env, operation = "npm", executionTimeoutMs = 20 * 60_000,
            projectDirectory = record.directory)) { event(id, task, "npm", it) }
        val ok = result.exitCode == 0 && !result.stopped && !result.timedOut && result.error == null
        val refreshedPackage = if (ok) PackageInspector.inspect(root) else null
        if (ok) dependencyStamp(id).writeText(dependencyFingerprint(record))
        update(id) { ProjectTaskState.completeInstall(it, result, command, refreshedPackage) }
        log(id, "退出码", "npm $command ${if (ok) "成功" else "失败"} · code=${result.exitCode ?: "未知"} · ${result.elapsedMs} ms", !ok, task)
        return ok
    }

    private fun cleanDependencies(id: String) {
        projectJob(id, "清理依赖") {
            deleteDependencies(ensureLinkedProject(id))
            update(id) { it.copy(dependencyState = DependencyState.MISSING, operationMessage = "node_modules 已删除，可重新安装") }
            log(id, "npm", "已删除项目目录中的 node_modules")
        }
    }

    private fun deleteDependencies(record: ProjectRecord) {
        store.deleteDependencies(record.id)
        dependencyStamp(record.id).delete()
    }

    private fun runCommand(id: String, command: String) {
        projectJob(id, "命令") {
            require(command.isNotBlank()) { "请输入命令" }
            val record = ensureLinkedProject(id)
            val cwd = ProjectPaths.resolveWithin(File(record.directory), record.config.cwd.ifBlank { "." }, allowRoot = true)
            require(cwd.isDirectory) { "工作目录不存在" }
            addHistory(id, command)
            val task = UUID.randomUUID().toString()
            update(id) { it.copy(runtimeState = RuntimeState.STARTING, taskId = task, lastError = null,
                operationStartedAt = System.currentTimeMillis(), operationMessage = command) }
            log(id, "终端", "$ $command", taskId = task)
            val result = runtime.execute(context, RuntimeRequest(task, id, cwd.path, "shell", listOf(command),
                record.config.env, operation = "terminal", projectDirectory = record.directory)) { event(id, task, "终端", it) }
            applyRunResult(id, result)
        }
    }

    private fun event(id: String, task: String, category: String, event: RuntimeEvent) {
        if (store.get(id)?.taskId != task) return
        val logCategory = when (event.kind) {
            RuntimeEventKind.STDOUT -> "$category stdout"
            RuntimeEventKind.STDERR -> "$category stderr"
            RuntimeEventKind.PORT -> "端口检测"
            RuntimeEventKind.ERROR -> "错误 / 崩溃"
            RuntimeEventKind.EXIT -> "退出码"
            else -> category
        }
        log(id, logCategory, event.message, ProjectOutput.isError(category, event.kind, event.message), task)
        if (event.kind in setOf(RuntimeEventKind.STARTED, RuntimeEventKind.READY, RuntimeEventKind.PORT, RuntimeEventKind.ERROR, RuntimeEventKind.STATUS)) {
            update(id) { record ->
                if (record.taskId != task) record else record.copy(
                    pid = event.pid ?: record.pid,
                    ports = event.port?.let { port -> (record.ports + port).distinct() } ?: record.ports,
                    runtimeState = if (event.kind == RuntimeEventKind.READY && category != "npm" && record.runtimeState != RuntimeState.STOPPING) RuntimeState.RUNNING else record.runtimeState,
                    operationMessage = if (record.runtimeState == RuntimeState.STOPPING) record.operationMessage else event.message,
                    lastError = if (event.kind == RuntimeEventKind.ERROR) event.message else record.lastError)
            }
        }
    }

    private fun applyRunResult(id: String, result: RuntimeResult): Boolean {
        if (store.get(id)?.taskId != result.taskId) return false
        val failed = ProjectTaskState.failed(result)
        update(id) { ProjectTaskState.completeRun(it, result) }
        log(id, "退出码", "code=${result.exitCode ?: "未知"} · ${result.elapsedMs} ms${result.error?.let { " · $it" }.orEmpty()}", failed, result.taskId)
        return failed
    }

    private fun stop(id: String) { scope.launch { safely { stopAndWait(id) } } }

    private suspend fun stopAndWait(id: String, restartAfter: Boolean = false, deleteAfter: Boolean = false) {
        controls.getOrPut(id) { Mutex() }.withLock {
            val job = synchronized(gate) { stopping.add(id); jobs[id] }
            var restart = false
            try {
                val record = store.get(id) ?: return@withLock
                if (job != null || record.runtimeState in activeStates || record.dependencyState == DependencyState.INSTALLING) {
                    update(id) { it.copy(runtimeState = RuntimeState.STOPPING, operationMessage = "正在停止进程及其子进程") }
                    // Runtime cancellation waits for its process tree to be terminated.
                    job?.cancelAndJoin()
                    if (NodeProjectRuntime.available()) runtime.runningTasks().filter { it.projectId == id }.forEach { runtime.stop(it.taskId) }
                    update(id) { ProjectTaskState.stopped(it, System.currentTimeMillis()) }
                    log(id, "操作", "用户停止任务，自动重启已取消")
                }
                if (deleteAfter) {
                    store.deleteManagedProject(id)
                    dependencyStamp(id).delete()
                    clearLogs(id)
                    synchronized(logGate) {
                        mutableState.update { it.copy(commandHistory = it.commandHistory - id) }
                        saveHistory()
                    }
                    refresh()
                } else restart = restartAfter
            } finally {
                // Reserve through delete or restart so a card click cannot race the final stop.
                synchronized(gate) { stopping.remove(id); if (restart) start(id) }
            }
        }
    }

    private fun projectJob(id: String, operation: String, block: suspend () -> Unit) {
        synchronized(gate) {
            val record = store.get(id)
            if (record == null) { message("项目已删除或不存在"); return }
            if (jobs[id]?.isCompleted == false || id in stopping || record?.runtimeState in activeStates || record?.dependencyState == DependencyState.INSTALLING) {
                message("项目正在执行任务，请先停止或等待完成"); return
            }
            val job = scope.launch(start = CoroutineStart.LAZY) {
                try { block() }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (error: Exception) {
                    val text = errorText(error)
                    runCatching { update(id) { it.copy(lastError = text, runtimeState = if (operation in setOf("启动", "命令")) RuntimeState.FAILED else it.runtimeState,
                        dependencyState = if (it.dependencyState == DependencyState.INSTALLING) DependencyState.FAILED else it.dependencyState,
                        taskId = null, pid = null, operationStartedAt = null, operationMessage = "$operation 失败，可重试") } }
                    log(id, "错误", "$operation：$text", true)
                    message(text)
                } finally { synchronized(gate) { jobs.remove(id) } }
            }
            jobs[id] = job
            job.start()
        }
    }

    private fun busy(id: String) = synchronized(gate) { jobs[id]?.isCompleted == false || id in stopping }
    private fun requireProject(id: String) = requireNotNull(store.get(id)) { "项目不存在" }
    private fun ensureLinkedProject(id: String): ProjectRecord {
        val project = requireProject(id)
        if (project.storageMode != ProjectStorageMode.MANAGED) return project
        val linked = ProjectImporter(context, store).migrateToLinked(id)
        dependencyStamp(id).delete()
        log(id, "目录", "已切换为原目录运行：${linked.directory}；默认启动直接执行脚本")
        return linked
    }
    private fun update(id: String, transform: (ProjectRecord) -> ProjectRecord): ProjectRecord = store.update(id, transform).also { refresh() }
    private fun refresh() { mutableState.update { it.copy(projects = store.list().sortedByDescending { project -> project.createdAt }) } }
    private fun message(text: String) { mutableState.update { it.copy(message = text) } }
    private fun errorText(error: Throwable): String = error.message ?: error.javaClass.simpleName
    private suspend fun safely(block: suspend () -> Unit) { try { block() } catch (error: Exception) { if (error is CancellationException) throw error; message(errorText(error)) } }

    private fun dependencyStamp(id: String): File = File(store.root, "dependency-$id.sha256")
    private fun dependencyFingerprint(record: ProjectRecord): String {
        val digest = MessageDigest.getInstance("SHA-256")
        listOf("package.json", "package-lock.json", "npm-shrinkwrap.json").forEach { name ->
            digest.update(name.toByteArray()); File(record.directory, name).takeIf { it.isFile }?.inputStream()?.use { stream ->
                val buffer = ByteArray(8192)
                while (true) { val count = stream.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) }
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
    private fun dependenciesCurrent(record: ProjectRecord): Boolean {
        if (!File(record.directory, "node_modules").isDirectory) return false
        val stamp = dependencyStamp(record.id)
        // Existing dependencies may have been installed outside this manager.
        return !stamp.exists() || runCatching { stamp.readText() == dependencyFingerprint(record) }.getOrDefault(false)
    }

    private fun logFile(id: String): File {
        store.projectDirectory(id) // Validate the identifier before creating a path.
        return File(File(store.root, "logs").apply { mkdirs() }, "$id.jsonl")
    }
    private fun log(id: String, category: String, text: String, error: Boolean = false, taskId: String? = null) {
        synchronized(logGate) {
            val line = ProjectLogLine(logSequence.incrementAndGet(), System.currentTimeMillis(), category, ProjectTaskState.boundedLog(text), error, taskId)
            val file = logFile(id)
            if (file.length() > 2 * 1024 * 1024) {
                val previous = File(file.parentFile, "${file.name}.previous")
                previous.delete(); file.renameTo(previous)
            }
            runCatching { file.appendText(JSONObject().put("sequence", line.sequence).put("timestamp", line.timestamp)
                .put("category", category).put("text", line.text).put("error", error).put("taskId", taskId ?: JSONObject.NULL).toString() + "\n") }
            mutableState.update { it.copy(logs = it.logs + (id to boundedLogs((it.logs[id] ?: emptyList()) + line))) }
        }
    }
    private fun loadLogs(id: String) = synchronized(logGate) {
        val file = logFile(id)
        if (file.isFile) {
            val lines = ArrayDeque<ProjectLogLine>()
            file.useLines { input -> input.forEach { text -> runCatching {
                val obj = JSONObject(text)
                lines.addLast(ProjectLogLine(obj.getLong("sequence"), obj.getLong("timestamp"), obj.getString("category"), obj.getString("text"), obj.optBoolean("error"), if (obj.isNull("taskId")) null else obj.getString("taskId")))
                if (lines.size > 600) lines.removeFirst()
            } } }
            mutableState.update { it.copy(logs = it.logs + (id to boundedLogs(lines.toList()))) }
        }
    }
    private fun clearLogs(id: String) { scope.launch { synchronized(logGate) {
        logFile(id).delete(); File(logFile(id).parentFile, "$id.jsonl.previous").delete()
        mutableState.update { it.copy(logs = it.logs - id) }
    } } }
    private fun loadHistory() {
        val file = File(store.root, "command-history.json")
        if (!file.isFile) return
        runCatching {
            val obj = JSONObject(file.readText())
            val history = obj.keys().asSequence().associateWith { id -> obj.getJSONArray(id).let { values -> (0 until values.length()).map(values::getString).takeLast(30) } }
            mutableState.update { it.copy(commandHistory = history) }
        }
    }
    private fun addHistory(id: String, command: String) = synchronized(logGate) {
        mutableState.update { it.copy(commandHistory = it.commandHistory + (id to ((it.commandHistory[id] ?: emptyList()).filterNot { line -> line == command } + command).takeLast(30))) }
        saveHistory()
    }
    private fun saveHistory() {
        val obj = JSONObject(); state.value.commandHistory.forEach { (key, value) -> obj.put(key, JSONArray(value)) }
        File(store.root, "command-history.json").writeText(obj.toString())
    }

    private fun boundedLogs(lines: List<ProjectLogLine>): List<ProjectLogLine> {
        var length = 0
        var first = lines.size
        while (first > 0 && lines.size - first < 600) {
            val size = lines[first - 1].text.length
            if (length + size > 256 * 1024 && first < lines.size) break
            length += size
            first--
        }
        return lines.subList(first, lines.size).toList()
    }

    companion object {
        private val activeStates = setOf(RuntimeState.PREPARING, RuntimeState.STARTING, RuntimeState.RUNNING, RuntimeState.STOPPING)
        @Volatile private var instance: NodeProjectsController? = null
        fun get(context: Context): NodeProjectsController = instance ?: synchronized(this) {
            instance ?: NodeProjectsController(context.applicationContext).also { instance = it }
        }
    }
}
