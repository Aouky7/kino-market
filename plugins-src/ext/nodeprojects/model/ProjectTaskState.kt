package com.github.tvbox.osc.mobile.ext.nodeprojects.model

import com.github.tvbox.osc.mobile.node.projects.api.RuntimeResult
import java.io.File

/** Result transitions are separate from UI/lifecycle code so stale tasks and failures are testable. */
internal object ProjectTaskState {
    fun saveConfiguration(record: ProjectRecord, config: ProjectConfig): ProjectRecord {
        CommandResolver.validateConfiguration(File(record.directory), config)
        val active = record.runtimeState in setOf(RuntimeState.PREPARING, RuntimeState.STARTING, RuntimeState.RUNNING, RuntimeState.STOPPING) ||
            record.dependencyState == DependencyState.INSTALLING
        return record.copy(config = config,
            operationMessage = if (active) record.operationMessage else "启动配置已保存，下次启动生效")
    }

    fun failed(result: RuntimeResult): Boolean = !result.stopped &&
        (result.timedOut || result.error != null || result.exitCode != 0)

    fun completeRun(record: ProjectRecord, result: RuntimeResult): ProjectRecord {
        if (record.taskId != result.taskId) return record
        val failed = failed(result)
        return record.copy(runtimeState = when {
            result.stopped -> RuntimeState.STOPPED
            result.timedOut -> RuntimeState.TIMED_OUT
            !failed -> RuntimeState.STOPPED
            record.runtimeState == RuntimeState.RUNNING -> RuntimeState.EXITED
            else -> RuntimeState.FAILED
        }, taskId = null, pid = null, ports = emptyList(), lastExitCode = result.exitCode,
            operationStartedAt = null,
            operationMessage = if (result.stopped) "已停止" else if (!failed) "执行完成" else "任务失败，可查看日志后重试",
            lastError = if (failed) result.error ?: record.lastError ?: "进程异常退出：${result.exitCode}" else null)
    }

    fun completeInstall(record: ProjectRecord, result: RuntimeResult, command: String, refreshedPackage: PackageInfo? = null): ProjectRecord {
        if (record.taskId != result.taskId) return record
        val ok = result.exitCode == 0 && !result.stopped && !result.timedOut && result.error == null
        val info = if (ok) refreshedPackage ?: record.packageInfo else record.packageInfo
        return record.copy(packageInfo = info, name = info.name?.takeIf(String::isNotBlank) ?: record.name,
            dependencyState = if (ok) DependencyState.INSTALLED else DependencyState.FAILED,
            runtimeState = when {
                result.stopped -> RuntimeState.STOPPED
                record.runtimeState == RuntimeState.PREPARING && !ok -> if (result.timedOut) RuntimeState.TIMED_OUT else RuntimeState.FAILED
                else -> record.runtimeState
            }, taskId = null, pid = null, operationStartedAt = null,
            installExitCode = result.exitCode, installDurationMs = result.elapsedMs,
            operationMessage = if (ok) "依赖安装完成" else if (result.stopped) "依赖安装已取消，可重新安装" else "依赖安装失败，可查看日志后重试",
            lastError = if (ok) info.parseError else result.error ?: record.lastError ?: when {
                result.stopped -> "依赖安装已取消，可重新安装"
                result.timedOut -> "依赖安装超时，可查看日志后重试"
                else -> "npm $command 退出码 ${result.exitCode}"
            })
    }

    fun stopped(record: ProjectRecord, now: Long): ProjectRecord {
        val installing = record.dependencyState == DependencyState.INSTALLING
        return record.copy(runtimeState = RuntimeState.STOPPED, pid = null, taskId = null, ports = emptyList(),
            operationStartedAt = null, operationMessage = "已停止",
            dependencyState = if (installing) DependencyState.FAILED else record.dependencyState,
            installDurationMs = if (installing) record.operationStartedAt?.let { (now - it).coerceAtLeast(0) } ?: record.installDurationMs else record.installDurationMs,
            lastError = if (installing) "依赖安装已取消，可重新安装" else record.lastError)
    }

    fun boundedLog(text: String, limit: Int = 32_768): String {
        if (text.length <= limit) return text
        val marker = "\n[…本条日志过长，中间内容已截断…]\n"
        val available = (limit - marker.length).coerceAtLeast(0)
        return text.take(available / 2) + marker + text.takeLast(available - available / 2)
    }
}
