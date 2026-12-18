package com.scoped.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

internal data class SightMark(
    val type: String,
    val points: List<Offset>,
    val color: Int = 0xFFFFFFFF.toInt(),
    val strokeWidth: Float = 3f,
    val text: String = ""
)

internal data class SightProject(
    val name: String,
    val image: ImportedPng? = null,
    val marks: List<SightMark> = emptyList()
)

internal object ProjectStore {
    private const val VERSION = 1

    fun list(directory: File): List<String> =
        directory.listFiles { file -> file.isFile && file.extension == "scoped" }
            ?.sortedByDescending { it.lastModified() }
            ?.map { JSONObject(it.readText()).getString("name") }
            .orEmpty()

    fun save(directory: File, project: SightProject) {
        check(directory.exists() || directory.mkdirs()) { "Could not create project directory." }
        val projectName = project.name.trim().ifBlank { "Untitled Project" }
        val image = project.image
        val json = JSONObject()
            .put("version", VERSION)
            .put("name", projectName)
            .put("image", image?.let {
                val output = java.io.ByteArrayOutputStream()
                check(it.bitmap.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, output)) {
                    "Could not encode project image."
                }
                JSONObject()
                    .put("data", Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP))
                    .put("x", it.x)
                    .put("y", it.y)
                    .put("width", it.width)
                    .put("height", it.height)
            })
            .put("marks", JSONArray().apply {
                project.marks.forEach { mark ->
                    put(JSONObject()
                        .put("type", mark.type)
                        .put("color", mark.color)
                        .put("strokeWidth", mark.strokeWidth)
                        .put("text", mark.text)
                        .put("points", JSONArray().apply {
                            mark.points.forEach { point ->
                                put(JSONArray().put(point.x).put(point.y))
                            }
                        }))
                }
            })
        val fileName = MessageDigest.getInstance("SHA-256")
            .digest(projectName.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }
        val file = File(directory, "$fileName.scoped")
        val temporary = File(directory, "${file.name}.tmp")
        temporary.writeText(json.toString())
        check(temporary.renameTo(file)) {
            temporary.delete()
            "Could not save project."
        }
    }

    fun load(directory: File, name: String): SightProject {
        val file = directory.listFiles { item -> item.extension == "scoped" }
            ?.firstOrNull { JSONObject(it.readText()).optString("name") == name }
            ?: error("Project not found.")
        val json = JSONObject(file.readText())
        require(json.optInt("version") == VERSION) { "This project version is not supported." }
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
                height = it.getDouble("height").toFloat()
            )
        }
        val marks = json.optJSONArray("marks") ?: JSONArray()
        return SightProject(
            name = json.getString("name"),
            image = image,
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
