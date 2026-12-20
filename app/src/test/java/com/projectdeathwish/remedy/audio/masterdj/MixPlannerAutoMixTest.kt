package com.projectdeathwish.remedy.audio.masterdj

import com.projectdeathwish.remedy.audio.analysis.BeatInfo
import com.projectdeathwish.remedy.audio.analysis.IntroAnalysis
import com.projectdeathwish.remedy.audio.analysis.OutroAnalysis
import com.projectdeathwish.remedy.audio.automix.FittedGrid
import com.projectdeathwish.remedy.audio.automix.MixHints
import com.projectdeathwish.remedy.audio.automix.TransitionStyle
import com.projectdeathwish.remedy.audio.automix.TransitionVerdict
import com.projectdeathwish.remedy.domain.model.MixMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** El veredicto de la IA debe traducirse en el tipo de mezcla correcto. */
class MixPlannerAutoMixTest {

    private val duration = 200_000L

    private fun beat(bpm: Double, ref: Double) = BeatInfo(bpm, 60_000.0 / bpm, ref, 10f)

    private val outro = OutroAnalysis(beat(128.0, 190_000.0), effectiveEndMs = 198_000.0, outroStartMs = 176_000.0)
    private val introSameTempo = IntroAnalysis(beat(128.0, 500.0), firstStrongBeatMs = 500.0)
    private val introOtherTempo = IntroAnalysis(beat(170.0, 500.0), firstStrongBeatMs = 500.0)

    private fun verdict(style: TransitionStyle, score: Float) =
        TransitionVerdict(style, score, "A", "B", "test")

    private fun plan(v: TransitionVerdict?, intro: IntroAnalysis?, mode: MixMode = MixMode.AUTOMIX_AI) =
        MixPlanner.plan(duration, outro, intro, mode, crossfadeSeconds = 6, verdict = v)

    @Test
    fun djBlendWithMatchingTempoBeatmatches() {
        val p = plan(verdict(TransitionStyle.DJ_BLEND, 0.8f), introSameTempo)
        assertEquals(MixPlan.Kind.BEATMATCH, p.kind)
    }

    @Test
    fun djBlendWithoutTempoMatchFallsBackToShortCrossfade() {
        val p = plan(verdict(TransitionStyle.DJ_BLEND, 0.8f), introOtherTempo)
        assertEquals(MixPlan.Kind.CROSSFADE, p.kind)
        assertEquals(6_000L, p.mixDurationMs)
    }

    @Test
    fun smoothFadeLengthGrowsWithScore() {
        val low = plan(verdict(TransitionStyle.SMOOTH_FADE, 0.40f), null)
        val high = plan(verdict(TransitionStyle.SMOOTH_FADE, 0.65f), null)
        assertEquals(MixPlan.Kind.CROSSFADE, low.kind)
        assertTrue(low.mixDurationMs in 4_000L..7_000L)
        assertTrue(high.mixDurationMs > low.mixDurationMs)
    }

    @Test
    fun dipIsShortAndEndsWhereTheSongEnds() {
        val p = plan(verdict(TransitionStyle.DIP, 0.2f), null)
        assertEquals(MixPlan.Kind.DIP, p.kind)
        assertEquals(2_000L, p.mixDurationMs)
        assertEquals(198_000L, p.mixEndMs)
        assertEquals(0L, p.incomingStartMs)
        assertEquals(1f, p.incomingSpeed, 0f)
    }

    @Test
    fun dipOnATinySongDoesNotGoNegative() {
        val p = MixPlanner.dip(durationMs = 1_000L, effectiveEndMs = null)
        assertTrue(p.mixStartMs >= 0L)
        assertTrue(p.mixDurationMs > 0L)
    }

    @Test
    fun withoutVerdictKeepsClassicBehaviour() {
        assertEquals(MixPlan.Kind.BEATMATCH, plan(null, introSameTempo).kind)
        val noTempo = plan(null, introOtherTempo)
        assertEquals(MixPlan.Kind.CROSSFADE, noTempo.kind)
        assertEquals(MixPlanner.FALLBACK_CROSSFADE_MS, noTempo.mixDurationMs)
    }

    @Test
    fun classicCrossfadeModeIgnoresTheVerdict() {
        val p = plan(verdict(TransitionStyle.DIP, 0.1f), introSameTempo, MixMode.CROSSFADE)
        assertEquals(MixPlan.Kind.CROSSFADE, p.kind)
        assertEquals(6_000L, p.mixDurationMs)
    }

    @Test
    fun onlyDjBlendOrNoVerdictNeedsTheIntroAnalysis() {
        assertTrue(MixPlanner.needsIntro(null))
        assertTrue(MixPlanner.needsIntro(verdict(TransitionStyle.DJ_BLEND, 0.8f)))
        assertFalse(MixPlanner.needsIntro(verdict(TransitionStyle.SMOOTH_FADE, 0.5f)))
        assertFalse(MixPlanner.needsIntro(verdict(TransitionStyle.DIP, 0.2f)))
    }

    @Test
    fun dipCurvesBarelyOverlap() {
        assertEquals(1f, MixCurves.dipOutGain(0f), 1e-6f)
        assertEquals(0f, MixCurves.dipOutGain(1f), 1e-6f)
        assertEquals(0f, MixCurves.dipInGain(0f), 1e-6f)
        assertEquals(1f, MixCurves.dipInGain(1f), 1e-6f)
        // Hacia la mitad los dos van por debajo de -10 dB (~0,32)
        assertTrue(MixCurves.dipOutGain(0.5f) < 0.32f)
        assertTrue(MixCurves.dipInGain(0.5f) < 0.32f)
        // Nunca suenan los dos fuertes a la vez
        for (i in 0..100) {
            val t = i / 100f
            assertTrue(MixCurves.dipOutGain(t) + MixCurves.dipInGain(t) <= 1.05f)
        }
    }

    @Test
    fun modelHintsStartTheMixOnTheDownbeatAndUseTheirGrid() {
        // Beat This!: 128 BPM, pulso de referencia cerca del final; outro de LinkSeg/Demucs en un tiempo fuerte (176 000 ms)
        val period = 60_000.0 / 128.0
        val outGrid = FittedGrid(128.0, period, 176_000.0 + 8 * period, 30)
        val inGrid = FittedGrid(128.0, period, 480.0, 30)
        val hints = MixHints(outGrid, inGrid, outroStartMs = 176_000.0 + period * 0.25, firstStrongBeatMs = 480.0)
        val legacyOutro = OutroAnalysis(beat(127.0, 100.0), effectiveEndMs = 198_000.0, outroStartMs = null)
        val p = MixPlanner.plan(
            duration, hints.applyTo(legacyOutro), hints.toIntro(), MixMode.AUTOMIX_AI, 6,
            verdict(TransitionStyle.DJ_BLEND, 0.8f),
            earliestStartMs = hints.earliestStartMs(duration),
        )
        assertEquals(MixPlan.Kind.BEATMATCH, p.kind)
        assertEquals(176_000.0, p.mixStartMs.toDouble(), 2.0)
        // sin la rejilla de los modelos, el clásico no puede salirse de su ventana de 15 s
        val classic = MixPlanner.plan(
            duration, hints.applyTo(legacyOutro), hints.toIntro(), MixMode.AUTOMIX_AI, 6, verdict(TransitionStyle.DJ_BLEND, 0.8f),
        )
        assertTrue(classic.mixStartMs >= 185_000L)
        assertEquals(1.0, p.incomingSpeed.toDouble(), 0.001)
    }
}
