package com.projectdeathwish.remedy.audio.automix

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lógica pura de los tres modelos: frontends, troceado, posprocesado, Demucs con un "modelo" falso y el asesor. */
class AutoMixModelsTest {

    // ---------------------------------------------------------------- FFT / STFT / mel

    @Test
    fun fftMatchesNaiveDft() {
        val n = 64
        val x = FloatArray(n) { (sin(2 * PI * 5 * it / n) + 0.5 * cos(2 * PI * 11 * it / n) + 0.1 * it / n).toFloat() }
        val re = x.copyOf()
        val im = FloatArray(n)
        Fft(n).transform(re, im)
        for (k in 0 until n) {
            var sr = 0.0
            var si = 0.0
            for (t in 0 until n) {
                sr += x[t] * cos(2 * PI * k * t / n)
                si -= x[t] * sin(2 * PI * k * t / n)
            }
            assertEquals("re[$k]", sr, re[k].toDouble(), 1e-3)
            assertEquals("im[$k]", si, im[k].toDouble(), 1e-3)
        }
    }

    @Test
    fun stftPeaksAtTheToneBin() {
        val rate = 22_050
        val tone = FloatArray(rate) { sin(2 * PI * 1000 * it / rate).toFloat() }
        val stft = Stft(1024, 441, Stft.hannPeriodic(1024))
        var frames = 0
        stft.magnitudes(tone, tone.size) { f, mag ->
            frames++
            if (f == 10) {
                val peak = mag.indices.maxByOrNull { mag[it] }!!
                assertEquals(1000.0 * 1024 / rate, peak.toDouble(), 1.0)
            }
        }
        assertEquals(1 + tone.size / 441, frames)
    }

    @Test
    fun beatFrontendShapeAndSilence() {
        val fb = FloatArray(513 * 128) { 1f / 513 }
        val fe = BeatFrontend(fb)
        val out = fe.compute(FloatArray(22_050), 22_050)
        assertEquals((1 + 22_050 / 441) * 128, out.size)
        assertTrue(out.all { it == 0f }) // log1p(0) = 0
        val loud = fe.compute(FloatArray(22_050) { sin(2 * PI * 440 * it / 22_050).toFloat() }, 22_050)
        assertTrue(loud.max() > 1f)
    }

    @Test
    fun htkMelFilterbankIsTriangularAndNonNegative() {
        val fb = MelFilters.htk(1024, 64, 22_050, 0.0, 11_025.0)
        assertEquals(513 * 64, fb.size)
        assertTrue(fb.all { it >= 0f && it <= 1.0001f })
        // Cada filtro tiene algún peso
        for (m in 0 until 64) assertTrue("mel $m vacío", (0 until 513).any { fb[it * 64 + m] > 0f })
    }

    // ---------------------------------------------------------------- Beat This!: troceado y posprocesado

    @Test
    fun chunkPlanCoversEveryFrameExactlyOnce() {
        for (total in listOf(1, 100, 1488, 1489, 5000, 15_000)) {
            val covered = IntArray(total)
            for (c in BeatChunks.plan(total)) for (f in c.keepFrom until c.keepTo) covered[f]++
            assertTrue("total=$total", covered.all { it == 1 })
        }
    }

    @Test
    fun stitchingWithAFakeModelReproducesTheFrameIndex() {
        // "Modelo" falso: el logit de cada fotograma es su primer valor de entrada (que ponemos = índice global)
        val total = 4000
        val mels = 4
        val spec = FloatArray(total * mels) { (it / mels).toFloat() + 1f }
        val (beat, down) = BeatChunks.run(spec, total, mels) { input ->
            val b = FloatArray(BeatChunks.LENGTH) { input[it * mels] }
            b to FloatArray(BeatChunks.LENGTH) { -input[it * mels] }
        }
        for (f in 0 until total) {
            assertEquals(f + 1f, beat[f], 0f)
            assertEquals(-(f + 1f), down[f], 0f)
        }
    }

