package com.dragolabs.able.core.designsystem.theme

import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.dragolabs.able.core.designsystem.R
import com.dragolabs.able.core.designsystem.component.LocalAbleHapticsEnabled
import com.dragolabs.able.core.designsystem.component.LocalAbleHapticsIntensity
import com.dragolabs.able.core.model.HapticsIntensity
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import com.dragolabs.able.core.model.ThemeMode

/**
 * Expressive shape scale: generous rounding for cards and containers, fully rounded
 * buttons come from the component defaults.
 */
internal val AbleShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

private val BaseTypography = Typography()

/**
 * Google Sans Flex (SIL OFL 1.1, bundled unmodified; license in assets/licenses). Pulse brand
 * (BRAND-001): every style uses ROND 0 for the calm, precise look; display and headline styles
 * use a slightly heavier weight (the wordmark itself is wght 650), titles 600, body 400 and
 * labels 500 for readability at small sizes.
 */
@OptIn(ExperimentalTextApi::class)
private fun flex(weight: Int, round: Float = 0f): FontFamily = FontFamily(
    Font(
        R.font.google_sans_flex,
        weight = FontWeight(weight),
        variationSettings = FontVariation.Settings(
            FontVariation.weight(weight),
            FontVariation.Setting("ROND", round),
        ),
    ),
)

private val DisplayFlex = flex(weight = 620)
private val HeadlineFlex = flex(weight = 630)
private val TitleFlex = flex(weight = 600)
private val BodyFlex = flex(weight = 400)
private val LabelFlex = flex(weight = 500)

/** Wordmark face: Google Sans Flex wght 650, ROND 0 (see [com.dragolabs.able.core.designsystem.component.AbleWordmark]). */
val AbleWordmarkFontFamily: FontFamily = flex(weight = 650)

/**
 * Material 3 type scale on Google Sans Flex; emphasized variants are derived by Material.
 * Large display/headline sizes get a slightly tighter tracking, as in the Pulse wordmark.
 */
internal val AbleMaterialTypography = Typography(
    displayLarge = BaseTypography.displayLarge.copy(fontFamily = DisplayFlex, letterSpacing = (-0.5).sp),
    displayMedium = BaseTypography.displayMedium.copy(fontFamily = DisplayFlex, letterSpacing = (-0.25).sp),
    displaySmall = BaseTypography.displaySmall.copy(fontFamily = DisplayFlex),
    headlineLarge = BaseTypography.headlineLarge.copy(fontFamily = HeadlineFlex, letterSpacing = (-0.25).sp),
    headlineMedium = BaseTypography.headlineMedium.copy(fontFamily = HeadlineFlex),
    headlineSmall = BaseTypography.headlineSmall.copy(fontFamily = HeadlineFlex),
    titleLarge = BaseTypography.titleLarge.copy(fontFamily = TitleFlex),
    titleMedium = BaseTypography.titleMedium.copy(fontFamily = TitleFlex),
    titleSmall = BaseTypography.titleSmall.copy(fontFamily = TitleFlex),
    bodyLarge = BaseTypography.bodyLarge.copy(fontFamily = BodyFlex),
    bodyMedium = BaseTypography.bodyMedium.copy(fontFamily = BodyFlex),
    bodySmall = BaseTypography.bodySmall.copy(fontFamily = BodyFlex),
    labelLarge = BaseTypography.labelLarge.copy(fontFamily = LabelFlex),
    labelMedium = BaseTypography.labelMedium.copy(fontFamily = LabelFlex),
    labelSmall = BaseTypography.labelSmall.copy(fontFamily = LabelFlex),
)

/**
 * Able theme (ADR-004): Material 3 Expressive with Android dynamic color, System/Light/Dark
 * selection and a coherent fallback palette when dynamic color is unavailable.
 */
