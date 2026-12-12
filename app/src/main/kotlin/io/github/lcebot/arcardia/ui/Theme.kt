@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.lcebot.arcardia.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily

/**
 * The app's theme around each activity's content: the system's dynamic colours, expressive motion,
 * and the icons on the activity's system bars toned by what lies under them, as [ProvideBarTone]
 * tones them.
 */
@Composable
fun ArcardiaTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    MaterialExpressiveTheme(
        colorScheme = if (isSystemInDarkTheme()) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context),
        motionScheme = MotionScheme.expressive(),
    ) {
        ProvideBarTone(content)
    }
}

/**
 * The monospace family, for identifiers and codes read character by character. Tabular figures
 * alone would line up the digits but not the hex letters or the dots that mask them.
 */
fun TextStyle.monospaced(): TextStyle = copy(fontFamily = FontFamily.Monospace)
