package com.projectdeathwish.remedy.audio.automix

import java.text.Normalizer

/**
 * Familias de género con las que razona el AutoMix. Se agrupan lo bastante como para poder decir "esto encaja con
 * aquello" (rock ↔ metal sí, cumbia ↔ balada no).
 */
enum class GenreFamily(val label: String) {
    ROCK("Rock"),
    METAL("Metal"),
    POP("Pop"),
    HIPHOP("Hip hop"),
    ELECTRONIC("Electrónica"),
    LATIN("Latina"),
    REGGAE("Reggae"),
    JAZZ_BLUES("Jazz y blues"),
    SOUL_FUNK("Soul y R&B"),
    COUNTRY_FOLK("Folk y country"),
    CLASSICAL("Clásica"),
    AMBIENT("Ambient"),
    WORLD("Música del mundo"),
    ;

    companion object {
        val COUNT = entries.size
    }
}

/** Qué tanto "se llevan" dos familias (0 = chocan, 1 = mismo mundo). Simétrica; la diagonal vale 1. */
object GenreAffinity {

    private const val UNRELATED = 0.15f

    private val table: Array<FloatArray> = Array(GenreFamily.COUNT) { FloatArray(GenreFamily.COUNT) { UNRELATED } }

    init {
        for (i in 0 until GenreFamily.COUNT) table[i][i] = 1f
        fun p(a: GenreFamily, b: GenreFamily, v: Float) {
            table[a.ordinal][b.ordinal] = v
            table[b.ordinal][a.ordinal] = v
        }
        val g = GenreFamily.entries.associateBy { it.name }
        fun p(a: String, b: String, v: Float) = p(g.getValue(a), g.getValue(b), v)

        p("ROCK", "METAL", 0.85f)
        p("ROCK", "POP", 0.60f)
        p("ROCK", "COUNTRY_FOLK", 0.55f)
        p("ROCK", "JAZZ_BLUES", 0.45f)
        p("ROCK", "SOUL_FUNK", 0.35f)
        p("ROCK", "ELECTRONIC", 0.30f)
        p("ROCK", "REGGAE", 0.30f)
        p("ROCK", "HIPHOP", 0.30f)
        p("ROCK", "LATIN", 0.25f)

        p("METAL", "ELECTRONIC", 0.30f)
        p("METAL", "HIPHOP", 0.25f)
        p("METAL", "CLASSICAL", 0.25f)
        p("METAL", "POP", 0.20f)
        p("METAL", "COUNTRY_FOLK", 0.20f)

        p("POP", "HIPHOP", 0.65f)
        p("POP", "ELECTRONIC", 0.65f)
        p("POP", "SOUL_FUNK", 0.65f)
        p("POP", "LATIN", 0.60f)
        p("POP", "COUNTRY_FOLK", 0.50f)
        p("POP", "REGGAE", 0.45f)
        p("POP", "JAZZ_BLUES", 0.35f)

        p("HIPHOP", "SOUL_FUNK", 0.75f)
        p("HIPHOP", "ELECTRONIC", 0.55f)
        p("HIPHOP", "REGGAE", 0.50f)
        p("HIPHOP", "LATIN", 0.50f)

        p("ELECTRONIC", "AMBIENT", 0.55f)
        p("ELECTRONIC", "SOUL_FUNK", 0.50f)
        p("ELECTRONIC", "LATIN", 0.40f)
        p("ELECTRONIC", "REGGAE", 0.35f)

        p("LATIN", "REGGAE", 0.60f)
        p("LATIN", "WORLD", 0.60f)
        p("LATIN", "SOUL_FUNK", 0.45f)
        p("LATIN", "JAZZ_BLUES", 0.40f)
        p("LATIN", "COUNTRY_FOLK", 0.35f)

        p("REGGAE", "SOUL_FUNK", 0.50f)
        p("REGGAE", "WORLD", 0.45f)

        p("JAZZ_BLUES", "SOUL_FUNK", 0.70f)
        p("JAZZ_BLUES", "CLASSICAL", 0.40f)
        p("JAZZ_BLUES", "COUNTRY_FOLK", 0.40f)
        p("JAZZ_BLUES", "AMBIENT", 0.35f)

        p("CLASSICAL", "AMBIENT", 0.65f)
        p("CLASSICAL", "COUNTRY_FOLK", 0.30f)

        p("AMBIENT", "WORLD", 0.30f)
        p("COUNTRY_FOLK", "WORLD", 0.45f)
        p("SOUL_FUNK", "WORLD", 0.35f)
    }

    fun between(a: GenreFamily, b: GenreFamily): Float = table[a.ordinal][b.ordinal]

    /** Afinidad esperada entre dos mezclas de géneros: Σ pᵢ · qⱼ · afinidad(i, j). */
    fun expected(a: List<Float>, b: List<Float>): Float {
        var sum = 0f
        for (i in 0 until GenreFamily.COUNT) {
            val pi = a[i]
            if (pi <= 0f) continue
            for (j in 0 until GenreFamily.COUNT) {
                val qj = b[j]
                if (qj > 0f) sum += pi * qj * table[i][j]
            }
        }
        return sum
    }
}

/**
 * Género a partir de la etiqueta del archivo (ID3 TCON, ©gen de MP4, GENRE de Vorbis…).
 * Entiende varios géneros en una etiqueta ("Rock; Metal"), el código numérico de ID3v1 ("(17)", "17") y español/inglés.
 * Lógica pura: se prueba sin Android.
 */
object GenreTags {

