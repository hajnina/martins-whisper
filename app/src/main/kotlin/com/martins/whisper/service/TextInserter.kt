package com.martins.whisper.service

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import com.martins.whisper.accessibility.InsertResult
import com.martins.whisper.accessibility.TextInserter

/** Clipboard-only inserter, used as the last-resort fallback behind [AccessibilityTextInserter]. */
class ClipboardTextInserter(context: Context) : TextInserter {
    private val clipboard =
        context.applicationContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    override fun insert(text: String): InsertResult = try {
        clipboard.setPrimaryClip(ClipData.newPlainText("Martins Whisper", text))
        InsertResult.Copied("clipboard")
    } catch (t: Throwable) {
        InsertResult.Failed(t.message ?: "clipboard unavailable")
    }
}
