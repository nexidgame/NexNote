package com.nex.note

import android.content.Context
import android.util.AtomicFile
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

const val TEXT = 0
const val CHECK = 1
const val DURABLE = 2

fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

/* Format file sama dengan versi Java, jadi catatan lama tetap terbaca. */
object Store {
    private fun file(c: Context) = File(c.filesDir, "notes.json")

    fun load(c: Context): JSONArray {
        val f = file(c)
        if (!f.exists() && !File(f.path + ".bak").exists()) return JSONArray()
        return try {
            JSONArray(String(AtomicFile(f).readFully()))
        } catch (e: Exception) {
            f.renameTo(File(c.filesDir, "notes-rusak-${System.currentTimeMillis()}.json"))
            JSONArray()
        }
    }

    fun save(c: Context, a: JSONArray) {
        val f = AtomicFile(file(c))
        val out = f.startWrite()
        try {
            out.write(a.toString().toByteArray())
            f.finishWrite(out)
        } catch (e: Exception) {
            f.failWrite(out)
        }
    }

    fun find(a: JSONArray, id: Long) = a.objects().indexOfFirst { it.optLong("id") == id }

    fun put(c: Context, n: JSONObject) {
        val a = load(c)
        val i = find(a, n.getLong("id"))
        a.put(if (i < 0) a.length() else i, n)
        save(c, a)
    }

    fun delete(c: Context, id: Long) {
        val a = load(c)
        val i = find(a, id)
        if (i >= 0) { a.remove(i); save(c, a) }
    }

    fun plain(n: JSONObject): String {
        val head = n.optString("title")
        if (n.optInt("type") == TEXT) {
            return if (head.isEmpty()) n.optString("body") else head + "\n" + n.optString("body")
        }
        val rows = n.optJSONArray("items")?.objects().orEmpty()
        return head + "\n" + rows.joinToString("\n") { (if (it.optBoolean("d")) "[x] " else "[ ] ") + it.optString("t") }
    }

    /* Cuplikan isi untuk kartu grid: teks tanpa baris judul, atau daftar item checklist. */
    fun preview(n: JSONObject): String {
        if (n.optInt("type") == TEXT) {
            val lines = n.optString("body").lines()
            return (if (n.optString("title").isNotEmpty()) lines else lines.drop(1))
                .filter { it.isNotBlank() }.joinToString("\n") { it.trim() }
        }
        return n.optJSONArray("items")?.objects().orEmpty()
            .joinToString("\n") { (if (it.optBoolean("d")) "\u2611 " else "\u2610 ") + it.optString("t") }
    }

    fun title(n: JSONObject) = plain(n).trim().substringBefore('\n').ifEmpty { "Tanpa judul" }
}
