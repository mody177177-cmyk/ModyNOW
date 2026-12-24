package com.opencloudgaming.opennow

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.opencloudgaming.opennow.ui.controls.ControlSection
import com.opencloudgaming.opennow.ui.controls.ControlSliderRow
import com.opencloudgaming.opennow.ui.controls.ControlSwitchRow
import kotlin.math.roundToInt

/**
 * ModyNOW in-game quick settings, shown inside the stream settings panel so
 * frame generation, stretched display and the stats overlay
 * can be changed during a stream without leaving the game. Every control
 * writes the same preferences the settings screen uses and applies live:
 * the video surface re-reads them several times per second.
 *
 * Plain warm black/silver styling via the panel's existing control rows —
 * no gradients, no glow.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ModyNowChipRow(
    options: List<Pair<Int, String>>,
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { (value, label) ->
            FilterChip(
                selected = selected == value,
                onClick = { onSelect(value) },
                label = { Text(label) },
                // Big touch targets: these get tapped mid-game.
                modifier = Modifier.heightIn(min = 48.dp),
            )
        }
    }
}

@Composable
private fun ModyNowPanelLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
internal fun ModyNowStreamSection(onButtonTone: () -> Unit) {
    val context = LocalContext.current
    var fgFactor by remember { mutableIntStateOf(ModyNowPrefs.frameGenerationFactor(context)) }
    var stretchPreset by remember { mutableIntStateOf(ModyNowPrefs.stretchPreset(context)) }
    var stretchPercent by remember { mutableFloatStateOf(ModyNowPrefs.stretchCustomPercent(context)) }
    var statsOn by remember { mutableStateOf(ModyNowPrefs.showFrameGenStats(context)) }
    var fgEngine by remember { mutableIntStateOf(ModyNowPrefs.fgEngine(context)) }
    var perfMode by remember { mutableStateOf(ModyNowPrefs.performanceMode(context)) }
    var targetHz by remember { mutableIntStateOf(ModyNowPrefs.targetHz(context)) }

    ControlSection("ModyNOW") {
        if (ModyNowPrefs.live.hdrStreamActive) {
            Text(
                "HDR stream active: frame generation cannot run on the " +
                    "HDR path and stays off for this stream. It turns HDR off automatically " +
                    "from the next stream start.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ModyNowPanelLabel("Frame generation")
            ModyNowChipRow(
                options = listOf(1 to "Off", 2 to "2x", 3 to "3x"),
                selected = fgFactor,
            ) { value ->
                onButtonTone()
                fgFactor = value
                ModyNowPrefs.setFrameGenerationFactor(context, value)
            }
            ModyNowPanelLabel("FG engine")
            ModyNowChipRow(
                options = listOf(2 to "ZeroFG (Vulkan)", 0 to "ModyNOW"),
                selected = fgEngine,
            ) { value ->
                onButtonTone()
                fgEngine = value
                ModyNowPrefs.setFgEngine(context, value)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ModyNowPanelLabel("Display rate (Hz)")
            ModyNowChipRow(
                options = ModyNowPrefs.availableHz(context).map { it to it.toString() },
                selected = targetHz,
            ) { value ->
                onButtonTone()
                targetHz = value
                ModyNowPrefs.setTargetHz(context, value)
            }
        }
        ControlSwitchRow(
            label = "Performance mode",
            checked = perfMode,
            onCheckedChange = { value ->
                onButtonTone()
                perfMode = value
                ModyNowPrefs.setPerformanceMode(context, value)
            },
            value = if (perfMode) "Full quality, more heat" else "Balanced",
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ModyNowPanelLabel("Stretched display")
            ModyNowChipRow(
                options = listOf(
                    0 to "Native",
                    1 to "16:10",
                    2 to "4:3",
                    3 to "5:4",
                    4 to "Custom",
                ),
                selected = stretchPreset,
            ) { value ->
                onButtonTone()
                stretchPreset = value
                ModyNowPrefs.setStretchPreset(context, value)
            }
            Text(
                "Stretches the picture wider on this device, like stretched " +
                    "resolution on PC. The game resolution on the server stays the same.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (stretchPreset == 4) {
            ControlSliderRow(
                label = "Horizontal stretch",
                value = stretchPercent,
                min = 100f,
                max = 150f,
                step = 1f,
                unit = "%",
                onChange = { value ->
                    stretchPercent = value
                    ModyNowPrefs.setStretchCustomPercent(context, value)
                },
                onChangePreview = { value ->
                    stretchPercent = value
                    ModyNowPrefs.setStretchCustomPercent(context, value)
                },
            )
        }
        ControlSwitchRow(
            label = "Stats overlay",
            checked = statsOn,
            onCheckedChange = { value ->
                onButtonTone()
                statsOn = value
                ModyNowPrefs.setShowFrameGenStats(context, value)
            },
            value = if (statsOn) {
                "FG " + fgFactor + "x, stretch " +
                    (ModyNowPrefs.stretchFactor(context) * 100f).roundToInt() + "%"
            } else {
                "Hidden"
            },
        )
    }
}
