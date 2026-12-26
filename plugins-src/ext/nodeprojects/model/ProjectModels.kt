package com.github.tvbox.osc.mobile.ext.nodeprojects.model

enum class DependencyState(val label: String) {
    UNKNOWN("依赖状态未知"), NOT_REQUIRED("无需安装依赖"), MISSING("等待依赖"),
    INSTALLING("正在安装依赖"), INSTALLED("依赖已安装"), FAILED("依赖安装失败")
}

enum class RuntimeState(val label: String) {
    IMPORTED("已导入"), PREPARING("准备启动"), STARTING("正在启动"), RUNNING("运行中"),
    STOPPING("正在停止"), STOPPED("已停止"), FAILED("启动失败"), EXITED("异常退出"), TIMED_OUT("超时")
}

enum class ProjectStorageMode { MANAGED, LINKED }

data class ProjectConfig(
    val script: String? = null,
    val entry: String? = null,
    val args: List<String> = emptyList(),
    val cwd: String = ".",
    val env: Map<String, String> = emptyMap(),
    val port: Int? = null,
    val serviceMode: Boolean = true,
    val autoRestart: Boolean = false,
    val autoInstall: Boolean = false,
    val autoStart: Boolean = false,
    val ignoreScripts: Boolean = false
)

data class PackageInfo(
    val name: String? = null,
    val version: String? = null,
    val main: String? = null,
    val scripts: Map<String, String> = emptyMap(),
    val dependencies: Map<String, String> = emptyMap(),
    val devDependencies: Map<String, String> = emptyMap(),
    val exists: Boolean = false,
    val parseError: String? = null,
    val detectedEntry: String? = null,
    val hasLockfile: Boolean = false,
    val warnings: List<String> = emptyList()
) {
    val hasDependencies: Boolean get() = dependencies.isNotEmpty() || devDependencies.isNotEmpty()
}

data class ProjectRecord(
    val id: String,
    val name: String,
    val directory: String,
    val sourceUri: String? = null,
    val packageInfo: PackageInfo = PackageInfo(),
    val config: ProjectConfig = ProjectConfig(),
    val dependencyState: DependencyState = DependencyState.UNKNOWN,
    val runtimeState: RuntimeState = RuntimeState.IMPORTED,
    val createdAt: Long = System.currentTimeMillis(),
    val lastStartedAt: Long? = null,
    val lastExitCode: Int? = null,
    val lastError: String? = null,
    val taskId: String? = null,
    val pid: Int? = null,
    val ports: List<Int> = emptyList(),
    val operationStartedAt: Long? = null,
    val operationMessage: String? = null,
    val installExitCode: Int? = null,
    val installDurationMs: Long? = null,
    val storageMode: ProjectStorageMode = ProjectStorageMode.MANAGED
)

data class ImportProgress(
    val stage: String,
    val currentPath: String = "",
    val filesCopied: Int = 0,
    val bytesCopied: Long = 0
)

enum class CommandKind { NODE, NPM_SCRIPT }

data class LaunchCommand(
    val kind: CommandKind,
    val arguments: List<String>,
    val workingDirectory: String,
    val environment: Map<String, String>,
    val description: String,
    val compatibilityWarnings: List<String> = emptyList()
)
