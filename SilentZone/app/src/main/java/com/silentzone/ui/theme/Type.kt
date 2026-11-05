package com.silentzone.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/*
 * Two voices.
 * Serif (Noto Serif on Android) names things: the phone's state and the places you save, like a
 * printed programme. Sans (Roboto) does the work: controls, explanations, numbers.
 * Scale steps follow a 4:3 ratio from a 16sp body.
 */
val Serif = FontFamily.Serif
val Sans = FontFamily.SansSerif

val HushTypography = Typography(
    // Hero state ("Ringer on", "Quiet at St. Mary's")
    displayMedium = TextStyle(
        fontFamily = Serif, fontWeight = FontWeight.Normal,
        fontSize = 38.sp, lineHeight = 44.sp, letterSpacing = (-0.02).em
    ),
    displaySmall = TextStyle(
        fontFamily = Serif, fontWeight = FontWeight.Normal,
        fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.01).em
    ),
    // Sheet titles
    headlineSmall = TextStyle(
        fontFamily = Serif, fontWeight = FontWeight.Normal,
        fontSize = 24.sp, lineHeight = 30.sp
    ),
    // Place / destination names in lists
    titleLarge = TextStyle(
        fontFamily = Serif, fontWeight = FontWeight.Normal,
        fontSize = 20.sp, lineHeight = 26.sp
    ),
    titleMedium = TextStyle(
        fontFamily = Sans, fontWeight = FontWeight.Medium,
        fontSize = 16.sp, lineHeight = 22.sp, letterSpacing = 0.01.em
    ),
    titleSmall = TextStyle(
        fontFamily = Sans, fontWeight = FontWeight.Medium,
        fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.01.em
    ),
    bodyLarge = TextStyle(
        fontFamily = Sans, fontWeight = FontWeight.Normal,
        fontSize = 16.sp, lineHeight = 24.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = Sans, fontWeight = FontWeight.Normal,
        fontSize = 14.sp, lineHeight = 21.sp
    ),
    bodySmall = TextStyle(
        fontFamily = Sans, fontWeight = FontWeight.Normal,
        fontSize = 12.sp, lineHeight = 17.sp
    ),
    labelLarge = TextStyle(
        fontFamily = Sans, fontWeight = FontWeight.Medium,
        fontSize = 15.sp, lineHeight = 20.sp, letterSpacing = 0.01.em
    ),
    labelMedium = TextStyle(
        fontFamily = Sans, fontWeight = FontWeight.Medium,
        fontSize = 13.sp, lineHeight = 18.sp
    ),
    labelSmall = TextStyle(
        fontFamily = Sans, fontWeight = FontWeight.Medium,
        fontSize = 11.sp, lineHeight = 15.sp, letterSpacing = 0.02.em
    )
)

/** Large figures (distance to a stop, radius) — tabular so they don't jitter while updating. */
val FigureStyle = TextStyle(
    fontFamily = Sans,
    fontWeight = FontWeight.Light,
    fontSize = 44.sp,
    lineHeight = 48.sp,
    letterSpacing = (-0.02).em,
    fontFeatureSettings = "tnum"
)
