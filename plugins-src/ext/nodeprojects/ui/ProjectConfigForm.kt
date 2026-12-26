package com.github.tvbox.osc.mobile.ext.nodeprojects.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ext.nodeprojects.model.CommandLine
import com.github.tvbox.osc.mobile.ext.nodeprojects.model.ProjectConfig
import com.github.tvbox.osc.mobile.ext.nodeprojects.model.ProjectRecord

private val EnvName = Regex("[A-Za-z_][A-Za-z0-9_]*")

/** 表单的可编辑快照；与保存的配置逐字段比较就能知道有没有未保存的改动 */
private data class FormState(
    val useScript: Boolean,
    val script: String,
    val entry: String,
    val args: String,
    val cwd: String,
    val port: String,
    val env: List<EnvEntry>,
    val serviceMode: Boolean,
    val autoRestart: Boolean,
    val autoInstall: Boolean,
    val autoStart: Boolean,
    val ignoreScripts: Boolean,
) {
    companion object {
        fun from(config: ProjectConfig) = FormState(
            useScript = config.entry.isNullOrBlank() && !config.script.isNullOrBlank(),
            script = config.script.orEmpty(),
            entry = config.entry.orEmpty(),
            args = config.args.joinToString(" ") { quoteArgument(it) },
            cwd = config.cwd,
            port = config.port?.toString().orEmpty(),
            env = config.env.entries.map { EnvEntry(it.key, it.value) },
            serviceMode = config.serviceMode,
            autoRestart = config.autoRestart,
            autoInstall = config.autoInstall,
            autoStart = config.autoStart,
            ignoreScripts = config.ignoreScripts,
        )
    }

    /** 校验规则与旧版一致；失败抛 IllegalArgumentException，文案直接展示 */
    fun toConfig(): ProjectConfig {
        val parsedPort = port.trim().takeIf { it.isNotEmpty() }?.let {
            it.toIntOrNull()?.takeIf { number -> number in 1..65535 } ?: throw IllegalArgumentException("端口必须在 1 到 65535 之间")
        }
        val variables = linkedMapOf<String, String>()
        env.filter { it.key.isNotBlank() || it.value.isNotEmpty() }.forEachIndexed { index, item ->
            val name = item.key.trim()
            require(name.isNotEmpty()) { "第 ${index + 1} 个环境变量缺少名称" }
            require(EnvName.matches(name)) { "无效的环境变量名：$name" }
            require(!variables.containsKey(name)) { "环境变量重复：$name" }
            variables[name] = item.value
        }
        return ProjectConfig(
            script = script.takeIf { useScript && it.isNotBlank() },
            entry = entry.trim().takeIf { !useScript && it.isNotBlank() },
            args = CommandLine.parseArguments(args),
            cwd = cwd.trim().ifBlank { "." },
            env = variables,
            port = parsedPort,
            serviceMode = serviceMode,
            autoRestart = autoRestart,
            autoInstall = autoInstall,
            autoStart = autoStart,
            ignoreScripts = ignoreScripts,
        )
    }
}

