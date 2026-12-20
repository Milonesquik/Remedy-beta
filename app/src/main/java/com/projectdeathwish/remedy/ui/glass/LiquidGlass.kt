package com.projectdeathwish.remedy.ui.glass

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Density
import kotlin.math.min

/**
 * Shader AGSL "Liquid Glass" (Android 13+).
 * - Refracción: cerca del borde (el "bisel") lo que hay detrás se desplaza con un perfil suave. La intensidad
 *   es el uniform `depth`, que es el slider de Ajustes (0 = vidrio sin distorsión, 1 = máxima).
 * - Lupa: `zoom` amplía ligeramente lo del centro (la lente de los selectores).
 * - Dispersión cromática: R, G y B se muestrean con un desplazamiento algo distinto, más cuanto más refracta.
 * - Brillo especular real en el borde (luz desde arriba a la izquierda) y un contorno fino de vidrio, más claro del lado
 *   de la luz (uniform `px` = píxeles por dp, para que la línea mida lo mismo en cualquier pantalla).
 * - El contorno NO es un blanco fijo: lo ilumina el material que hay junto a la burbuja. Se muestrea el contenido justo
 *   dentro del borde y su claridad y color modulan el brillo del contorno y un halo de luz que entra por el bisel.
 */
private const val LIQUID_GLASS_AGSL = """
uniform shader content;
uniform float2 size;
uniform float radius;
uniform float depth;
uniform float bezel;
uniform float zoom;
uniform float px;

half4 main(float2 fragCoord) {
    float2 halfSize = size * 0.5;
    float2 p = fragCoord - halfSize;
    float2 q = abs(p) - (halfSize - float2(radius));
    float sdf = length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - radius;
    float inside = -sdf;

    float2 n;
    if (q.x > 0.0 && q.y > 0.0) {
        n = normalize(sign(p) * q);
    } else if (q.x > q.y) {
        n = float2(sign(p.x), 0.0);
    } else {
        n = float2(0.0, sign(p.y));
    }

    // Perfil del bisel: 1 en el borde, 0 hacia dentro
    float t = clamp(1.0 - inside / bezel, 0.0, 1.0);
    float bend = t * t * (3.0 - 2.0 * t);
    float2 offset = n * bend * depth * bezel * 1.35;

    // Lupa en el interior (se desvanece hacia el borde)
    float2 base = halfSize + p * (1.0 - zoom * depth * (1.0 - bend));

    float ca = 0.02 + 0.06 * depth;
    float2 maxC = size - float2(1.0);
    float2 cR = clamp(base - offset * (1.0 + ca), float2(0.0), maxC);
    float2 cG = clamp(base - offset, float2(0.0), maxC);
    float2 cB = clamp(base - offset * (1.0 - ca), float2(0.0), maxC);
    half4 sr = content.eval(cR);
    half4 sg = content.eval(cG);
    half4 sb = content.eval(cB);
    float3 col = float3(sr.r, sg.g, sb.b);

    float2 lightDir = normalize(float2(-0.55, -0.83));
    float facing = max(dot(n, lightDir), 0.0);
    float rim = 1.0 - smoothstep(0.0, bezel * 0.5, inside);

    // El material de al lado: un poco hacia dentro del borde, SIN refractar. Su color y su claridad iluminan el
    // contorno (sobre fondo claro el borde brilla más y toma su tono; sobre fondo oscuro casi no brilla).
    float4 nb = float4(content.eval(clamp(fragCoord - n * (6.0 * px), float2(0.0), maxC)));
    float nbLum = dot(nb.rgb, float3(0.299, 0.587, 0.114));
    float nbMax = max(max(nb.r, nb.g), nb.b);
    float3 tint = nb.rgb / max(nbMax, 0.10);
    float3 rimTone = mix(float3(1.0), tint, 0.6);
    float gain = 0.45 + 1.15 * sqrt(clamp(nbLum, 0.0, 1.0));

    float spec = pow(facing, 2.5) * rim * (0.12 + 0.45 * depth) * gain;
    // Contorno de vidrio: una línea fina (~1 dp) pegada al borde, más clara del lado que da a la luz y casi
    // imperceptible del opuesto, más una banda interior muy tenue. Todo lo ilumina el material de al lado.
    float lit = 0.5 + 0.5 * dot(n, lightDir);
    float edge = 1.0 - smoothstep(0.0, 1.1 * px, inside);
    float rimLine = edge * (0.07 + 0.17 * lit) * gain;
    float band = smoothstep(0.0, 1.0 * px, inside) * (1.0 - smoothstep(1.1 * px, 4.0 * px, inside)) * 0.035 * (0.4 + 0.6 * lit) * gain;
    // Luz que se cuela por el bisel: el propio color del material al lado se refleja hacia dentro del borde
    float halo = rim * rim * (0.05 + 0.20 * lit) * (0.25 + 1.4 * nbLum) * (0.4 + depth);
    col += rimTone * (spec + rimLine + band) + nb.rgb * halo;

    return half4(col.r, col.g, col.b, 1.0);
}
"""

