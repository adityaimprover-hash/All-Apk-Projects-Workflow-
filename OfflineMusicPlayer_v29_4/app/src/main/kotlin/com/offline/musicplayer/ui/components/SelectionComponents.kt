package com.offline.musicplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offline.musicplayer.ui.screens.SelectAllState

val SelectAllStateKey = SemanticsPropertyKey<SelectAllState>("SelectAllState")
var SemanticsPropertyReceiver.selectAllState by SelectAllStateKey

data class SelectionMenuAction(
    val label: String,
    val testTag: String,
    val enabled: Boolean = true,
    val onClick: () -> Unit
)

@Composable
fun SelectAllCircleButton(
    state: SelectAllState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val description = when (state) {
        SelectAllState.ALL_SELECTED -> "Deselect all"
        SelectAllState.PARTIAL -> "Select all (partially selected)"
        SelectAllState.NONE -> "Select all"
    }

    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.semantics {
            selectAllState = state
            contentDescription = description
        }
    ) {
        when (state) {
            SelectAllState.ALL_SELECTED -> {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            SelectAllState.PARTIAL -> {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.RadioButtonUnchecked,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(MaterialTheme.colorScheme.primary, CircleShape)
                    )
                }
            }
            SelectAllState.NONE -> {
                Icon(
                    imageVector = Icons.Default.RadioButtonUnchecked,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun StackedSelectionCount(
    count: Int,
    modifier: Modifier = Modifier,
    numberTestTag: String? = null,
    labelTestTag: String? = null
) {
    Column(
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = "$count selected"
        },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.SemiBold,
                fontSize = 18.sp,
                lineHeight = 20.sp
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            modifier = if (numberTestTag != null) Modifier.testTag(numberTestTag) else Modifier
        )
        Text(
            text = "selected",
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 12.sp,
                lineHeight = 14.sp
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = if (labelTestTag != null) Modifier.testTag(labelTestTag) else Modifier
        )
    }
}

@Composable
fun SelectionTopBarActions(
    showDelete: Boolean,
    deleteEnabled: Boolean,
    onDelete: (() -> Unit)?,
    moreActions: List<SelectionMenuAction>,
    deleteTestTag: String,
    moreTestTag: String
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Row(verticalAlignment = Alignment.CenterVertically) {
        if (showDelete && onDelete != null) {
            IconButton(
                onClick = onDelete,
                enabled = deleteEnabled,
                modifier = Modifier.testTag(deleteTestTag)
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "Delete selected"
                )
            }
        }

        if (moreActions.isNotEmpty()) {
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    enabled = moreActions.any { it.enabled },
                    modifier = Modifier.testTag(moreTestTag)
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "More selection actions"
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    moreActions.forEach { action ->
                        DropdownMenuItem(
                            text = { Text(action.label) },
                            enabled = action.enabled,
                            onClick = {
                                menuExpanded = false
                                action.onClick()
                            },
                            modifier = Modifier.testTag(action.testTag)
                        )
                    }
                }
            }
        }
    }
}
