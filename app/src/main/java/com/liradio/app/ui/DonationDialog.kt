package com.liradio.app.ui

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.liradio.app.util.generateQrCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

const val AUTHOR_WECHAT = "13540115306"

@Composable
fun DonationDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var qr by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(Unit) {
        // 二维码编码放到后台线程，避免打开弹窗时阻塞界面
        qr = withContext(Dispatchers.Default) { generateQrCode("微信号：$AUTHOR_WECHAT") }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "打赏作者",
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                qr?.let { bitmap ->
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "作者微信二维码",
                        modifier = Modifier
                            .size(190.dp)
                            .background(ColorWhite, RoundedCornerShape(12.dp))
                            .padding(8.dp)
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "用微信扫一扫二维码添加作者，转账即可打赏。",
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
        dismissButton = {
            TextButton(onClick = {
                val intent = context.packageManager.getLaunchIntentForPackage("com.tencent.mm")
                    ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://weixin.qq.com/"))
                runCatching { context.startActivity(intent) }
                    .onFailure { Toast.makeText(context, "未安装微信", Toast.LENGTH_SHORT).show() }
                onDismiss()
            }) { Text("打开微信") }
        }
    )
}

private val ColorWhite = androidx.compose.ui.graphics.Color.White
