package app.cineark.tv.feature.account

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.R
import app.cineark.tv.core.ui.theme.CineArkGoldLight

@Composable
internal fun AddAccountBrandRow() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Image(
            painter = painterResource(R.drawable.ic_cineark_mark),
            contentDescription = "CineArk",
            modifier = Modifier
                .size(22.dp)
                .clip(AddAccountLogoShape),
        )
        Text(
            text = "CINEARK",
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 12.sp,
                letterSpacing = 1.6.sp,
            ),
            fontWeight = FontWeight.ExtraBold,
            color = CineArkGoldLight,
            maxLines = 1,
        )
    }
}
