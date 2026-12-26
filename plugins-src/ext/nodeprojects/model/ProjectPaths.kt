package com.github.tvbox.osc.mobile.ext.nodeprojects.model

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption

/** All paths supplied by projects are resolved before they reach import, launch or deletion. */
object ProjectPaths {
    fun resolveWithin(root: File, relative: String, allowRoot: Boolean = false): File {
        require(relative.indexOf('\u0000') < 0) { "路径包含无效字符" }
        require(!relative.startsWith("/") && !File(relative).isAbsolute && !Regex("^[A-Za-z]:").containsMatchIn(relative) &&
            !relative.startsWith("\\")) { "项目路径必须是相对路径：$relative" }
        // Treat either separator as a separator so a configuration remains safe across platforms.
        val candidate = File(root, relative.replace('\\', '/')).canonicalFile
        val boundary = root.canonicalFile
        require(candidate.toPath().startsWith(boundary.toPath()) && (allowRoot || candidate != boundary)) {
            "路径超出项目目录：$relative"
        }
        return candidate
    }

    fun requireChildName(name: String) {
        require(name.isNotBlank() && name != "." && name != ".." &&
            name.none { it == '/' || it == '\\' || it == '\u0000' }) { "文件名无效：$name" }
    }

    /** Never follow a symlink while deleting a managed tree. */
    internal fun deleteTree(file: File) {
        val path = file.toPath()
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return
        if (Files.isSymbolicLink(path)) {
            Files.delete(path)
            return
        }
        if (file.isDirectory) {
            val children = file.listFiles() ?: throw IOException("无法读取待删除目录：${file.name}")
            children.forEach(::deleteTree)
        }
        Files.delete(path)
    }
}
