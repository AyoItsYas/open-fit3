package com.openfit3.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * Compact chart section bar: rounded-square single-letter selector buttons on the left,
 * and the chart legend plus the selected timeframe's full label on the right.
 *
 * Only the selected tab's content is composed. The first tab is selected by default and
 * selection survives configuration changes via [rememberSaveable].
 */
@Composable
fun ChartToggleContainer(
    tabs: List<String>,
    modifier: Modifier = Modifier,
    initialSelectedIndex: Int = 0,
    legend: List<Pair<String, Color>> = emptyList(),
    content: @Composable (selectedIndex: Int) -> Unit,
) {
    if (tabs.isEmpty()) return
    var selectedIndex by rememberSaveable(tabs.size) {
        mutableIntStateOf(initialSelectedIndex.coerceIn(0, tabs.lastIndex))
    }
    val selectedLabel = tabs.getOrElse(selectedIndex) { tabs.first() }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                tabs.forEachIndexed { index, label ->
                    val selected = selectedIndex == index
                    val shape = RoundedCornerShape(9.dp)
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(shape)
                            .background(
                                if (selected) {
                                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f)
                                } else {
                                    Color.Transparent
                                },
                            )
                            .border(
                                width = 1.dp,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                },
                                shape = shape,
                            )
                            .clickable { selectedIndex = index }
                            .semantics { contentDescription = label },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label.take(1).uppercase(),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (legend.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        legend.forEach { (label, color) ->
                            ChartLegendItem(label, color)
                        }
                    }
                }
                Text(
                    text = selectedLabel,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                )
            }
        }
        content(selectedIndex)
    }
}
