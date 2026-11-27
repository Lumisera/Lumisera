package com.lumisera.downloader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

@Composable
fun Modifier.liquidPress(): Modifier {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.95f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 480f),
        label = "liquidPressScale"
    )
    return this
        .pointerInput(interactionSource) {
            awaitEachGesture {
                val down = awaitFirstDown(
                    requireUnconsumed = false,
                    pass = PointerEventPass.Initial
                )
                val press = PressInteraction.Press(down.position)
                interactionSource.tryEmit(press)
                val released = waitForUpOrCancellation(pass = PointerEventPass.Initial)
                interactionSource.tryEmit(
                    if (released == null) PressInteraction.Cancel(press)
                    else PressInteraction.Release(press)
                )
            }
        }
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
}

@Composable
fun Modifier.glassPanel(
    shape: RoundedCornerShape = RoundedCornerShape(24.dp)
): Modifier = this
    .shadow(
        elevation = 12.dp,
        shape = shape,
        ambientColor = InkPrimary.copy(alpha = 0.10f),
        spotColor = InkPrimary.copy(alpha = 0.10f)
    )
    .clip(shape)
    .background(
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.86f),
                Color(0xFFF1F5F9).copy(alpha = 0.82f)
            )
        )
    )
    .border(
        BorderStroke(1.2.dp, Color(0xFF94A3B8).copy(alpha = 0.45f)),
        shape
    )
    .liquidPress()

@Composable
fun GlassTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        label = { androidx.compose.material3.Text(label) },
        singleLine = true,
        shape = RoundedCornerShape(18.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = InkPrimary,
            unfocusedTextColor = InkPrimary,
            focusedLabelColor = Accent,
            unfocusedLabelColor = InkSecondary.copy(alpha = 0.78f),
            focusedBorderColor = Accent,
            unfocusedBorderColor = InkSecondary.copy(alpha = 0.28f),
            focusedContainerColor = Color.White.copy(alpha = 0.72f),
            unfocusedContainerColor = Color.White.copy(alpha = 0.56f),
            cursorColor = Accent
        )
    )
}
