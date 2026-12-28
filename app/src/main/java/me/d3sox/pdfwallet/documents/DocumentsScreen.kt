package me.d3sox.pdfwallet.documents

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.d3sox.pdfwallet.R
import me.d3sox.pdfwallet.db.Tag
import me.d3sox.pdfwallet.documents.tags.AssignTagsDialog
import me.d3sox.pdfwallet.documents.tags.ManageTagsDialog
import me.d3sox.pdfwallet.documents.tags.iconDrawable
import me.d3sox.pdfwallet.settings.AppSettings
import me.d3sox.pdfwallet.settings.DocumentLayout
import me.d3sox.pdfwallet.settings.SortOrder
import me.d3sox.pdfwallet.ui.LocalSnackbarHostState
import me.d3sox.pdfwallet.ui.components.ConfirmDialog
import me.d3sox.pdfwallet.ui.components.MenuButton
import me.d3sox.pdfwallet.ui.components.action
import me.d3sox.pdfwallet.ui.components.checkable
import me.d3sox.pdfwallet.ui.components.selectable
import me.d3sox.pdfwallet.ui.components.whileTyping
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyGridState

private const val LAYOUT_DURATION_MS = 400

private enum class ListDialog { MANAGE_TAGS, DELETE_VISIBLE, LOCK_SCREEN_WARNING }
private enum class SelectionDialog { TAGS, DELETE }

@Composable
fun DocumentsScreen(
    isArchive: Boolean,
    settings: AppSettings,
    /** the document that is shown next to the list, if any */
    openDocumentId: String?,
    onAddDocument: () -> Unit,
    onOpenDocument: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenArchive: () -> Unit,
    onBack: () -> Unit,
    vm: DocumentsViewModel = hiltViewModel<DocumentsViewModel, DocumentsViewModel.Factory>(
        creationCallback = { it.create(isArchive) },
    ),
) {
    val list = vm.documentList.collectAsStateWithLifecycle().value
    val query by vm.filter.query.collectAsStateWithLifecycle()
    var documentDialog by rememberSaveable(stateSaver = DocumentDialog.Saver) { mutableStateOf<DocumentDialog?>(null) }
    var listDialog by rememberSaveable { mutableStateOf<ListDialog?>(null) }
    var selectedIds by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var selectionDialog by rememberSaveable { mutableStateOf<SelectionDialog?>(null) }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val context = LocalContext.current
    val selectedDocuments = list?.visible.orEmpty().filter { it.id in selectedIds }
    val isSelecting = selectedDocuments.isNotEmpty()
    val clearSelection = { selectedIds = emptyList() }
    val selectAll = { selectedIds = list?.visible.orEmpty().map { it.id } }
    LaunchedEffect(list?.visible) {
        list?.let { documents ->
            val visibleIds = documents.visible.map { it.id }.toSet()
            selectedIds = selectedIds.filter { it in visibleIds }
            if (selectedIds.isEmpty()) selectionDialog = null
        }
    }

    // Search and selection consume back before screen navigation.
    BackHandler(enabled = query != null) { vm.filter.setQuery(null) }
    BackHandler(enabled = isSelecting, onBack = clearSelection)

    Scaffold(
        topBar = {
            if (isSelecting) {
                SelectionTopBar(
                    count = selectedDocuments.size,
                    isArchive = isArchive,
                    onClose = clearSelection,
                    onSelectAll = selectAll,
                    onTags = { selectionDialog = SelectionDialog.TAGS },
                    onShare = { context.sharePdfs(selectedDocuments) },
                    onArchive = {
                        vm.editor.setArchived(selectedDocuments.map { it.id }, archived = !isArchive)
                        clearSelection()
                    },
                    onDelete = { selectionDialog = SelectionDialog.DELETE },
                )
            } else DocumentsTopBar(
                isArchive = isArchive,
                query = query,
                list = list,
                settings = settings,
                vm = vm,
                onWarning = { listDialog = ListDialog.LOCK_SCREEN_WARNING },
                onBack = onBack,
                scrollBehavior = scrollBehavior,
            ) {
                OverflowMenu(
                    isArchive = isArchive,
                    list = list,
                    settings = settings,
                    vm = vm,
                    onManageTags = { listDialog = ListDialog.MANAGE_TAGS },
                    onDelete = { listDialog = ListDialog.DELETE_VISIBLE },
                    onSelectAll = selectAll,
                    onOpenArchive = onOpenArchive,
                    onOpenSettings = onOpenSettings,
                    onOpenAbout = onOpenAbout,
                )
            }
        },
        floatingActionButton = {
            if (!isSelecting && !isArchive) {
                val label = stringResource(R.string.import_pdf)
                ExtendedFloatingActionButton(
                    onClick = onAddDocument,
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text(label) },
                    // the label text isn't exposed to accessibility services on its own
                    modifier = Modifier.semantics { contentDescription = label },
                )
            }
        },
        // the document next to the list shows them
        snackbarHost = { if (openDocumentId == null) SnackbarHost(LocalSnackbarHostState.current) },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
    ) { innerPadding ->
        when {
            list == null -> Unit
            list.all.isEmpty() -> EmptyState(isArchive, onAddDocument, Modifier.padding(innerPadding))
            else -> DocumentList(
                list = list,
                settings = settings,
                vm = vm,
                contentPadding = innerPadding,
                openDocumentId = openDocumentId,
                selectedIds = selectedIds.toSet(),
                onOpenDocument = onOpenDocument,
                onDialog = { documentDialog = it },
                onToggleSelection = { id ->
                    selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
                },
            )
        }
    }

    ManualSortExplanation(settings, onDismiss = vm::onManualSortExplained)
    DocumentDialogHost(
        dialog = documentDialog,
        documents = list?.all.orEmpty(),
        tags = list?.tags.orEmpty(),
        editor = vm.editor,
        onDismiss = { documentDialog = null },
    )
    ListDialogHost(
        dialog = listDialog,
        list = list,
        vm = vm,
        onOpenSettings = onOpenSettings,
        onDismiss = { listDialog = null },
    )
    if (isSelecting) {
        SelectionDialogHost(
            dialog = selectionDialog,
            documents = selectedDocuments,
            tags = list?.tags.orEmpty(),
            editor = vm.editor,
            onDone = clearSelection,
            onDismiss = { selectionDialog = null },
        )
    }
}

