package com.dragolabs.able.core.designsystem.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.dragolabs.able.core.designsystem.R
import com.dragolabs.able.core.designsystem.theme.AbleSpacing

/**
 * App-wide search action (global options search). Provided by the app shell only where the
 * layout has no other search entry point (navigation rail, TV); when set, every top-level
 * scaffold shows a search button before Settings. With the floating navigation bar the search
 * button lives in the bar, so the shell provides null.
 */
val LocalAbleSearchAction = staticCompositionLocalOf<(() -> Unit)?> { null }

/**
 * Space taken at the bottom of the window by the app shell's floating navigation bar
 * (bar height, its margins, the system navigation-bar inset and an [AbleFloatingGap] above the
 * bar), or 0.dp when no bar overlays the content. Content scrolls underneath the translucent
 * bar, so scrolling screens must add this to their bottom padding to keep the last item
 * reachable. [AbleTopLevelScaffold] and [AbleDetailScaffold] already include it in the padding
 * they pass to their content (and [screenContentPadding] therefore too), and lift FABs and
 * snackbars above the bar. Anything else that floats at the bottom (a custom snackbar host, a
 * bottom sheet peek, a map control) must sit at [ableFloatingBottomPadding] or higher.
 */
val LocalAbleBottomBarPadding = compositionLocalOf { 0.dp }

/**
 * Minimum gap between a floating element (FAB, snackbar, sheet peek) and the floating
 * navigation bar, or the bottom edge of the content area when there is no bar. Owner rule
 * (0.10): a floating element never touches the navigation bar.
 */
val AbleFloatingGap: Dp = AbleSpacing.lg

/**
 * Bottom offset for floating elements: above the floating navigation bar with [AbleFloatingGap]
 * of space ([LocalAbleBottomBarPadding] already includes that gap), or [AbleFloatingGap] from
 * the bottom of the content area when no bar overlays it.
 */
@Composable
fun ableFloatingBottomPadding(): Dp {
    val bar = LocalAbleBottomBarPadding.current
    return if (bar > 0.dp) bar else AbleFloatingGap
}

/**
 * Snackbar host and FAB of the Able scaffolds, placed by Able instead of the Material
 * `Scaffold` (whose FAB slot sat on the floating bar): the FAB is end-aligned
 * [AbleFloatingGap] from the edge, the snackbar is above it, and both are lifted by
 * [ableFloatingBottomPadding] so they never touch the navigation bar.
 */
@Composable
private fun AbleFloatingLayer(
    snackbarHostState: SnackbarHostState?,
    floatingActionButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = ableFloatingBottomPadding()),
        horizontalAlignment = Alignment.End,
    ) {
        // Snackbar(data) adds 12 dp of its own padding around the surface, which also separates
        // it from the FAB below it.
        snackbarHostState?.let { SnackbarHost(it, Modifier.fillMaxWidth()) }
        Box(Modifier.padding(end = AbleFloatingGap)) { floatingActionButton() }
    }
}

/**
 * Scaffold for a primary destination (Home, Battery, Apps, Tools). Uses the expressive large
 * flexible top app bar that collapses on scroll and exposes Settings from the top bar
 * (SHELL-001). Window insets for navigation bars are handled by the app shell.
 */