    @Test
    fun peaksPickLocalMaximaAndMergeNeighbours() {
        val logits = FloatArray(60) { -5f }
        logits[10] = 4f
        logits[30] = 3f; logits[31] = 3f // meseta: un solo pico
        logits[50] = 2f; logits[51] = 1f // vecinos a 1 fotograma: se funden
        val p = BeatPostProcessor.peaks(logits)
        assertEquals(3, p.size)
        assertEquals(10.0, p[0], 0.0)
        assertEquals(30.0, p[1], 0.0)
        assertEquals(50.0, p[2], 0.0)
    }

    @Test
    fun postProcessorGivesMillisecondsAndSnapsDownbeats() {
        val beat = FloatArray(400) { -5f }
        val down = FloatArray(400) { -5f }
        for (i in 0 until 400 step 25) beat[i] = 5f // 0,5 s = 120 BPM
        for (i in 0 until 400 step 100) down[i + 1] = 5f // un fotograma desfasado: debe pegarse al pulso
        val r = BeatPostProcessor.toResult(beat, down)
        assertEquals(16, r.beatsMs.size)
        assertEquals(500, r.beatsMs[1] - r.beatsMs[0])
        assertEquals(listOf(0, 2000, 4000, 6000), r.downbeatsMs)
        assertTrue(r.downbeatsMs.all { it in r.beatsMs })
        assertEquals(120f, BeatMath.bpm(r.beatsMs), 0.5f)
        assertEquals(4, BeatMath.beatsPerBar(r.beatsMs, r.downbeatsMs))
    }

    @Test
    fun noPositiveLogitsMeansNoBeats() {
        val r = BeatPostProcessor.toResult(FloatArray(100) { -1f }, FloatArray(100) { -1f })
        assertTrue(r.beatsMs.isEmpty() && r.downbeatsMs.isEmpty())
    }

    // ---------------------------------------------------------------- rejilla de pulsos

    @Test
    fun fitGridRecoversPeriodAndPhaseDespiteJitterAndGaps() {
        val period = 468.75 // 128 BPM
        val beats = (0 until 120).filter { it != 40 && it != 41 }.map { (1000 + it * period + (if (it % 2 == 0) 6 else -6)).toInt() }
        val g = BeatMath.fitGrid(beats, 0, 200_000, refAtEnd = true)!!
        assertEquals(period, g.periodMs, 0.5)
        assertEquals(128.0, g.bpm, 0.2)
        val last = 1000 + 119 * period
        assertEquals(last, g.refBeatMs, 3.0)
        assertNull(BeatMath.fitGrid(beats, 0, 2_000, true)) // muy pocos pulsos
    }

    // ---------------------------------------------------------------- remuestreo

    @Test
    fun streamResamplerKeepsDurationAndDcLevel() {
        val src = FloatArray(48_000) { 0.5f }
        val out = Resampler.resample(src, src.size, 48_000, 22_050)
        assertTrue(abs(out.size - 22_050) <= 2)
        assertTrue(out.drop(2).dropLast(2).all { abs(it - 0.5f) < 1e-4f })
        assertEquals(10, Resampler.resample(FloatArray(10), 10, 44_100, 44_100).size)
    }

    // ---------------------------------------------------------------- Demucs con un "modelo" falso

    @Test
    fun segmentStartsCoverTheAudio() {
        val seg = DemucsEngine.SEGMENT
        assertEquals(listOf(0), DemucsEngine.segmentStarts(1000, 0f).toList())
        assertEquals(listOf(0, seg), DemucsEngine.segmentStarts(seg * 2, 0f).toList())
        for (total in listOf(seg + 1, seg * 3 + 17, 1_058_400)) {
            for (overlap in listOf(0f, 0.25f)) {
                val starts = DemucsEngine.segmentStarts(total, overlap)
                assertEquals(0, starts.first())
                assertTrue(starts.last() + seg >= total)
                assertTrue(starts.toList().zipWithNext().all { (a, b) -> b - a <= seg })
            }
        }
    }

    /** Falso Demucs: reparte la mezcla a partes iguales entre los 4 stems (su suma debe dar la mezcla). */
    private fun fakeSeparator() = DemucsEngine { input ->
        val s = DemucsEngine.SEGMENT
        val out = FloatArray(4 * 2 * s)
        for (stem in 0 until 4) for (ch in 0 until 2) for (i in 0 until s) out[(stem * 2 + ch) * s + i] = input[ch * s + i] / 4f
        out
    }

