package com.github.tvbox.osc.mobile.ext.nodeprojects.ui

import android.net.Uri
import com.github.tvbox.osc.mobile.ext.nodeprojects.model.ImportProgress
import com.github.tvbox.osc.mobile.ext.nodeprojects.model.ProjectConfig
import com.github.tvbox.osc.mobile.ext.nodeprojects.model.ProjectRecord

/** UI consumes snapshots; jobs continue independently of the visible page. */
data class NodeProjectsUiState(
    val projects: List<ProjectRecord> = emptyList(),
    val logs: Map<String, List<ProjectLogLine>> = emptyMap(),
    val runtimeStatus: String = "正在检测 Node / npm",
    val runtimeAvailable: Boolean = false,
    val importProgress: ImportProgress? = null,
    val importError: String? = null,
    val message: String? = null,
    val commandHistory: Map<String, List<String>> = emptyMap(),
)

data class ProjectLogLine(
    val sequence: Long,
    val timestamp: Long,
    val category: String,
    val text: String,
    val isError: Boolean = false,
    val taskId: String? = null,
)

enum class InstallMode { AUTO, CI, INSTALL, REINSTALL }

data class NodeProjectsActions(
    val importProject: (Uri) -> Unit,
    val cancelImport: () -> Unit,
    val rescan: () -> Unit,
    val start: (String) -> Unit,
    val stop: (String) -> Unit,
    val restart: (String) -> Unit,
    val stopAll: () -> Unit,
    val delete: (String) -> Unit,
    val saveConfig: (String, ProjectConfig) -> Unit,
    val install: (String, InstallMode) -> Unit,
    val cleanDependencies: (String) -> Unit,
    val cancelTask: (String) -> Unit,
    val clearLogs: (String) -> Unit,
    val dismissMessage: () -> Unit,
    val runCommand: (String, String) -> Unit,
)
