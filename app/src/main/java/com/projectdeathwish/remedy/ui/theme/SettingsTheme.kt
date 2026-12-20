package com.projectdeathwish.remedy.ui.theme

import androidx.compose.ui.graphics.Color
import com.projectdeathwish.remedy.domain.model.AccentMode
import com.projectdeathwish.remedy.domain.model.RemedySettings

/** Traduce los ajustes guardados a la fuente de acento que consume [DeathwishTheme]. */
fun RemedySettings.toAccentSource(): AccentSource = when (accentMode) {
    AccentMode.GRAYSCALE -> AccentSource.Grayscale
    AccentMode.SOLID -> AccentSource.Solid(Color(accentColorArgb))
    AccentMode.DYNAMIC -> AccentSource.Dynamic
}
