package com.afif.nativeshader

import android.content.Context
import org.json.JSONArray
import java.io.File

object ProjectStorage {
    private const val FILE_NAME = "shader_projects_v1.json"
    private const val TMP_NAME = "shader_projects_v1.json.tmp"
    private val lock = Any()

    fun load(context: Context, prefsName: String, legacyKey: String): JSONArray {
        synchronized(lock) {
            val file = File(context.filesDir, FILE_NAME)
            if (file.exists()) {
                return try {
                    val raw = file.readText(Charsets.UTF_8)
                    if (raw.isBlank()) JSONArray() else JSONArray(raw)
                } catch (_: Exception) {
                    JSONArray()
                }
            }
            val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            val legacyRaw = prefs.getString(legacyKey, "[]") ?: "[]"
            val arr = try { JSONArray(legacyRaw) } catch (_: Exception) { JSONArray() }
            if (arr.length() > 0) {
                saveLocked(context, arr)
            }
            return arr
        }
    }

    fun save(context: Context, arr: JSONArray): Boolean {
        synchronized(lock) {
            return saveLocked(context, arr)
        }
    }

    private fun saveLocked(context: Context, arr: JSONArray): Boolean {
        return try {
            val tmp = File(context.filesDir, TMP_NAME)
            val target = File(context.filesDir, FILE_NAME)
            tmp.writeText(arr.toString(), Charsets.UTF_8)
            if (tmp.renameTo(target)) {
                true
            } else {
                target.writeText(arr.toString(), Charsets.UTF_8)
                tmp.delete()
                true
            }
        } catch (_: Exception) {
            false
        }
    }
}
