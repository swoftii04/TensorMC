package com.swoft.androidmc.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swoft.androidmc.storage.ControlsConfig
import com.swoft.androidmc.storage.GamepadAction
import com.swoft.androidmc.storage.GamepadInput
import com.swoft.androidmc.storage.TouchControlId
import com.swoft.androidmc.storage.TouchControlPlacement
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun ControlsScreen(
    config: ControlsConfig,
    onSetGamepadBinding: (GamepadInput, GamepadAction) -> Unit,
    onResetGamepadBindings: () -> Unit,
    onUpdateTouchLayout: (Map<String, TouchControlPlacement>, Boolean) -> Unit,
    onResetTouchLayout: () -> Unit
) {
    var sectionIndex by remember { mutableIntStateOf(0) }
    var editingInput by remember { mutableStateOf<GamepadInput?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = sectionIndex == 0,
                    onClick = { sectionIndex = 0 },
                    label = { Text("Controller") },
                    leadingIcon = if (sectionIndex == 0) {
                        { Icon(Icons.Default.Check, contentDescription = null) }
                    } else null
                )
                FilterChip(
                    selected = sectionIndex == 1,
                    onClick = { sectionIndex = 1 },
                    label = { Text("Touch layout") },
                    leadingIcon = if (sectionIndex == 1) {
                        { Icon(Icons.Default.Check, contentDescription = null) }
                    } else null
                )
            }
        }

        if (sectionIndex == 0) {
            val grouped = GamepadInput.entries.groupBy { it.group }
            grouped.forEach { (groupName, inputs) ->
                item(key = "group_$groupName") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = groupName,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                                inputs.forEachIndexed { idx, input ->
                                    if (idx > 0) {
                                        HorizontalDivider(
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                            modifier = Modifier.padding(horizontal = 16.dp)
                                        )
                                    }
                                    val assigned = config.actionFor(input)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { editingInput = input }
                                            .padding(horizontal = 16.dp, vertical = 14.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = input.label,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.weight(1f).padding(end = 12.dp)
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = if (assigned == GamepadAction.NONE) {
                                                MaterialTheme.colorScheme.surfaceContainerHighest
                                            } else {
                                                MaterialTheme.colorScheme.secondaryContainer
                                            }
                                        ) {
                                            Text(
                                                text = assigned.label,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (assigned == GamepadAction.NONE) {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                } else {
                                                    MaterialTheme.colorScheme.onSecondaryContainer
                                                },
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                OutlinedButton(
                    onClick = onResetGamepadBindings,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Reset controller defaults")
                }
            }
        } else {
            item {
                TouchLayoutEditorCard(
                    config = config,
                    onUpdateTouchLayout = onUpdateTouchLayout,
                    onResetTouchLayout = onResetTouchLayout
                )
            }
        }

        item { Spacer(modifier = Modifier.height(8.dp)) }
    }

    editingInput?.let { input ->
        val current = config.actionFor(input)
        AlertDialog(
            onDismissRequest = { editingInput = null },
            title = { Text(input.label) },
            text = {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp)
                ) {
                    items(GamepadAction.entries, key = { it.key }) { action ->
                        val selected = action == current
                        ListItem(
                            headlineContent = {
                                Text(
                                    text = action.label,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                )
                            },
                            trailingContent = if (selected) {
                                {
                                    Icon(
                                        Icons.Default.Check,
                                        contentDescription = "Selected",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            } else null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSetGamepadBinding(input, action)
                                    editingInput = null
                                }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { editingInput = null }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun TouchLayoutEditorCard(
    config: ControlsConfig,
    onUpdateTouchLayout: (Map<String, TouchControlPlacement>, Boolean) -> Unit,
    onResetTouchLayout: () -> Unit
) {
    val draft = remember(config.touchLayout, config.customTouchLayout) {
        mutableStateMapOf<String, TouchControlPlacement>().apply {
            for (id in TouchControlId.entries) {
                put(id.key, config.placementFor(id))
            }
        }
    }
    var selectedId by remember { mutableStateOf(TouchControlId.JMP) }
    val selectedPlacement = draft[selectedId.key] ?: config.placementFor(selectedId)
    val density = LocalDensity.current

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(
            text = "Drag buttons to arrange",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp)
        )

        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
            ) {
                val boxW = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
                val boxH = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
                val refScale = (maxWidth.value / 820f).coerceIn(0.32f, 1.0f)

                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 8.dp)
                        .width(maxWidth * 0.34f)
                        .height(14.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f))
                )

                TouchControlId.entries.forEach { id ->
                    val p = draft[id.key] ?: config.placementFor(id)
                    val isSelected = id == selectedId
                    val btnW = (id.baseW * p.scale * refScale).dp.coerceAtLeast(24.dp)
                    val btnH = (id.baseH * p.scale * refScale).dp.coerceAtLeast(20.dp)
                    val btnWpx = with(density) { btnW.toPx() }
                    val btnHpx = with(density) { btnH.toPx() }
                    val offsetX = (p.x * boxW - btnWpx / 2f).roundToInt()
                    val offsetY = (p.y * boxH - btnHpx / 2f).roundToInt()
                    val shape = if (id == TouchControlId.JOYSTICK) CircleShape else RoundedCornerShape(10.dp)

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .offset { IntOffset(offsetX, offsetY) }
                            .size(btnW, btnH)
                            .alpha(if (p.visible) 1f else 0.35f)
                            .clip(shape)
                            .background(
                                if (isSelected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.92f)
                            )
                            .border(
                                width = if (isSelected) 2.dp else 1.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outlineVariant,
                                shape = shape
                            )
                            .clickable { selectedId = id }
                            .pointerInput(id.key, boxW, boxH) {
                                detectDragGestures(
                                    onDragStart = { selectedId = id },
                                    onDragEnd = {
                                        onUpdateTouchLayout(draft.toMap(), true)
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        val cur = draft[id.key] ?: config.placementFor(id)
                                        val nx = (cur.x + dragAmount.x / boxW).coerceIn(0.06f, 0.94f)
                                        val ny = (cur.y + dragAmount.y / boxH).coerceIn(0.10f, 0.93f)
                                        draft[id.key] = cur.copy(x = nx, y = ny)
                                    }
                                )
                            }
                    ) {
                        Text(
                            text = id.shortLabel,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = selectedId.label,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Visible",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Switch(
                            checked = selectedPlacement.visible,
                            onCheckedChange = { vis ->
                                val next = selectedPlacement.copy(visible = vis)
                                draft[selectedId.key] = next
                                onUpdateTouchLayout(draft.toMap(), true)
                            }
                        )
                    }
                }
                Text(
                    text = "Size: ${String.format(Locale.US, "%.2f", selectedPlacement.scale)}x",
                    style = MaterialTheme.typography.bodyMedium
                )
                Slider(
                    value = selectedPlacement.scale,
                    onValueChange = { s ->
                        val snapped = ((s / 0.05f).roundToInt() * 0.05f).coerceIn(0.65f, 1.6f)
                        draft[selectedId.key] = selectedPlacement.copy(scale = snapped)
                    },
                    onValueChangeFinished = {
                        onUpdateTouchLayout(draft.toMap(), true)
                    },
                    valueRange = 0.65f..1.6f
                )
            }
        }

        OutlinedButton(
            onClick = {
                val defaults = ControlsConfig.defaultTouchLayout()
                defaults.forEach { (k, v) -> draft[k] = v }
                onResetTouchLayout()
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Reset touch layout")
        }
    }
}