    @Test
    fun separationSumsBackToTheMixWithAndWithoutOverlap() {
        val n = (DemucsEngine.SEGMENT * 2.3).toInt()
        val l = FloatArray(n) { (0.3 * sin(2 * PI * 220 * it / 44_100)).toFloat() }
        val r = FloatArray(n) { (0.2 * sin(2 * PI * 330 * it / 44_100)).toFloat() }
        for (overlap in listOf(0f, 0.25f)) {
            val st = fakeSeparator().separate(l, r, overlap)!!
            assertEquals(n, st.size)
            var maxErr = 0f
            for (i in 0 until n) {
                val sum = st.drums[i] + st.bass[i] + st.other[i] + st.vocals[i]
                maxErr = maxOf(maxErr, abs(sum - 0.5f * (l[i] + r[i])))
            }
            assertTrue("overlap=$overlap err=$maxErr", maxErr < 1e-3f)
        }
    }

    @Test
    fun silentInputGivesSilentStemsWithoutNaN() {
        val n = DemucsEngine.SEGMENT
        val st = fakeSeparator().separate(FloatArray(n), FloatArray(n))!!
        assertTrue(st.vocals.all { it == 0f })
    }

    @Test
    fun separationCanBeCancelled() {
        val n = DemucsEngine.SEGMENT * 2
        assertNull(fakeSeparator().separate(FloatArray(n) { 0.1f }, FloatArray(n) { 0.1f }, 0f) { false })
    }

    @Test
    fun stemAnalysisFindsWhereTheVoiceStops() {
        val rate = 44_100
        val n = rate * 10
        fun tone(from: Int, to: Int, amp: Float) = FloatArray(n) { if (it in from until to) (amp * sin(2 * PI * 300 * it / rate)).toFloat() else 0f }
        val vocals = tone(0, rate * 6, 0.3f) // canta 6 s
        val drums = tone(0, n, 0.1f)
        val silent = FloatArray(n)
        val stems = Stems(drums, silent, silent, vocals)
        val mix = FloatArray(n) { drums[it] + vocals[it] }
        val w = StemAnalysis.describe(stems, mix, rate, startMs = 100_000)
        assertEquals(106_000.0, w.vocalLastMs!!.toDouble(), 600.0)
        assertEquals(100_000, w.vocalFirstMs)
        assertEquals(0.6f, w.vocalActive, 0.06f)
        assertTrue(w.vocals > w.drums && w.bass == 0f)
        assertEquals(1f, w.drums + w.bass + w.vocals + w.other, 1e-4f)
        assertEquals(110_000, w.endMs)
    }

    // ---------------------------------------------------------------- LinkSeg

    private fun logitsFor(labels: List<Int>): FloatArray {
        val out = FloatArray(labels.size * 7) { -4f }
        for ((i, l) in labels.withIndex()) out[i * 7 + l] = 4f
        return out
    }

    @Test
    fun structureDecoderBuildsLabelledSections() {
        val beats = (0 until 96).map { it * 500 } // 96 pulsos
        val labels = List(16) { SegmentLabel.INTRO.ordinal } + List(32) { SegmentLabel.VERSE.ordinal } +
            List(32) { SegmentLabel.CHORUS.ordinal } + List(16) { SegmentLabel.OUTRO.ordinal }
        val bound = FloatArray(95)
        bound[15] = 0.9f; bound[47] = 0.8f; bound[79] = 0.95f
        val seg = StructureDecoder.decode(beats, bound, logitsFor(labels), 48_000)
        assertEquals(listOf(SegmentLabel.INTRO, SegmentLabel.VERSE, SegmentLabel.CHORUS, SegmentLabel.OUTRO), seg.map { it.label })
        assertEquals(0, seg[0].startMs)
        assertEquals(8_000, seg[1].startMs)
        assertEquals(40_000, seg[3].startMs)
        assertEquals(48_000, seg.last().endMs)
        assertTrue(seg.zipWithNext().all { (a, b) -> a.endMs == b.startMs })
    }

