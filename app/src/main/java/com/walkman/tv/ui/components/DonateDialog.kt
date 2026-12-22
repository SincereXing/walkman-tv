package com.walkman.tv.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import com.walkman.tv.R
import com.walkman.tv.ui.theme.AppColors
import kotlinx.coroutines.delay

/** 支持作者: shows the bundled WeChat 赞赏码 for the user to scan with their phone. */
@Composable
fun DonateDialog(onDismiss: () -> Unit) {
    // Focus starts on the code itself (OK does nothing), not on 关闭 — same reason as QrDialog:
    // on slow TVs repeated OK presses queued while the dialog opens would otherwise close it.
    val codeFocus = remember { FocusRequester() }
    var codeFocused by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .width(400.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(AppColors.BgPanel)
                .padding(horizontal = 20.dp, vertical = 18.dp),
        ) {
            LaunchedEffect(Unit) {
                repeat(20) {
                    if (runCatching { codeFocus.requestFocus() }.isSuccess) return@LaunchedEffect
                    delay(50)
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("支持作者", color = AppColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "随便听永久免费、没有广告。觉得好用的话，可以用手机微信扫码打赏，金额随意，感谢支持！",
                    color = AppColors.TextSecondary,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(12.dp))
                Box(
                    modifier = Modifier
                        .size(280.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White)
                        .border(2.dp, if (codeFocused) AppColors.Focus else Color.Transparent, RoundedCornerShape(8.dp))
                        .focusRequester(codeFocus)
                        .onFocusChanged { codeFocused = it.isFocused }
                        .focusable()
                        .padding(6.dp),
                ) {
                    Image(
                        painter = painterResource(R.drawable.donate_wechat),
                        contentDescription = "微信赞赏码",
                        contentScale = ContentScale.Fit,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text("微信扫一扫", color = AppColors.TextMuted, fontSize = 12.sp)
                Spacer(Modifier.height(12.dp))
                TvPill(
                    onClick = onDismiss,
                    selected = true,
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 8.dp),
                ) {
                    Text("关闭", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
