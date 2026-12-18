package com.dragolabs.able.core.designsystem.component

import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.dragolabs.able.core.designsystem.theme.LocalAbleReducedMotion

/**
 * Determinate linear progress. Expressive wavy track normally; a flat track with reduced motion
 * ([LocalAbleReducedMotion]), because the wave itself keeps moving. Use this instead of calling
 * `LinearWavyProgressIndicator` directly.
 */
@Composable
fun AbleLinearProgress(progress: () -> Float, modifier: Modifier = Modifier) {
    if (LocalAbleReducedMotion.current) {
        LinearProgressIndicator(progress = progress, modifier = modifier)
    } else {
        LinearWavyProgressIndicator(progress = progress, modifier = modifier)
    }
}

/** Indeterminate linear progress; flat with reduced motion (see [AbleLinearProgress]). */
@Composable
fun AbleLinearProgress(modifier: Modifier = Modifier) {
    if (LocalAbleReducedMotion.current) {
        LinearProgressIndicator(modifier = modifier)
    } else {
        LinearWavyProgressIndicator(modifier = modifier)
    }
}
