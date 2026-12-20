package com.scoped.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

/** Saves and loads sight projects as small JSON files in the app's private storage. */
internal object ProjectStore {
    private const val VERSION = 2

    fun directory(filesDir: File): File = File(filesDir, "projects")

    private fun projectFiles(directory: File): List<File> =
        directory.listFiles { file -> file.isFile && file.extension == "scoped" }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()

    /** Every readable project, newest first. Corrupt files are skipped rather than crashing. */
    fun loadAll(directory: File): List<SightProject> =
        projectFiles(directory).mapNotNull { file ->
            try {
                parse(file)
            } catch (ignored: Exception) {
                null
            }
        }

    fun exists(directory: File, name: String): Boolean =
        loadAll(directory).any { it.name == name }

    fun delete(directory: File, name: String) {
        projectFiles(directory).forEach { file ->
            val matches = try {
                JSONObject(file.readText()).optString("name") == name
            } catch (ignored: Exception) {
                false
            }
            if (matches) file.delete()
        }
    }

    fun save(directory: File, project: SightProject) {
        check(directory.exists() || directory.mkdirs()) { "Could not create project directory." }
        val projectName = project.name.trim().ifBlank { "Untitled Sight" }
        val image = project.image
        val json = JSONObject()
            .put("version", VERSION)
            .put("name", projectName)
            .put("frameAspectRatio", project.frameAspectRatio)
            .put("image", image?.let {
                val output = ByteArrayOutputStream()
                check(it.bitmap.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, output)) {
                    "Could not encode project image."
                }
                JSONObject()
                    .put("data", Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP))
                    .put("x", it.x.toDouble())
                    .put("y", it.y.toDouble())
                    .put("width", it.width.toDouble())
                    .put("height", it.height.toDouble())
                    .apply { it.tint?.let { t -> put("tint", t) } }
            })
            .put("marks", JSONArray().apply {
                project.marks.forEach { mark ->
                    put(
                        JSONObject()
                            .put("type", mark.type)
                            .put("color", mark.color)
                            .put("strokeWidth", mark.strokeWidth.toDouble())
                            .put("text", mark.text)
                            .put("points", JSONArray().apply {
                                mark.points.forEach { point ->
                                    put(JSONArray().put(point.x.toDouble()).put(point.y.toDouble()))
                                }
                            })
                    )
                }
            })
        val fileName = MessageDigest.getInstance("SHA-256")
            .digest(projectName.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }
        val file = File(directory, "$fileName.scoped")
        val temporary = File(directory, "${file.name}.tmp")
        temporary.writeText(json.toString())
        if (file.exists()) file.delete()
        check(temporary.renameTo(file)) {
            temporary.delete()
            "Could not save project."
        }
    }

    fun load(directory: File, name: String): SightProject =
        loadAll(directory).firstOrNull { it.name == name } ?: error("Sight not found.")

    private fun parse(file: File): SightProject {
        val json = JSONObject(file.readText())
        val version = json.optInt("version")
        require(version in 1..VERSION) { "This project version is not supported." }
        val imageJson = json.optJSONObject("image")
        val image = imageJson?.let {
            val bytes = Base64.decode(it.getString("data"), Base64.DEFAULT)
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                ?: error("Could not decode the project image.")
            ImportedPng(
                bitmap = bitmap.asImageBitmap(),
                x = it.getDouble("x").toFloat(),
                y = it.getDouble("y").toFloat(),
                width = it.getDouble("width").toFloat(),
                height = it.getDouble("height").toFloat(),
                tint = if (it.has("tint")) it.getInt("tint") else null
            )
        }
        val marks = json.optJSONArray("marks") ?: JSONArray()
        return SightProject(
            name = json.getString("name"),
            image = image,
            frameAspectRatio = json.optDouble("frameAspectRatio", 1.0).toFloat()
                .takeIf { it.isFinite() && it in 0.25f..4f } ?: 1f,
            marks = (0 until marks.length()).map { index ->
                val mark = marks.getJSONObject(index)
                val points = mark.getJSONArray("points")
                SightMark(
                    type = mark.getString("type"),
                    color = mark.getInt("color"),
                    strokeWidth = mark.getDouble("strokeWidth").toFloat(),
                    text = mark.optString("text"),
                    points = (0 until points.length()).map { pointIndex ->
                        val point = points.getJSONArray(pointIndex)
                        Offset(point.getDouble(0).toFloat(), point.getDouble(1).toFloat())
                    }
                )
            }
        )
    }
}
