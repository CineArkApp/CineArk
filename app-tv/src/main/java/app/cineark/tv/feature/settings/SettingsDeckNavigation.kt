package app.cineark.tv.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.cineark.tv.BuildConfig
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight

@Composable
internal fun SettingsDeckHeader(
    selected: SettingsCategory,
    subPage: SettingsSubPage?,
    activeAccountLabel: String?,
    activeServerLabel: String?,
) {
    val contextLabel = remember(activeAccountLabel, activeServerLabel) {
        listOfNotNull(
            activeAccountLabel?.trim()?.takeIf { it.isNotEmpty() },
            activeServerLabel?.trim()?.takeIf { it.isNotEmpty() },
        ).distinct().joinToString(" · ")
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(SettingsHeaderShape)
            .background(SettingsDeckPalette.HeaderGlassBg)
            .border(1.dp, SettingsDeckPalette.CardBorder, SettingsHeaderShape)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(SettingsIconBoxShape)
                    .background(selected.accent.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = null,
                    tint = selected.accent,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(
                text = "设置中心",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = SettingsDeckPalette.TextPrimary,
            )
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(14.dp)
                    .background(CineArkGlassBorder),
            )
            Text(
                text = if (subPage != null) "${selected.label}  ›  ${subPage.title}" else selected.label,
                style = MaterialTheme.typography.labelLarge,
                color = selected.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (contextLabel.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .clip(StatusBannerShape)
                        .background(CineArkGlassHighlight)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(SettingsDeckPalette.StatusGreen),
                    )
                    Text(
                        text = contextLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = SettingsDeckPalette.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .clip(StatusBannerShape)
                    .background(CineArkGlassHighlight)
                    .padding(horizontal = 7.dp, vertical = 3.dp),
            ) {
                Text(
                    text = "v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.labelSmall,
                    color = SettingsDeckPalette.TextSecondary,
                )
            }
            if (LocalArkUiProfile.current.isTv) {
                Text(
                    text = "←→ 调档 · 确定 · 返回左栏",
                    style = MaterialTheme.typography.labelSmall,
                    color = SettingsDeckPalette.TextMuted,
                )
            }
        }
    }
}
