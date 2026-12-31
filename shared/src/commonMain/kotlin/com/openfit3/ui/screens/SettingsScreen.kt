package com.openfit3.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.openfit3.database.DataMetrics
import com.openfit3.ui.BackupResult
import com.openfit3.ui.rememberBackupTransfer
import com.openfit3.ui.components.SettingsSectionHeader
import com.openfit3.ui.components.SettingsToggleRow
import com.openfit3.database.formatByteCount
import com.openfit3.database.loadDataMetrics
import com.openfit3.ui.theme.OpenFitTheme
import com.openfit3.ui.theme.ThemeMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    amoledDark: Boolean,
    onAmoledDarkChange: (Boolean) -> Unit,
    followSystemPalette: Boolean,
    onFollowSystemPaletteChange: (Boolean) -> Unit,
    dynamicColorSupported: Boolean,
    stickyBottomBar: Boolean,
    onStickyBottomBarChange: (Boolean) -> Unit,
    recordRawStream: Boolean,
    onRecordRawStreamChange: (Boolean) -> Unit,
    showBackButton: Boolean,
    onBack: () -> Unit,
) {
    var metrics by remember { mutableStateOf(loadDataMetrics()) }
    var transferMessage by remember { mutableStateOf<String?>(null) }
    var transferFailed by remember { mutableStateOf(false) }
    val backupTransfer = rememberBackupTransfer { result ->
        when (result) {
            is BackupResult.Exported -> {
                transferFailed = false
                transferMessage = "Backup saved (${formatByteCount(result.bytes)})"
            }
            is BackupResult.Imported -> {
                transferFailed = false
                transferMessage = "Backup restored: ${result.summary.restoredRows} records across " +
                    "${result.summary.restoredTables} tables"
                metrics = loadDataMetrics()
            }
            is BackupResult.Failed -> {
                transferFailed = true
                transferMessage = "Backup failed: ${result.message}"
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                expandedHeight = 56.dp,
                title = { Text("Settings") },
                navigationIcon = {
                    if (showBackButton) {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState()),
        ) {
            SettingsSectionHeader("Metrics")

            DataMetricsContent(metrics)

            SettingsSectionHeader("Database")

            ActionRow(
                title = "Export backup",
                description = "Save all app settings, protocol, and watch data as a ZIP file",
                onClick = backupTransfer.export,
            )

            ActionRow(
                title = "Import backup",
                description = "Restore a ZIP backup and replace the current local data",
                onClick = backupTransfer.import,
            )

            transferMessage?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (transferFailed) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                )
            }

            SettingsSectionHeader("Appearance")

            ThemeModeDropdown(
                selected = themeMode,
                onSelect = onThemeModeChange,
            )

            SettingsToggleRow(
                title = "Follow system palette",
                description = if (dynamicColorSupported) {
                    "Use wallpaper-based colors (Material You)"
                } else {
                    "Not supported on this device"
                },
                checked = followSystemPalette && dynamicColorSupported,
                enabled = dynamicColorSupported,
                onCheckedChange = onFollowSystemPaletteChange,
            )

            SettingsToggleRow(
                title = "AMOLED dark",
                description = "Use pure black backgrounds in dark theme",
                checked = amoledDark,
                enabled = true,
                onCheckedChange = onAmoledDarkChange,
            )

            SettingsToggleRow(
                title = "Keep navigation bar visible",
                description = "Always show the bottom navigation bar while scrolling",
                checked = stickyBottomBar,
                enabled = true,
                onCheckedChange = onStickyBottomBarChange,
            )

            SettingsSectionHeader("Developer")

            SettingsToggleRow(
                title = "Record raw Bluetooth stream",
                description = "Write every TX/RX GATT frame with timestamps to " +
                    "files/raw_stream/*.log in the app data folder",
                checked = recordRawStream,
                enabled = true,
                onCheckedChange = onRecordRawStreamChange,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThemeModeDropdown(
    selected: ThemeMode,
    onSelect: (ThemeMode) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
    ) {
        OutlinedTextField(
            value = selected.label,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text("Theme mode") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
        )

        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            ThemeMode.entries.forEach { mode ->
                DropdownMenuItem(
                    text = { Text(mode.label) },
                    onClick = {
                        onSelect(mode)
                        expanded = false
                    },
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                )
            }
        }
    }
}

@Composable
private fun ActionRow(
    title: String,
    description: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DataMetricsContent(metrics: DataMetrics?) {
    var tableDetailsExpanded by remember { mutableStateOf(false) }
    val populated = metrics?.populatedTableCounts.orEmpty()

    MetricRow(
        label = "Schema Version",
        value = metrics?.schemaVersion?.toString() ?: "Unavailable",
    )
    MetricRow(
        label = "Total Records",
        value = metrics?.totalRows?.toString() ?: "Unavailable",
    )
    MetricRow(
        label = "Populated Tables",
        value = metrics?.let { "${it.populatedTables} / ${it.tableCounts.size}" } ?: "Unavailable",
    )

    if (populated.isNotEmpty()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { tableDetailsExpanded = !tableDetailsExpanded }
                .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (tableDetailsExpanded) "Hide More Details" else "Show More Details",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = "${populated.size} tables",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (tableDetailsExpanded) {
            populated.forEach { (table, count) ->
                MetricRow(label = titleCaseLabel(table), value = count.toString())
            }
        }
    } else if (metrics != null) {
        Text(
            text = "No records stored yet",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
    }
}

private fun titleCaseLabel(raw: String): String =
    raw.split('_', ' ')
        .filter { it.isNotEmpty() }
        .joinToString(" ") { word -> word.replaceFirstChar { it.uppercase() } }

@Composable
private fun MetricRow(
    label: String,
    value: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Preview
@Composable
private fun SettingsScreenPreview() {
    OpenFitTheme(themeMode = ThemeMode.Light, amoledDark = false) {
        SettingsScreen(
            themeMode = ThemeMode.Auto,
            onThemeModeChange = {},
            amoledDark = false,
            onAmoledDarkChange = {},
            followSystemPalette = false,
            onFollowSystemPaletteChange = {},
            dynamicColorSupported = true,
            stickyBottomBar = true,
            onStickyBottomBarChange = {},
            recordRawStream = false,
            onRecordRawStreamChange = {},
            showBackButton = true,
            onBack = {},
        )
    }
}
