package me.d3sox.pdfwallet.documents

import me.d3sox.pdfwallet.db.Tag
import java.text.Collator

data class Document(
    /** name of the internally stored PDF file */
    val id: String,
    val name: String,
    val importedAt: Long,
    /** place in the manual sort order */
    val position: Int,
    val sizeBytes: Long,
    val tags: List<Tag>,
    val archived: Boolean = false,
    /** when the document gets archived automatically, in epoch millis */
    val archiveAt: Long? = null,
    /** empty if there is none */
    val note: String = "",
    val reminder: Reminder? = null,
    /** the keys of the barcodes to show, empty for the preferred ones */
    val chosenBarcodes: Set<String> = emptySet(),
)

/** Compares names in the language's alphabetical order, e.g. with umlauts next to their base letters. */
internal fun <T> compareByName(name: (T) -> String): Comparator<T> = compareBy(Collator.getInstance(), name)
