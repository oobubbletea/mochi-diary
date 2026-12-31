package com.localdiary.android

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

internal val Paper get() = appearance.paper
internal val Ink get() = appearance.ink
internal val SecondaryInk get() = appearance.secondary
internal val Hairline get() = appearance.line
internal val Clay get() = appearance.accent
internal val ClayWash get() = appearance.wash
internal val QuietSurface get() = appearance.quiet
internal val CardPaper get() = appearance.card

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private val oppoSans = FontFamily(
    Font(R.font.oppo_sans_4, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    Font(R.font.oppo_sans_4, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.oppo_sans_4, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
    Font(R.font.oppo_sans_4, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
)

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
internal val journalSerif = FontFamily(
    Font(R.font.noto_serif_sc, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    Font(R.font.noto_serif_sc, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
)

private val defaults = Typography()
private val warmType = Typography(
    displayLarge = defaults.displayLarge.copy(fontFamily = oppoSans),
    displayMedium = defaults.displayMedium.copy(fontFamily = oppoSans),
    displaySmall = defaults.displaySmall.copy(fontFamily = oppoSans),
    headlineLarge = defaults.headlineLarge.copy(fontFamily = oppoSans),
    headlineMedium = defaults.headlineMedium.copy(fontFamily = oppoSans),
    labelSmall = defaults.labelSmall.copy(fontFamily = oppoSans),
    headlineSmall = TextStyle(fontFamily = oppoSans, fontWeight = FontWeight.SemiBold, fontSize = 23.sp, lineHeight = 34.sp),
    titleLarge = TextStyle(fontFamily = oppoSans, fontWeight = FontWeight.SemiBold, fontSize = 21.sp, lineHeight = 32.sp),
    titleMedium = TextStyle(fontFamily = oppoSans, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 26.sp),
    titleSmall = TextStyle(fontFamily = oppoSans, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 22.sp),
    bodyLarge = TextStyle(fontFamily = oppoSans, fontSize = 15.sp, lineHeight = 26.sp),
    bodyMedium = TextStyle(fontFamily = oppoSans, fontSize = 14.sp, lineHeight = 23.sp),
    bodySmall = TextStyle(fontFamily = oppoSans, fontSize = 12.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = oppoSans, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = oppoSans, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 18.sp),
)

private fun warmColors() = lightColorScheme(
    primary = Ink,
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = ClayWash,
    secondary = SecondaryInk,
    secondaryContainer = QuietSurface,
    onSecondaryContainer = Ink,
    onPrimaryContainer = Clay,
    background = Paper,
    onBackground = Ink,
    surface = Paper,
    surfaceBright = CardPaper,
    surfaceContainer = CardPaper,
    surfaceContainerHigh = CardPaper,
    onSurface = Ink,
    onSurfaceVariant = SecondaryInk,
    outline = Color(0xFF797C80),
    outlineVariant = Hairline,
    error = Color(0xFF9B3931),
)

@Composable
internal fun WarmTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = androidx.compose.runtime.remember(appearance){warmColors()}, typography = warmType, content = content)
}
