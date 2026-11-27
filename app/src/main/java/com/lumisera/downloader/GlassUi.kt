package com.lumisera.downloader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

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
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.64f),
                Color(0xFFE0F2FE).copy(alpha = 0.25f),
                Color.White.copy(alpha = 0.42f)
            )
        )
    )
    .border(
        BorderStroke(
            1.2.dp,
            Brush.verticalGradient(
                listOf(Color.White.copy(alpha = 0.85f), Color.White.copy(alpha = 0.30f))
            )
        ),
        shape
    )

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