@Composable
fun AbleTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    dynamicColor: Boolean = true,
    hapticsEnabled: Boolean = true,
    /** Haptic strength; defaults to NORMAL, or OFF when [hapticsEnabled] is false. */
    hapticsIntensity: HapticsIntensity = if (hapticsEnabled) HapticsIntensity.NORMAL else HapticsIntensity.OFF,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        darkTheme -> AbleDarkColorScheme
        else -> AbleLightColorScheme
    }
    val semantic = if (darkTheme) DarkSemanticColors else LightSemanticColors
    val chart = if (darkTheme) DarkChartColors else LightChartColors
    val reducedMotion = rememberSystemReducedMotion()

    CompositionLocalProvider(
        LocalAbleSemanticColors provides semantic,
        LocalAbleChartColors provides chart,
        LocalAbleReducedMotion provides reducedMotion,
        LocalAbleHapticsEnabled provides (hapticsEnabled && hapticsIntensity != HapticsIntensity.OFF),
        LocalAbleHapticsIntensity provides hapticsIntensity,
    ) {
        MaterialExpressiveTheme(
            colorScheme = colorScheme,
            // Reduced motion: every Material component (and every caller of motionScheme) snaps.
            motionScheme = if (reducedMotion) ReducedMotionScheme else MotionScheme.expressive(),
            shapes = AbleShapes,
            typography = AbleMaterialTypography,
            content = content,
        )
    }
}

/** Accessors for Able-specific theme values. */
object AbleThemeExtras {
    val semantic: AbleSemanticColors
        @Composable @ReadOnlyComposable get() = LocalAbleSemanticColors.current

    /** Categorical chart series colors (see [AbleChartColors]). */
    val chart: AbleChartColors
        @Composable @ReadOnlyComposable get() = LocalAbleChartColors.current

    /** True when the system asks for no animations (see [LocalAbleReducedMotion]). */
    val reducedMotion: Boolean
        @Composable @ReadOnlyComposable get() = LocalAbleReducedMotion.current
}

/**
 * True when the user turned animations off (Settings → Accessibility → Remove animations, or
 * Developer options → Animator duration scale 0). Read once by [AbleTheme] from
 * `Settings.Global.ANIMATOR_DURATION_SCALE` and updated only when that setting changes. With it,
 * motion must be instant: `snap()` specs, no container transform, no NavHost slides, flat (not
 * wavy) progress indicators. Never a reason to remove information.
 */
val LocalAbleReducedMotion = staticCompositionLocalOf { false }

@Composable
private fun rememberSystemReducedMotion(): Boolean {
    val context = LocalContext.current
    val resolver = context.contentResolver
    var reduced by remember(resolver) { mutableStateOf(readReducedMotion(resolver)) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                reduced = readReducedMotion(resolver)
            }
        }
        resolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
            false,
            observer,
        )
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return reduced
}

private fun readReducedMotion(resolver: android.content.ContentResolver): Boolean =
    runCatching { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
        .getOrDefault(false)

/** Motion scheme used with reduced motion: every spec snaps to its end value. */
private object ReducedMotionScheme : MotionScheme {
    override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> = snap()
}

/**
 * Able type roles on top of the Material type scale. Metric roles use tabular figures
 * (`tnum`) so live values (speed, percentages, levels) do not jitter while digits change.
 * Use them for every numeric value shown as a measurement: [MetricTile] values, hero readouts
 * and gauges. Do not use them for prose.
 */
object AbleTypography {
    /** Large hero readout (gauge center, primary measurement). */
    val metricHero: TextStyle
        @Composable @ReadOnlyComposable get() = MaterialTheme.typography.displayLarge.tabular()

    /** Standard metric value ([MetricTile]). */
    val metric: TextStyle
        @Composable @ReadOnlyComposable get() = MaterialTheme.typography.titleLarge.tabular()

    /** Compact metric in rows and pills. */
    val metricSmall: TextStyle
        @Composable @ReadOnlyComposable get() = MaterialTheme.typography.titleSmall.tabular()

    private fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")
}

/** Standard spacing tokens (4dp grid). */
object AbleSpacing {
    /** Hairline gap between connected items (segmented list rows, label/value stacks). */
    val xxs = 2.dp
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp

    /** Horizontal gutter for screen content on compact windows. */
    val screenGutter = 16.dp

    /** Maximum readable width for single-column content on wide windows. */
    val maxContentWidth = 840.dp
}