    @Test
    fun structureDecoderRejectsImplausibleOutput() {
        val beats = (0 until 64).map { it * 500 }
        // sin fronteras → una sola sección → se descarta
        assertTrue(StructureDecoder.decode(beats, FloatArray(63), logitsFor(List(64) { 1 }), 32_000).isEmpty())
        // fronteras pegadas (a menos de 8 pulsos) → se quedan las más fuertes y no alcanza → vacío
        val noisy = FloatArray(63).also { it[20] = 0.9f; it[22] = 0.8f }
        assertTrue(StructureDecoder.decode(beats, noisy, logitsFor(List(64) { 1 }), 32_000).isEmpty())
        // tamaños incoherentes
        assertTrue(StructureDecoder.decode(beats, FloatArray(5), FloatArray(7), 32_000).isEmpty())
    }

    @Test
    fun structureFrontendWindowsHaveTheRightShape() {
        val fe = StructureFrontend()
        val mono = FloatArray(22_050 * 4) { sin(2 * PI * 440 * it / 22_050).toFloat() }
        val db = fe.melDb(mono, mono.size)
        assertEquals((1 + mono.size / 256) * 64, db.size)
        val w = fe.beatWindows(db, listOf(0, 1000, 3900))
        assertEquals(3 * 64 * 64, w.size)
        assertTrue(w.any { it == StructureFrontend.FLOOR_DB }) // la ventana del pulso 0 se sale por la izquierda
    }

    // ---------------------------------------------------------------- política de dispositivo

    private fun specs(ram: Double = 7.6e9, cores: Int = 8, sdk: Int = 34) = DeviceSpecs(ram.toLong(), cores, sdk, null)

    @Test
    fun deviceTierPolicy() {
        assertEquals(DeviceTier.POWERFUL, DeviceTierPolicy.classify(specs(), null).tier)
        assertEquals(DeviceTier.POWERFUL, DeviceTierPolicy.classify(specs(ram = 11.5e9), 0.4).tier)
        assertEquals(DeviceTier.LIMITED, DeviceTierPolicy.classify(specs(ram = 5.6e9), null).tier) // 6 GB
        assertEquals(DeviceTier.LIMITED, DeviceTierPolicy.classify(specs(cores = 6), null).tier)
        assertEquals(DeviceTier.LIMITED, DeviceTierPolicy.classify(specs(sdk = 30), null).tier)
        assertEquals(DeviceTier.LIMITED, DeviceTierPolicy.classify(specs(), 2.5).tier) // lento aunque tenga RAM
        assertTrue(DeviceTierPolicy.classify(specs(ram = 3e9), null).reason.isNotEmpty())
    }

    // ---------------------------------------------------------------- asesor de transición

    private fun fam(vararg f: GenreFamily): List<Float> {
        val v = FloatArray(GenreFamily.COUNT)
        for (x in f) v[x.ordinal] = 1f / f.size
        return v.toList()
    }

    private fun beatsAt(bpm: Double, seconds: Int = 200) = (0 until (seconds * 1000 / (60_000 / bpm)).toInt()).map { (it * 60_000 / bpm).toInt() }

    private fun track(
        genre: List<Float>,
        bpm: Double,
        eIn: Float,
        eOut: Float,
        stemsIn: StemWindow? = null,
        stemsOut: StemWindow? = null,
    ): TrackAnalysis {
        val beats = beatsAt(bpm)
        return TrackAnalysis(
            durationMs = 200_000, families = genre, beatsMs = beats, downbeatsMs = beats.filterIndexed { i, _ -> i % 4 == 0 },
            segments = emptyList(), energy = (eIn + eOut) / 2, energyIn = eIn, energyOut = eOut, stemsIn = stemsIn, stemsOut = stemsOut,
        )
    }

    private val none = List(GenreFamily.COUNT) { 0f }

    @Test
    fun rockToMetalMixesLikeADj() {
        val v = TransitionAdvisor.advise(
            track(fam(GenreFamily.ROCK), 128.0, 0.7f, 0.7f),
            track(fam(GenreFamily.METAL), 136.0, 0.75f, 0.8f),
        )
        assertEquals(v.toString(), TransitionStyle.DJ_BLEND, v.style)
    }

