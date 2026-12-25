package dev.macroid.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import dev.macroid.R

@OptIn(ExperimentalTextApi::class)
private fun geist(weight: FontWeight) = Font(
    R.font.geist,
    weight = weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight))
)

/** Geist, bundled under the SIL Open Font License (see docs/licenses/Geist-OFL.txt). */
val Geist = FontFamily(geist(FontWeight.Normal), geist(FontWeight.Medium), geist(FontWeight.SemiBold))
val GeistMono = FontFamily(Font(R.font.geist_mono))

private fun style(
    size: TextUnit,
    line: TextUnit,
    weight: FontWeight = FontWeight.Normal,
    tracking: TextUnit = 0.sp
) = TextStyle(
    fontFamily = Geist,
    fontWeight = weight,
    fontSize = size,
    lineHeight = line,
    letterSpacing = tracking
)

/** Tight tracking and few weights: titles are semibold, labels medium, the rest regular. */
val MacroidTypography = Typography(
    headlineMedium = style(28.sp, 34.sp, FontWeight.SemiBold, (-0.6).sp),
    headlineSmall = style(24.sp, 30.sp, FontWeight.SemiBold, (-0.7).sp),
    titleLarge = style(20.sp, 26.sp, FontWeight.SemiBold, (-0.3).sp),
    titleMedium = style(16.sp, 22.sp, FontWeight.SemiBold, (-0.1).sp),
    titleSmall = style(15.sp, 20.sp, FontWeight.Medium, (-0.1).sp),
    bodyLarge = style(16.sp, 23.sp),
    bodyMedium = style(14.sp, 20.sp),
    bodySmall = style(13.sp, 18.sp),
    labelLarge = style(15.sp, 20.sp, FontWeight.Medium),
    labelMedium = style(13.sp, 18.sp, FontWeight.Medium),
    labelSmall = style(12.sp, 16.sp, FontWeight.Medium)
)
