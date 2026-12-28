package de.koehntopp.streamcast.ui

/** Prepares an episode description, which may be HTML or plain text, for display. */
object ShowNotes {

    private val tag = Regex("</?[a-zA-Z][^>]*>")
    private val image = Regex("<img\\b[^>]*>", RegexOption.IGNORE_CASE)

    /** HTML without images; plain text keeps its line breaks. */
    fun toHtml(raw: String): String {
        val text = raw.trim()
        return if (tag.containsMatchIn(text)) {
            text.replace(image, "")
        } else {
            text.replace("\r\n", "\n").replace("\n", "<br>")
        }
    }
}
