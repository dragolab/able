package com.dragolabs.able.feature.battery.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.dragolabs.able.core.designsystem.component.AbleDetailScaffold
import com.dragolabs.able.core.designsystem.component.EmptyState
import com.dragolabs.able.core.designsystem.component.ReadableWidth
import com.dragolabs.able.core.designsystem.component.screenContentPadding
import com.dragolabs.able.core.designsystem.theme.AbleSpacing
import com.dragolabs.able.feature.battery.BatteryEvent
import com.dragolabs.able.feature.battery.MonitorUiState
import com.dragolabs.able.feature.battery.R

/**
 * Full session history (MON-009, BAT-CHG-001, BAT-NOTE-001): every saved session with the
 * All / On battery / Charging filter and the session detail. The Monitor tab shows only the latest
 * few. Back is handled by the caller.
 */
@Composable
internal fun SessionHistoryScreen(
    state: MonitorUiState,
    onEvent: (BatteryEvent) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState? = null,
) {
    var detailSessionId by rememberSaveable { mutableStateOf<Long?>(null) }
    val listState = rememberLazyListState()

    AbleDetailScaffold(
        title = stringResource(R.string.battery_history_screen_title),
        subtitle = stringResource(R.string.battery_sessions_count, state.totalSessions),
        onBack = onBack,
        modifier = modifier,
        snackbarHostState = snackbarHostState,
    ) { padding ->
        ReadableWidth {
            LazyColumn(
                state = listState,
                contentPadding = screenContentPadding(padding),
                verticalArrangement = Arrangement.spacedBy(AbleSpacing.sm),
            ) {
                item(key = "filters") {
                    SessionFilterChips(state.filter, onEvent)
                }
                if (state.sessions.isEmpty()) {
                    item(key = "empty") {
                        EmptyState(
                            title = stringResource(R.string.battery_history_empty_title),
                            message = stringResource(
                                if (state.totalSessions == 0) R.string.battery_history_empty_body else R.string.battery_history_filter_empty,
                            ),
                            icon = Icons.Rounded.History,
                        )
                    }
                } else {
                    items(state.sessions, key = { it.session.id }) { item ->
                        Column(Modifier.animateItem()) {
                            SessionRow(item, onClick = { detailSessionId = item.session.id })
                        }
                    }
                }
            }
        }
    }

    SessionDetailHost(
        sessions = state.allSessions,
        detailSessionId = detailSessionId,
        settings = state.settings,
        onDetailChange = { detailSessionId = it },
        onEvent = onEvent,
    )
    MonitorDialogs(state, onEvent)
}