@Composable
private fun SelectionDialogHost(
    dialog: SelectionDialog?,
    documents: List<Document>,
    tags: List<Tag>,
    editor: DocumentEditor,
    onDone: () -> Unit,
    onDismiss: () -> Unit,
) {
    when (dialog) {
        null -> Unit
        SelectionDialog.TAGS -> AssignTagsDialog(
            tags = tags,
            documents = documents,
            onConfirm = { added, removed ->
                editor.updateTags(documents.map { it.id }, added, removed)
                onDone()
            },
            onCreateTag = editor::createTag,
            onDismiss = onDismiss,
        )
        SelectionDialog.DELETE -> DeleteDocumentsDialog(documents, editor, onDismiss)
    }
}

@Composable
private fun ListDialogHost(
    dialog: ListDialog?,
    list: DocumentList?,
    vm: DocumentsViewModel,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    when (dialog) {
        null -> Unit
        ListDialog.MANAGE_TAGS -> ManageTagsDialog(
            tags = list?.tags.orEmpty(),
            onCreateTag = vm.editor::createTag,
            onEditTag = vm.editor::updateTag,
            onDeleteTag = vm.editor::deleteTag,
            onDismiss = onDismiss,
        )
        ListDialog.DELETE_VISIBLE -> DeleteDocumentsDialog(list?.visible.orEmpty(), vm.editor, onDismiss)
        ListDialog.LOCK_SCREEN_WARNING -> ConfirmDialog(
            title = stringResource(R.string.dialog_warning_title),
            text = stringResource(R.string.dialog_warning_description),
            confirmLabel = stringResource(R.string.settings),
            onConfirm = onOpenSettings,
            onDismiss = onDismiss,
        )
    }
}

@Composable
private fun DocumentsTopBar(
    isArchive: Boolean,
    /** null while the search is closed */
    query: String?,
    list: DocumentList?,
    settings: AppSettings,
    vm: DocumentsViewModel,
    onWarning: () -> Unit,
    onBack: () -> Unit,
    scrollBehavior: TopAppBarScrollBehavior,
    overflowMenu: @Composable () -> Unit,
) {
    TopAppBar(
        title = {
            if (query != null) {
                SearchField(query, vm.filter::setQuery)
            } else if (isArchive) {
                Text(stringResource(R.string.archive_title))
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(
                        painterResource(R.drawable.app_logo),
                        contentDescription = null,
                        modifier = Modifier
                            .padding(end = 12.dp)
                            .size(32.dp),
                    )
                    Text(stringResource(R.string.app_name))
                }
            }
        },
        navigationIcon = {
            if (query != null) {
                IconButton(onClick = { vm.filter.setQuery(null) }) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.close_search))
                }
            } else if (isArchive) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                }
            }
        },
        actions = {
            if (settings.showOnLockScreen) {
                IconButton(onClick = onWarning) {
                    Icon(
                        painterResource(R.drawable.warning_24px),
                        contentDescription = stringResource(R.string.warning),
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
            val hasDocuments = !list?.all.isNullOrEmpty()
            if (hasDocuments && query == null) {
                IconButton(onClick = { vm.filter.setQuery("") }) {
                    Icon(painterResource(R.drawable.search_24), contentDescription = stringResource(R.string.search))
                }
            }
            val tags = list?.tags.orEmpty()
            if (hasDocuments && tags.isNotEmpty()) {
                TagFilterMenu(tags, list.selectedTagIds, vm.filter::toggleTag)
            }
            if (hasDocuments) SortMenu(settings.sortOrder, vm::onSortOrderSelected)
            overflowMenu()
        },
        scrollBehavior = scrollBehavior,
    )
}

@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit) {
    val focusRequester = remember { FocusRequester() }
    TextField(
        value = query,
        onValueChange = whileTyping(onQueryChange),
        placeholder = { Text(stringResource(R.string.search_query_hint)) },
        singleLine = true,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focusRequester),
    )
    LaunchedEffect(Unit) {
        if (query.isEmpty()) focusRequester.requestFocus()
    }
}

