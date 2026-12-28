package me.d3sox.pdfwallet.documents

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import me.d3sox.pdfwallet.R
import me.d3sox.pdfwallet.ui.components.MenuButton
import me.d3sox.pdfwallet.ui.components.action

@Composable
fun SelectionTopBar(
    count: Int,
    isArchive: Boolean,
    onClose: () -> Unit,
    onSelectAll: () -> Unit,
    onTags: () -> Unit,
    onShare: () -> Unit,
    /** or unarchive, in the archive */
    onArchive: () -> Unit,
    onDelete: () -> Unit,
) {
    TopAppBar(
        title = { Text(pluralStringResource(R.plurals.documents_selected, count, count)) },
        navigationIcon = {
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.close_selection))
            }
        },
        actions = {
            MenuButton {
                group {
                    action(R.string.select_all, R.drawable.select_all_24, onSelectAll)
                    action(R.string.tags, R.drawable.tag_24, onTags)
                    action(R.string.share, R.drawable.share_24px, onShare)
                }
                group {
                    if (isArchive) {
                        action(R.string.unarchive, R.drawable.unarchive_24px, onArchive)
                    } else {
                        action(R.string.archive, R.drawable.archive_24px, onArchive)
                    }
                    action(R.string.delete, R.drawable.delete_24, onDelete)
                }
            }
        },
    )
}
