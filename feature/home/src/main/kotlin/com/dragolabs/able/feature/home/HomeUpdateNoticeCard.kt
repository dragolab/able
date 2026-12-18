package com.dragolabs.able.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import com.dragolabs.able.core.designsystem.component.AbleButton
import com.dragolabs.able.core.designsystem.component.AbleCard
import com.dragolabs.able.core.designsystem.component.AbleCardStyle
import com.dragolabs.able.core.designsystem.component.AbleTextButton
import com.dragolabs.able.core.designsystem.theme.AbleSpacing

/**
 * UPD-003: "Able X is available" at the top of Home, with the first lines of the release notes.
 * "Update" opens Settings → Updates (nothing is downloaded from here); "Later" hides the card
 * until a newer version is found.
 */
@Composable
internal fun UpdateNoticeCard(
    notice: HomeUpdateNotice,
    onUpdate: () -> Unit,
    onLater: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AbleCard(
        modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite },
        title = stringResource(R.string.home_update_title, notice.version),
        icon = Icons.Rounded.SystemUpdate,
        iconShape = MaterialShapes.Cookie9Sided,
        style = AbleCardStyle.Tonal,
    ) {
        Text(
            text = notice.notesExcerpt?.takeIf { it.isNotBlank() }
                ?: stringResource(R.string.home_update_body_fallback),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AbleTextButton(onClick = onLater) { Text(stringResource(R.string.home_update_later)) }
            AbleButton(onClick = onUpdate) { Text(stringResource(R.string.home_update_action)) }
        }
    }
}
