package me.d3sox.pdfwallet.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "certificates")
data class Certificate(
    /** The name of the internally stored PDF file */
    @PrimaryKey val id: String,
    val name: String,
    /** in epoch millis */
    val importedAt: Long,
    /** Place in the manual sort order, lower values come first */
    @ColumnInfo(defaultValue = "0") val position: Int = 0,
    @ColumnInfo(defaultValue = "0") val archived: Boolean = false,
    /** When the document gets archived automatically, in epoch millis, or null */
    val archiveAt: Long? = null,
    /** The user's note, e.g. a seat or booking number, empty if there is none */
    @ColumnInfo(defaultValue = "") val note: String = "",
    /** The day of the user's reminder, in epoch days, or null if there is none */
    val reminderDate: Long? = null,
    /** The time of the reminder, in minutes of the day, or null for the morning */
    val reminderTime: Int? = null,
    /** The keys of the barcodes the user chose to show, one per line, empty to show the preferred ones */
    @ColumnInfo(defaultValue = "") val chosenBarcodes: String = "",
)
