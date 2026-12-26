package com.github.tvbox.osc.mobile.ext.nodeprojects.model

import com.github.tvbox.osc.mobile.node.projects.api.RuntimeEventKind

/** npm sends ordinary progress to stderr too; the stream alone is not a failure. */
internal object ProjectOutput {
    private val npmProgress = Regex("^npm\\s+(?:info|http|verbose|silly|notice|warn)\\b", RegexOption.IGNORE_CASE)

    fun isError(category: String, kind: RuntimeEventKind, message: String): Boolean = when {
        kind == RuntimeEventKind.ERROR -> true
        kind != RuntimeEventKind.STDERR -> false
        category == "npm" && npmProgress.containsMatchIn(message.trimStart()) -> false
        else -> true
    }
}
