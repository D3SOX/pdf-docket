package me.d3sox.pdfwallet.settings

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import me.d3sox.pdfwallet.R
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

enum class BarcodeSearchMode { DISABLED, REGULAR, EXTENDED }

@Suppress("MagicNumber")
enum class LockTimeout(val duration: Duration) {
    /** locks when the app is left */
    IMMEDIATELY(Duration.ZERO),
    ONE_MINUTE(1.minutes),
    FIVE_MINUTES(5.minutes),
    FIFTEEN_MINUTES(15.minutes),
    THIRTY_MINUTES(30.minutes),
}

enum class ThemeMode { SYSTEM, LIGHT, DARK }

enum class TagFilterMode { ALL, ANY }

enum class DocumentLayout { GRID, LIST }

enum class SortOrder(@StringRes val label: Int, @DrawableRes val icon: Int) {
    IMPORT_DATE_DESC(R.string.sort_import_date_desc, R.drawable.mdi_sort_calendar_descending),
    IMPORT_DATE_ASC(R.string.sort_import_date_asc, R.drawable.mdi_sort_calendar_ascending),
    /** by the reminder, or else the last day before the document gets archived automatically */
    UPCOMING_DATE(R.string.sort_upcoming_date, R.drawable.event_upcoming_24px),
    NAME_ASC(R.string.sort_name_asc, R.drawable.mdi_sort_alphabetical_ascending),
    NAME_DESC(R.string.sort_name_desc, R.drawable.mdi_sort_alphabetical_descending),
    SIZE_DESC(R.string.sort_size_desc, R.drawable.mdi_sort_numeric_descending),
    SIZE_ASC(R.string.sort_size_asc, R.drawable.mdi_sort_numeric_ascending),
    MANUAL(R.string.sort_manual, R.drawable.drag_indicator_24px),
}

data class AppSettings(
    val requireAuthentication: Boolean = false,
    val lockTimeout: LockTimeout = LockTimeout.FIVE_MINUTES,
    val barcodeSearchMode: BarcodeSearchMode = BarcodeSearchMode.EXTENDED,
    val halfSizeBarcodes: Boolean = false,
    val splitScreen: Boolean = false,
    /** the share of the split screen that shows the barcode, null to fit the barcode */
    val splitFraction: Float? = null,
    val showViewModeBar: Boolean = true,
    val syncPages: Boolean = true,
    val reopenAtLastPosition: Boolean = true,
    val showPageNumbers: Boolean = true,
    val generateNewBarcode: Boolean = false,
    val fullBrightness: Boolean = false,
    val showOnLockScreen: Boolean = false,
    val preventScreenshots: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val invertPdfColors: Boolean = false,
    /** zooms PDF pages to the width of their view instead of showing them whole */
    val fillPdfWidth: Boolean = false,
    val sortOrder: SortOrder = SortOrder.IMPORT_DATE_DESC,
    /** whether it was explained how to change the manual sort order */
    val manualSortExplained: Boolean = false,
    val tagFilterMode: TagFilterMode = TagFilterMode.ALL,
    val documentLayout: DocumentLayout = DocumentLayout.GRID,
    val deleteImportedFiles: Boolean = false,
    /** the document that the Quick Settings tile opens, if any */
    val quickSettingsDocumentId: String? = null,
) {
    /**
     * Screenshots stay blocked while authentication is enabled, so app content can't leak via "recent apps".
     */
    val blockScreenshots: Boolean get() = preventScreenshots || requireAuthentication
}
