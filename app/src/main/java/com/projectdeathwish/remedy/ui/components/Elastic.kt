package com.projectdeathwish.remedy.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.projectdeathwish.remedy.ui.theme.Deathwish

/**
 * Respuesta táctil elástica: al presionar el elemento se comprime con un resorte y al soltar rebota.
 * Sin ripple; el rebote es el feedback.
 */
@Composable
fun Modifier.elasticClickable(
    onClick: () -> Unit,
    enabled: Boolean = true,
    pressedScale: Float = 0.94f,
    role: Role? = Role.Button,
): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = 0.62f,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "elasticScale",
    )
    return this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            role = role,
            onClick = onClick,
        )
}

@Composable
fun GlassIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    tint: Color = Deathwish.colors.textPrimary,
) {
    GlassSurface(
        modifier = modifier
            .size(size)
            .elasticClickable(onClick = onClick),
        shape = CircleShape,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier
                .align(Alignment.Center)
                .size(size * 0.55f),
        )
    }
}

/** Botón en cápsula. `filled = true` lo rellena con el color de acento. */
@Composable
fun GlassCapsuleButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    filled: Boolean = false,
) {
    val c = Deathwish.colors
    val foreground = if (filled) c.onAccent else c.textPrimary
    GlassSurface(
        modifier = modifier
            .height(44.dp)
            .elasticClickable(onClick = onClick),
        shape = CircleShape,
    ) {
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .then(if (filled) Modifier.background(c.accent) else Modifier)
                .padding(horizontal = if (text.isBlank()) 14.dp else 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = foreground, modifier = Modifier.size(18.dp))
            }
            if (text.isNotBlank()) {
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelLarge,
                    color = foreground,
                    maxLines = 1,
                )
            }
        }
    }
}

/** Chip en cápsula para filtros. */
@Composable
fun GlassChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Deathwish.colors
    val background by animateColorAsState(
        targetValue = if (selected) c.accent else Color.Transparent,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "chipBackground",
    )
    GlassSurface(
        modifier = modifier
            .height(36.dp)
            .elasticClickable(onClick = onClick),
        shape = CircleShape,
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .background(background)
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) c.onAccent else c.textPrimary,
                maxLines = 1,
            )
        }
    }
}

/** Interruptor en cápsula: la perilla se estira al presionar y rebota al soltar. */
@Composable
fun GlassSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val c = Deathwish.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()

    val trackWidth = 54.dp
    val trackHeight = 32.dp
    val inset = 3.dp

    val trackColor by animateColorAsState(
        targetValue = if (checked) c.accent else Color.White.copy(alpha = 0.16f),
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "switchTrack",
    )
    val thumbWidth by animateDpAsState(
        targetValue = if (pressed) 32.dp else 26.dp,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow),
        label = "switchThumbWidth",
    )
    val thumbX by animateDpAsState(
        targetValue = if (checked) trackWidth - inset - thumbWidth else inset,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "switchThumbX",
    )

    Box(
        modifier = modifier
            .size(trackWidth, trackHeight)
            .clip(CircleShape)
            .background(trackColor)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                interactionSource = interaction,
                indication = null,
                onValueChange = onCheckedChange,
            ),
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbX)
                .align(Alignment.CenterStart)
                .size(thumbWidth, 26.dp)
                .clip(CircleShape)
                .background(if (checked) c.onAccent else Color.White),
        )
    }
}

/**
 * Selector segmentado en cápsula: la píldora se desliza y también se puede arrastrar. Al tocar o arrastrar
 * aparece una lente de cristal más alta que el control que se desliza y desaparece al elegir.
 */
@Composable
fun GlassSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Deathwish.colors
    SlidingSelector(
        count = options.size,
        selectedIndex = selectedIndex,
        onSelect = onSelect,
        pillColor = c.accent.copy(alpha = 0.22f),
        contentPadding = 4.dp,
        // Está dentro de una pantalla: la lente refracta el propio control (marco, píldora y etiquetas)
        lensUseScreen = false,
        lensUnderlay = Color(0xFF1B1B1F),
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp),
        track = {
            GlassSurface(
                modifier = Modifier.matchParentSize(),
                shape = CircleShape,
            ) {}
        },
    ) { index, highlighted ->
        val tint by animateColorAsState(
            targetValue = if (highlighted) c.textPrimary else c.textSecondary,
            animationSpec = tween(durationMillis = 200),
            label = "segmentTint",
        )
        Text(
            text = options[index],
            style = MaterialTheme.typography.labelMedium,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Slider horizontal del tema: pista con acento y perilla que, al ajustar, se vuelve una burbuja de liquid glass. */
@Composable
fun GlassSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    enabled: Boolean = true,
) {
    LiquidSlider(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        valueRange = valueRange,
        steps = steps,
        enabled = enabled,
    )
}
