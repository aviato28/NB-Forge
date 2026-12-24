package com.namanbansal.forge.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.namanbansal.forge.R

/** Brand wordmark face (OFL), also offered as a meme font in the text-overlay tool. */
val Anton = FontFamily(Font(R.font.anton, FontWeight.Normal))

val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
    Font(R.font.inter_extrabold, FontWeight.ExtraBold),
)

/**
 * Forge type scale: two sizes plus a display size. Titles, rows and buttons are 15/600; details and labels are 12;
 * Display (34/800) is for the one hero number on a screen.
 */
object ForgeType {
    val Display = TextStyle(fontFamily = Inter, fontWeight = FontWeight.ExtraBold, fontSize = 34.sp, lineHeight = 40.sp, letterSpacing = (-0.02).em)
    val Title = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp)
    val Section = Title
    val Body = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp)
    val BodyMedium = Title
    val Item = Title
    val Label = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp)
    val Small = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp)
    val Tiny = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 15.sp)
    /** The FORGE wordmark: Anton, on Home, the splash and About only. */
    val Brand = TextStyle(fontFamily = Anton, fontSize = 24.sp, lineHeight = 30.sp, letterSpacing = 3.sp)
    val Wordmark = TextStyle(fontFamily = Anton, fontSize = 16.sp, letterSpacing = 0.12.em)
}

val ForgeTypography = Typography(
    displayLarge = ForgeType.Display,
    displayMedium = ForgeType.Display,
    displaySmall = ForgeType.Display,
    headlineLarge = ForgeType.Title,
    headlineMedium = ForgeType.Title,
    headlineSmall = ForgeType.Title,
    titleLarge = ForgeType.Title,
    titleMedium = ForgeType.Section,
    titleSmall = ForgeType.Item,
    bodyLarge = ForgeType.Body,
    bodyMedium = ForgeType.Body,
    bodySmall = ForgeType.Small,
    labelLarge = ForgeType.Label,
    labelMedium = ForgeType.Label,
    labelSmall = ForgeType.Tiny,
)
