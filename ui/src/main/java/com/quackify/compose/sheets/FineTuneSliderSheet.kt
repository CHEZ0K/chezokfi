package com.quackify.compose.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.quackify.compose.R
import com.quackify.compose.components.EncoreIconButton
import com.quackify.compose.theme.EncoreColors
import com.quackify.compose.theme.EncoreSpacers
import com.quackify.compose.theme.EncoreTheme
import androidx.compose.ui.res.stringResource
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FineTuneSliderSheet(
    title: String,
    subtitle: String,
    value: Int,
    minValue: Int,
    maxValue: Int,
    step: Int,
    formatValue: (Int) -> String,
    onValueChange: (Int) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    EncoreModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = EncoreColors.Card,
        contentColor = EncoreColors.TextPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animatedNavigationBarsPadding()
                .padding(bottom = 20.dp)
        ) {
            Text(
                text = title,
                style = EncoreTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = EncoreTheme.typography.bodyMedium.copy(color = EncoreColors.TextSecondary),
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
            FineTuneSliderBody(
                value = value,
                minValue = minValue,
                maxValue = maxValue,
                step = step,
                formatValue = formatValue,
                onValueChange = onValueChange,
                onReset = onReset,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FineTuneSliderPage(
    title: String,
    subtitle: String,
    value: Int,
    minValue: Int,
    maxValue: Int,
    step: Int,
    formatValue: (Int) -> String,
    onValueChange: (Int) -> Unit,
    onReset: () -> Unit,
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .animatedNavigationBarsPadding()
            .padding(vertical = EncoreSpacers.Tighter2)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = EncoreSpacers.Base),
            verticalAlignment = Alignment.CenterVertically
        ) {
            EncoreIconButton(
                iconRes = R.drawable.encore_icon_arrow_left_24,
                contentDescription = stringResource(R.string.back),
                onClick = onBack,
                tint = EncoreColors.TextPrimary,
                size = 36.dp,
                iconSize = 20.dp
            )
            Spacer(modifier = Modifier.width(EncoreSpacers.Tighter2))
            Text(
                text = title,
                style = EncoreTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            )
        }
        Spacer(modifier = Modifier.height(EncoreSpacers.Looser2))
        if (subtitle.isNotBlank()) {
            Text(
                text = subtitle,
                style = EncoreTheme.typography.bodyMedium.copy(color = EncoreColors.TextSecondary),
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
        FineTuneSliderBody(
            value = value,
            minValue = minValue,
            maxValue = maxValue,
            step = step,
            formatValue = formatValue,
            onValueChange = onValueChange,
            onReset = onReset,
        )
        Spacer(modifier = Modifier.height(20.dp))
    }
}

@Composable
private fun FineTuneSliderBody(
    value: Int,
    minValue: Int,
    maxValue: Int,
    step: Int,
    formatValue: (Int) -> String,
    onValueChange: (Int) -> Unit,
    onReset: () -> Unit,
) {
    var localValue by remember { mutableStateOf(value.coerceIn(minValue, maxValue)) }
    val commit: (Int) -> Unit = { next ->
        val clamped = next.coerceIn(minValue, maxValue)
        localValue = clamped
        onValueChange(clamped)
    }
    LaunchedEffect(value) {
        localValue = value.coerceIn(minValue, maxValue)
    }
    Text(
        text = formatValue(localValue),
        style = EncoreTheme.typography.titleLarge.copy(
            fontWeight = FontWeight.Bold,
            color = EncoreColors.TextPrimary
        ),
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
    )
    val sliderState = rememberSliderState(
        value = localValue.toFloat(),
        steps = ((maxValue - minValue) / step - 1).coerceAtLeast(0),
        trackRange = minValue.toFloat()..maxValue.toFloat()
    )
    LaunchedEffect(localValue) {
        sliderState.value = localValue.toFloat()
    }
    Slider(
        state = sliderState,
        onValueChange = { raw ->
            val stepped = (minValue + ((raw - minValue) / step).roundToInt() * step)
            commit(stepped)
        },
        colors = SliderDefaults.colors(
            thumbColor = EncoreColors.Green,
            activeTrackColor = EncoreColors.Green,
            inactiveTrackColor = EncoreColors.Card
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        listOf(
            -step to stringResource(R.string.fine_tune_decrease),
            step to stringResource(R.string.fine_tune_increase),
        ).forEach { (delta, label) ->
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF242424))
                    .clickable { commit(localValue + delta) }
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = EncoreTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        color = EncoreColors.TextPrimary
                    )
                )
            }
        }
    }
    Text(
        text = stringResource(R.string.fine_tune_reset),
        style = EncoreTheme.typography.bodyMedium.copy(color = EncoreColors.TextSecondary),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable {
                onReset()
            }
            .padding(vertical = 12.dp),
        textAlign = TextAlign.Center
    )
}
