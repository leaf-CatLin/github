package com.github.catlina.ui.common

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.github.catlina.data.auth.Permission
import com.github.catlina.data.auth.PermissionSet

/**
 * 「无权限」弹窗 —— 需求①：无权限功能隐藏 + 点击后弹窗「无权限」。
 */
@Composable
fun NoPermissionDialog(
    permission: Permission? = null,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("无权限") },
        text = {
            Text(
                buildString {
                    append("当前 Token 没有执行此操作的权限。")
                    if (permission != null) {
                        append("\n需要的权限：")
                        append(permission.label)
                    }
                    append("\n\n请更换或重新授权 Token 后重试。")
                },
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("知道了") }
        },
    )
}

/**
 * 权限门控。
 *
 * 行为：
 * - [permissions] 探测完成且**确实没有**该权限 → 不渲染 [content]（功能隐藏）
 * - 探测未完成（例如网络失败）→ 仍然渲染，避免误隐藏
 * - 若 [forceShow] 为 true（例如通过返回栈/深链进入），则渲染但立刻弹「无权限」
 */
@Composable
fun PermissionGate(
    permissions: PermissionSet,
    permission: Permission,
    content: @Composable () -> Unit,
    forceShow: Boolean = false,
) {
    val denied = permissions.isDenied(permission)

    if (denied && !forceShow) {
        return
    }

    if (denied && forceShow) {
        var show by remember { mutableStateOf(true) }
        if (show) {
            NoPermissionDialog(permission = permission) { show = false }
        }
    }

    content()
}

/** 只有有权限才显示；返回 true 表示应显示。 */
fun PermissionSet.canShow(permission: Permission): Boolean = !isDenied(permission)