@Composable
fun AbleTopLevelScaffold(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onOpenSettings: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    snackbarHostState: SnackbarHostState? = null,
    floatingActionButton: @Composable () -> Unit = {},
    /**
     * Replaces the title text in both the expanded header and the collapsed bar (e.g. the brand
     * lockup on Home). Sized from `LocalTextStyle`, which the bar sets per state. Exposed to
     * accessibility as a heading named [title].
     */
    titleContent: (@Composable () -> Unit)? = null,
    /**
     * Medium instead of large expanded header, for list screens whose first result must be
     * visible in the top third of the screen (Apps list, 0.12). The title still collapses into
     * the small bar on scroll.
     */
    compactHeader: Boolean = false,
    content: @Composable (PaddingValues) -> Unit,
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val titleSlot: @Composable () -> Unit = {
        if (titleContent == null) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
        } else {
            Box(
                modifier = Modifier.clearAndSetSemantics {
                    heading()
                    contentDescription = title
                },
                contentAlignment = Alignment.CenterStart,
            ) { titleContent() }
        }
    }
    val subtitleSlot: (@Composable () -> Unit)? = subtitle?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
    val actionsSlot: @Composable RowScope.() -> Unit = {
        actions()
        LocalAbleSearchAction.current?.let { openSearch ->
            AbleIconButton(onClick = openSearch) {
                Icon(Icons.Rounded.Search, contentDescription = stringResource(R.string.ds_search))
            }
        }
        if (onOpenSettings != null) {
            AbleIconButton(onClick = onOpenSettings) {
                Icon(Icons.Rounded.Settings, contentDescription = stringResource(R.string.ds_open_settings))
            }
        }
    }
    Box(modifier) {
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets(bottom = LocalAbleBottomBarPadding.current),
        topBar = {
            if (compactHeader) {
                MediumFlexibleTopAppBar(
                    title = titleSlot,
                    subtitle = subtitleSlot,
                    actions = actionsSlot,
                    scrollBehavior = scrollBehavior,
                    titleHorizontalAlignment = Alignment.Start,
                    colors = ableTopAppBarColors(),
                )
            } else {
                LargeFlexibleTopAppBar(
                    title = titleSlot,
                    subtitle = subtitleSlot,
                    actions = actionsSlot,
                    scrollBehavior = scrollBehavior,
                    titleHorizontalAlignment = Alignment.Start,
                    colors = ableTopAppBarColors(),
                )
            }
        },
        content = content,
    )
    AbleFloatingLayer(snackbarHostState, floatingActionButton, Modifier.align(Alignment.BottomCenter))
    }
}

/** Opaque colors so scrolled content never shows through the collapsed title (NFR-ACC-002). */
@Composable
private fun ableTopAppBarColors() = TopAppBarDefaults.topAppBarColors(
    containerColor = MaterialTheme.colorScheme.surface,
    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
)

/**
 * Scaffold for a drill-down screen with a back affordance (adaptive-ui back behavior).
 *
 * [sharedKey], when set, makes the whole screen the container end of an app-open transform
 * from the card that opened it (see [ableSharedBounds]); it is a no-op outside the NavHost.
 */
@Composable
fun AbleDetailScaffold(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    snackbarHostState: SnackbarHostState? = null,
    floatingActionButton: @Composable () -> Unit = {},
    sharedKey: String? = null,
    content: @Composable (PaddingValues) -> Unit,
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Box(modifier.ableSharedBounds(sharedKey, isContainer = true)) {
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets(bottom = LocalAbleBottomBarPadding.current),
        topBar = {
            MediumFlexibleTopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                subtitle = subtitle?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
                navigationIcon = {
                    if (onBack != null) {
                        AbleIconButton(onClick = onBack, haptic = AbleHaptic.Navigate) {
                            Icon(
                                Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.ds_navigate_back),
                            )
                        }
                    }
                },
                actions = actions,
                scrollBehavior = scrollBehavior,
                titleHorizontalAlignment = Alignment.Start,
                colors = ableTopAppBarColors(),
            )
        },
        content = content,
    )
    AbleFloatingLayer(snackbarHostState, floatingActionButton, Modifier.align(Alignment.BottomCenter))
    }
}

/**
 * Centers content and caps its width on wide windows so phone-sized controls are not stretched
 * across tablets and TVs (adaptive-ui: "avoid simply enlarging phone controls").
 */
@Composable
fun ReadableWidth(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.widthIn(max = AbleSpacing.maxContentWidth).fillMaxWidth()) { content() }
    }
}

/**
 * Default padding for scrolling screen content, combined with the scaffold padding.
 *
 * The scaffold's padding values change while the flexible top app bar expands/collapses, so the
 * returned object delegates on every read instead of caching a snapshot (a cached value made
 * content slide under the header).
 */
@Composable
fun screenContentPadding(scaffoldPadding: PaddingValues): PaddingValues =
    remember(scaffoldPadding) { ScreenContentPadding(scaffoldPadding) }

private class ScreenContentPadding(private val scaffold: PaddingValues) : PaddingValues {
    override fun calculateTopPadding(): Dp = scaffold.calculateTopPadding() + AbleSpacing.sm
    override fun calculateBottomPadding(): Dp = scaffold.calculateBottomPadding() + AbleSpacing.xxl
    override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp = AbleSpacing.screenGutter
    override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp = AbleSpacing.screenGutter
}

/** Section title used between groups of cards or list rows. */
@Composable
fun SectionHeader(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.semantics { heading() },
    )
}
