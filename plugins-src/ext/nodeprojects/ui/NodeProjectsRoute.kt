package com.github.tvbox.osc.mobile.ext.nodeprojects.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.github.tvbox.osc.mobile.ext.nodeprojects.NodeProjectsController

@Composable
fun NodeProjectsRoute(onBack: () -> Unit) {
    val context = LocalContext.current
    val controller = remember(context.applicationContext) { NodeProjectsController.get(context) }
    val state by controller.state.collectAsState()
    NodeProjectsScreen(state, controller.actions, onBack)
}
