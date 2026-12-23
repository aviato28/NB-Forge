package com.namanbansal.forge.tools.pdf

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.namanbansal.forge.tools.ToolHost
import com.namanbansal.forge.ui.components.Segmented

/** "Password": one place to add one or take one away (mockup 05a). The chosen file carries over when you switch. */
@Composable
fun PasswordScreen(host: ToolHost, protect: ProtectViewModel = viewModel(), unlock: UnlockViewModel = viewModel()) {
    var remove by rememberSaveable { mutableStateOf(host.entry == "P30") }
    val protectFiles by protect.inputs.collectAsStateWithLifecycle()
    val unlockFiles by unlock.inputs.collectAsStateWithLifecycle()
    val header: @Composable () -> Unit = {
        Segmented(listOf("Add", "Remove"), if (remove) 1 else 0, { i ->
            val toRemove = i == 1
            if (toRemove != remove) {
                val files = if (remove) unlockFiles else protectFiles
                val other = if (toRemove) unlock else protect
                if (files.isNotEmpty() && other.inputs.value.map { it.uri } != files.map { it.uri }) other.onFilesPicked(files)
                remove = toRemove
            }
        }, Modifier.padding(bottom = 8.dp))
    }
    if (remove) UnlockScreen(host, unlock, header) else ProtectScreen(host, protect, header)
}
