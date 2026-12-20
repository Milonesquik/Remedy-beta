package com.projectdeathwish.remedy.ui.overlay

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.moriafly.salt.ui.ItemSwitcher
import com.projectdeathwish.remedy.audio.dsp.EqMath
import com.projectdeathwish.remedy.audio.dsp.EqParams
import com.projectdeathwish.remedy.domain.model.EQ_BAND_COUNT
import com.projectdeathwish.remedy.domain.model.EQ_BAND_HZ
import com.projectdeathwish.remedy.domain.model.EQ_BAND_LABELS
import com.projectdeathwish.remedy.domain.model.EQ_PREAMP_RANGE_DB
import com.projectdeathwish.remedy.domain.model.EQ_RANGE_DB
import com.projectdeathwish.remedy.domain.model.EqGroup
import com.projectdeathwish.remedy.domain.model.EqPresets
import com.projectdeathwish.remedy.domain.model.RemedySettings
import com.projectdeathwish.remedy.ui.components.GlassCapsuleButton
import com.projectdeathwish.remedy.ui.components.GlassChip
import com.projectdeathwish.remedy.ui.components.GlassSwitch
import com.projectdeathwish.remedy.ui.components.LiquidSlider
import com.projectdeathwish.remedy.ui.components.VerticalGainSlider
import com.projectdeathwish.remedy.ui.haptics.rememberHaptics
import com.projectdeathwish.remedy.ui.screens.settings.SettingsViewModel
import com.projectdeathwish.remedy.ui.theme.Deathwish
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/** Nombre del preset que está sonando (de fábrica, propio o "Personalizado"). */
fun eqPresetName(settings: RemedySettings): String =
    EqPresets.find(settings.eqPresetId)?.label
        ?: settings.eqCustomPresets.firstOrNull { it.id == settings.eqPresetId }?.name
        ?: "Personalizado"

/**
 * Ecualizador completo: curva en vivo, presets (general, audífonos, voz y los tuyos), 10 bandas, preamplificador y
 * protección anticlip. Todo se aplica mientras lo mueves. Se abre desde el reproductor y desde Ajustes.
 */
