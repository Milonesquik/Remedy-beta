package com.projectdeathwish.remedy.ui.screens.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.material.icons.rounded.FolderOpen
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.projectdeathwish.remedy.domain.model.AccentMode
import com.projectdeathwish.remedy.domain.model.MixMode
import com.projectdeathwish.remedy.domain.model.RemedySettings
import com.projectdeathwish.remedy.ui.components.AmbientBackground
import com.projectdeathwish.remedy.ui.overlay.LocalOverlays
import com.projectdeathwish.remedy.ui.components.GlassCapsuleButton
import com.projectdeathwish.remedy.ui.components.GlassCard
import com.projectdeathwish.remedy.ui.components.GlassIconButton
import com.projectdeathwish.remedy.ui.components.GlassSegmentedControl
import com.projectdeathwish.remedy.ui.components.GlassSlider
import com.projectdeathwish.remedy.ui.components.GlassTextField
import com.projectdeathwish.remedy.ui.components.HueBar
import com.projectdeathwish.remedy.ui.components.LargeTitleScaffold
import com.projectdeathwish.remedy.ui.components.ProfileAvatarButton
import com.projectdeathwish.remedy.ui.components.elasticClickable
import com.projectdeathwish.remedy.ui.theme.AccentPresets
import com.projectdeathwish.remedy.ui.theme.Deathwish
import kotlin.math.roundToInt

/**
 * Perfil y ajustes minimalistas: perfil local, color de acento, profundidad del cristal,
 * modo de mezcla y ecualizador. Entra empujando desde la derecha (no es una pantalla aparte):
 * la foto de perfil baja desde la barra superior hasta su sitio en la tarjeta de perfil.
 */
@Composable
fun SettingsScreen(
    settings: RemedySettings,
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        viewModel.onAvatarPicked(uri)
    }
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val context = LocalContext.current
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {
                // Si el sistema no deja persistirlo, la carpeta funciona hasta reiniciar
            }
            viewModel.setLyricsFolder(uri)
        }
    }

    // Carpeta de música: solo se usa su nombre para filtrar la biblioteca, no hace falta conservar el permiso
    val musicFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) viewModel.setMusicFolder(uri)
    }

    // Fondo opaco propio: al empujar sobre otra pantalla no debe transparentarse
    Box(modifier = Modifier.fillMaxSize()) {
        AmbientBackground()
        SettingsContent(
            settings = settings,
            viewModel = viewModel,
            bottomPadding = navBottom + 32.dp,
            onBack = onBack,
            onPickPhoto = {
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onPickFolder = { folderPicker.launch(null) },
            onPickMusicFolder = { musicFolderPicker.launch(null) },
        )
    }
}

