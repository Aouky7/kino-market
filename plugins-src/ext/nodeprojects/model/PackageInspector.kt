package com.github.tvbox.osc.mobile.ext.nodeprojects.model

import java.io.File
import org.json.JSONObject

object PackageInspector {
    private val fallbackEntries = listOf("index.js", "index.mjs", "index.cjs", "server.js", "server.mjs", "server.cjs", "app.js")

    fun inspect(directory: File): PackageInfo {
        require(directory.isDirectory) { "项目目录不存在：${directory.absolutePath}" }
        val packageFile = ProjectPaths.resolveWithin(directory, "package.json")
        val lock = File(directory, "package-lock.json").isFile
        val fallback = fallbackEntries.firstOrNull { ProjectPaths.resolveWithin(directory, it).isFile }
        if (!packageFile.isFile) return PackageInfo(detectedEntry = fallback, hasLockfile = lock)
        return try {
            require(packageFile.length() <= 2L * 1024 * 1024) { "package.json 超过 2 MB，无法安全读取" }
            val json = JSONObject(packageFile.readText(Charsets.UTF_8).removePrefix("\uFEFF"))
            val main = json.optionalString("main")
            val warnings = mutableListOf<String>()
            val entry = main?.takeIf(String::isNotBlank)?.let {
                try {
                    resolveMain(directory, it) ?: run {
                        warnings += "package.json 的 main 不存在：$it"
                        null
                    }
                } catch (error: IllegalArgumentException) {
                    warnings += error.message ?: "main 路径无效"
                    null
                }
            } ?: fallback
            PackageInfo(
                name = json.optionalString("name"), version = json.optionalString("version"), main = main,
                scripts = json.stringMap("scripts"), dependencies = json.stringMap("dependencies"),
                devDependencies = json.stringMap("devDependencies"), exists = true,
                detectedEntry = entry, hasLockfile = lock, warnings = warnings
            )
        } catch (error: Exception) {
            PackageInfo(exists = true, parseError = "package.json 解析失败：${error.message}",
                detectedEntry = fallback, hasLockfile = lock)
        }
    }

    private fun resolveMain(directory: File, main: String): String? {
        val candidates = listOf(main, "$main.js", "$main.mjs", "$main.cjs", "$main/index.js", "$main/index.mjs", "$main/index.cjs")
        val resolved = candidates.asSequence().map { ProjectPaths.resolveWithin(directory, it) }.firstOrNull { it.isFile }
        return resolved?.relativeTo(directory.canonicalFile)?.invariantSeparatorsPath
    }

    internal fun JSONObject.optionalString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val value = get(key)
        require(value is String) { "$key 必须是字符串" }
        return value
    }

    internal fun JSONObject.stringMap(key: String): Map<String, String> {
        if (!has(key) || isNull(key)) return emptyMap()
        val obj = getJSONObject(key)
        val result = linkedMapOf<String, String>()
        obj.keys().forEach { name ->
            val value = obj.get(name)
            require(value is String) { "$key.$name 必须是字符串" }
            result[name] = value
        }
        return result
    }
}
