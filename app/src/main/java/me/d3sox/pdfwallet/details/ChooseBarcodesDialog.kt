@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package me.d3sox.pdfwallet.details

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.d3sox.pdfwallet.R
import me.d3sox.pdfwallet.render.BarcodeScan
import me.d3sox.pdfwallet.render.PageBarcode
import me.d3sox.pdfwallet.ui.components.segmentedColorsWithoutSelection
import me.d3sox.pdfwallet.ui.components.withoutSelection

/**
 * Lets the user choose which of the barcodes found in a document are shown. [load] returns the document's scan,
 * whose shown barcodes start checked. Choosing the preferred ones confirms an empty set, so they stay the default.
 */
@Composable
internal fun ChooseBarcodesDialog(
    load: suspend () -> BarcodeScan?,
    onConfirm: (Set<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val scan by produceState<BarcodeScan?>(null) { value = load() }
    // null until a barcode is checked or unchecked
    var checked by rememberSaveable { mutableStateOf<List<String>?>(null) }
    val result = scan
    val keys = checked ?: result?.barcodes?.map { it.key }.orEmpty()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.choose_barcodes)) },
        text = {
            if (result == null) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { LoadingIndicator() }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(stringResource(R.string.choose_barcodes_description))
                    BarcodeChoices(result, keys, onCheckedChange = { checked = it })
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = result != null && keys.isNotEmpty(),
                onClick = {
                    val preferred = result?.found.orEmpty().filter { it.preferred }.map { it.key }.toSet()
                    onConfirm(keys.toSet().takeIf { it != preferred }.orEmpty())
                    onDismiss()
                },
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun BarcodeChoices(scan: BarcodeScan, checked: List<String>, onCheckedChange: (List<String>) -> Unit) {
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 400.dp),
    ) {
        itemsIndexed(scan.found, key = { _, barcode -> barcode.key }) { index, barcode ->
            val isChecked = barcode.key in checked
            ListItem(
                checked = isChecked,
                onCheckedChange = { onCheckedChange(if (it) checked + barcode.key else checked - barcode.key) },
                shapes = ListItemDefaults.segmentedShapes(index, scan.found.size).withoutSelection(),
                colors = segmentedColorsWithoutSelection(),
                verticalAlignment = Alignment.CenterVertically,
                leadingContent = { Checkbox(checked = isChecked, onCheckedChange = null) },
                supportingContent = if (scan.pageCount > 1) {
                    { Text(stringResource(R.string.page_position, barcode.pageIndex + 1, scan.pageCount)) }
                } else {
                    null
                },
            ) {
                BarcodeThumbnail(barcode, stringResource(R.string.barcode_position, index + 1, scan.found.size))
            }
        }
    }
}

@Composable
private fun BarcodeThumbnail(barcode: PageBarcode, description: String) {
    val bitmap = remember(barcode) { barcode.bitmap.asImageBitmap() }
    // on white like in the barcode view, so dark codes stay visible in the dark theme
    Box(
        Modifier
            .fillMaxWidth()
            .height(88.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White)
            .padding(8.dp),
    ) {
        Image(
            bitmap = bitmap,
            contentDescription = description,
            filterQuality = FilterQuality.None,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
    }
}