@Composable
private fun SettingsContent(
    settings: RemedySettings,
    viewModel: SettingsViewModel,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onBack: () -> Unit,
    onPickPhoto: () -> Unit,
    onPickFolder: () -> Unit,
    onPickMusicFolder: () -> Unit,
) {
    val overlays = LocalOverlays.current
    LargeTitleScaffold(
        title = "Ajustes",
        bottomPadding = bottomPadding,
        leading = {
            GlassIconButton(
                icon = Icons.Rounded.ArrowBackIosNew,
                contentDescription = "Volver",
                onClick = onBack,
            )
        },
    ) {
        item(key = "profile") {
            SettingsSection("Perfil") {
                ProfileContent(
                    settings = settings,
                    onPickPhoto = onPickPhoto,
                    onNameChange = viewModel::setUserName,
                )
            }
        }

        item(key = "accent") {
            SettingsSection("Color de acento") {
                AccentContent(
                    settings = settings,
                    onModeChange = viewModel::setAccentMode,
                    onColorChange = viewModel::setAccentColor,
                )
            }
        }

        item(key = "depth") {
            SettingsSection("Cristal") {
                GlassModeSection(depth = settings.glassDepth, onDepthChange = viewModel::setGlassDepth)
            }
        }

        item(key = "mix") {
            SettingsSection("Mezcla") {
                GlassSegmentedControl(
                    options = listOf("AutoMix IA", "Crossfade"),
                    selectedIndex = settings.mixMode.ordinal,
                    onSelect = { viewModel.setMixMode(MixMode.entries[it]) },
                )
                Spacer(Modifier.height(12.dp))
                if (settings.mixMode == MixMode.AUTOMIX_AI) {
                    AutoMixSection(viewModel)
                } else {
                    Text(
                        text = "Cruce clásico de volumen entre canciones, con duración ajustable.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Deathwish.colors.textSecondary,
                    )
                }
                AnimatedVisibility(visible = settings.mixMode == MixMode.CROSSFADE) {
                    Column {
                        Spacer(Modifier.height(14.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Duración",
                                style = MaterialTheme.typography.titleMedium,
                                color = Deathwish.colors.textPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "${settings.crossfadeSeconds} s",
                                style = MaterialTheme.typography.labelLarge,
                                color = Deathwish.colors.textSecondary,
                            )
                        }
                        GlassSlider(
                            value = settings.crossfadeSeconds.toFloat(),
                            onValueChange = { viewModel.setCrossfadeSeconds(it.roundToInt()) },
                            valueRange = 0f..12f,
                            steps = 11,
                        )
                    }
                }
            }
        }

        item(key = "equalizer") {
            SettingsSection("Ecualizador") {
                EqualizerSection(
                    settings = settings,
                    onEnabledChange = viewModel::setEqEnabled,
                    onOpen = { overlays.equalizerOpen = true },
                )
            }
        }

        item(key = "library") {
            SettingsSection("Biblioteca") {
                Text(
                    text = "Por defecto se muestra toda la música del dispositivo. Elige una carpeta para ver y " +
                        "reproducir solo lo que hay dentro de ella (incluye sus subcarpetas).",
                    style = MaterialTheme.typography.bodySmall,
                    color = Deathwish.colors.textSecondary,
                )
                val musicFolder = settings.musicFolderUri
                if (musicFolder != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Carpeta: " + folderLabel(musicFolder),
                        style = MaterialTheme.typography.labelLarge,
                        color = Deathwish.colors.textPrimary,
                    )
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    GlassCapsuleButton(
                        text = if (musicFolder == null) "Elegir carpeta" else "Cambiar",
                        icon = Icons.Rounded.FolderOpen,
                        onClick = onPickMusicFolder,
                    )
                    if (musicFolder != null) {
                        GlassCapsuleButton(text = "Toda la música", onClick = { viewModel.setMusicFolder(null) })
                    }
                }
            }
        }

        item(key = "lyrics") {
            SettingsSection("Letras") {
                Text(
                    text = "Letras .lrc y .ttml (también palabra por palabra y a dúo), sin conexión. Si el archivo de " +
                        "audio trae la letra incrustada, se usa sola. Elige la carpeta donde están tus archivos " +
                        "de letra (se buscan por el nombre de la canción) o importa uno desde el reproductor.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Deathwish.colors.textSecondary,
                )
                val folder = settings.lyricsFolderUri
                if (folder != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Carpeta: " + folderLabel(folder),
                        style = MaterialTheme.typography.labelLarge,
                        color = Deathwish.colors.textPrimary,
                    )
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    GlassCapsuleButton(
                        text = if (folder == null) "Elegir carpeta" else "Cambiar",
                        icon = Icons.Rounded.FolderOpen,
                        onClick = onPickFolder,
                    )
                    if (folder != null) {
                        GlassCapsuleButton(text = "Quitar", onClick = { viewModel.setLyricsFolder(null) })
                    }
                }
            }
        }

        item(key = "thanks") { SpecialThanks() }
    }
}

@Composable
private fun SettingsSection(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
    ) {
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            color = Deathwish.colors.textSecondary,
            modifier = Modifier.padding(start = 12.dp, bottom = 8.dp),
        )
        GlassCard(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
private fun ProfileContent(
    settings: RemedySettings,
    onPickPhoto: () -> Unit,
    onNameChange: (String) -> Unit,
) {
    // Estado local para que el cursor no salte mientras DataStore escribe.
    var name by remember(settings.loaded) { mutableStateOf(settings.userName) }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ProfileAvatarButton(
            avatarPath = settings.avatarPath,
            onClick = onPickPhoto,
            size = 76.dp,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GlassTextField(
                value = name,
                onValueChange = {
                    name = it.take(32)
                    onNameChange(name)
                },
                placeholder = "Tu nombre",
            )
            GlassCapsuleButton(
                text = "Cambiar foto",
                icon = Icons.Rounded.PhotoCamera,
                onClick = onPickPhoto,
            )
        }
    }
}