@Composable
private fun TagFilterMenu(tags: List<Tag>, selectedIds: Set<Long>, onToggle: (Long) -> Unit) {
    MenuButton(
        icon = {
            BadgedBox(badge = { if (selectedIds.isNotEmpty()) Badge { Text(selectedIds.size.toString()) } }) {
                Icon(painterResource(R.drawable.tag_24), contentDescription = stringResource(R.string.filter_by_tag))
            }
        },
    ) {
        group {
            tags.forEach { tag ->
                checkable(
                    text = { tag.name },
                    checked = tag.id in selectedIds,
                    onCheckedChange = { onToggle(tag.id) },
                    icon = { painterResource(tag.iconDrawable) },
                )
            }
        }
    }
}

@Composable
private fun SortMenu(selected: SortOrder, onSelect: (SortOrder) -> Unit) {
    MenuButton(
        icon = { Icon(painterResource(R.drawable.sort_24px), contentDescription = stringResource(R.string.sort)) },
    ) {
        group {
            SortOrder.entries.forEach { order ->
                selectable(
                    text = { stringResource(order.label) },
                    icon = { Icon(painterResource(order.icon), contentDescription = null) },
                    selected = order == selected,
                    onClick = { onSelect(order) },
                )
            }
        }
    }
}

@Composable
private fun OverflowMenu(
    isArchive: Boolean,
    list: DocumentList?,
    settings: AppSettings,
    vm: DocumentsViewModel,
    onManageTags: () -> Unit,
    onDelete: () -> Unit,
    onSelectAll: () -> Unit,
    onOpenArchive: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    val context = LocalContext.current
    MenuButton {
        if (!list?.all.isNullOrEmpty()) {
            group {
                if (settings.documentLayout == DocumentLayout.GRID) {
                    action(R.string.list_view, R.drawable.view_list_24px, vm::onToggleLayout)
                } else {
                    action(R.string.grid_view, R.drawable.grid_view_24px, vm::onToggleLayout)
                }
            }
        }
        group {
            if (!isArchive) action(R.string.archive_title, R.drawable.archive_24px, onOpenArchive)
            action(R.string.menu_item_manage_tags, R.drawable.tag_24, onManageTags)
            if (list != null && list.visible.isNotEmpty()) {
                action(R.string.select_all, R.drawable.select_all_24, onSelectAll)
                action(if (list.isFiltered) R.string.export_filtered else R.string.export_all, R.drawable.share_24px) {
                    context.sharePdfs(list.visible)
                }
                action(
                    if (list.isFiltered) R.string.delete_filtered else R.string.delete_all,
                    R.drawable.delete_24,
                    onDelete,
                )
            }
            if (settings.requireAuthentication) {
                action({ stringResource(R.string.lock) }, { rememberVectorPainter(Icons.Outlined.Lock) }, vm::onLock)
            }
        }
        group {
            action(
                { stringResource(R.string.settings) },
                { rememberVectorPainter(Icons.Outlined.Settings) },
                onOpenSettings,
            )
            action({ stringResource(R.string.about) }, { rememberVectorPainter(Icons.Outlined.Info) }, onOpenAbout)
        }
    }
}

