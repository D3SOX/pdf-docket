package me.d3sox.pdfwallet.ui.components

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.CheckableDropdownMenuItem
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.MenuItemShapes
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import me.d3sox.pdfwallet.R

/**
 * Collects the items of a [MenuScope.group], so each item can get the shape for its position.
 */
class MenuGroupScope internal constructor(internal val closeMenu: () -> Unit) {
    internal val items = mutableListOf<@Composable (MenuItemShapes) -> Unit>()

    fun item(content: @Composable (shapes: MenuItemShapes) -> Unit) {
        items += content
    }
}

class MenuScope internal constructor(private val closeMenu: () -> Unit) {
    internal val groups = mutableListOf<List<@Composable (MenuItemShapes) -> Unit>>()

    fun group(content: MenuGroupScope.() -> Unit) {
        groups += MenuGroupScope(closeMenu).apply(content).items
    }
}

/**
 * A Material 3 Expressive menu in one rounded container, with dividers between the [MenuScope.group]s.
 */
@Composable
fun ExpressiveMenu(expanded: Boolean, onDismissRequest: () -> Unit, content: MenuScope.() -> Unit) {
    // unlike DropdownMenu, the popup doesn't scroll by itself, e.g. in landscape
    DropdownMenuPopup(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = Modifier.verticalScroll(rememberScrollState()),
    ) {
        val groups = MenuScope(onDismissRequest).apply(content).groups.filter { it.isNotEmpty() }
        val count = groups.sumOf { it.size }
        DropdownMenuGroup(shapes = MenuDefaults.groupShape(0, 1)) {
            var index = 0
            groups.forEachIndexed { groupIndex, items ->
                if (groupIndex > 0) HorizontalDivider(Modifier.padding(MenuDefaults.HorizontalDividerPadding))
                items.forEach { item ->
                    val shapes = MenuDefaults.itemShape(index++, count)
                    // selected items show a checkbox or radio button instead of a different shape
                    item(shapes.copy(selectedShape = shapes.shape))
                }
            }
        }
    }
}

/** A button that opens an [ExpressiveMenu], with three dots unless it has another [icon]. */
@Composable
fun MenuButton(
    icon: @Composable () -> Unit = {
        Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.more_options))
    },
    content: MenuScope.() -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }, content = icon)
        ExpressiveMenu(expanded = expanded, onDismissRequest = { expanded = false }, content)
    }
}

/**
 * The selectable item colors, but without highlighting selected items.
 */
@Composable
private fun unhighlightedColors() = MenuDefaults.selectableItemColors().let {
    MenuDefaults.selectableItemColors(
        selectedTextColor = it.textColor,
        selectedContainerColor = it.containerColor,
        selectedLeadingIconColor = it.leadingIconColor,
        selectedTrailingContentColor = it.trailingContentColor,
    )
}

/** An item that closes the menu and runs [onClick]. */
fun MenuGroupScope.action(
    text: @Composable () -> String,
    icon: @Composable () -> Painter,
    onClick: () -> Unit,
) = item { shapes ->
    DropdownMenuItem(
        onClick = {
            closeMenu()
            onClick()
        },
        text = { Text(text()) },
        shape = shapes.shape,
        leadingIcon = { Icon(icon(), contentDescription = null) },
    )
}

fun MenuGroupScope.action(@StringRes label: Int, @DrawableRes icon: Int, onClick: () -> Unit) =
    action({ stringResource(label) }, { painterResource(icon) }, onClick)

/**
 * An item with a checkbox, for options that can be combined. The menu stays open to toggle several.
 */
fun MenuGroupScope.checkable(
    text: @Composable () -> String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    icon: (@Composable () -> Painter)? = null,
) = item { shapes ->
    CheckableDropdownMenuItem(
        checked = checked,
        onCheckedChange = onCheckedChange,
        text = { Text(text()) },
        shapes = shapes,
        leadingIcon = icon?.let { { Icon(it(), contentDescription = null) } },
        trailingContent = { Checkbox(checked = checked, onCheckedChange = null) },
        colors = unhighlightedColors(),
    )
}

/** An item of a single choice, like a sort order, which closes the menu. */
fun MenuGroupScope.selectable(
    text: @Composable () -> String,
    icon: @Composable () -> Unit,
    selected: Boolean,
    onClick: () -> Unit,
) = item { shapes ->
    SelectableDropdownMenuItem(
        selected = selected,
        onClick = {
            closeMenu()
            onClick()
        },
        text = { Text(text()) },
        shapes = shapes,
        leadingIcon = icon,
        trailingContent = { RadioButton(selected = selected, onClick = null) },
        colors = unhighlightedColors(),
    )
}
