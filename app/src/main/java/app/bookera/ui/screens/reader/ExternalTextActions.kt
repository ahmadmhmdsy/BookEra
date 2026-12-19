package app.bookera.ui.screens.reader

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Build
import app.bookera.domain.model.BookAnnotation

object ExternalTextActions {

    private const val ACTION_TRANSLATE_COMPAT = "android.intent.action.TRANSLATE"

    fun copyToClipboard(context: Context, label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    fun createShareTextIntent(text: String, chooserTitle: String): Intent {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        return Intent.createChooser(sendIntent, chooserTitle)
    }

    fun resolveTranslateIntent(context: Context, text: String): Intent? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        val action = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Intent.ACTION_TRANSLATE
        } else {
            ACTION_TRANSLATE_COMPAT
        }
        val baseIntent = Intent(action).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, trimmed)
            putExtra(Intent.EXTRA_PROCESS_TEXT, trimmed)
        }
        val matches = queryExternalActivities(context, baseIntent)
        if (matches.isEmpty()) return null
        return buildTargetedOrChooserIntent(baseIntent, matches, title = null)
    }

    fun resolveDictionaryIntent(context: Context, text: String): Intent? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        val baseIntent = Intent(Intent.ACTION_PROCESS_TEXT).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_PROCESS_TEXT, trimmed)
            putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
        }
        val matches = queryExternalActivities(context, baseIntent)
        if (matches.isEmpty()) return null
        return buildTargetedOrChooserIntent(baseIntent, matches, title = null)
    }

    fun launchExternalIntent(context: Context, intent: Intent): Boolean =
        runCatching {
            val launchIntent = Intent(intent).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(launchIntent)
            true
        }.getOrDefault(false)

    fun formatSingleQuoteForShare(annotation: BookAnnotation): String {
        return buildString {
            append(annotation.bookTitleSnapshot)
            if (!annotation.quotedText.isNullOrBlank()) {
                append("\n\n\"")
                append(annotation.quotedText.trim())
                append("\"")
            }
            if (!annotation.noteText.isNullOrBlank()) {
                append("\n\n")
                append(annotation.noteText.trim())
            }
        }
    }

    fun formatAnnotationsForShare(annotations: List<BookAnnotation>): String {
        if (annotations.isEmpty()) return ""
        val grouped = annotations.groupBy { it.fileHash }
        return buildString {
            grouped.values.forEachIndexed { bookIdx, bookItems ->
                if (bookIdx > 0) append("\n\n")
                val title = bookItems.firstOrNull()?.bookTitleSnapshot.orEmpty()
                append(title)
                bookItems.forEach { item ->
                    if (!item.quotedText.isNullOrBlank()) {
                        append("\n• \"")
                        append(item.quotedText.trim())
                        append("\"")
                    } else if (!item.locator.href.isNullOrBlank()) {
                        append("\n• ")
                        append(item.locator.href)
                    }
                    if (!item.noteText.isNullOrBlank()) {
                        append("\n  ")
                        append(item.noteText.trim())
                    }
                }
            }
        }.trim()
    }

    private fun queryExternalActivities(context: Context, intent: Intent): List<ResolveInfo> {
        val pm = context.packageManager
        val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(
                intent,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
        }
        return raw.filter { info ->
            info.activityInfo != null && info.activityInfo.packageName != context.packageName
        }
    }

    private fun buildTargetedOrChooserIntent(
        baseIntent: Intent,
        matches: List<ResolveInfo>,
        title: String?
    ): Intent {
        if (matches.size == 1) {
            val activityInfo = matches.first().activityInfo
            return Intent(baseIntent).apply {
                setClassName(activityInfo.packageName, activityInfo.name)
            }
        }
        return Intent.createChooser(baseIntent, title)
    }
}