@Composable
private fun DocumentList(
    list: DocumentList,
    settings: AppSettings,
    vm: DocumentsViewModel,
    contentPadding: PaddingValues,
    openDocumentId: String?,
    selectedIds: Set<String>,
    onOpenDocument: (String) -> Unit,
    onDialog: (DocumentDialog) -> Unit,
    onToggleSelection: (String) -> Unit,
) {
    val canReorder = settings.sortOrder == SortOrder.MANUAL
    val onReorder: (List<String>) -> Unit = vm.editor::reorder
    val drag = remember { DocumentDrag() }
    LaunchedEffect(list.visible) { drag.onSaved() }
    val documents = drag.order ?: list.visible
    // the drag callbacks are only taken once per item
    val stopDrag = rememberUpdatedState { drag.stop(list.visible, selectedIds, onToggleSelection, onReorder) }
    val haptic = LocalHapticFeedback.current
    val moveUp = stringResource(R.string.move_up)
    val moveDown = stringResource(R.string.move_down)
    // the grid of the new layout starts where the previous one was scrolled to
    var firstVisibleItem by rememberSaveable { mutableIntStateOf(0) }

    // the tiles move and resize into their place in the other layout, with their previews
    SharedTransitionLayout {
        AnimatedContent(
            targetState = settings.documentLayout == DocumentLayout.LIST,
            transitionSpec = {
                fadeIn(tween(LAYOUT_DURATION_MS)) togetherWith fadeOut(tween(LAYOUT_DURATION_MS))
            },
            label = "documentLayout",
        ) { asList ->
            val gridState = rememberLazyGridState(firstVisibleItem)
            LaunchedEffect(gridState) {
                snapshotFlow { gridState.firstVisibleItemIndex }.collect { firstVisibleItem = it }
            }
            val reorderState = rememberReorderableLazyGridState(gridState) { from, to ->
                if (drag.move(list.visible, from.key, to.key)) {
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                }
            }

            LazyVerticalGrid(
                state = gridState,
                columns = if (asList) GridCells.Fixed(1) else GridCells.Adaptive(minSize = 160.dp),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = contentPadding.calculateTopPadding() + 8.dp,
                    // keep the last tiles clear of the floating action button, the archive has none
                    bottom = contentPadding.calculateBottomPadding() + if (list.archive) 16.dp else 88.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(if (asList) 8.dp else 12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (list.isFiltered) {
                    fullWidthItem(key = "count") {
                        Text(
                            text = stringResource(R.string.showing_count, list.visible.size, list.all.size),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (list.visible.isEmpty()) {
                    fullWidthItem(key = "no_results") {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(32.dp),
                        ) {
                            Text(
                                stringResource(R.string.empty_filter_result),
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(onClick = vm.filter::clear) {
                                Text(stringResource(R.string.search_results_reset_filters_cta))
                            }
                        }
                    }
                }
                itemsIndexed(
                    documents,
                    key = { _, document -> document.id },
                    contentType = { _, _ -> "document" },
                ) { index, document ->
                    ReorderableItem(reorderState, key = document.id, enabled = canReorder) { isDragging ->
                        DocumentTile(
                            document = document,
                            loadThumbnail = vm::thumbnail,
                            cachedThumbnail = vm::cachedThumbnail,
                            onClick = {
                                if (selectedIds.isEmpty()) {
                                    onOpenDocument(document.id)
                                } else {
                                    onToggleSelection(document.id)
                                }
                            },
                            onDialog = onDialog,
                            editor = vm.editor,
                            selectionMode = selectedIds.isNotEmpty(),
                            isSelected = document.id in selectedIds,
                            isOpen = document.id == openDocumentId,
                            isInQuickSettings = document.id == settings.quickSettingsDocumentId,
                            isDragging = isDragging,
                            onLongClick = {
                                drag.onLongPress(document.id, wasSelected = document.id in selectedIds)
                                onToggleSelection(document.id)
                            },
                            asListItem = asList,
                            dragHandle = Modifier.longPressDraggableHandle(
                                enabled = canReorder,
                                onDragStopped = { stopDrag.value() },
                            ),
                            previewModifier = Modifier.sharedElement(
                                rememberSharedContentState("preview-${document.id}"),
                                animatedVisibilityScope = this@AnimatedContent,
                            ),
                            modifier = Modifier
                                .sharedBounds(
                                    rememberSharedContentState("tile-${document.id}"),
                                    animatedVisibilityScope = this@AnimatedContent,
                                    // the card keeps its corners and border instead of being stretched
                                    resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
                                    clipInOverlayDuringTransition = OverlayClip(CardDefaults.outlinedShape),
                                )
                                .semantics {
                                    // dragging isn't possible with a screen reader
                                    if (canReorder) {
                                        customActions = listOfNotNull(
                                            CustomAccessibilityAction(moveUp) {
                                                onReorder(documents.moved(index, index - 1).map { it.id })
                                                true
                                            }.takeIf { index > 0 },
                                            CustomAccessibilityAction(moveDown) {
                                                onReorder(documents.moved(index, index + 1).map { it.id })
                                                true
                                            }.takeIf { index < documents.lastIndex },
                                        )
                                    }
                                },
                        )
                    }
                }
            }
        }
    }
}

private fun LazyGridScope.fullWidthItem(key: String, content: @Composable () -> Unit) =
    item(key = key, contentType = key, span = { GridItemSpan(maxLineSpan) }) { content() }
