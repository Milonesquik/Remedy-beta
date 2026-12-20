package com.projectdeathwish.remedy.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.projectdeathwish.remedy.ui.theme.Deathwish
import java.io.File

/**
 * Carátula provisional en escala de grises (hasta que existan carátulas reales del MediaStore).
 * El `seed` hace que cada elemento tenga un degradado distinto pero estable.
 */
@Composable
fun CoverPlaceholder(
    seed: Int,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(16.dp),
    icon: ImageVector = Icons.Rounded.MusicNote,
) {
    val brush = remember(seed) {
        val a = 0.20f + ((seed * 53) % 17) / 100f
        val b = 0.07f + ((seed * 31) % 11) / 100f
        val light = Color(a, a, a + 0.02f)
        val dark = Color(b, b, b + 0.02f)
        if (seed % 2 == 0) Brush.linearGradient(listOf(light, dark)) else Brush.linearGradient(listOf(dark, light))
    }
    Box(
        modifier = modifier
            .clip(shape)
            .background(brush)
            .border(0.5.dp, Color.White.copy(alpha = 0.10f), shape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.35f),
            modifier = Modifier.fillMaxSize(0.38f),
        )
    }
}

/** Botón circular de perfil (esquina superior derecha): foto elegida o icono por defecto. */
@Composable
fun ProfileAvatarButton(
    avatarPath: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
) {
    GlassSurface(
        modifier = modifier
            .sharedAvatar() // elemento compartido: debe ir antes de size/clip
            .size(size)
            .elasticClickable(onClick = onClick),
        shape = CircleShape,
    ) {
        if (avatarPath != null) {
            AsyncImage(
                model = File(avatarPath),
                contentDescription = "Perfil",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.Person,
                contentDescription = "Perfil",
                tint = Deathwish.colors.textPrimary,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(size * 0.55f),
            )
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.headlineMedium,
        color = Deathwish.colors.textPrimary,
        modifier = modifier
            .padding(horizontal = 20.dp)
            .padding(top = 24.dp, bottom = 12.dp),
    )
}