@Composable
fun EqualizerSheet(viewModel: SettingsViewModel, onDismiss: () -> Unit) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val c = Deathwish.colors
    val haptics = rememberHaptics()
    var naming by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }

    GlassBottomSheet(onDismiss = onDismiss, maxHeightFraction = 0.93f) { _ ->
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            // ---- Encabezado: título, preset actual e interruptor
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "Ecualizador", style = MaterialTheme.typography.titleLarge, color = c.textPrimary)
                    Text(
                        text = eqPresetName(settings),
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.textSecondary,
                        maxLines = 1,
                    )
                }
                GlassSwitch(
                    checked = settings.eqEnabled,
                    onCheckedChange = {
                        haptics.confirm()
                        viewModel.setEqEnabled(it)
                    },
                )
            }

            Spacer(Modifier.height(16.dp))
            EqCurve(gains = settings.eqGains, enabled = settings.eqEnabled)

            // ---- Presets
            Spacer(Modifier.height(18.dp))
            if (settings.eqCustomPresets.isNotEmpty()) {
                PresetRow(title = "Mis presets") {
                    items(settings.eqCustomPresets, key = { it.id }) { preset ->
                        GlassChip(
                            text = preset.name,
                            selected = settings.eqPresetId == preset.id,
                            onClick = {
                                haptics.tap()
                                viewModel.selectEqPreset(preset.id)
                            },
                        )
                    }
                }
            }
            for (group in EqGroup.entries) {
                PresetRow(title = group.label) {
                    items(EqPresets.all.filter { it.group == group }, key = { it.id }) { preset ->
                        GlassChip(
                            text = preset.label,
                            selected = settings.eqPresetId == preset.id,
                            onClick = {
                                haptics.tap()
                                viewModel.selectEqPreset(preset.id)
                            },
                        )
                    }
                }
            }

            // ---- Bandas
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = if (settings.eqEnabled) 1f else 0.55f },
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                settings.eqGains.forEachIndexed { band, gain ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = formatDb(gain, decimals = false),
                            style = MaterialTheme.typography.labelSmall,
                            color = c.textSecondary,
                            maxLines = 1,
                        )
                        Spacer(Modifier.height(6.dp))
                        VerticalGainSlider(
                            value = gain,
                            onValueChange = { viewModel.setEqGain(band, (it * 2f).roundToInt() / 2f) },
                            modifier = Modifier.width(31.dp),
                            range = -EQ_RANGE_DB..EQ_RANGE_DB,
                            enabled = settings.eqEnabled,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = EQ_BAND_LABELS.getOrElse(band) { "" },
                            style = MaterialTheme.typography.labelSmall,
                            color = c.textSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }
            Text(
                text = "Hz",
                style = MaterialTheme.typography.labelSmall,
                color = c.textSecondary.copy(alpha = 0.7f),
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )

            // ---- Preamplificador
            Spacer(Modifier.height(14.dp))
            val effectivePre = remember(settings.eqGains, settings.eqPreampDb, settings.eqAntiClip) {
                EqParams.from(settings).totalPreampDb
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Preamplificador",
                    style = MaterialTheme.typography.titleMedium,
                    color = c.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = formatDb(settings.eqPreampDb, decimals = true),
                    style = MaterialTheme.typography.labelLarge,
                    color = c.textSecondary,
                )
            }
            LiquidSlider(
                value = settings.eqPreampDb,
                onValueChange = { viewModel.setEqPreamp((it * 2f).roundToInt() / 2f) },
                valueRange = -EQ_PREAMP_RANGE_DB..EQ_PREAMP_RANGE_DB,
                enabled = settings.eqEnabled,
                modifier = Modifier.graphicsLayer { alpha = if (settings.eqEnabled) 1f else 0.55f },
            )
            if (settings.eqAntiClip && effectivePre < settings.eqPreampDb - 0.05f) {
                Text(
                    text = "Anticlip: volumen general ${formatDb(effectivePre, decimals = true)} para que no sature",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textSecondary,
                )
            }

            // ---- Anticlip
            Spacer(Modifier.height(14.dp))
            ItemSwitcher(
                state = settings.eqAntiClip,
                onChange = viewModel::setEqAntiClip,
                text = "Protección anticlip",
                sub = "Baja un poco el volumen general y suaviza los picos para que los refuerzos no distorsionen.",
            )

            // ---- Acciones
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassCapsuleButton(
                    text = "Restablecer",
                    icon = Icons.Rounded.Refresh,
                    onClick = {
                        haptics.confirm()
                        viewModel.resetEq()
                    },
                )
                GlassCapsuleButton(
                    text = if (naming) "Cancelar" else "Guardar preset",
                    icon = if (naming) null else Icons.Rounded.Save,
                    filled = !naming,
                    onClick = {
                        haptics.tap()
                        naming = !naming
                        newName = ""
                    },
                )
            }
            if (naming) {
                Spacer(Modifier.height(12.dp))
                val submit = {
                    if (newName.isNotBlank()) {
                        haptics.confirm()
                        viewModel.saveEqPreset(newName)
                        naming = false
                        newName = ""
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
                            .padding(horizontal = 16.dp, vertical = 13.dp),
                    ) {
                        if (newName.isEmpty()) {
                            Text(text = "Nombre del preset", style = MaterialTheme.typography.bodyLarge, color = c.textSecondary)
                        }
                        BasicTextField(
                            value = newName,
                            onValueChange = { newName = it.take(24) },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.textPrimary),
                            cursorBrush = SolidColor(c.accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { submit() }),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    GlassCapsuleButton(text = "Guardar", onClick = { submit() }, filled = true)
                }
            }
            val selectedCustom = settings.eqCustomPresets.firstOrNull { it.id == settings.eqPresetId }
            if (selectedCustom != null) {
                Spacer(Modifier.height(10.dp))
                GlassCapsuleButton(
                    text = "Borrar «${selectedCustom.name}»",
                    icon = Icons.Rounded.Delete,
                    onClick = {
                        haptics.confirm()
                        viewModel.deleteEqPreset(selectedCustom.id)
                    },
                )
            }

            Spacer(Modifier.height(18.dp))
            Text(
                text = "Los presets de audífonos son aproximados: corrigen de forma suave el carácter típico de cada modelo, " +
                    "no son mediciones de tu unidad. Úsalos como punto de partida y ajusta a tu gusto.",
                style = MaterialTheme.typography.bodySmall,
                color = c.textSecondary.copy(alpha = 0.8f),
            )
        }
    }
}

