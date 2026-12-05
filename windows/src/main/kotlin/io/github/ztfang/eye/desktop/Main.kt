package io.github.ztfang.eye.desktop

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import io.github.ztfang.eye.desktop.ui.EyeTheme

fun main() =
    application {
        val container = remember { AppContainer.instance }
        var exitRequested by remember { mutableStateOf(false) }
        val windowState = rememberWindowState(width = 1220.dp, height = 820.dp)
        Window(
            onCloseRequest = {
                if (container.classroom.state.value.isActive) exitRequested = true else exitApplication()
            },
            title = "课堂回声 ClassEcho",
            state = windowState,
        ) {
            EyeTheme {
                AppRoot(container)
            }
        }
        if (exitRequested) {
            AlertDialog(
                onDismissRequest = { exitRequested = false },
                title = { Text("课堂还在进行") },
                text = { Text("现在退出会丢失正在记录的这节课。建议先点「结束课堂」保存录音与字幕。") },
                confirmButton = {
                    TextButton(onClick = {
                        exitRequested = false
                        exitApplication()
                    }) { Text("仍然退出") }
                },
                dismissButton = { TextButton(onClick = { exitRequested = false }) { Text("继续上课") } },
            )
        }
    }
