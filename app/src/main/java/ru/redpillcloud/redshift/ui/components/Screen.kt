package ru.redpillcloud.redshift.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import ru.redpillcloud.redshift.ui.theme.RedSpace
import ru.redpillcloud.redshift.ui.theme.RedType
import ru.redpillcloud.redshift.ui.theme.VpnColors

/**
 * Vertical screen container (REDESIGN.md §7.2): inset-aware, 24dp / 20dp content padding.
 *
 * Background is owned by [SceneBackdrop]:
 * * [imageBackground] = true → `R.drawable.world` (Crop) + dark overlay (Home).
 * * otherwise → vertical gradient sampled from the same photo, so other tabs / onboarding
 *   share the palette without painting the picture.
 */
@Composable
fun Screen(
    modifier: Modifier = Modifier,
    scrollable: Boolean = true,
    imageBackground: Boolean = false,
    statusBarPadding: Boolean = true,
    navigationBarPadding: Boolean = false,
    horizontalPadding: Dp = RedSpace.Xl,
    verticalPadding: Dp = RedSpace.L,
    content: @Composable ColumnScope.() -> Unit
) {
    SceneBackdrop(
        imageBackground = imageBackground,
        modifier = modifier.fillMaxSize()
    ) {
        val insets = Modifier
            .then(if (statusBarPadding) Modifier.statusBarsPadding() else Modifier)
            .then(if (navigationBarPadding) Modifier.navigationBarsPadding() else Modifier)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(insets)
                .then(if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .padding(horizontal = horizontalPadding, vertical = verticalPadding),
            content = content
        )
    }
}

/** Screen title row (REDESIGN.md §7.3): [RedType.Display] title with optional trailing actions. */
@Composable
fun ScreenHeader(
    title: String,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text("REDSHIFT", color = VpnColors.Accent, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp)
            Spacer(Modifier.height(4.dp))
            Text(text = title, style = RedType.Display, color = VpnColors.TextPrimary)
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(RedSpace.Xs),
            verticalAlignment = Alignment.CenterVertically,
            content = actions
        )
    }
}
