package com.openfit3.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import com.openfit3.health.HealthRepository
import com.openfit3.health.SleepDetail
import com.openfit3.health.SleepEpisodeDetail
import com.openfit3.health.SleepStageDetail
import com.openfit3.health.currentEpochMillis
import com.openfit3.health.currentZoneOffsetMillis
import com.openfit3.ui.format.formatDuration
import com.openfit3.ui.format.formatLocalTimeOfDay
import com.openfit3.ui.format.formatRelativeDayLabel
import com.openfit3.ui.format.formatSleepStageName
import com.openfit3.protocol.codec.SleepCodec
import com.openfit3.ui.theme.OpenFitTheme
import com.openfit3.ui.theme.ThemeMode

private val StageColors = mapOf(
    SleepCodec.AWAKE to Color(0xFFFFB74D),
    SleepCodec.REM to Color(0xFF9575CD),
    SleepCodec.LIGHT to Color(0xFF4FC3F7),
    SleepCodec.DEEP to Color(0xFF3949AB),
)

@Composable
fun SleepScreen(
    refreshing: Boolean,
    showBackButton: Boolean,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
) {
    val detail by produceState(initialValue = SleepDetail()) {
        suspend fun reload() {
            value = try {
                HealthRepository.loadSleepDetail()
            } catch (_: Throwable) {
                SleepDetail()
            }
        }
        reload()
        HealthRepository.updates.collect { reload() }
    }
    SleepScreenContent(
        detail = detail,
        refreshing = refreshing,
        showBackButton = showBackButton,
        onRefresh = onRefresh,
        onBack = onBack,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SleepScreenContent(
    detail: SleepDetail,
    refreshing: Boolean,
    showBackButton: Boolean,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                expandedHeight = 56.dp,
                title = { Text("Sleep", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    if (showBackButton) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onRefresh, enabled = !refreshing) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh")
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (refreshing) {
                Text(
                    text = "Syncing sleep data from watch…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            if (!detail.hasData) {
                EmptyState()
                return@Column
            }

            detail.lastScore?.let { Text("Last sleep score: $it", style = MaterialTheme.typography.bodyMedium) }

            detail.episodes.forEach { episode ->
                EpisodeCard(episode)
            }
        }
    }
}

@Composable
private fun EmptyState() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "No sleep data yet",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "Tap refresh to ask your Fit3 for sleep data, or sync it from the Health tab.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun EpisodeCard(episode: SleepEpisodeDetail) {
    val now = currentEpochMillis()
    val offset = currentZoneOffsetMillis(now)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = formatRelativeDayLabel(episode.end, now, offset),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = formatDuration(episode.durationMinutes),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        Text(
            text = "${formatLocalTimeOfDay(episode.start, offset)} → ${formatLocalTimeOfDay(episode.end, offset)}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        val badges = buildList {
            episode.score?.let { add("Score $it") }
            episode.efficiency?.let { add("Efficiency ${it.roundToInt()}%") }
        }
        if (badges.isNotEmpty()) {
            Text(
                text = badges.joinToString("  ·  "),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (episode.hasStages) {
            StageBreakdown(episode.stages)
        } else {
            Text(
                text = "No sleep-stage breakdown for this night.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun StageBreakdown(stages: List<SleepStageDetail>) {
    val positiveStages = stages.filter { it.minutes > 0 }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Stacked proportion bar.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(RoundedCornerShape(5.dp)),
        ) {
            positiveStages.forEach { stage ->
                val color = StageColors[stage.kind] ?: Color.Gray
                Box(
                    modifier = Modifier
                        .weight(stage.minutes.toFloat())
                        .fillMaxHeight()
                        .background(color),
                )
            }
        }

        positiveStages.forEach { stage ->
            val color = StageColors[stage.kind] ?: Color.Gray
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .width(10.dp)
                            .height(10.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(color),
                    )
                    Column {
                        Text(
                            text = formatSleepStageName(stage.kind),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (stage.end > stage.start) {
                            val offset = currentZoneOffsetMillis(currentEpochMillis())
                            Text(
                                text = "${formatLocalTimeOfDay(stage.start, offset)} → " +
                                    formatLocalTimeOfDay(stage.end, offset),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Text(
                    text = formatDuration(stage.minutes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Preview
@Composable
private fun SleepScreenPreview() {
    OpenFitTheme(themeMode = ThemeMode.Light, amoledDark = false) {
        SleepScreenContent(
            detail = SleepDetail(
                episodes = listOf(
                    SleepEpisodeDetail(
                        id = "test",
                        start = 1798570970000L,
                        end = 1798593802000L,
                        score = 84,
                        efficiency = 78.0,
                        stages = listOf(
                            SleepStageDetail(SleepCodec.AWAKE, 30),
                            SleepStageDetail(SleepCodec.REM, 90),
                            SleepStageDetail(SleepCodec.LIGHT, 200),
                            SleepStageDetail(SleepCodec.DEEP, 60),
                        ),
                    ),
                ),
                lastScore = 84,
                hasData = true,
            ),
            refreshing = false,
            showBackButton = true,
            onRefresh = {},
            onBack = {},
        )
    }
}
