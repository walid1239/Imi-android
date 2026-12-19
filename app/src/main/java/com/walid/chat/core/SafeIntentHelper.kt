package com.walid.chat.core

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.AndroidRuntimeException

object SafeIntentHelper {
    fun openExternalHttpsUrl(context: Context, rawUrl: String): Boolean {
        val clean = rawUrl.trim()
        if (!InputSanitizer.isAllowedExternalHttpsUrl(clean)) return false
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(clean))
        return startSafely(context, intent)
    }

    fun dialPhoneNumber(context: Context, rawPhone: String): Boolean {
        val clean = InputSanitizer.sanitizePhoneForDialer(rawPhone) ?: return false
        val uri = Uri.parse("tel:$clean")
        val intent = Intent(Intent.ACTION_DIAL, uri)
        return startSafely(context, intent)
    }

    fun sharePlainText(context: Context, text: String, chooserTitle: String): Boolean {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) return false
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, cleanText)
        }
        return startSafely(context, Intent.createChooser(shareIntent, chooserTitle))
    }

    private fun startSafely(context: Context, intent: Intent): Boolean {
        if (context !is Activity) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        } catch (_: AndroidRuntimeException) {
            false
        }
    }
}