@Composable
private fun PresetRow(title: String, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = Deathwish.colors.textSecondary,
        modifier = Modifier.padding(bottom = 8.dp),
    )
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(bottom = 14.dp),
        content = content,
    )
}

private const val CURVE_POINTS = 96
private const val CURVE_RANGE_DB = 15f
private const val CURVE_MIN_HZ = 20f
private const val CURVE_MAX_HZ = 20000f

/** La curva real del ecualizador (la suma de las 10 bandas), dibujada en vivo. */
@Composable
private fun EqCurve(gains: List<Float>, enabled: Boolean, modifier: Modifier = Modifier) {
    val accent = Deathwish.colors.accent
    val values = remember(gains) { gains.toFloatArray() }
    val curve = remember(values) {
        FloatArray(CURVE_POINTS) { i ->
            val f = CURVE_MIN_HZ * (CURVE_MAX_HZ / CURVE_MIN_HZ).pow(i / (CURVE_POINTS - 1f))
            EqMath.responseDb(values, f)
        }
    }
    val bandResponse = remember(values) {
        FloatArray(EQ_BAND_COUNT) { EqMath.responseDb(values, EQ_BAND_HZ[it]) }
    }
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(124.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .graphicsLayer { alpha = if (enabled) 1f else 0.5f },
    ) {
        val w = size.width
        val h = size.height
        val pad = 10.dp.toPx()
        val mid = h / 2f
        fun yOf(db: Float): Float = mid - (db.coerceIn(-CURVE_RANGE_DB, CURVE_RANGE_DB) / CURVE_RANGE_DB) * (mid - pad)
        fun xOf(hz: Float): Float = (ln(hz / CURVE_MIN_HZ) / ln(CURVE_MAX_HZ / CURVE_MIN_HZ)) * w

        // Rejilla: 0 dB un poco más marcada, ±6 y ±12 dB, y las décadas de frecuencia
        for (db in listOf(-12f, -6f, 0f, 6f, 12f)) {
            drawLine(
                color = Color.White.copy(alpha = if (db == 0f) 0.20f else 0.07f),
                start = Offset(0f, yOf(db)),
                end = Offset(w, yOf(db)),
                strokeWidth = 1.dp.toPx(),
            )
        }
        for (hz in listOf(100f, 1000f, 10000f)) {
            drawLine(
                color = Color.White.copy(alpha = 0.07f),
                start = Offset(xOf(hz), 0f),
                end = Offset(xOf(hz), h),
                strokeWidth = 1.dp.toPx(),
            )
        }

        val line = Path()
        for (i in 0 until CURVE_POINTS) {
            val x = i / (CURVE_POINTS - 1f) * w
            val y = yOf(curve[i])
            if (i == 0) line.moveTo(x, y) else line.lineTo(x, y)
        }
        val fill = Path().apply {
            addPath(line)
            lineTo(w, mid)
            lineTo(0f, mid)
            close()
        }
        drawPath(fill, Brush.verticalGradient(listOf(accent.copy(alpha = 0.30f), accent.copy(alpha = 0.05f))))
        drawPath(line, accent, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        for (band in 0 until EQ_BAND_COUNT) {
            drawCircle(Color.White, radius = 3.dp.toPx(), center = Offset(xOf(EQ_BAND_HZ[band]), yOf(bandResponse[band])))
        }
    }
}

private fun formatDb(db: Float, decimals: Boolean): String {
    val scaled = (db * 10f).roundToInt() / 10f
    val sign = if (scaled > 0f) "+" else ""
    return if (decimals) {
        "$sign${"%.1f".format(scaled)} dB"
    } else {
        "$sign${scaled.roundToInt()}"
    }
}