    @Test
    fun cumbiaToMetalOrToASlowBalladCutsClean() {
        val cumbia = track(fam(GenreFamily.LATIN), 95.0, 0.7f, 0.7f)
        assertEquals(TransitionStyle.DIP, TransitionAdvisor.advise(cumbia, track(fam(GenreFamily.METAL), 160.0, 0.8f, 0.8f)).style)
        // cumbia → balada de piano (clásica/pop suave, tenue)
        val ballad = TransitionAdvisor.advise(cumbia, track(fam(GenreFamily.CLASSICAL), 62.0, 0.2f, 0.2f))
        assertEquals(ballad.toString(), TransitionStyle.DIP, ballad.style)
    }

    @Test
    fun withoutTagsItDecidesBySound() {
        val a = track(none, 120.0, 0.7f, 0.7f)
        assertNotNull(TransitionAdvisor.advise(a, a))
        // parecidos en tempo y energía → mezcla; energía opuesta → corte
        assertEquals(TransitionStyle.DJ_BLEND, TransitionAdvisor.advise(a, track(none, 124.0, 0.65f, 0.7f)).style)
        assertEquals(TransitionStyle.DIP, TransitionAdvisor.advise(a, track(none, 70.0, 0.15f, 0.2f)).style)
        // sin etiquetas y con tempos incompatibles nunca se arriesga la mezcla DJ
        assertTrue(TransitionAdvisor.advise(a, track(none, 100.0, 0.7f, 0.7f)).style != TransitionStyle.DJ_BLEND)
    }

    @Test
    fun tempoSimilarityUnderstandsHalfAndDoubleTime() {
        assertEquals(1f, TransitionAdvisor.tempoSimilarity(120f, 120f)!!, 0.01f)
        assertEquals(1f, TransitionAdvisor.tempoSimilarity(70f, 140f)!!, 0.01f)
        assertEquals(1f, TransitionAdvisor.tempoSimilarity(180f, 90f)!!, 0.01f)
        assertTrue(TransitionAdvisor.tempoSimilarity(120f, 100f)!! < 0.2f)
        assertNull(TransitionAdvisor.tempoSimilarity(0f, 100f))
    }

    private fun stem(vocalActive: Float, vocalFirst: Int?, vocalLast: Int?, start: Int, end: Int, drums: Float = 0.4f) =
        StemWindow(drums, 0.2f, 0.2f, 0.2f - (drums - 0.4f), vocalActive, vocalFirst, vocalLast, start, end)

    @Test
    fun vocalClashLowersTheScoreAndIsExplained() {
        val outStem = stem(0.8f, 190_000, 199_900, 184_400, 200_000)
        val inStemSinging = stem(0.8f, 1_000, 14_000, 0, 15_600)
        val inStemInstrumental = stem(0.0f, null, null, 0, 15_600)
        val g = fam(GenreFamily.ROCK)
        val out = track(g, 128.0, 0.7f, 0.7f, stemsOut = outStem)
        val clash = TransitionAdvisor.advise(out, track(g, 128.0, 0.7f, 0.7f, stemsIn = inStemSinging))
        val clean = TransitionAdvisor.advise(out, track(g, 128.0, 0.7f, 0.7f, stemsIn = inStemInstrumental))
        assertTrue(TransitionAdvisor.vocalClash(outStem, inStemSinging))
        assertFalse(TransitionAdvisor.vocalClash(outStem, inStemInstrumental))
        assertTrue(clash.score < clean.score)
    }

    @Test
    fun differentTextureLowersTheScore() {
        val g = fam(GenreFamily.POP)
        val same = stem(0f, null, null, 0, 15_600)
        val other = stem(0f, null, null, 0, 15_600, drums = 0.05f)
        val out = track(g, 110.0, 0.6f, 0.6f, stemsOut = same.copy(startMs = 184_400, endMs = 200_000))
        val a = TransitionAdvisor.advise(out, track(g, 110.0, 0.6f, 0.6f, stemsIn = same))
        val b = TransitionAdvisor.advise(out, track(g, 110.0, 0.6f, 0.6f, stemsIn = other))
        assertTrue(b.score < a.score)
    }