@Composable
private fun AccentContent(
    settings: RemedySettings,
    onModeChange: (AccentMode) -> Unit,
    onColorChange: (Int) -> Unit,
) {
    val c = Deathwish.colors

    // Matiz y saturación del selector libre, derivados del color guardado.
    var hue by remember(settings.loaded) { mutableFloatStateOf(hsvOf(settings.accentColorArgb)[0]) }
    var saturation by remember(settings.loaded) { mutableFloatStateOf(hsvOf(settings.accentColorArgb)[1].coerceAtLeast(0.2f)) }

    GlassSegmentedControl(
        options = listOf("Grises", "Color", "Dinámico"),
        selectedIndex = settings.accentMode.ordinal,
        onSelect = { onModeChange(AccentMode.entries[it]) },
    )

    AnimatedVisibility(visible = settings.accentMode == AccentMode.GRAYSCALE) {
        Text(
            text = "Modo Deathwish: interfaz en escala de grises.",
            style = MaterialTheme.typography.bodySmall,
            color = c.textSecondary,
            modifier = Modifier.padding(top = 12.dp),
        )
    }

    AnimatedVisibility(visible = settings.accentMode == AccentMode.DYNAMIC) {
        Text(
            text = "El acento cambia con los colores de la carátula de la canción que suena.",
            style = MaterialTheme.typography.bodySmall,
            color = c.textSecondary,
            modifier = Modifier.padding(top = 12.dp),
        )
    }

    AnimatedVisibility(visible = settings.accentMode == AccentMode.SOLID) {
        Column {
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AccentPresets.forEach { preset ->
                    AccentSwatch(
                        color = preset.color,
                        selected = settings.accentColorArgb == preset.color.toArgb(),
                        onClick = { onColorChange(preset.color.toArgb()) },
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            Text(
                text = "Selector libre",
                style = MaterialTheme.typography.titleSmall,
                color = c.textPrimary,
            )
            Spacer(Modifier.height(10.dp))
            HueBar(
                hue = hue,
                onHueChange = {
                    hue = it
                    onColorChange(Color.hsv(hue, saturation, 1f).toArgb())
                },
            )
            GlassSlider(
                value = saturation,
                onValueChange = {
                    saturation = it
                    onColorChange(Color.hsv(hue, saturation, 1f).toArgb())
                },
                valueRange = 0.2f..1f,
            )
        }
    }
}

@Composable
private fun AccentSwatch(color: Color, selected: Boolean, onClick: () -> Unit) {
    Spacer(
        modifier = Modifier
            .size(38.dp)
            .elasticClickable(onClick = onClick, pressedScale = 0.88f)
            .clip(CircleShape)
            .background(color)
            .border(
                width = if (selected) 3.dp else 1.dp,
                color = if (selected) Color.White else Color.White.copy(alpha = 0.18f),
                shape = CircleShape,
            ),
    )
}

/** Agradecimientos especiales (por ahora solo el equipo de Remedy). */
@Composable
private fun SpecialThanks() {
    SettingsSection("Agradecimientos especiales") {
        val names = listOf("Miko", "Sonnet", "Darky", "Gabriel")
        names.forEachIndexed { index, name ->
            if (index > 0) Spacer(Modifier.height(10.dp))
            Text(
                text = name,
                style = MaterialTheme.typography.titleMedium,
                color = Deathwish.colors.textPrimary,
            )
        }
    }
}

private fun folderLabel(uri: String): String =
    try {
        DocumentsContract.getTreeDocumentId(Uri.parse(uri)).substringAfter(':').ifEmpty { "almacenamiento" }
    } catch (e: Exception) {
        "carpeta elegida"
    }

private fun hsvOf(argb: Int): FloatArray {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(argb, hsv)
    return hsv
}
