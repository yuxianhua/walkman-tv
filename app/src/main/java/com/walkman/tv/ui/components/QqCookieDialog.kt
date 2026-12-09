package com.walkman.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import com.walkman.tv.ui.appContainer
import com.walkman.tv.ui.theme.AppColors

/**
 * QQ 音乐 Cookie 输入对话框。参考 [SonglistImportDialog] 的交互模式：
 * 1. 用户粘贴 Cookie 或扫码从手机推送
 * 2. 扫码推送的内容直接填入输入框，用户可审查/编辑
 * 3. 点确定保存到设置；点取消不保存
 */
@Composable
fun QqCookieDialog(
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var cookie by remember { mutableStateOf(initial) }
    var showQr by remember { mutableStateOf(false) }

    // 手机推送的 Cookie 直接填入输入框
    LaunchedEffect(Unit) {
        appContainer.events.qrQqCookie.collect { received ->
            cookie = received.trim()
            showQr = false
        }
    }

    Dialog(
        onDismissRequest = { onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .width(540.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(AppColors.BgPanel)
                .padding(horizontal = 22.dp, vertical = 20.dp),
        ) {
            Text("QQ 音乐 Cookie", color = AppColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                "解决 QQ 音乐 IP 风控问题。粘贴 Cookie 或扫码从手机推送。",
                color = AppColors.TextSecondary,
                fontSize = 12.sp,
            )
            Spacer(modifier = Modifier.height(14.dp))

            Text("Cookie", color = AppColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(modifier = Modifier.height(6.dp))
            TvTextFieldHost(modifier = Modifier.fillMaxWidth()) { fieldModifier ->
                BasicTextField(
                    value = cookie,
                    onValueChange = { cookie = it },
                    singleLine = false,
                    maxLines = 4,
                    textStyle = TextStyle(
                        color = AppColors.TextPrimary,
                        fontSize = 13.sp,
                    ),
                    cursorBrush = SolidColor(AppColors.AccentGreen),
                    modifier = fieldModifier
                        .fillMaxWidth()
                        .height(100.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(AppColors.BgDeep)
                        .padding(12.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onConfirm(cookie) }),
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                "获取方式：手机浏览器打开 y.qq.com → 登录 → F12 开发者工具 → Network → 复制请求头中的 Cookie",
                color = AppColors.TextMuted,
                fontSize = 11.sp,
            )

            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TvPill(
                    onClick = { showQr = true },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("扫码推送", fontSize = 14.sp)
                }
                Spacer(modifier = Modifier.width(10.dp))
                TvPill(
                    onClick = { onDismiss() },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("取消", fontSize = 14.sp)
                }
                Spacer(modifier = Modifier.width(10.dp))
                TvPill(
                    onClick = { onConfirm(cookie) },
                    selected = true,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("确定", fontSize = 14.sp)
                }
            }
        }
    }

    if (showQr) {
        val ip = remember { com.walkman.tv.di.getLanIp() }
        val port = appContainer.localServer?.boundPort
        if (ip != null && port != null) {
            QrDialog(
                url = "http://$ip:$port/qq-cookie",
                title = "扫码推送 QQ Cookie",
                subtitle = "手机浏览器扫码后粘贴 Cookie，点发送自动填入电视端输入框",
                onDismiss = { showQr = false },
            )
        } else {
            LaunchedEffect(Unit) { showQr = false }
        }
    }
}