    private val ID3V1 = listOf(
        "Blues", "Classic Rock", "Country", "Dance", "Disco", "Funk", "Grunge", "Hip-Hop", "Jazz", "Metal",
        "New Age", "Oldies", "Other", "Pop", "R&B", "Rap", "Reggae", "Rock", "Techno", "Industrial",
        "Alternative", "Ska", "Death Metal", "Pranks", "Soundtrack", "Euro-Techno", "Ambient", "Trip-Hop", "Vocal",
        "Jazz+Funk", "Fusion", "Trance", "Classical", "Instrumental", "Acid", "House", "Game", "Sound Clip",
        "Gospel", "Noise", "Alternative Rock", "Bass", "Soul", "Punk", "Space", "Meditative", "Instrumental Pop",
        "Instrumental Rock", "Ethnic", "Gothic", "Darkwave", "Techno-Industrial", "Electronic", "Pop-Folk",
        "Eurodance", "Dream", "Southern Rock", "Comedy", "Cult", "Gangsta", "Top 40", "Christian Rap", "Pop/Funk",
        "Jungle", "Native American", "Cabaret", "New Wave", "Psychedelic", "Rave", "Showtunes", "Trailer", "Lo-Fi",
        "Tribal", "Acid Punk", "Acid Jazz", "Polka", "Retro", "Musical", "Rock & Roll", "Hard Rock",
    )

    private val KEYWORDS: List<Pair<GenreFamily, List<String>>> = listOf(
        GenreFamily.METAL to listOf("metal", "thrash", "grindcore", "deathcore", "djent"),
        GenreFamily.ROCK to listOf("rock", "punk", "grunge", "alternativ", "indie", "shoegaze", "emo", "britpop", "hardcore"),
        GenreFamily.POP to listOf("pop", "top 40", "synthpop", "balada", "ballad"),
        GenreFamily.HIPHOP to listOf("hip hop", "hiphop", "rap", "trap", "drill", "boom bap"),
        GenreFamily.ELECTRONIC to listOf(
            "electr", "techno", "house", "trance", "edm", "dance", "dubstep", "drum and bass", "drum & bass", "dnb",
            "synth", "idm", "rave", "jungle", "industrial", "trip hop",
        ),
        GenreFamily.LATIN to listOf(
            "latin", "cumbia", "salsa", "bachata", "merengue", "reggaeton", "reguet", "vallenato", "bolero", "tango",
            "mariachi", "ranchera", "norteno", "banda", "corrido", "regional mexican", "mexicana", "tropical", "sonidera",
            "bossa", "samba", "mpb", "flamenco", "tejano", "duranguense", "grupera",
        ),
        GenreFamily.REGGAE to listOf("reggae", "ska", "dub", "dancehall", "rocksteady"),
        GenreFamily.JAZZ_BLUES to listOf("jazz", "blues", "swing", "bebop"),
        GenreFamily.SOUL_FUNK to listOf("soul", "r&b", "rnb", "r & b", "funk", "disco", "motown", "gospel"),
        GenreFamily.COUNTRY_FOLK to listOf("country", "folk", "bluegrass", "americana", "singer songwriter"),
        GenreFamily.CLASSICAL to listOf("classical", "clasica", "opera", "orchestral", "baroque", "symphon", "chamber"),
        GenreFamily.AMBIENT to listOf("ambient", "new age", "chill", "lofi", "lo fi", "meditat", "downtempo", "relax"),
        GenreFamily.WORLD to listOf("world", "afro", "african", "celtic", "indian", "bollywood", "arab", "oriental", "ethnic"),
    )

    private fun normalize(raw: String): String =
        Normalizer.normalize(raw.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .replace('-', ' ')
            .replace('_', ' ')
            .trim()

    /** Palabras sueltas del texto (las "&" cuentan, para "r&b"). */
    private fun words(text: String): List<String> = text.split(Regex("[^a-z0-9&]+")).filter { it.isNotEmpty() }

    private fun matches(token: String, keyword: String): Boolean {
        if (keyword.contains(' ') || keyword.contains('&')) return token.contains(keyword)
        if (words(token).any { it == keyword }) return true
        // Las palabras largas valen como trozo ("heavymetal", "electropop"); las cortas, solo exactas (dub ≠ dubstep)
        return keyword.length >= 5 && token.contains(keyword)
    }

    /** Distribución sobre [GenreFamily] (suma 1), o todo ceros si no hay etiqueta o no se reconoce. */
    fun parse(raw: String?): List<Float> {
        val zeros = List(GenreFamily.COUNT) { 0f }
        if (raw.isNullOrBlank()) return zeros

        val weights = FloatArray(GenreFamily.COUNT)
        for (piece in raw.split(';', '/', '|', ',', '\u0000')) {
            var text = piece.trim()
            if (text.isEmpty()) continue
            // ID3v1: "(17)", "(17)Rock" o "17"
            val numeric = Regex("^\\(?(\\d{1,3})\\)?\\s*(.*)$").find(text)
            if (numeric != null) {
                val code = numeric.groupValues[1].toInt()
                val rest = numeric.groupValues[2]
                text = if (rest.isNotBlank()) rest else ID3V1.getOrNull(code) ?: continue
            }
            val token = normalize(text)
            val hits = KEYWORDS.filter { (_, keys) -> keys.any { matches(token, it) } }.map { it.first }
            if (hits.isEmpty()) continue
            for (family in hits) weights[family.ordinal] += 1f / hits.size
        }
        val total = weights.sum()
        if (total <= 0f) return zeros
        return weights.map { it / total }
    }
}
