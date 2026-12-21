package com.quackify.compose.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import com.quackify.compose.components.animatedNavigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quackify.backend.player.AutomixBenchmarkResult
import com.quackify.compose.R
import com.quackify.compose.theme.EncoreColors
import com.quackify.compose.theme.EncoreTheme
import com.quackify.compose.theme.ThemeOptions
import java.util.Locale

/**
 * The armed analysis benchmark's answer as a sheet, in the pipeline sheet's
 * own dress: the fixture's decode, the native core's nine stage timings with
 * its musical figures, and the old Kotlin analyzer's total for the same
 * window — the same numbers the player log already carries, readable
 * without leaving the app.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutomixBenchmarkSheet(
    result: AutomixBenchmarkResult,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    EncoreModalBottomSheet(
        onDismissRequest = onDismiss,
        properties = DarkSystemBarsSheet,
        sheetState = sheetState,
        containerColor = if (ThemeOptions.pureBlack) EncoreColors.PureBlack else Color(0xFF242424),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 10.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = 0.3f))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .animatedNavigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Text(
                text = stringResource(R.string.automix_benchmark_title),
                style = EncoreTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp
                ),
                modifier = Modifier.padding(bottom = 12.dp)
            )

            val decodeMs = result.decodeMs
            if (decodeMs == null) {
                Text(
                    text = stringResource(R.string.automix_benchmark_failed),
                    style = EncoreTheme.typography.bodyMedium.copy(color = EncoreColors.TextSecondary),
                    modifier = Modifier.padding(bottom = 12.dp)
                )
            } else {
                BenchmarkRow(
                    label = stringResource(R.string.automix_benchmark_decode),
                    value = "${decodeMs} ms"
                )

                BenchmarkSectionHeader(
                    title = stringResource(R.string.automix_benchmark_native)
                )
                val native = result.native
                if (native == null) {
                    Text(
                        text = stringResource(R.string.automix_benchmark_declined),
                        style = EncoreTheme.typography.bodyMedium.copy(color = EncoreColors.TextSecondary),
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                } else {
                    val stages = native.stageMs
                    BenchmarkRow(
                        label = stringResource(R.string.automix_benchmark_native_total),
                        value = msLabel(stages[0])
                    )
                    BenchmarkRow(
                        label = stringResource(R.string.automix_benchmark_envelope),
                        value = msLabel(stages[1])
                    )
                    BenchmarkRow(
                        label = stringResource(R.string.automix_benchmark_tempo),
                        value = msLabel(stages[2])
                    )
                    BenchmarkRow(
                        label = stringResource(R.string.automix_benchmark_dp_refine),
                        value = msLabel(stages[3])
                    )
                    BenchmarkRow(
                        label = stringResource(R.string.automix_benchmark_downbeat_energy),
                        value = msLabel(stages[4])
                    )
                    BenchmarkRow(
                        label = stringResource(R.string.automix_benchmark_tonal),
                        value = msLabel(stages[5])
                    )
                    BenchmarkRow(
                        label = stringResource(R.string.automix_benchmark_sections),
                        value = msLabel(stages[6])
                    )
                    BenchmarkRow(
                        label = stringResource(R.string.automix_benchmark_vocal),
                        value = msLabel(stages[7])
                    )
                    BenchmarkRow(
                        label = stringResource(R.string.automix_benchmark_loudness),
                        value = msLabel(stages[8])
                    )
                    BenchmarkRow(
                        label = stringResource(R.string.automix_benchmark_bpm),
                        value = String.format(Locale.ROOT, "%.1f", native.bpm)
                    )
                    BenchmarkRow(
                        label = stringResource(R.string.automix_benchmark_beats),
                        value = native.beats.toString()
                    )
                    BenchmarkRow(
                        label = stringResource(R.string.automix_benchmark_key),
                        value = native.keyIndex.toString()
                    )
                    BenchmarkRow(
                        label = stringResource(R.string.automix_benchmark_lufs),
                        value = String.format(Locale.ROOT, "%.1f", native.lufs)
                    )
                }

                BenchmarkSectionHeader(
                    title = stringResource(R.string.automix_benchmark_kotlin)
                )
                BenchmarkRow(
                    label = stringResource(R.string.automix_benchmark_native_total),
                    value = "${result.kotlinMs ?: 0L} ms"
                )
                BenchmarkRow(
                    label = stringResource(R.string.automix_benchmark_beats),
                    value = result.kotlinBeats.toString()
                )
                BenchmarkRow(
                    label = stringResource(R.string.automix_benchmark_confidence),
                    value = String.format(Locale.ROOT, "%.2f", result.kotlinConfidence)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

private fun msLabel(ms: Double): String =
    "${"%.0f".format(Locale.ROOT, ms)} ms"

@Composable
private fun BenchmarkSectionHeader(title: String) {
    Text(
        text = title,
        style = EncoreTheme.typography.bodyMediumBold.copy(color = EncoreColors.TextSecondary),
        modifier = Modifier.padding(top = 16.dp, bottom = 2.dp)
    )
}

@Composable
private fun BenchmarkRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = EncoreTheme.typography.bodyMedium.copy(color = EncoreColors.TextSecondary),
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = value,
            style = EncoreTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.Medium,
                color = EncoreColors.TextPrimary
            ),
            textAlign = TextAlign.End
        )
    }
}
