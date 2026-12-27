package com.aurral.tv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme
import com.aurral.tv.AurralTvApp
import com.aurral.tv.R
import com.aurral.tv.core.AURRAL_GREEN
import com.aurral.tv.core.AurralApi
import com.aurral.tv.core.Session
import com.aurral.tv.core.accentOf
import com.aurral.tv.data.Appearance
import com.aurral.tv.playback.PlayerController
import com.aurral.tv.ui.nav.Navigator

/** A 0xRRGGBB color, with nothing showing through it. */
internal fun opaque(rgb: Int) = Color(0xFF000000.toInt() or rgb)

/** The app's colors: greys, white for what has focus, and the accent for what is playing or on. */
object AurralColors {
    // State, so whatever is drawn in it follows a new choice at once.
    private var accent by mutableStateOf(accentOf(AURRAL_GREEN))

    fun use(look: Appearance) {
        accent = accentOf(look.accent ?: AURRAL_GREEN)
    }

    /** The primary color as 0xRRGGBB. */
    val accentRgb get() = accent.main
    val Brand get() = opaque(accent.main)
    val BrandStrong get() = opaque(accent.strong)
    /** Text and icons on top of [Brand]. */
    val OnBrand get() = opaque(accent.on)
    val Background = Color(0xFF181818)
    /** Tiles and cards without a picture. */
    val Surface = Color(0xFF222222)
    /** Chips, buttons and the row in focus. */
    val SurfaceHigh = Color(0xFF303030)
    /** Behind text being typed. */
    val Field = Color(0xFF282828)
    val Toast = Color(0xFF1B1B1F)
    val Clear = Color.Transparent
    val Text = Color.White
    val Subtle = Color(0xFFB3B3B3)
    val Tertiary = Color(0xFF7A7A7A)
    /** Something finished well. Green whatever the primary color, which may be red. */
    val Success = Color(0xFF84CC16)
    val Error = Color(0xFFF87171)
    val Warning = Color(0xFFF59E0B)
}

/** Figtree, by Erik Kennedy, under the SIL Open Font License: see THIRD_PARTY_NOTICES.md. */
val Figtree = FontFamily(
    Font(R.font.figtree_regular, FontWeight.Normal),
    Font(R.font.figtree_medium, FontWeight.Medium),
    Font(R.font.figtree_semibold, FontWeight.SemiBold),
    Font(R.font.figtree_bold, FontWeight.Bold),
    Font(R.font.figtree_extrabold, FontWeight.ExtraBold),
)

private fun style(size: Double, line: Double, weight: FontWeight = FontWeight.Normal, spacing: TextUnit = TextUnit.Unspecified) =
    TextStyle(fontFamily = Figtree, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = spacing)

// The TV's canvas is 960 x 540, so these are half what they measure on a 1080p screen.
private val typography = Typography(
    /** The hero's title, and the song's on Now Playing. */
    displaySmall = style(32.0, 37.0, FontWeight.ExtraBold, (-0.02).em),
    /** An album's or playlist's title, a panel's heading. */
    headlineMedium = style(25.0, 30.0, FontWeight.ExtraBold, (-0.02).em),
    headlineSmall = style(20.0, 25.0, FontWeight.Bold, (-0.01).em),
    /** A shelf's heading, a song's title in a list. */
    titleLarge = style(16.0, 20.0, FontWeight.Bold, (-0.01).em),
    titleMedium = style(14.0, 18.0, FontWeight.SemiBold),
    /** Under a card. */
    titleSmall = style(12.0, 16.0, FontWeight.Medium),
    bodyLarge = style(13.0, 18.0),
    bodyMedium = style(12.0, 16.5),
    /** The second line under a card. */
    bodySmall = style(9.0, 13.0),
    labelLarge = style(12.0, 16.0, FontWeight.SemiBold),
    labelMedium = style(10.0, 13.0, FontWeight.Medium),
)

/** The running text beside a hero, set a little wider to read from the sofa. */
val HeroBody = style(12.5, 16.5, spacing = 0.04.em)

@Composable
fun AurralTheme(look: Appearance, content: @Composable () -> Unit) {
    SideEffect { AurralColors.use(look) }
    val colors = remember(AurralColors.Brand) {
        darkColorScheme(
            primary = AurralColors.Brand,
            onPrimary = AurralColors.OnBrand,
            primaryContainer = AurralColors.Brand,
            onPrimaryContainer = AurralColors.OnBrand,
            secondary = AurralColors.BrandStrong,
            onSecondary = Color.Black,
            background = AurralColors.Background,
            onBackground = AurralColors.Text,
            surface = AurralColors.Surface,
            onSurface = AurralColors.Text,
            surfaceVariant = AurralColors.SurfaceHigh,
            onSurfaceVariant = AurralColors.Subtle,
            inverseSurface = Color.White,
            inverseOnSurface = Color.Black,
            border = Color.White,
            error = AurralColors.Error,
        )
    }
    MaterialTheme(colorScheme = colors, typography = typography) {
        // TV Material's default content colour is black, which leaves any Text
        // without its own colour invisible on the dark background.
        CompositionLocalProvider(LocalContentColor provides AurralColors.Text, content = content)
    }
}

val LocalApp = staticCompositionLocalOf<AurralTvApp> { error("No app") }
val LocalApi = staticCompositionLocalOf<AurralApi> { error("Signed out") }
val LocalSession = staticCompositionLocalOf<Session> { error("Signed out") }
val LocalPlayer = staticCompositionLocalOf<PlayerController> { error("No player") }
val LocalNavigator = staticCompositionLocalOf<Navigator> { error("No navigator") }
