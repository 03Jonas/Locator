package com.locator.admin.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context

/** 复制到剪贴板，顺手给 Toast 提示 */
fun copyToClipboard(context: Context, text: String, toast: (String) -> Unit) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("locator", text))
    toast("已复制")
}

/** 把一组卡密拼成便于粘贴的文本 */
fun joinCodes(codes: List<String>): String = codes.joinToString("\n")
