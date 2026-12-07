package com.xconflictionx.weatherwatcher.storm.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import java.time.Instant

/**
 * Local on-device SQLite database (zero xServer required!) storing:
 * - monitored locations (RV / House / Brick / Underground)
 * - user settings
 * - alert history log (last 200)
 * - 60-minute NEXRAD storm cell track history
 */
class StormDatabase(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    companion object {
        private const val DB_NAME = "xstormtracker.db"
        private const val DB_VERSION = 1
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS locations (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                lat REAL NOT NULL,
                lon REAL NOT NULL,
                shelter_type TEXT NOT NULL DEFAULT 'rv',
                primary_radar TEXT NOT NULL DEFAULT 'KSGF',
                alert_radius_mi REAL NOT NULL DEFAULT 60.0,
                early_warning_radius_mi REAL NOT NULL DEFAULT 90.0,
                notes TEXT NOT NULL DEFAULT '',
                is_primary INTEGER NOT NULL DEFAULT 0,
                enabled INTEGER NOT NULL DEFAULT 1,
                created_at TEXT NOT NULL,
                updated_at TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS settings (
                key TEXT PRIMARY KEY,
                value_str TEXT NOT NULL,
                updated_at TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS alert_log (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                event_key TEXT NOT NULL,
                location_id TEXT NOT NULL,
                location_name TEXT NOT NULL,
                tier INTEGER NOT NULL,
                title TEXT NOT NULL,
                body TEXT NOT NULL,
                action_text TEXT NOT NULL,
                source TEXT NOT NULL DEFAULT 'live',
                created_at TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_alert_log_created ON alert_log(created_at DESC)")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS cell_history (
                cell_key TEXT NOT NULL,
                ts REAL NOT NULL,
                lat REAL NOT NULL,
                lon REAL NOT NULL,
                max_dbz REAL,
                meso TEXT,
                tvs TEXT
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_cell_history_key_ts ON cell_history(cell_key, ts DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Initial version
    }

    // --- Locations ---
    @Synchronized
    fun listLocations(): List<MonitoredLocation> {
        val out = mutableListOf<MonitoredLocation>()
        readableDatabase.rawQuery(
            "SELECT * FROM locations ORDER BY is_primary DESC, created_at ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    MonitoredLocation(
                        id = c.getString(c.getColumnIndexOrThrow("id")),
                        name = c.getString(c.getColumnIndexOrThrow("name")),
                        lat = c.getDouble(c.getColumnIndexOrThrow("lat")),
                        lon = c.getDouble(c.getColumnIndexOrThrow("lon")),
                        shelterType = c.getString(c.getColumnIndexOrThrow("shelter_type")),
                        primaryRadar = c.getString(c.getColumnIndexOrThrow("primary_radar")),
                        alertRadiusMi = c.getDouble(c.getColumnIndexOrThrow("alert_radius_mi")),
                        earlyWarningRadiusMi = c.getDouble(c.getColumnIndexOrThrow("early_warning_radius_mi")),
                        notes = c.getString(c.getColumnIndexOrThrow("notes")),
                        isPrimary = c.getInt(c.getColumnIndexOrThrow("is_primary")) == 1,
                        enabled = c.getInt(c.getColumnIndexOrThrow("enabled")) == 1
                    )
                )
            }
        }
        return out
    }

    @Synchronized
    fun upsertLocation(loc: MonitoredLocation): MonitoredLocation {
        val db = writableDatabase
        val ts = Instant.now().toString()
        val id = loc.id.ifBlank { "loc-${System.currentTimeMillis()}" }
        db.beginTransaction()
        try {
            val count = db.rawQuery("SELECT COUNT(*) FROM locations", null).use {
                if (it.moveToFirst()) it.getInt(0) else 0
            }
            val makePrimary = loc.isPrimary || count == 0
            if (makePrimary) {
                db.execSQL("UPDATE locations SET is_primary = 0")
            }

            val createdAt = db.rawQuery("SELECT created_at FROM locations WHERE id = ?", arrayOf(id)).use {
                if (it.moveToFirst()) it.getString(0) else ts
            }

            val cv = ContentValues().apply {
                put("id", id)
                put("name", loc.name.trim().take(80))
                put("lat", loc.lat)
                put("lon", loc.lon)
                put("shelter_type", loc.shelterType.ifBlank { "rv" })
                put("primary_radar", loc.primaryRadar.uppercase().take(4).ifBlank { "KSGF" })
                put("alert_radius_mi", loc.alertRadiusMi)
                put("early_warning_radius_mi", loc.earlyWarningRadiusMi)
                put("notes", loc.notes.take(400))
                put("is_primary", if (makePrimary) 1 else 0)
                put("enabled", if (loc.enabled) 1 else 0)
                put("created_at", createdAt)
                put("updated_at", ts)
            }
            db.insertWithOnConflict("locations", null, cv, SQLiteDatabase.CONFLICT_REPLACE)

            val primCount = db.rawQuery("SELECT COUNT(*) FROM locations WHERE is_primary = 1", null).use {
                if (it.moveToFirst()) it.getInt(0) else 0
            }
            if (primCount == 0) {
                db.execSQL("UPDATE locations SET is_primary = 1 WHERE id = (SELECT id FROM locations ORDER BY created_at ASC LIMIT 1)")
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return listLocations().firstOrNull { it.id == id } ?: loc.copy(id = id)
    }

    @Synchronized
    fun deleteLocation(locId: String): Boolean {
        val db = writableDatabase
        var deleted = false
        db.beginTransaction()
        try {
            val rows = db.delete("locations", "id = ?", arrayOf(locId))
            deleted = rows > 0
            val primCount = db.rawQuery("SELECT COUNT(*) FROM locations WHERE is_primary = 1", null).use {
                if (it.moveToFirst()) it.getInt(0) else 0
            }
            if (primCount == 0) {
                db.execSQL("UPDATE locations SET is_primary = 1 WHERE id = (SELECT id FROM locations ORDER BY created_at ASC LIMIT 1)")
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return deleted
    }

    // --- Settings ---
    @Synchronized
    fun getSettings(): AppSettings {
        val map = mutableMapOf<String, String>()
        readableDatabase.rawQuery("SELECT key, value_str FROM settings", null).use { c ->
            while (c.moveToNext()) {
                map[c.getString(0)] = c.getString(1)
            }
        }
        val states = map["nws_states"]?.let { raw ->
            try {
                val arr = JSONArray(raw)
                List(arr.length()) { arr.getString(it) }
            } catch (_: Exception) {
                StormConstants.DEFAULT_NWS_STATES
            }
        } ?: StormConstants.DEFAULT_NWS_STATES

        return AppSettings(
            coverageMode = map["coverage_mode"] ?: "regional",
            nwsStates = states,
            minAlertTier = map["min_alert_tier"]?.toIntOrNull() ?: 2,
            quietBroadRotation = map["quiet_broad_rotation"]?.toBooleanStrictOrNull() ?: true,
            backgroundMonitorEnabled = map["background_monitor_enabled"]?.toBooleanStrictOrNull() ?: true,
            followGpsEnabled = map["follow_gps_enabled"]?.toBooleanStrictOrNull() ?: true,
            soundEnabled = map["sound_enabled"]?.toBooleanStrictOrNull() ?: true
        )
    }

    @Synchronized
    fun saveSettings(s: AppSettings): AppSettings {
        val db = writableDatabase
        val ts = Instant.now().toString()
        val statesJson = JSONArray().apply { s.nwsStates.forEach { put(it) } }.toString()
        val pairs = listOf(
            "coverage_mode" to s.coverageMode,
            "nws_states" to statesJson,
            "min_alert_tier" to s.minAlertTier.toString(),
            "quiet_broad_rotation" to s.quietBroadRotation.toString(),
            "background_monitor_enabled" to s.backgroundMonitorEnabled.toString(),
            "follow_gps_enabled" to s.followGpsEnabled.toString(),
            "sound_enabled" to s.soundEnabled.toString()
        )
        db.beginTransaction()
        try {
            for ((k, v) in pairs) {
                val cv = ContentValues().apply {
                    put("key", k)
                    put("value_str", v)
                    put("updated_at", ts)
                }
                db.insertWithOnConflict("settings", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return getSettings()
    }

    // --- Alert Log ---
    @Synchronized
    fun recordAlert(
        eventKey: String,
        locationId: String,
        locationName: String,
        tier: Int,
        title: String,
        body: String,
        actionText: String,
        source: String = "live"
    ): AlertLogEntry {
        val db = writableDatabase
        val ts = Instant.now().toString()
        val cv = ContentValues().apply {
            put("event_key", eventKey)
            put("location_id", locationId)
            put("location_name", locationName)
            put("tier", tier)
            put("title", title)
            put("body", body)
            put("action_text", actionText)
            put("source", source)
            put("created_at", ts)
        }
        val rowId = db.insert("alert_log", null, cv)
        db.execSQL("DELETE FROM alert_log WHERE id NOT IN (SELECT id FROM alert_log ORDER BY id DESC LIMIT 200)")
        return AlertLogEntry(rowId, eventKey, locationId, locationName, tier, title, body, actionText, source, ts)
    }

    @Synchronized
    fun listAlertLog(limit: Int = 30): List<AlertLogEntry> {
        val out = mutableListOf<AlertLogEntry>()
        readableDatabase.rawQuery("SELECT * FROM alert_log ORDER BY id DESC LIMIT ?", arrayOf(limit.toString())).use { c ->
            while (c.moveToNext()) {
                out.add(
                    AlertLogEntry(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        eventKey = c.getString(c.getColumnIndexOrThrow("event_key")),
                        locationId = c.getString(c.getColumnIndexOrThrow("location_id")),
                        locationName = c.getString(c.getColumnIndexOrThrow("location_name")),
                        tier = c.getInt(c.getColumnIndexOrThrow("tier")),
                        title = c.getString(c.getColumnIndexOrThrow("title")),
                        body = c.getString(c.getColumnIndexOrThrow("body")),
                        actionText = c.getString(c.getColumnIndexOrThrow("action_text")),
                        source = c.getString(c.getColumnIndexOrThrow("source")),
                        createdAt = c.getString(c.getColumnIndexOrThrow("created_at"))
                    )
                )
            }
        }
        return out
    }

    // --- Cell Track History (60 min) ---
    @Synchronized
    fun recordCellPositions(cells: List<NexradCell>) {
        if (cells.isEmpty()) return
        val db = writableDatabase
        val nowSec = System.currentTimeMillis() / 1000.0
        val cutoff = nowSec - 3600.0
        db.beginTransaction()
        try {
            db.delete("cell_history", "ts < ?", arrayOf(cutoff.toString()))
            val stmt = db.compileStatement(
                "INSERT INTO cell_history (cell_key, ts, lat, lon, max_dbz, meso, tvs) VALUES (?, ?, ?, ?, ?, ?, ?)"
            )
            for (c in cells) {
                stmt.clearBindings()
                stmt.bindString(1, c.cellKey)
                stmt.bindDouble(2, nowSec)
                stmt.bindDouble(3, c.lat)
                stmt.bindDouble(4, c.lon)
                stmt.bindDouble(5, c.maxDbz)
                stmt.bindString(6, c.meso)
                stmt.bindString(7, c.tvs)
                stmt.executeInsert()
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun getCellTrails(cellKeys: List<String>): Map<String, List<GeoPoint>> {
        if (cellKeys.isEmpty()) return emptyMap()
        val placeholders = cellKeys.joinToString(",") { "?" }
        val trails = mutableMapOf<String, MutableList<GeoPoint>>()
        readableDatabase.rawQuery(
            "SELECT cell_key, lat, lon FROM cell_history WHERE cell_key IN ($placeholders) ORDER BY ts ASC",
            cellKeys.toTypedArray()
        ).use { c ->
            while (c.moveToNext()) {
                val key = c.getString(0)
                val lat = c.getDouble(1)
                val lon = c.getDouble(2)
                val pts = trails.getOrPut(key) { mutableListOf() }
                if (pts.isEmpty() || kotlin.math.abs(pts.last().lat - lat) > 0.002 || kotlin.math.abs(pts.last().lon - lon) > 0.002) {
                    pts.add(GeoPoint(lat, lon))
                }
            }
        }
        return trails
    }
}
