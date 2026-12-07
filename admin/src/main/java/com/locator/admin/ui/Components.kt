package com.locator.admin.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.locator.admin.ui.theme.BrandBlue
import com.locator.admin.ui.theme.BrandBlueSoft
import com.locator.admin.ui.theme.Danger
import com.locator.admin.ui.theme.DangerSoft
import com.locator.admin.ui.theme.Hairline
import com.locator.admin.ui.theme.Ink
import com.locator.admin.ui.theme.InkSecondary
import com.locator.admin.ui.theme.InkTertiary
import com.locator.admin.ui.theme.Success
import com.locator.admin.ui.theme.SuccessSoft
import com.locator.admin.ui.theme.Warn
import com.locator.admin.ui.theme.WarnSoft
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// ---------------------------------------------------------------- 格式化

fun fmtDateTime(ts: Long?): String {
    if (ts == null || ts <= 0) return "—"
    return SimpleDateFormat("yyyy.MM.dd HH:mm", Locale.CHINA).format(Date(ts))
}

fun fmtDate(ts: Long?): String {
    if (ts == null || ts <= 0) return "—"
    return SimpleDateFormat("yyyy.MM.dd", Locale.CHINA).format(Date(ts))
}

fun fmtClock(ts: Long): String =
    SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(Date(ts))

fun fmtMoney(v: Double): String {
    val rounded = Math.round(v * 100) / 100.0
    return if (rounded == rounded.toLong().toDouble()) "¥${rounded.toLong()}"
    else "¥%.2f".format(rounded)
}

fun daysLeft(ts: Long?): Long? {
    if (ts == null || ts <= 0) return null
    val ms = ts - System.currentTimeMillis()
    if (ms <= 0) return 0
    return Math.ceil(ms / 86_400_000.0).toLong()
}

fun shortCode(code: String): String {
    // LOC-ABCD-EFGH-JKLM → 后 4 位更便于客服核对，但列表要能一眼认全码
    return code
}

/** 脱敏设备号：只留首尾，便于区分又不泄露完整 ID */
fun maskDevice(id: String?): String {
    if (id.isNullOrBlank()) return "未绑定"
    if (id.length <= 8) return id
    return "${id.take(4)}···${id.takeLast(4)}"
}

fun isSameDay(ts: Long, now: Long = System.currentTimeMillis()): Boolean {
    val a = Calendar.getInstance().apply { timeInMillis = ts }
    val b = Calendar.getInstance().apply { timeInMillis = now }
    return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
        a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
}

// ---------------------------------------------------------------- 基础块

/** 去掉水波纹的点击，用于「整块都是按钮」的容器 */
@Composable
fun Modifier.clickableNoRipple(onClick: () -> Unit): Modifier =
    this.clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        onClick = onClick
    )

@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    subtitle: String? = null,
    action: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = Color.White,
        border = BorderStroke(1.dp, Hairline)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            if (title != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            title,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Ink
                        )
                        if (subtitle != null) {
                            Spacer(Modifier.height(2.dp))
                            Text(subtitle, fontSize = 12.sp, color = InkTertiary)
                        }
                    }
                    action?.invoke()
                }
                Spacer(Modifier.height(14.dp))
            }
            content()
        }
    }
}

@Composable
fun StatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    hint: String? = null,
    valueColor: Color = Ink
) {
    Column(modifier = modifier) {
        Text(label, fontSize = 11.5.sp, color = InkTertiary)
        Spacer(Modifier.height(4.dp))
        Text(
            value,
            fontSize = 21.sp,
            fontWeight = FontWeight.Bold,
            color = valueColor,
            letterSpacing = (-0.3).sp
        )
        if (hint != null) {
            Spacer(Modifier.height(2.dp))
            Text(hint, fontSize = 11.sp, color = InkTertiary)
        }
    }
}

private data class ChipStyle(val bg: Color, val fg: Color)

private fun chipStyle(status: String): ChipStyle = when (status) {
    "unused" -> ChipStyle(BrandBlueSoft, BrandBlue)
    "active" -> ChipStyle(SuccessSoft, Success)
    "exhausted" -> ChipStyle(WarnSoft, Warn)
    "expired" -> ChipStyle(Color(0xFFF2F4F7), InkSecondary)
    "disabled" -> ChipStyle(DangerSoft, Danger)
    else -> ChipStyle(Color(0xFFF2F4F7), InkSecondary)
}

@Composable
fun StatusChip(status: String, label: String? = null) {
    val s = chipStyle(status)
    Box(
        modifier = Modifier
            .background(s.bg, RoundedCornerShape(7.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            label ?: com.locator.admin.data.statusText(status),
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = s.fg
        )
    }
}

@Composable
fun EmptyState(
    text: String,
    hint: String? = null,
    icon: ImageVector? = null,
    action: (@Composable () -> Unit)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 44.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (icon != null) {
            Icon(icon, null, tint = InkTertiary, modifier = Modifier.size(30.dp))
            Spacer(Modifier.height(10.dp))
        }
        Text(text, fontSize = 13.5.sp, color = InkSecondary)
        if (hint != null) {
            Spacer(Modifier.height(4.dp))
            Text(hint, fontSize = 12.sp, color = InkTertiary)
        }
        if (action != null) {
            Spacer(Modifier.height(14.dp))
            action()
        }
    }
}

@Composable
fun LoadingBox(modifier: Modifier = Modifier, height: Int = 160) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height.dp),
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(22.dp),
            strokeWidth = 2.dp,
            color = BrandBlue
        )
    }
}

@Composable
fun ErrorBox(message: String, onRetry: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = DangerSoft
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(message, fontSize = 13.sp, color = Danger, lineHeight = 19.sp)
            Spacer(Modifier.height(10.dp))
            Text(
                "点此重试",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = Danger,
                modifier = Modifier
                    .background(Color.White, RoundedCornerShape(9.dp))
                    .padding(horizontal = 12.dp, vertical = 7.dp)
                    .clickableNoRipple(onRetry)
            )
        }
    }
}

@Composable
fun HLine() {
    Box(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(Hairline)
    )
}

@Composable
fun HSpacer(h: Int) = Spacer(Modifier.height(h.dp))

@Composable
fun WSpacer(w: Int) = Spacer(Modifier.width(w.dp))

@Composable
fun FullScreenCenter(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        content = content
    )
}

/**
 * 表单输入框。用 BasicTextField 自己画容器，是为了和全站 12dp 圆角、
 * 1px 发丝边框保持一致，Material 默认的下划线/浮标签风格与这个 App 不搭。
 */
@Composable
fun AdminField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String = "",
    secret: Boolean = false,
    numeric: Boolean = false,
    decimal: Boolean = false,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null
) {
    Column(modifier = modifier) {
        Text(label, fontSize = 12.sp, color = InkSecondary)
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.White, RoundedCornerShape(12.dp))
                .border(1.dp, Hairline, RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.weight(1f),
                singleLine = true,
                textStyle = TextStyle(fontSize = 15.sp, color = Ink),
                cursorBrush = SolidColor(BrandBlue),
                keyboardOptions = KeyboardOptions(
                    keyboardType = when {
                        decimal -> KeyboardType.Decimal
                        numeric -> KeyboardType.Number
                        else -> KeyboardType.Text
                    }
                ),
                visualTransformation = if (secret) PasswordVisualTransformation()
                else VisualTransformation.None,
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty() && placeholder.isNotEmpty()) {
                            Text(placeholder, fontSize = 15.sp, color = InkTertiary)
                        }
                        inner()
                    }
                }
            )
            trailing?.invoke()
        }
    }
}