@Composable
internal fun ProjectConfigForm(project: ProjectRecord, actions: NodeProjectsActions, modifier: Modifier = Modifier) {
    val baseline = remember(project.id, project.config) { FormState.from(project.config) }
    var form by remember(baseline) { mutableStateOf(baseline) }
    var error by remember(baseline) { mutableStateOf<String?>(null) }
    var saved by remember(project.id) { mutableStateOf(false) }
    val dirty = form != baseline
    fun edit(change: (FormState) -> FormState) { form = change(form); saved = false; error = null }

    Column(modifier.fillMaxSize().imePadding()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 20.dp),
        ) {
            GroupTitle("启动方式")
            Panel {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Segmented(
                        listOf(true to "npm script", false to "入口文件"),
                        form.useScript,
                        onSelect = { mode ->
                            edit {
                                it.copy(
                                    useScript = mode,
                                    script = if (mode && it.script.isBlank()) project.packageInfo.scripts.keys.firstOrNull().orEmpty() else it.script,
                                )
                            }
                        },
                    )
                    if (form.useScript) ScriptChoices(project, form.script) { name -> edit { it.copy(script = name) } }
                    else FormField(
                        "入口文件", form.entry, { v -> edit { it.copy(entry = v) } },
                        placeholder = project.packageInfo.detectedEntry ?: "index.js", mono = true,
                        hint = "相对于项目目录，由 node 直接执行",
                    )
                    FormField(
                        "启动参数", form.args, { v -> edit { it.copy(args = v) } },
                        placeholder = "--host 127.0.0.1 --name \"my app\"", mono = true, singleLine = false, minLines = 1,
                    )
                }
            }
            GroupTitle("运行位置")
            Panel {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    FormField("工作目录", form.cwd, { v -> edit { it.copy(cwd = v) } }, placeholder = ".", mono = true, hint = "相对于项目目录")
                    FormField(
                        "检测端口", form.port, { v -> edit { it.copy(port = v) } }, placeholder = "留空自动检测",
                        keyboardType = KeyboardType.Number, mono = true,
                    )
                }
            }
            GroupTitle("环境变量")
            Panel { Column(Modifier.padding(14.dp)) { EnvEditor(form.env) { list -> edit { it.copy(env = list) } } } }
            GroupTitle("运行选项")
            Panel {
                ToggleRow("服务模式", "等待项目开始监听；关闭后可运行 build、test 等命令。", form.serviceMode, { v -> edit { it.copy(serviceMode = v) } })
                ToggleRow("异常后自动重启", "仅针对异常退出；手动停止不会自动重启。", form.autoRestart, { v -> edit { it.copy(autoRestart = v) } })
                ToggleRow("启动前自动安装依赖", "缺少依赖时先运行 npm。", form.autoInstall, { v -> edit { it.copy(autoInstall = v) } })
                ToggleRow("开软件自启", "打开应用后自动启动这个项目，适合常驻服务。", form.autoStart, { v -> edit { it.copy(autoStart = v) } })
                ToggleRow("npm 兼容模式", "跳过全部生命周期脚本，包括 postinstall。", form.ignoreScripts, { v -> edit { it.copy(ignoreScripts = v) } }, divider = false)
            }
        }
        SaveBar(dirty, saved, error, onRevert = { form = baseline; error = null }) {
            runCatching { form.toConfig() }
                .onSuccess { config -> actions.saveConfig(project.id, config); error = null; saved = true }
                .onFailure { error = it.message ?: "配置无效"; saved = false }
        }
    }
}

@Composable
private fun ScriptChoices(project: ProjectRecord, selected: String, onSelect: (String) -> Unit) {
    val scripts = project.packageInfo.scripts.entries.toList()
    if (scripts.isEmpty()) {
        Text("package.json 中没有 scripts，请切换到「入口文件」。", fontSize = 13.sp, color = subtle())
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        scripts.forEach { (name, command) ->
            val on = name == selected
            Row(
                Modifier.fillMaxWidth().clickable { onSelect(name) }.padding(vertical = 8.dp, horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(name, fontSize = 14.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, color = if (on) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Unspecified)
                    Text(command, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = subtle(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (on) Icon(Icons.Rounded.Check, "已选择", tint = MaterialTheme.colorScheme.primary)
            }
        }
        if (selected.isNotBlank() && selected !in project.packageInfo.scripts) {
            Text("当前项目中不存在「$selected」，请重新选择。", fontSize = 12.sp, color = Tone.Failed.color())
        }
    }
}

@Composable
private fun SaveBar(dirty: Boolean, saved: Boolean, error: String?, onRevert: () -> Unit, onSave: () -> Unit) {
    Panel(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 10.dp, top = 2.dp)) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    when {
                        error != null -> error
                        dirty -> "有未保存的更改"
                        saved -> "已保存，下次启动生效"
                        else -> "运行中的项目下次启动生效"
                    },
                    fontSize = 13.sp,
                    fontWeight = if (dirty || error != null) FontWeight.Medium else FontWeight.Normal,
                    color = if (error != null) Tone.Failed.color() else if (dirty) androidx.compose.ui.graphics.Color.Unspecified else subtle(),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (dirty) TextButton(onClick = onRevert) { Text("还原") }
            Button(onClick = onSave, enabled = dirty) { Text("保存") }
        }
    }
}