    // ---------------------------------------------------------------- pistas para el planificador

    @Test
    fun mixHintsPickTheOutroAfterTheLastVocalOnADownbeat() {
        val beats = beatsAt(120.0)
        val downs = beats.filterIndexed { i, _ -> i % 4 == 0 } // cada 2000 ms
        val out = TrackAnalysis(
            durationMs = 200_000, families = none, beatsMs = beats, downbeatsMs = downs,
            segments = listOf(Segment(0, 60_000, SegmentLabel.VERSE), Segment(170_000, 200_000, SegmentLabel.OUTRO)),
            energy = .6f, energyIn = .6f, energyOut = .6f, stemsIn = null,
            stemsOut = StemWindow(.4f, .2f, .2f, .2f, .6f, 185_000, 175_300, 184_400, 200_000).copy(vocalLastMs = 175_300),
        )
        val inn = track(none, 120.0, .6f, .6f)
        val h = MixHints.build(out, inn, effectiveEndMs = 198_000.0)
        assertNotNull(h.outGrid)
        assertNotNull(h.inGrid)
        val outro = h.outroStartMs!!
        // 175 300 + 500 = 175 800 → primer tiempo fuerte ≥ eso = 176 000 (+ un cuarto de pulso de holgura)
        assertEquals(176_000.0 + 125.0, outro, 1.0)
        assertEquals(0.0, h.firstStrongBeatMs!!, 0.0)
        assertEquals(120.0, h.inGrid!!.bpm, 0.3)
    }

    @Test
    fun mixHintsWithoutAnyOutroSignalLeaveItNull() {
        val out = track(none, 120.0, .6f, .6f)
        val h = MixHints.build(out, out, effectiveEndMs = 198_000.0)
        assertNull(h.outroStartMs)
    }

    // ---------------------------------------------------------------- persistencia

    @Test
    fun trackAnalysisEncodeDecodeRoundTrip() {
        val st = StemWindow(.4f, .2f, .3f, .1f, .55f, 1_000, null, 0, 15_600)
        val a = TrackAnalysis(
            200_000, fam(GenreFamily.ROCK, GenreFamily.METAL), beatsAt(128.0, 30), listOf(0, 1875),
            listOf(Segment(0, 10_000, SegmentLabel.INTRO), Segment(10_000, 200_000, SegmentLabel.CHORUS)),
            .6f, .5f, .7f, st, null,
        )
        val b = TrackAnalysis.decode(a.encode())!!
        assertEquals(a, b)
        assertEquals("Rock", a.label)
        assertEquals(128f, b.bpm, 1f)
        val empty = TrackAnalysis(1000, none, emptyList(), emptyList(), emptyList(), 0f, 0f, 0f, null, null)
        assertEquals(empty, TrackAnalysis.decode(empty.encode()))
        assertEquals("—", empty.label)
        assertNull(TrackAnalysis.decode("basura"))
        assertNull(TrackAnalysis.decode(""))
    }

    // ---------------------------------------------------------------- género por etiquetas

    @Test
    fun genreTagsParse() {
        val rock = GenreTags.parse("Rock")
        assertTrue(rock[GenreFamily.ROCK.ordinal] > 0.9f)
        val rockMetal = GenreTags.parse("Hard Rock; Heavy Metal")
        assertTrue(rockMetal[GenreFamily.METAL.ordinal] > 0f && rockMetal[GenreFamily.ROCK.ordinal] > 0f)
        assertTrue(GenreTags.parse("(17)")[GenreFamily.ROCK.ordinal] > 0f) // ID3v1: 17 = Rock
        assertTrue(GenreTags.parse("Cumbia")[GenreFamily.LATIN.ordinal] > 0f)
        assertTrue(GenreTags.parse(null).all { it == 0f })
        assertTrue(GenreTags.parse("Unknown").all { it == 0f })
        assertTrue(GenreTags.parse("").all { it == 0f })
        val sum = GenreTags.parse("Rock").sum()
        assertTrue(abs(sum - 1f) < 1e-4f || sum > 0f)
        assertTrue(sqrt(sum) > 0f)
    }
}
