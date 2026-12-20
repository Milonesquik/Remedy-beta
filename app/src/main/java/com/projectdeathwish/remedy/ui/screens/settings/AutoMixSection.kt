package com.projectdeathwish.remedy.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.projectdeathwish.remedy.audio.automix.DemucsProfile
import com.projectdeathwish.remedy.audio.automix.DeviceProbe
import com.projectdeathwish.remedy.audio.automix.DeviceTier
import com.projectdeathwish.remedy.audio.automix.DeviceTierPolicy
import com.projectdeathwish.remedy.audio.automix.ModelId
import com.projectdeathwish.remedy.audio.automix.ModelState
import com.projectdeathwish.remedy.ui.components.GlassCapsuleButton
import com.projectdeathwish.remedy.ui.theme.Deathwish
import kotlin.math.roundToInt

/** Estado, recomendación según SoC/NPU y descarga de los modelos del AutoMix IA (Beat This!, LinkSeg y Demucs). */
@Composable
fun AutoMixSection(viewModel: SettingsViewModel) {
    val status by viewModel.automixStatus.collectAsStateWithLifecycle()
    val test by viewModel.automixTest.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val specs = remember { DeviceProbe.read(context) }
    val socLabel = remember(specs) { DeviceTierPolicy.friendlySocName(specs.soc) }
    val profile = remember(specs, status.tier) {
        if (status.tier == DeviceTier.LIMITED) {
            DemucsProfile.LITE_NO_STEMS
        } else {
            DeviceTierPolicy.recommendProfile(specs)
        }
    }
    val secondary = Deathwish.colors.textSecondary
    val primary = Deathwish.colors.textPrimary

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Tres modelos de IA, cada uno con su trabajo: Beat This! encuentra los pulsos para mezclar al ritmo, " +
                "LinkSeg detecta dónde empieza el final de la canción y Demucs separa voz, batería y bajo para no " +
                "mezclar voz sobre voz. El género sale de las etiquetas del archivo. Todo corre en tu dispositivo; " +
                "los modelos se descargan una sola vez.",
            style = MaterialTheme.typography.bodySmall,
            color = secondary,
        )

        // Tarjeta con el perfil recomendado según el procesador y la memoria del equipo
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Deathwish.colors.glassFill)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "${profile.badge} · $socLabel",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = Deathwish.colors.accent,
            )
            Text(
                text = profile.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = primary,
            )
            Text(
                text = profile.description,
                style = MaterialTheme.typography.bodySmall,
                color = secondary,
            )
        }

        if (status.tier == DeviceTier.LIMITED) {
            Text(
                text = "Aviso: ${status.tierReason}. El modo completo con Demucs necesita unos 8 GB de RAM y un " +
                    "procesador, GPU o NPU compatible. Aquí el AutoMix usa Beat This! y LinkSeg.",
                style = MaterialTheme.typography.bodySmall,
                color = primary,
            )
        }

        for (m in status.models) {
            if (m.id == ModelId.BEAT_MEL) continue // va junto con Beat This!
            if (m.id == ModelId.DEMUCS && status.tier == DeviceTier.LIMITED) continue
            val state = when (m.state) {
                ModelState.READY -> "listo"
                ModelState.DOWNLOADING -> "descargando ${(m.progress * 100).roundToInt()} %"
                ModelState.ERROR -> "error"
                ModelState.MISSING -> "sin descargar"
            }
            Text(
                text = "${m.id.title} · ${m.id.sizeLabel} · $state",
                style = MaterialTheme.typography.bodySmall,
                color = secondary,
            )
        }

        if (status.downloading) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(Deathwish.colors.glassFillStrong),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(status.downloadProgress.coerceIn(0.02f, 1f))
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(Deathwish.colors.accent),
                )
            }
            GlassCapsuleButton(text = "Cancelar descarga", onClick = viewModel::cancelAutomixDownload)
        } else {
            val powerful = status.tier == DeviceTier.POWERFUL
            if (!status.baseReady || (powerful && !status.stemsReady)) {
                val text = when {
                    !status.baseReady && powerful -> "Descargar modelos (~178 MB)"
                    !status.baseReady -> "Descargar modelos (~12 MB)"
                    else -> "Descargar Demucs (166 MB)"
                }
                GlassCapsuleButton(text = text, filled = true, onClick = { viewModel.downloadAutomix(withStems = powerful) })
            } else {
                GlassCapsuleButton(text = "Probar modelos", onClick = viewModel::testAutomix)
                if (powerful && status.stemsReady) {
                    GlassCapsuleButton(text = "Quitar Demucs", onClick = viewModel::deleteAutomixStems)
                }
            }
        }

        if (!status.baseReady && !status.downloading) {
            Text(
                text = "Sin los modelos se mezcla de forma clásica (solo por BPM).",
                style = MaterialTheme.typography.bodySmall,
                color = secondary,
            )
        }
        status.error?.let {
            Text(text = it, style = MaterialTheme.typography.bodySmall, color = primary)
        }
        test?.let {
            Text(text = it, style = MaterialTheme.typography.bodySmall, color = secondary)
        }
        Spacer(Modifier.height(2.dp))
    }
}
