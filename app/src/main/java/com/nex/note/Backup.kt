package com.nex.note

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject

private const val LIMIT = 20_000_000

fun Context.toast(s: String) {
    Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}

fun safeName(s: String) = s.replace(Regex("[\\\\/:*?\"<>|\\n\\r]"), "_").trim().take(60).ifEmpty { "Catatan" }

/* Isi file hanya isi catatan; judulnya jadi nama file.
   Baris checklist: [x] / [ ], durable checklist: (x) / ( ). */
/* Nama file: judul + waktu dibuat (ddMMyyyyHHmm), mis. "Note 1 191220260800.txt". */
private fun stampFormat() = SimpleDateFormat("ddMMyyyyHHmm", Locale.US).apply { isLenient = false }

private fun fileName(n: JSONObject) =
    safeName(Store.title(n)) + " " + stampFormat().format(java.util.Date(n.optLong("id")))

private fun encode(n: JSONObject): String {
    val type = n.optInt("type")
    if (type == TEXT) return n.optString("body")
    val (open, end) = if (type == DURABLE) "(" to ")" else "[" to "]"
    return n.optJSONArray("items")?.objects().orEmpty().joinToString("\n") {
        open + (if (it.optBoolean("d")) "x" else " ") + end + " " + it.optString("t").replace('\n', ' ')
    }
}

private fun decode(text: String, title: String, time: Long): JSONObject {
    val s = text.removePrefix("\uFEFF").replace("\r\n", "\n")
    val lines = s.lines().filter { it.isNotBlank() }
    fun all(p: String) = lines.isNotEmpty() && lines.all { Regex(p).containsMatchIn(it) }
    val type = if (all("^\\[[x ]] ")) CHECK else if (all("^\\([x ]\\) ")) DURABLE else TEXT
    val n = JSONObject().put("type", type).put("time", time).put("title", title)
    if (type == TEXT) return n.put("body", s)
    val rows = JSONArray()
    lines.forEach { rows.put(JSONObject().put("t", it.substring(4)).put("d", it[1] == 'x')) }
    return n.put("items", rows)
}

fun Context.exportFolder(tree: Uri?, notes: List<JSONObject>) {
    if (tree == null) return
    try {
        val dir = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        for (n in notes) {
            val file = DocumentsContract.createDocument(contentResolver, dir, "text/plain",
                fileName(n) + ".txt")!!
            contentResolver.openOutputStream(file, "wt")!!.use { it.write(encode(n).toByteArray()) }
        }
        toast("${notes.size} file tersimpan")
    } catch (e: Exception) {
        toast("Gagal menulis ke folder itu")
    }
}

fun Context.exportZip(uri: Uri?, notes: List<JSONObject>) {
    if (uri == null) return
    try {
        contentResolver.openOutputStream(uri, "wt")!!.use { out ->
            ZipOutputStream(out).use { z ->
                val used = HashSet<String>()
                for (n in notes) {
                    val base = fileName(n)
                    var name = base
                    var i = 2
                    while (!used.add(name.lowercase())) name = "$base (${i++})"
                    z.putNextEntry(ZipEntry("$name.txt").apply { time = n.optLong("time") })
                    z.write(encode(n).toByteArray())
                    z.closeEntry()
                }
            }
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

private fun Context.read(uri: Uri, name: String, found: MutableList<JSONObject>) {
    val data = contentResolver.openInputStream(uri)!!.use { it.readLimited(LIMIT) }
    val now = System.currentTimeMillis()
    fun add(bytes: ByteArray, file: String, time: Long) {
        val title = file.substringAfterLast('/').let { if (it.endsWith(".txt", true)) it.dropLast(4) else it }
        val m = Regex("^(.+) (\\d{12})$").matchEntire(title)
        val made = m?.let { runCatching { stampFormat().parse(it.groupValues[2])!!.time }.getOrNull() }
        found.add(decode(String(bytes), if (made != null) m!!.groupValues[1] else title, made ?: time))
    }
    if (data.size > 1 && data[0] == 'P'.code.toByte() && data[1] == 'K'.code.toByte()) {
        var total = 0
        ZipInputStream(data.inputStream()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.isDirectory || !e.name.endsWith(".txt", true)) continue
                val bytes = z.readLimited(LIMIT - total)
                total += bytes.size
                add(bytes, e.name, if (e.time > 0) e.time else now)
            }
        }
    } else add(data, name, now)
}

/* Semua file .txt di folder terpilih (tanpa subfolder). */
private fun Context.filesIn(tree: Uri, ext: String): List<Pair<Uri, String>> {
    val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
    val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME)
    val list = ArrayList<Pair<Uri, String>>()
    contentResolver.query(children, columns, null, null, null)?.use {
        while (it.moveToNext()) {
            val name = it.getString(1) ?: continue
            if (name.endsWith(ext, true)) list.add(DocumentsContract.buildDocumentUriUsingTree(tree, it.getString(0)) to name)
        }
    }
    return list
}

fun Context.importFolder(tree: Uri?) {
    if (tree != null) importFiles { filesIn(tree, ".txt") }
}

fun Context.importZip(uri: Uri?) {
    if (uri != null) importFiles { listOf(uri to "impor.zip") }
}

private fun Context.importFiles(source: () -> List<Pair<Uri, String>>) {
    try {
        val files = source()
        if (files.isEmpty()) return toast("Tidak ada file .txt di folder itu")
        val found = ArrayList<JSONObject>()
        files.forEach { (uri, name) -> read(uri, name, found) }
        val now = System.currentTimeMillis()

        /* Catatan yang isinya sama persis tidak digandakan. */
        val all = Store.load(this)
        fun mark(n: JSONObject) = "${Store.title(n)}\u0000${n.optInt("type")}\u0000${encode(n)}"
        val known = all.objects().map { mark(it) }.toHashSet()
        var count = 0
        for (n in found) if (known.add(mark(n))) {
            var id = n.optLong("time", now)
            while (Store.find(all, id) >= 0) id++
            all.put(n.put("id", id))
            count++
        }
        Store.save(this, all)
        toast("$count catatan diimpor")
    } catch (e: Exception) {
        toast("Gagal: file tidak bisa dibaca")
    }
}
