package com.pixelkarma.picpop

import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.lerp

internal enum class Tint(val light:Color,val deep:Color) {
    Blue(Color(0xFF9DC1FB),Color(0xFF2563B8)),
    Teal(Color(0xFF7DE3DA),Color(0xFF006860)),
    Green(Color(0xFF9BDBA0),Color(0xFF256633)),
    Amber(Color(0xFFFFCE80),Color(0xFF854B00)),
    Coral(Color(0xFFFFACA2),Color(0xFFA4332A)),
    Rose(Color(0xFFFDA9CE),Color(0xFFA22A61)),
    Violet(Color(0xFFCBB5FF),Color(0xFF6D3AB0)),
    Slate(Color(0xFFBFC9D6),Color(0xFF445567))
}

@Composable
internal fun picPopColors(dark: Boolean,tint:Tint) = (if (dark) tint.light else tint.deep).let { blue ->
    remember(dark, blue) {
        fun tone(light: Long, night: Long) = Color(if (dark) night else light)
        val surface = tone(0xFFFAFAFA, 0xFF121314)
        val ink = tone(0xFF191A1C, 0xFFF2F3F5)
        val container = lerp(surface,blue,if (dark) .24f else .14f)
        val onContainer = ink
        val secondary = blue
        val onSecondary = tone(0xFFFFFFFF, 0xFF07274F)
        (if (dark) darkColorScheme() else lightColorScheme()).copy(
            primary = blue, onPrimary = tone(0xFFFFFFFF, 0xFF061225), surfaceTint = blue,
            primaryContainer = container, onPrimaryContainer = onContainer,
            inversePrimary = if (dark) tint.deep else tint.light,
            secondary = secondary, onSecondary = onSecondary,
            secondaryContainer = container, onSecondaryContainer = onContainer,
            tertiary = tint.light, onTertiary = Color(0xFF061225),
            tertiaryContainer = container, onTertiaryContainer = onContainer,
            background = surface, onBackground = ink, surface = surface, onSurface = ink,
            inverseSurface = ink, inverseOnSurface = surface,
            surfaceVariant = tone(0xFFE3E5E8, 0xFF303236),
            onSurfaceVariant = tone(0xFF41454C, 0xFFC4C8CF),
            outline = tone(0xFF71757C, 0xFF92969C),
            outlineVariant = tone(0xFFC5C8CD, 0xFF44474C),
            surfaceDim = tone(0xFFDADBDD, 0xFF121314),
            surfaceBright = tone(0xFFFAFAFA, 0xFF393A3D),
            surfaceContainerLowest = tone(0xFFFFFFFF, 0xFF0D0E0F),
            surfaceContainerLow = tone(0xFFF4F5F6, 0xFF1B1C1E),
            surfaceContainer = tone(0xFFEFF0F2, 0xFF202124),
            surfaceContainerHigh = tone(0xFFE9EAEC, 0xFF292B2E),
            surfaceContainerHighest = tone(0xFFE3E5E8, 0xFF343639),
        )
    }
}

// Use the pale tint on filled controls in both themes, with dark ink for contrast.
@Composable
internal fun picPopButtonColors() = ButtonDefaults.buttonColors(
    containerColor = MaterialTheme.colorScheme.tertiary,
    contentColor = Color(0xFF061225)
)
