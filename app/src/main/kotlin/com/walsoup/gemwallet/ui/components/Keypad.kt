package com.walsoup.gemwallet.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlin.math.roundToInt
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.walsoup.gemwallet.R

/** Digits, with whatever the caller wants in the two bottom corners. Keys square off as you press them. */
@Composable
fun Keypad(
    onDigit: (Char) -> Unit,
    modifier: Modifier = Modifier,
    keyHeight: Dp = 60.dp,
    enabled: Boolean = true,
    left: @Composable RowScope.() -> Unit = { Spacer(Modifier.weight(1f)) },
    right: @Composable RowScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (row in listOf("123", "456", "789")) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (c in row) DigitKey(c, onDigit, keyHeight, enabled)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            left()
            DigitKey('0', onDigit, keyHeight, enabled)
            right()
        }
    }
}

@Composable
private fun RowScope.DigitKey(c: Char, onDigit: (Char) -> Unit, height: Dp, enabled: Boolean) =
    Key({ onDigit(c) }, height, enabled = enabled) { Text(c.toString(), style = MaterialTheme.typography.headlineMedium) }

@Composable
fun RowScope.Key(
    onClick: () -> Unit, height: Dp, modifier: Modifier = Modifier, enabled: Boolean = true, quiet: Boolean = false,
    onLongClick: (() -> Unit)? = null, longClickLabel: String? = null, content: @Composable () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val haptics = LocalHapticFeedback.current
    val round = animateFloatAsState(if (pressed) .28f else .5f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "corner")
    val c = MaterialTheme.colorScheme
    Box(
        modifier.weight(1f).height(height)
            // Read in the layer block, so a press redraws the key without recomposing it.
            .graphicsLayer {
                shape = RoundedCornerShape((round.value * 100).roundToInt().coerceIn(0, 50))
                clip = true
            }
            .background(if (quiet) c.surfaceContainerLow else c.surfaceContainerHighest)
            .combinedClickable(
                interactionSource = source, indication = ripple(), enabled = enabled, role = Role.Button,
                onLongClick = onLongClick, onLongClickLabel = longClickLabel,
                onClick = { haptics.performHapticFeedback(HapticFeedbackType.KeyboardTap); onClick() },
            ),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides if (enabled) c.onSurface else c.onSurface.copy(alpha = .38f)
        ) { content() }
    }
}

@Composable
fun RowScope.BackspaceKey(onDelete: () -> Unit, onClear: () -> Unit, height: Dp, enabled: Boolean = true) =
    Key(onDelete, height, enabled = enabled, quiet = true, onLongClick = onClear, longClickLabel = "Clear") {
        Sym(R.drawable.ic_backspace, "Delete last digit")
    }
