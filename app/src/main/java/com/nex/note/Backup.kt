package com.nex.note

import android.content.Context
import android.net.Uri
import android.widget.Toast
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject

private const val SPLIT = "\n=====NexNote=====\n"
private const val LIMIT = 20_000_000
private val kinds = listOf("Teks", "Checklist", "Durable checklist")

fun Context.toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

fun safeName(s: String) = s.replace(Regex("[\\\\/:*?\"<>|\\n\\r]"), "_").trim().take(60).ifEmpty { "Catatan" }

private fun encode(n: JSONObject): String {
    val type = n.optInt("type")
    val content = if (type == TEXT) n.optString("body")
    else n.optJSONArray("items")?.objects().orEmpty().joinToString("\n") {
        (if (it.optBoolean("d")) "[x] " else "[ ] ") + it.optString("t").replace('\n', ' ')
    }
    return "Judul: ${Store.title(n)}\nJenis: ${kinds[type]}\n\n$content"
}

/* File tanpa kepala "Judul:" dianggap teks biasa, judulnya dari nama file. */
private fun decode(text: String, fallback: String, time: Long): JSONObject {
    val s = text.replace("\r\n", "\n")
    val p = s.split("\n", limit = 4)
    val own = p.size >= 3 && p[0].startsWith("Judul: ") && p[1].startsWith("Jenis: ") && p[2].isEmpty()
    val type = if (own) kinds.indexOf(p[1].removePrefix("Jenis: ")).coerceAtLeast(TEXT) else TEXT
    val content = if (own) p.getOrElse(3) { "" } else s
    val n = JSONObject().put("type", type).put("time", time)
        .put("title", if (own) p[0].removePrefix("Judul: ") else fallback)
    if (type == TEXT) return n.put("body", content)
    val rows = JSONArray()
    content.lines().filter { it.isNotEmpty() }.forEach {
        val marked = it.startsWith("[x] ") || it.startsWith("[ ] ")
        rows.put(JSONObject().put("t", if (marked) it.substring(4) else it).put("d", it.startsWith("[x] ")))
    }
    return n.put("items", rows)
}

fun Context.exportNotes(uri: Uri?, notes: List<JSONObject>, zip: Boolean) {
    if (uri == null) return
    try {
        contentResolver.openOutputStream(uri, "wt")!!.use { out ->
            if (zip) ZipOutputStream(out).use { z ->
                val used = HashSet<String>()
                for (n in notes) {
                    val base = safeName(Store.title(n))
                    var name = base
                    var i = 2
                    while (!used.add(name.lowercase())) name = "$base (${i++})"
                    z.putNextEntry(ZipEntry("$name.txt").apply { time = n.optLong("time") })
                    z.write(encode(n).toByteArray())
                    z.closeEntry()
                }
            } else out.write(notes.joinToString(SPLIT) { encode(it) }.toByteArray())
        }
        toast("Ekspor selesai")
    } catch (e: Exception) {
        toast("Gagal menulis file")
    }
}

private fun java.io.InputStream.readLimited(max: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val b = ByteArray(8192)
    while (true) {
        val n = read(b)
        if (n < 0) return out.toByteArray()
        require(out.size() + n <= max)
        out.write(b, 0, n)
    }
}

fun Context.importNotes(uri: Uri) {
    try {
        val data = contentResolver.openInputStream(uri)!!.use { it.readLimited(LIMIT) }
        val name = contentResolver.query(uri, arrayOf("_display_name"), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "Teks impor.txt"
        val now = System.currentTimeMillis()
        val found = ArrayList<JSONObject>()
        fun add(text: String, file: String, time: Long) = text.removePrefix("\uFEFF").split(SPLIT).forEach {
            if (it.isNotBlank()) found.add(decode(it, file.substringAfterLast('/').removeSuffix(".txt"), time))
        }
        if (data.size > 1 && data[0] == 'P'.code.toByte() && data[1] == 'K'.code.toByte()) {
            var total = 0
            ZipInputStream(data.inputStream()).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    if (e.isDirectory || !e.name.endsWith(".txt", true)) continue
                    val bytes = z.readLimited(LIMIT - total)
                    total += bytes.size
                    add(String(bytes), e.name, if (e.time > 0) e.time else now)
                }
            }
        } else add(String(data), name, now)

        /* Catatan yang isinya sama persis tidak digandakan. */
        val all = Store.load(this)
        val known = all.objects().map { encode(it) }.toHashSet()
        var id = now
        var count = 0
        for (n in found) if (known.add(encode(n))) {
            while (Store.find(all, id) >= 0) id++
            all.put(n.put("id", id++))
            count++
        }
        Store.save(this, all)
        toast("$count catatan diimpor")
    } catch (e: Exception) {
        toast("Gagal: file tidak bisa dibaca")
    }
}