/** Esmerilado (0..1) que el tema provee desde Ajustes: desenfoque extra de las burbujas, además de la refracción. */
val LocalGlassFrost = staticCompositionLocalOf { 0f }

/** Intensidad máxima real del shader: el 100 % del ajustador equivale a este valor (más arriba se rompe). */
const val GlassMaxDepth = 0.4f

/** Desenfoque extra (dp) con el esmerilado al máximo. */
private const val FrostMaxBlurDp = 44f

/** Saturación extra del fondo desenfocado con el esmerilado al máximo (el vidrio esmerilado de HyperOS avívalo). */
private const val FrostSaturationBoost = 0.5f

/** Radio de esquina (en px) de la forma de la superficie, para que el shader siga su contorno. */
typealias GlassRadius = (size: Size, density: Density) -> Float

/**
 * Pinta lo que hay detrás de la superficie refractado por el shader. Debe ir justo después del `clip`.
 *
 * Qué se refracta (en este orden, cada capa encima de la anterior):
 * 1. [underlay]: un color de base (para zonas donde no hay nada grabado).
 * 2. El fondo de la pantalla ([LocalBackdrop]) si [useScreen] es true.
 * 3. [overlay]: una capa local, p. ej. la barra con sus iconos, para que la lente distorsione sus propias etiquetas.
 *
 * Una superficie que vive DENTRO del anfitrión del fondo no debe usar la pantalla ([useScreen] = false): se
 * grabaría a sí misma. Sin Android 13 o sin nada que refractar devuelve el modificador sin cambios.
 */
@Composable
fun Modifier.liquidGlass(
    depth: Float,
    overlay: BackdropState? = null,
    useScreen: Boolean = true,
    underlay: Color = Color.Transparent,
    zoom: Float = 0f,
    blurDp: Float = 2f,
    /** false para la lente que se desliza: siempre es liquid glass puro, el esmerilado no le afecta. */
    frostable: Boolean = true,
    /** false = no graba ni dibuja nada (la lente oculta no cuesta nada, pero no se destruye ni se vuelve a crear). */
    active: Boolean = true,
    radius: GlassRadius,
): Modifier {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return this
    val screen = if (useScreen) LocalBackdrop.current else null
    if (screen == null && overlay == null) return this
    val frost = if (frostable) LocalGlassFrost.current.coerceIn(0f, 1f) else 0f
    val saturation = 1f + frost * FrostSaturationBoost
    return liquidGlassApi33(screen, overlay, underlay, depth, zoom, blurDp + frost * FrostMaxBlurDp, saturation, active, radius)
}

