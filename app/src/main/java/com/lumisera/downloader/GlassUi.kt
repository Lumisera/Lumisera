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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

fun Modifier.glassPanel(
    shape: RoundedCornerShape = RoundedCornerShape(20.dp),
    alpha: Float = 0.72f
): Modifier = this
    .clip(shape)
    .background(Color(0xFF141722).copy(alpha = alpha))
    .border(
        BorderStroke(
            1.dp,
            Brush.verticalGradient(
                listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.05f))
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
            focusedTextColor = Color.White,
            unfocusedTextColor = Color.White,
            focusedLabelColor = Color(0xFFA5B4FC),
            unfocusedLabelColor = Color.White.copy(alpha = 0.72f),
            focusedBorderColor = Color(0xFF8B9EFF),
            unfocusedBorderColor = Color.White.copy(alpha = 0.30f),
            focusedContainerColor = Color(0xFF141722).copy(alpha = 0.72f),
            unfocusedContainerColor = Color(0xFF141722).copy(alpha = 0.62f),
            cursorColor = Color(0xFFA5B4FC)
        )
    )
}
