package com.downbound.mobile

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.Shapes
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

enum class ThemeMode { DARK, LIGHT, SYSTEM }

private val Obsidian = darkColorScheme(
    primary = Color(0xFFF4F4F4),
    secondaryContainer = Color(0xFF333333),
    onSecondaryContainer = Color(0xFFF4F4F4),
    onPrimary = Color(0xFF0D0D0D),
    secondary = Color(0xFFACACAC),
    onSecondary = Color(0xFF0D0D0D),
    background = Color(0xFF080808),
    onBackground = Color(0xFFF4F4F4),
    surface = Color(0xFF191919),
    onSurface = Color(0xFFF4F4F4),
    surfaceVariant = Color(0xFF292929),
    onSurfaceVariant = Color(0xFFB8B8B8),
    outline = Color(0xFF444444),
    outlineVariant = Color(0xFF323232),
    surfaceContainer = Color(0xFF191919),
    surfaceContainerLowest = Color(0xFF080808),
    surfaceContainerLow = Color(0xFF141414),
    surfaceDim = Color(0xFF080808),
    surfaceBright = Color(0xFF303030),
    surfaceContainerHigh = Color(0xFF242424),
    surfaceContainerHighest = Color(0xFF292929),
    error = Color(0xFFB5B5B5)
)

private val Porcelain = lightColorScheme(
    primary = Color(0xFF131313),
    secondaryContainer = Color(0xFFE4E4E4),
    onSecondaryContainer = Color(0xFF131313),
    onPrimary = Color(0xFFFFFFFF),
    secondary = Color(0xFF535353),
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFFF2F2F2),
    onBackground = Color(0xFF111111),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF111111),
    surfaceVariant = Color(0xFFEEEEEE),
    onSurfaceVariant = Color(0xFF535353),
    outline = Color(0xFFCBCBCB),
    outlineVariant = Color(0xFFE2E2E2),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF7F7F7),
    surfaceDim = Color(0xFFE5E5E5),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFF3F3F3),
    surfaceContainerHighest = Color(0xFFEEEEEE),
    error = Color(0xFF4B4B4B)
)

@OptIn(ExperimentalTextApi::class)
private fun brandedFont(resource: Int): FontFamily =
    if(android.os.Build.VERSION.SDK_INT >= 26) FontFamily(
        Font(resource, FontWeight.Normal, variationSettings=FontVariation.Settings(FontVariation.weight(400))),
        Font(resource, FontWeight.Medium, variationSettings=FontVariation.Settings(FontVariation.weight(500))),
        Font(resource, FontWeight.SemiBold, variationSettings=FontVariation.Settings(FontVariation.weight(600))),
        Font(resource, FontWeight.Bold, variationSettings=FontVariation.Settings(FontVariation.weight(700)))
    ) else FontFamily.Default

private val Inter = brandedFont(R.font.inter_variable)

private fun downboundTypography(family:FontFamily,arabic:Boolean=false):Typography {
    fun type(size:Int,height:Int,weight:FontWeight=FontWeight.Normal,spacing:Double=0.0)=TextStyle(
        fontFamily=family,fontWeight=weight,fontSize=size.sp,
        lineHeight=(height+if(arabic) 3 else 0).sp,
        letterSpacing=(if(arabic) 0.0 else spacing).sp
    )
    return Typography(
        displayLarge=type(40,46,FontWeight.SemiBold,-0.8),
        displayMedium=type(36,42,FontWeight.SemiBold,-0.7),
        displaySmall=type(32,38,FontWeight.SemiBold,-0.6),
        headlineLarge=type(30,37,FontWeight.Bold,-0.6),
        headlineMedium=type(26,33,FontWeight.SemiBold,-0.4),
        headlineSmall=type(22,29,FontWeight.SemiBold,-0.3),
        titleLarge=type(19,26,FontWeight.SemiBold,-0.2),
        titleMedium=type(16,23,FontWeight.SemiBold,-0.1),
        titleSmall=type(14,20,FontWeight.Medium),
        bodyLarge=type(15,23),
        bodyMedium=type(14,21),
        bodySmall=type(13,19),
        labelLarge=type(14,20,FontWeight.Medium),
        labelMedium=type(12,17,FontWeight.Medium),
        labelSmall=type(11,16,FontWeight.Medium)
    )
}

private val Cairo = brandedFont(R.font.cairo_variable)
private val LatinTypography = downboundTypography(Inter)
private val ArabicTypography = downboundTypography(Cairo,true)

@Composable
fun DownboundTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    MaterialTheme(
        colorScheme = (if (dark) Obsidian else Porcelain).let { c -> c.copy(tertiary=c.secondary,onTertiary=c.onSecondary,tertiaryContainer=c.secondaryContainer,onTertiaryContainer=c.onSecondaryContainer,primaryContainer=c.surfaceVariant,onPrimaryContainer=c.onSurface,errorContainer=c.surfaceVariant,onErrorContainer=c.onSurface,surfaceTint=c.surface,inversePrimary=c.onPrimary) },
        typography = if(LocalAppLanguage.current=="ar") ArabicTypography else LatinTypography,
        shapes = Shapes(extraSmall=RoundedCornerShape(8.dp),small=RoundedCornerShape(12.dp),medium=RoundedCornerShape(16.dp),large=RoundedCornerShape(22.dp),extraLarge=RoundedCornerShape(28.dp)),
        content = content
    )
}
