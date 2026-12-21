package com.scoped.app.overlay

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Saves and restores everything Screen reading has learned (scope calibration, zoom slider
 * calibration and the settings they depend on) as one small text file. Calibration already lives
 * in the app's private storage and survives restarts and same-key updates; this file is for the
 * cases that wipe that storage (uninstalling, a differently signed build, a new phone).
 *
 * Only averaged colour numbers and settings are stored. The file has a format version so a future
 * build can still read, or politely refuse, an older file.
 */
internal object CalibrationBackup {
    private const val FORMAT = "scoped-calibration"
    private const val VERSION = 1
    private const val SCOPE_PREFS = "scoped_scope_detector"
    private const val ZOOM_PREFS = "scoped_zoom"

    fun export(context: Context): String {
        val root = JSONObject()
        root.put("format", FORMAT)
        root.put("version", VERSION)
        val dm = context.resources.displayMetrics
        root.put("screenLong", maxOf(dm.widthPixels, dm.heightPixels))
        root.put("screenShort", minOf(dm.widthPixels, dm.heightPixels))
        root.put("scope", dump(context, SCOPE_PREFS))
        root.put("zoom", dump(context, ZOOM_PREFS))
        val c = ConfigStore.load(context)
        root.put(
            "settings",
            JSONObject()
                .put("controlButtonX", c.controlButtonX.toDouble())
                .put("controlButtonY", c.controlButtonY.toDouble())
                .put("zoneX", c.zoneX.toDouble())
                .put("zoneY", c.zoneY.toDouble())
                .put("zoneW", c.zoneW.toDouble())
                .put("zoneH", c.zoneH.toDouble())
                .put("readerTolerance", c.readerTolerance.toDouble())
                .put("readerIntervalMs", c.readerIntervalMs)
                .put("readerConfirmFrames", c.readerConfirmFrames)
                .put("zoomStrength", c.zoomStrength.toDouble())
                .put("unscopeTaps", c.unscopeTaps)
                .put("directTouch", c.directTouch)
        )
        return root.toString()
    }

    /** Returns a message for the player. Starts with "Could not" when nothing was changed. */
    fun import(context: Context, text: String): String {
        val root = try {
            JSONObject(text)
        } catch (e: Exception) {
            return "Could not read that file."
        }
        if (root.optString("format") != FORMAT) return "Could not use that file: not a Scoped calibration."
        val version = root.optInt("version", 0)
        if (version < 1 || version > VERSION) {
            return "Could not use that file: it was made by a newer version of Scoped."
        }
        try {
            restore(context, SCOPE_PREFS, root.optJSONObject("scope"))
            restore(context, ZOOM_PREFS, root.optJSONObject("zoom"))
            root.optJSONObject("settings")?.let { s ->
                val c = ConfigStore.load(context)
                ConfigStore.save(
                    context,
                    c.copy(
                        controlButtonX = s.optDouble("controlButtonX", c.controlButtonX.toDouble()).toFloat(),
                        controlButtonY = s.optDouble("controlButtonY", c.controlButtonY.toDouble()).toFloat(),
                        zoneX = s.optDouble("zoneX", c.zoneX.toDouble()).toFloat().coerceIn(0f, 1f),
                        zoneY = s.optDouble("zoneY", c.zoneY.toDouble()).toFloat().coerceIn(0f, 1f),
                        zoneW = s.optDouble("zoneW", c.zoneW.toDouble()).toFloat().coerceIn(0.02f, 0.8f),
                        zoneH = s.optDouble("zoneH", c.zoneH.toDouble()).toFloat().coerceIn(0.02f, 0.8f),
                        readerTolerance = s.optDouble("readerTolerance", c.readerTolerance.toDouble())
                            .toFloat().coerceIn(0f, 1f),
                        readerIntervalMs = s.optInt("readerIntervalMs", c.readerIntervalMs).coerceIn(0, 250),
                        readerConfirmFrames = s.optInt("readerConfirmFrames", c.readerConfirmFrames).coerceIn(1, 4),
                        zoomStrength = s.optDouble("zoomStrength", c.zoomStrength.toDouble())
                            .toFloat().coerceIn(1f, 3f),
                        unscopeTaps = s.optInt("unscopeTaps", c.unscopeTaps).coerceIn(1, 2),
                        directTouch = s.optBoolean("directTouch", c.directTouch)
                    )
                )
            }
        } catch (e: Exception) {
            return "Could not use that file: ${e.message}"
        }
        // Tell a running reader to reload, and refresh what the UI shows.
        val scope = context.getSharedPreferences(SCOPE_PREFS, Context.MODE_PRIVATE)
        ScreenReaderStatus.onSamples = scope.getInt("on_n", 0)
        ScreenReaderStatus.offSamples = scope.getInt("off_n", 0)
        ScreenReaderStatus.zoomReady =
            context.getSharedPreferences(ZOOM_PREFS, Context.MODE_PRIVATE).getInt("r", 0) > 0
        ScreenReaderStatus.calibrationVersion++
        ScreenReaderStatus.zoomVersion++

        val dm = context.resources.displayMetrics
        val sameScreen = root.optInt("screenLong") == maxOf(dm.widthPixels, dm.heightPixels) &&
            root.optInt("screenShort") == minOf(dm.widthPixels, dm.heightPixels)
        return if (sameScreen) "Calibration loaded."
        else "Calibration loaded, but it was made on a different screen size. Recalibrate if the sight misbehaves."
    }

    private fun dump(context: Context, name: String): JSONObject {
        val out = JSONObject()
        for ((key, value) in context.getSharedPreferences(name, Context.MODE_PRIVATE).all) {
            when (value) {
                is String -> out.put(key, JSONArray().put("s").put(value))
                is Int -> out.put(key, JSONArray().put("i").put(value))
                is Float -> out.put(key, JSONArray().put("f").put(value.toDouble()))
                is Boolean -> out.put(key, JSONArray().put("b").put(value))
            }
        }
        return out
    }

    private fun restore(context: Context, name: String, data: JSONObject?) {
        val editor = context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear()
        if (data != null) {
            for (key in data.keys()) {
                val entry = data.optJSONArray(key) ?: continue
                when (entry.optString(0)) {
                    "s" -> editor.putString(key, entry.getString(1))
                    "i" -> editor.putInt(key, entry.getInt(1))
                    "f" -> editor.putFloat(key, entry.getDouble(1).toFloat())
                    "b" -> editor.putBoolean(key, entry.getBoolean(1))
                }
            }
        }
        editor.apply()
    }
}