/** ¿Tiene sentido refractar aquí? (hay Android 13+ y algo detrás que distorsionar) */
@Composable
fun canRefract(overlay: BackdropState? = null, useScreen: Boolean = true): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ((useScreen && LocalBackdrop.current != null) || overlay != null)

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun Modifier.liquidGlassApi33(
    screen: BackdropState?,
    overlay: BackdropState?,
    underlay: Color,
    depth: Float,
    zoom: Float,
    blurDp: Float,
    saturation: Float,
    active: Boolean,
    radius: GlassRadius,
): Modifier {
    val glassLayer = rememberGraphicsLayer()
    val shader = remember { RuntimeShader(LIQUID_GLASS_AGSL) }
    val holder = remember { EffectHolder() }
    var origin by remember { mutableStateOf(Offset.Zero) }

    return this
        .onGloballyPositioned { origin = it.positionInRoot() }
        .drawBehind {
            if (!active) return@drawBehind
            glassLayer.clip = true
            glassLayer.record {
                if (underlay.alpha > 0f) drawRect(underlay)
                if (screen != null) {
                    val relative = origin - screen.origin
                    translate(left = -relative.x, top = -relative.y) { drawLayer(screen.layer) }
                }
                if (overlay != null) {
                    val relative = origin - overlay.origin
                    translate(left = -relative.x, top = -relative.y) { drawLayer(overlay.layer) }
                }
            }
            val cornerPx = min(radius(size, this), min(size.width, size.height) / 2f)
            holder.update(glassLayer, shader, size, cornerPx, depth, zoom, blurDp, saturation, density)
            drawLayer(glassLayer)
        }
}

/** Reconstruye el RenderEffect solo cuando cambian tamaño, radio o parámetros (no en cada frame). */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class EffectHolder {
    private var width = -1f
    private var height = -1f
    private var radius = -1f
    private var depth = -1f
    private var zoom = -1f
    private var blur = -1f
    private var saturation = -1f

    fun update(
        layer: GraphicsLayer,
        shader: RuntimeShader,
        size: Size,
        cornerPx: Float,
        depthValue: Float,
        zoomValue: Float,
        blurDp: Float,
        saturationValue: Float,
        density: Float,
    ) {
        if (size.width == width && size.height == height && cornerPx == radius &&
            depthValue == depth && zoomValue == zoom && blurDp == blur && saturationValue == saturation
        ) {
            return
        }
        width = size.width
        height = size.height
        radius = cornerPx
        depth = depthValue
        zoom = zoomValue
        blur = blurDp
        saturation = saturationValue

        val bezel = min(min(size.width, size.height) / 2f, 26f * density)
        shader.setFloatUniform("size", size.width, size.height)
        shader.setFloatUniform("radius", cornerPx)
        shader.setFloatUniform("depth", depthValue.coerceIn(0f, 1f))
        shader.setFloatUniform("bezel", bezel)
        shader.setFloatUniform("zoom", zoomValue)
        shader.setFloatUniform("px", density)

        val blurPx = blurDp * density
        val refraction = RenderEffect.createRuntimeShaderEffect(shader, "content")
        // Primero el desenfoque, luego la saturación y al final la refracción actúa sobre el resultado
        var inner: RenderEffect? = if (blurPx > 0.5f) {
            RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
        } else {
            null
        }
        if (saturationValue > 1.01f) {
            val matrix = ColorMatrix().apply { setSaturation(saturationValue) }
            val vivid = RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(matrix))
            inner = if (inner != null) RenderEffect.createChainEffect(vivid, inner) else vivid
        }
        layer.renderEffect = (
            if (inner != null) RenderEffect.createChainEffect(refraction, inner) else refraction
            ).asComposeRenderEffect()
    }
}

/** Grano fino (AGSL): ruido estático en blanco; la opacidad la pone el esmerilado. */
private const val FROST_GRAIN_AGSL = """
half4 main(float2 p) {
    float n = fract(sin(dot(floor(p), float2(12.9898, 78.233))) * 43758.5453);
    return half4(n * 0.12);
}
"""

/**
 * Textura del esmerilado: un grano muy fino sobre el cristal, como el vidrio texturizado. Solo existe con el
 * esmerilado activo (Frost); en Liquid Glass no se dibuja nada. Va después del tinte.
 */
@Composable
fun Modifier.frostGrain(): Modifier {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return this
    val frost = LocalGlassFrost.current.coerceIn(0f, 1f)
    if (frost < 0.02f) return this
    return frostGrainApi33(frost)
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun Modifier.frostGrainApi33(frost: Float): Modifier {
    val brush = remember { ShaderBrush(RuntimeShader(FROST_GRAIN_AGSL)) }
    return this.drawBehind { drawRect(brush = brush, alpha = frost) }
}
