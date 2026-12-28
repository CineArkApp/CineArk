package app.cineark.tv.feature.search

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.theme.CineArkBorderSubtle
import app.cineark.tv.core.ui.theme.CineArkTextDim

@Composable
internal fun ArkSearchField(
    query: String,
    modifier: Modifier = Modifier,
    searching: Boolean = false,
    focusRequester: FocusRequester,
    onValueChange: (String) -> Unit,
    onSearch: () -> Unit,
    onClear: () -> Unit,
) {
    DirectArkSearchField(query, searching, focusRequester, onValueChange, onSearch, onClear, modifier)
}

/** 空态：正中大号暗灰放大镜 + 提示文字。 */
@Composable
internal fun SearchEmptyState(bottomPadding: Dp = 0.dp) {
    Box(Modifier.fillMaxSize().padding(bottom = bottomPadding), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Filled.Search, contentDescription = null, tint = CineArkBorderSubtle, modifier = Modifier.size(96.dp))
            Spacer(Modifier.height(18.dp))
            Text("搜索电影、剧集...", style = MaterialTheme.typography.titleMedium, color = CineArkTextDim)
        }
    }
}
