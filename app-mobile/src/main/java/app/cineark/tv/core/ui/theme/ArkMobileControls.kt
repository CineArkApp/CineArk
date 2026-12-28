package app.cineark.tv.core.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private val MobileButtonShape = RoundedCornerShape(10.dp)
private val MobileActionPillShape = RoundedCornerShape(8.dp)
private val MobileCardShape = RoundedCornerShape(12.dp)

@Composable
fun ArkPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    secondary: Boolean = false,
) {
    val bg = when {
        !enabled -> CineArkSurfaceDisabled
        secondary -> CineArkControlIdle
        else -> CineArkPrimary
    }
    val fg = when {
        !enabled -> CineArkTextDim
        secondary -> ArkTextPrimary
        else -> CineArkTextOnFocus
    }
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = MobileButtonShape,
        border = if (secondary) BorderStroke(1.dp, CineArkBorderSubtle) else null,
        colors = ButtonDefaults.buttonColors(
            containerColor = bg,
            contentColor = fg,
            disabledContainerColor = CineArkSurfaceDisabled,
            disabledContentColor = CineArkTextDim,
        ),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        modifier = modifier,
    ) {
        Text(text, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun ArkActionPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
) {
    val bg = if (selected) CineArkPrimary else CineArkControlIdle
    val fg = if (selected) CineArkTextOnFocus else ArkTextPrimary
    val borderColor = if (selected) CineArkPrimary else CineArkBorderSubtle
    Box(
        modifier = modifier
            .clip(MobileActionPillShape)
            .background(bg)
            .border(1.dp, borderColor, MobileActionPillShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (selected) "✓ $text" else text,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = fg,
        )
    }
}

@Composable
fun ArkInteractiveCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        onClick = onClick,
        shape = MobileCardShape,
        colors = CardDefaults.cardColors(
            containerColor = CineArkSurface,
            contentColor = ArkTextPrimary,
        ),
        border = BorderStroke(1.dp, CineArkBorderSubtle),
        modifier = modifier,
        content = content,
    )
}
