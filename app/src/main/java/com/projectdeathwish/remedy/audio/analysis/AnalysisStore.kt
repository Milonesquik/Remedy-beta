package com.projectdeathwish.remedy.audio.analysis

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.projectdeathwish.remedy.audio.automix.TrackAnalysis
import com.projectdeathwish.remedy.domain.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Caché local del análisis para no recalcular BPM/intro/outro (ni el perfil de la IA) de una misma pista. */
interface AnalysisStore {
    suspend fun intro(song: Song): IntroAnalysis?
    suspend fun outro(song: Song): OutroAnalysis?
    suspend fun saveIntro(song: Song, intro: IntroAnalysis)
    suspend fun saveOutro(song: Song, outro: OutroAnalysis)

    /** Lo que los modelos del AutoMix (Beat This!, LinkSeg, Demucs) sacaron de la canción, si ya se analizó con la versión actual. */
    suspend fun trackAnalysis(song: Song): TrackAnalysis?
    suspend fun saveTrackAnalysis(song: Song, analysis: TrackAnalysis)
}

/**
 * Implementación con SQLite directo. Es una tabla local igual que lo sería con Room;
 * se usa SQLite porque Room necesita KSP, que con AGP 9 pide versiones de Kotlin más nuevas.
 * Cambiar a Room después solo implica otra clase que cumpla [AnalysisStore].
 */
class SqliteAnalysisStore(context: Context) : AnalysisStore {

