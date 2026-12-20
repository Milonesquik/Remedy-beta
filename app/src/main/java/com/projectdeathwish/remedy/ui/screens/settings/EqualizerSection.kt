package com.projectdeathwish.remedy.ui.screens.settings

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.moriafly.salt.ui.ItemSwitcher
import com.projectdeathwish.remedy.domain.model.RemedySettings
import com.projectdeathwish.remedy.ui.components.GlassCapsuleButton
import com.projectdeathwish.remedy.ui.overlay.eqPresetName
import com.projectdeathwish.remedy.ui.theme.Deathwish

/**
 * Resumen del ecualizador dentro de Ajustes: interruptor, preset actual y un botón que abre el ecualizador completo
 * (el mismo que se abre desde el reproductor). El motor de audio aplica los cambios en vivo a los dos decks.
 */
@Composable
fun EqualizerSection(
    settings: RemedySettings,
    onEnabledChange: (Boolean) -> Unit,
    onOpen: () -> Unit,
) {
    val c = Deathwish.colors

    ItemSwitcher(
        state = settings.eqEnabled,
        onChange = onEnabledChange,
        text = "Activado",
        sub = "10 bandas · ${eqPresetName(settings)}",
    )

    Spacer(Modifier.height(14.dp))

    GlassCapsuleButton(text = "Abrir ecualizador", icon = Icons.Rounded.Equalizer, onClick = onOpen)
}
