package com.m57.hermescontrol.ui.common

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun rememberControlledSliderState(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
): SliderState {
    val state = remember(steps, valueRange) { SliderState(value, steps, valueRange) }
    // Match the old controlled overload: the caller owns the current value, not the slider.
    state.value = value
    return state
}