    private val helper = object : SQLiteOpenHelper(context.applicationContext, "remedy_analysis.db", null, 2) {
        override fun onCreate(db: SQLiteDatabase) {
            createProfileTable(db)
            db.execSQL(
                """
                CREATE TABLE analysis (
                    song_id INTEGER PRIMARY KEY,
                    date_modified INTEGER NOT NULL,
                    duration_ms INTEGER NOT NULL,
                    intro_done INTEGER NOT NULL DEFAULT 0,
                    intro_bpm REAL, intro_period REAL, intro_ref REAL, intro_conf REAL, intro_first REAL,
                    outro_done INTEGER NOT NULL DEFAULT 0,
                    outro_bpm REAL, outro_period REAL, outro_ref REAL, outro_conf REAL,
                    outro_end REAL, outro_start REAL
                )
                """.trimIndent(),
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            // v1 → v2: solo se añade la tabla del perfil de IA; el análisis de BPM ya calculado se conserva
            if (oldVersion < 2) createProfileTable(db)
        }

        private fun createProfileTable(db: SQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS profile (
                    song_id INTEGER PRIMARY KEY,
                    date_modified INTEGER NOT NULL,
                    model_ver INTEGER NOT NULL,
                    data TEXT NOT NULL
                )
                """.trimIndent(),
            )
        }
    }

    override suspend fun trackAnalysis(song: Song): TrackAnalysis? = withContext(Dispatchers.IO) {
        helper.readableDatabase.query(
            "profile",
            arrayOf("data"),
            "song_id = ? AND date_modified = ? AND model_ver = ?",
            arrayOf(song.id.toString(), song.dateModifiedSec.toString(), TrackAnalysis.VERSION.toString()),
            null,
            null,
            null,
        ).use { cursor ->
            if (cursor.moveToFirst()) TrackAnalysis.decode(cursor.getString(0)) else null
        }
    }

    override suspend fun saveTrackAnalysis(song: Song, analysis: TrackAnalysis) {
        withContext(Dispatchers.IO) {
            val values = ContentValues().apply {
                put("song_id", song.id)
                put("date_modified", song.dateModifiedSec)
                put("model_ver", TrackAnalysis.VERSION)
                put("data", analysis.encode())
            }
            helper.writableDatabase.insertWithOnConflict("profile", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    override suspend fun intro(song: Song): IntroAnalysis? = withContext(Dispatchers.IO) {
        queryRow(song, "intro_done = 1") { c ->
            val beat = if (c.isNull(c.getColumnIndexOrThrow("intro_bpm"))) {
                null
            } else {
                BeatInfo(
                    bpm = c.getDouble(c.getColumnIndexOrThrow("intro_bpm")),
                    periodMs = c.getDouble(c.getColumnIndexOrThrow("intro_period")),
                    refBeatMs = c.getDouble(c.getColumnIndexOrThrow("intro_ref")),
                    confidence = c.getFloat(c.getColumnIndexOrThrow("intro_conf")),
                )
            }
            val firstCol = c.getColumnIndexOrThrow("intro_first")
            IntroAnalysis(beat, if (c.isNull(firstCol)) null else c.getDouble(firstCol))
        }
    }

    override suspend fun outro(song: Song): OutroAnalysis? = withContext(Dispatchers.IO) {
        queryRow(song, "outro_done = 1") { c ->
            val beat = if (c.isNull(c.getColumnIndexOrThrow("outro_bpm"))) {
                null
            } else {
                BeatInfo(
                    bpm = c.getDouble(c.getColumnIndexOrThrow("outro_bpm")),
                    periodMs = c.getDouble(c.getColumnIndexOrThrow("outro_period")),
                    refBeatMs = c.getDouble(c.getColumnIndexOrThrow("outro_ref")),
                    confidence = c.getFloat(c.getColumnIndexOrThrow("outro_conf")),
                )
            }
            val startCol = c.getColumnIndexOrThrow("outro_start")
            OutroAnalysis(
                beat = beat,
                effectiveEndMs = c.getDouble(c.getColumnIndexOrThrow("outro_end")),
                outroStartMs = if (c.isNull(startCol)) null else c.getDouble(startCol),
            )
        }
    }

    override suspend fun saveIntro(song: Song, intro: IntroAnalysis) {
        write(song) { cv ->
            cv.put("intro_done", 1)
            putBeat(cv, "intro", intro.beat)
            if (intro.firstStrongBeatMs != null) cv.put("intro_first", intro.firstStrongBeatMs) else cv.putNull("intro_first")
        }
    }

    override suspend fun saveOutro(song: Song, outro: OutroAnalysis) {
        write(song) { cv ->
            cv.put("outro_done", 1)
            putBeat(cv, "outro", outro.beat)
            cv.put("outro_end", outro.effectiveEndMs)
            if (outro.outroStartMs != null) cv.put("outro_start", outro.outroStartMs) else cv.putNull("outro_start")
        }
    }

    private fun putBeat(cv: ContentValues, prefix: String, beat: BeatInfo?) {
        if (beat == null) {
            cv.putNull("${prefix}_bpm")
            cv.putNull("${prefix}_period")
            cv.putNull("${prefix}_ref")
            cv.putNull("${prefix}_conf")
        } else {
            cv.put("${prefix}_bpm", beat.bpm)
            cv.put("${prefix}_period", beat.periodMs)
            cv.put("${prefix}_ref", beat.refBeatMs)
            cv.put("${prefix}_conf", beat.confidence)
        }
    }

    private fun <T> queryRow(song: Song, extraWhere: String, map: (Cursor) -> T): T? {
        val db = helper.readableDatabase
        db.query(
            "analysis",
            null,
            "song_id = ? AND date_modified = ? AND $extraWhere",
            arrayOf(song.id.toString(), song.dateModifiedSec.toString()),
            null,
            null,
            null,
        ).use { cursor ->
            return if (cursor.moveToFirst()) map(cursor) else null
        }
    }

    private suspend fun write(song: Song, fill: (ContentValues) -> Unit) = withContext(Dispatchers.IO) {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            // Si el archivo cambió desde el último análisis, se descarta la fila vieja.
            db.delete("analysis", "song_id = ? AND date_modified <> ?", arrayOf(song.id.toString(), song.dateModifiedSec.toString()))
            db.execSQL(
                "INSERT OR IGNORE INTO analysis(song_id, date_modified, duration_ms) VALUES (?, ?, ?)",
                arrayOf<Any>(song.id, song.dateModifiedSec, song.durationMs),
            )
            val values = ContentValues()
            fill(values)
            db.update("analysis", values, "song_id = ?", arrayOf(song.id.toString()))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}
