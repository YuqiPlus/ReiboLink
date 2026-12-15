package dev.linkcatch.app

import android.content.ClipData
import android.content.Intent

/** Read only text and literal web URLs. Never dereference another app's content URI. */
internal object SharedText {
    fun read(clip: ClipData?, source: Intent? = null): String {
        val plain = linkedSetOf<String>()
        val html = linkedSetOf<String>()
        fun add(value: Any?) {
            if (value is CharSequence && value.isNotBlank()) plain.add(value.take(ShareLinks.MAX_TEXT).toString())
        }
        // EXTRA_TEXT may be a single CharSequence, an array or an ArrayList.
        @Suppress("DEPRECATION")
        when (val text = source?.extras?.get(Intent.EXTRA_TEXT)) {
            is List<*> -> text.forEach(::add)
            is Array<*> -> text.forEach(::add)
            else -> add(text)
        }
        source?.getStringExtra(Intent.EXTRA_HTML_TEXT)?.let { html.add(it) }
        if (clip != null) for (i in 0 until clip.itemCount) {
            val item = clip.getItemAt(i)
            add(item.text)
            item.htmlText?.let { html.add(it) }
            val uri = item.uri
            if (uri?.scheme == "https" || uri?.scheme == "http") add(uri.toString())
        }
        val text = plain.joinToString("\n").take(ShareLinks.MAX_TEXT)
        if (html.isEmpty() || ShareLinks.containsAddress(text)) return text
        // A rich-text share sometimes supplies only a title as plain text.
        val links = html.flatMap { value ->
            href.findAll(value.take(ShareLinks.MAX_TEXT)).map { it.groupValues[1] }
        }
        return links.distinct().joinToString("\n").take(ShareLinks.MAX_TEXT).ifBlank { text }
    }

    private val href = Regex("""(?i)<(?:a|iframe)\s[^>]*?\b(?:href|src)\s*=\s*["']([^"']+)["']""")
}
