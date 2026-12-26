package com.github.tvbox.osc.mobile.ext.nodeprojects.model

import java.io.File

object CommandLine {
    /** Parse argv quoting only. It never invokes a shell or expands variables. */
    fun parseArguments(text: String): List<String> = tokenize(text).first

    internal fun tokenize(text: String): Pair<List<String>, Boolean> {
        val args = mutableListOf<String>()
        val current = StringBuilder()
        var quote: Char? = null
        var started = false
        var shell = false
        var index = 0
        fun flush() {
            if (started) args += current.toString()
            current.setLength(0)
            started = false
        }
        while (index < text.length) {
            val char = text[index]
            when {
                quote == '\'' -> {
                    if (char == '\'') quote = null else current.append(char)
                }
                char == '\\' -> {
                    require(index + 1 < text.length) { "参数末尾的反斜杠没有转义对象" }
                    val next = text[index + 1]
                    if (quote == '"' && next !in charArrayOf('"', '\\', '$', '`', '\n')) {
                        current.append(char)
                    } else {
                        index++
                        if (next != '\n') current.append(next)
                    }
                    started = true
                }
                quote == '"' -> {
                    if (char == '"') quote = null else {
                        if (char == '$' || char == '`') shell = true
                        current.append(char)
                    }
                }
                char == '\'' || char == '"' -> { quote = char; started = true }
                char.isWhitespace() -> {
                    if (char == '\n' || char == '\r') shell = true
                    flush()
                }
                else -> {
                    if (char in "&|;<>$`(){}*?~") shell = true
                    if (char == '#' && !started) shell = true
                    current.append(char)
                    started = true
                }
            }
            index++
        }
        require(quote == null) { "启动参数中有未闭合的引号" }
        flush()
        return args to shell
    }
}

object CommandResolver {
    /** Validates saved configuration without requiring the selected script to be runnable yet. */
    fun validateConfiguration(directory: File, config: ProjectConfig): File {
        val root = directory.canonicalFile
        require(root.isDirectory) { "项目目录不存在" }
        val cwd = ProjectPaths.resolveWithin(root, config.cwd.ifBlank { "." }, allowRoot = true)
        require(cwd.isDirectory) { "工作目录不存在：${config.cwd}" }
        require(config.port == null || config.port in 1..65535) { "端口必须在 1–65535 之间" }
        config.env.forEach { (key, value) ->
            require(Regex("[A-Za-z_][A-Za-z0-9_]*").matches(key) && !value.contains('\u0000')) { "环境变量无效：$key" }
        }
        require(config.args.none { it.contains('\u0000') }) { "启动参数包含无效字符" }
        require(config.script?.contains('\u0000') != true) { "脚本名称包含无效字符" }
        config.entry?.takeIf(String::isNotBlank)?.let { resolveEntry(root, cwd, it) }
        return cwd
    }

    /** An explicit custom entry overrides script selection. Relative entries are relative to cwd. */
    fun resolve(project: ProjectRecord): LaunchCommand {
        val root = File(project.directory).canonicalFile
        val config = project.config
        val cwd = validateConfiguration(root, config)
        val environment = config.env.toMutableMap().apply { config.port?.let { put("PORT", it.toString()) } }
        val info = project.packageInfo
        require(info.parseError == null) { info.parseError ?: "package.json 无效" }
        val explicitEntry = config.entry?.takeIf(String::isNotBlank)
        val scriptName = config.script?.takeIf(String::isNotBlank)
        if (explicitEntry != null) return nodeEntry(root, cwd, explicitEntry, config.args, environment, info.warnings)
        if (scriptName != null) {
            val script = info.scripts[scriptName] ?: throw IllegalArgumentException("package.json 中不存在脚本：$scriptName")
            val parsed = runCatching { CommandLine.tokenize(script) }.getOrNull()
            val hasLifecycle = info.scripts.containsKey("pre$scriptName") || info.scripts.containsKey("post$scriptName")
            // Flags and shell constructs retain npm semantics; only the unambiguous node <file> form is optimized.
            if (parsed != null && !parsed.second && !hasLifecycle && parsed.first.size >= 2 &&
                parsed.first[0] == "node" && !parsed.first[1].startsWith("-")) {
                return nodeEntry(root, cwd, parsed.first[1], parsed.first.drop(2) + config.args, environment, info.warnings)
            }
            val warnings = info.warnings.toMutableList()
            if (parsed == null || parsed.second || parsed.first.firstOrNull() != "node") warnings += "此 npm script 需要运行时支持 shell 或子进程：$script"
            if (Regex("(^|[ ;&|])(cmd(\\.exe)?|powershell(\\.exe)?|set|copy|del)( |$)", RegexOption.IGNORE_CASE).containsMatchIn(script)) {
                warnings += "脚本包含 Windows 命令，Android 可能无法执行"
            }
            return LaunchCommand(CommandKind.NPM_SCRIPT,
                listOf("run", scriptName) + if (config.args.isEmpty()) emptyList() else listOf("--") + config.args,
                cwd.absolutePath, environment, "npm run $scriptName", warnings)
        }
        val entry = info.detectedEntry ?: throw IllegalArgumentException("未识别到入口，请选择 npm script 或设置入口文件")
        // Auto-detected entries belong to the project root, independent of the working directory.
        val file = ProjectPaths.resolveWithin(root, entry)
        require(file.isFile) { "入口文件不存在：$entry" }
        return LaunchCommand(CommandKind.NODE, listOf(file.absolutePath) + config.args,
            cwd.absolutePath, environment, "node $entry", info.warnings)
    }

    private fun nodeEntry(root: File, cwd: File, entry: String, args: List<String>, env: Map<String, String>, warnings: List<String>): LaunchCommand {
        val file = resolveEntry(root, cwd, entry)
        require(file.isFile) { "入口文件不存在：$entry" }
        return LaunchCommand(CommandKind.NODE, listOf(file.absolutePath) + args, cwd.absolutePath, env, "node $entry", warnings)
    }

    private fun resolveEntry(root: File, cwd: File, entry: String): File {
        require(!entry.startsWith('/') && !entry.startsWith('\\') && !File(entry).isAbsolute &&
            !Regex("^[A-Za-z]:").containsMatchIn(entry)) { "入口必须是项目内的相对路径" }
        val relativeCwd = cwd.relativeTo(root).invariantSeparatorsPath
        val relative = if (relativeCwd.isEmpty()) entry else "$relativeCwd/$entry"
        return ProjectPaths.resolveWithin(root, relative)
    }
}
