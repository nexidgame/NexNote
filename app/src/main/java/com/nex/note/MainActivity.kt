@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.nex.note

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color as AColor
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

private val Blue = Color(0xFF3B82F6)
private val Ink = Color(0xFF0F1B33)
private val Sub = Color(0xFF5B6B88)
private val Line = Color(0xFFD3E1F8)
private val Soft = Color(0xFFDCEAFF)
private val Kinds = listOf("Teks", "Checklist", "Durable checklist")

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(AColor.TRANSPARENT))
        super.onCreate(savedInstanceState)
        val scheme = lightColorScheme(primary = Blue, onPrimary = Color.White, background = Color.White,
            surface = Color.White, onSurface = Ink, surfaceContainer = Color.White, surfaceContainerHigh = Color.White,
            primaryContainer = Soft, secondaryContainer = Soft)
        setContent {
            MaterialTheme(colorScheme = scheme) {
                var editing by rememberSaveable { mutableStateOf<Long?>(null) }
                var newType by rememberSaveable { mutableIntStateOf(TEXT) }
                var filter by rememberSaveable { mutableIntStateOf(-1) }
                val id = editing
                if (id == null) Home(filter, { filter = it }) { i, t -> newType = t; editing = i }
                else key(id) { Editor(id, newType) { editing = null } }
            }
        }
    }
}

@Composable
private fun Act(icon: Int, label: String, onClick: () -> Unit) =
    IconButton(onClick) { Icon(painterResource(icon), label) }

@Composable
private fun barColors() = TopAppBarDefaults.topAppBarColors(containerColor = Blue,
    titleContentColor = Color.White, navigationIconContentColor = Color.White, actionIconContentColor = Color.White)

@Composable
private fun Menu(icon: Int, label: String, entries: List<Pair<String, () -> Unit>>) {
    var open by remember { mutableStateOf(false) }
    Box {
        Act(icon, label) { open = true }
        DropdownMenu(open, { open = false }) {
            entries.forEach { (name, run) -> DropdownMenuItem({ Text(name) }, { open = false; run() }) }
        }
    }
}

@Composable
private fun Confirm(onDismiss: () -> Unit, onDelete: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    text = { Text("Hapus catatan ini?") },
    confirmButton = { TextButton(onDelete) { Text("Hapus") } },
    dismissButton = { TextButton(onDismiss) { Text("Batal") } })

private fun Context.share(text: String) = startActivity(Intent.createChooser(
    Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Kirim"))

private fun Context.toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

private fun Context.export(uri: Uri?, json: Boolean) {
    if (uri == null) return
    try {
        val a = Store.load(this)
        val s = if (json) a.toString(2) else a.objects().joinToString("\n----------\n") { Store.plain(it) }
        contentResolver.openOutputStream(uri, "wt")!!.use { it.write(s.toByteArray()) }
        toast("Ekspor selesai")
    } catch (e: Exception) {
        toast("Gagal menulis file")
    }
}

private fun Context.importNotes(uri: Uri) {
    try {
        val s = contentResolver.openInputStream(uri)!!.use { it.reader().readText() }.removePrefix("\uFEFF")
        val all = Store.load(this)
        val t = s.trim()
        var count = 0
        if (t.startsWith("[") && !t.startsWith("[ ]") && !t.startsWith("[x]")) {
            for (n in JSONArray(t).objects()) {
                val at = Store.find(all, n.getLong("id"))
                if (at < 0) { all.put(n); count++ }
                else if (n.optLong("time") > all.getJSONObject(at).optLong("time")) { all.put(at, n); count++ }
            }
        } else {
            val now = System.currentTimeMillis()
            all.put(JSONObject().put("id", now).put("time", now).put("type", TEXT).put("title", "").put("body", s))
            count = 1
        }
        Store.save(this, all)
        toast("$count catatan diimpor")
    } catch (e: Exception) {
        toast("Gagal: file tidak bisa dibaca")
    }
}

@Composable
private fun Home(filter: Int, onFilter: (Int) -> Unit, open: (Long, Int) -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("ui", Context.MODE_PRIVATE) }
    var grid by remember { mutableStateOf(prefs.getBoolean("grid", false)) }
    var notes by remember { mutableStateOf(Store.load(ctx).objects()) }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf<JSONObject?>(null) }
    var deleting by remember { mutableStateOf<JSONObject?>(null) }
    fun reload() { notes = Store.load(ctx).objects() }

    val json = rememberLauncherForActivityResult(CreateDocument("application/json")) { ctx.export(it, true) }
    val txt = rememberLauncherForActivityResult(CreateDocument("text/plain")) { ctx.export(it, false) }
    val pick = rememberLauncherForActivityResult(OpenDocument()) { if (it != null) { ctx.importNotes(it); reload() } }
    val shown = notes.filter { (filter < 0 || it.optInt("type") == filter) && Store.plain(it).contains(query, true) }
        .sortedByDescending { it.optLong("time") }
    val dates = remember { SimpleDateFormat("dd/MM/yy h.mm a", Locale.US) }
    BackHandler(searching) { searching = false; query = "" }

    Scaffold(topBar = {
        TopAppBar(title = { Text("Nex Note") }, colors = barColors(), actions = {
            Menu(R.drawable.i_add, "Catatan baru", Kinds.mapIndexed { i, k -> k to { open(System.currentTimeMillis(), i) } })
            Menu(R.drawable.i_folder, "Folder",
                (listOf("Semua catatan") + Kinds).mapIndexed { i, k -> k to { onFilter(i - 1) } })
            Act(R.drawable.i_search, "Cari") { searching = !searching; query = "" }
            Menu(R.drawable.i_more, "Menu", listOf(
                (if (grid) "Tampilan list" else "Tampilan grid") to {
                    grid = !grid
                    prefs.edit().putBoolean("grid", grid).apply()
                },
                "Ekspor backup (.json)" to { json.launch("NexNote-${System.currentTimeMillis()}.json") },
                "Ekspor teks (.txt)" to { txt.launch("NexNote-${System.currentTimeMillis()}.txt") },
                "Impor (.json / .txt)" to { pick.launch(arrayOf("*/*")) }))
        })
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Text("📁  " + if (filter < 0) "Semua catatan" else Kinds[filter],
                Modifier.fillMaxWidth().background(Soft).padding(horizontal = 14.dp, vertical = 7.dp))
            if (searching) TextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text("Cari catatan…") })
            if (shown.isEmpty()) Text("Belum ada catatan", Modifier.fillMaxWidth().padding(32.dp),
                color = Sub, textAlign = TextAlign.Center)
            val gap = if (grid) 10.dp else 0.dp
            LazyVerticalGrid(GridCells.Fixed(if (grid) 2 else 1), contentPadding = PaddingValues(gap),
                horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(gap)) {
                items(shown, key = { it.getLong("id") }) { n ->
                    Column(Modifier.animateItem()
                        .then(if (grid) Modifier.border(1.dp, Line, MaterialTheme.shapes.medium) else Modifier)
                        .combinedClickable(onClick = { open(n.getLong("id"), n.optInt("type")) },
                            onLongClick = { selected = n })) {
                        Row(Modifier.padding(if (grid) 10.dp else 14.dp)) {
                            Icon(painterResource(R.drawable.i_note), null,
                                Modifier.size(if (grid) 22.dp else 38.dp), tint = Blue)
                            Column(Modifier.padding(start = if (grid) 8.dp else 14.dp)) {
                                Text(Store.title(n), fontSize = if (grid) 15.sp else 19.sp,
                                    minLines = if (grid) 4 else 1, maxLines = if (grid) 4 else 1,
                                    overflow = TextOverflow.Ellipsis)
                                Text(dates.format(Date(n.optLong("time"))), Modifier.fillMaxWidth().padding(top = 8.dp),
                                    color = Sub, fontSize = if (grid) 11.sp else 13.sp, textAlign = TextAlign.End)
                            }
                        }
                        if (!grid) HorizontalDivider(color = Line)
                    }
                }
            }
        }
    }
    selected?.let { n ->
        AlertDialog(onDismissRequest = { selected = null }, title = { Text(Store.title(n), maxLines = 1) },
            confirmButton = { TextButton({ selected = null; ctx.share(Store.plain(n)) }) { Text("Bagikan") } },
            dismissButton = { TextButton({ selected = null; deleting = n }) { Text("Hapus") } })
    }
    deleting?.let { n ->
        Confirm({ deleting = null }) { Store.delete(ctx, n.getLong("id")); deleting = null; reload() }
    }
}

private class Item(val key: Long, text: String, done: Boolean) {
    var text by mutableStateOf(text)
    var done by mutableStateOf(done)
}

@Composable
private fun Editor(id: Long, newType: Int, close: () -> Unit) {
    val ctx = LocalContext.current
    val note = remember {
        val a = Store.load(ctx)
        val i = Store.find(a, id)
        if (i >= 0) a.getJSONObject(i) else JSONObject().put("id", id).put("type", newType)
    }
    val type = note.optInt("type")
    var title by remember { mutableStateOf(note.optString("title")) }
    var body by remember { mutableStateOf(if (type == TEXT) Store.plain(note) else "") }
    var seq by remember { mutableLongStateOf(0L) }
    val rows = remember {
        val list = mutableStateListOf<Item>()
        note.optJSONArray("items")?.objects()?.forEach { list.add(Item(seq++, it.optString("t"), it.optBoolean("d"))) }
        if (type != TEXT && list.isEmpty()) list.add(Item(seq++, "", false))
        list
    }
    var focus by remember { mutableStateOf<Long?>(null) }
    var deleted by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }

    fun snapshot(): JSONObject {
        val o = JSONObject().put("type", type).put("title", if (type == TEXT) "" else title)
        if (type == TEXT) return o.put("body", body)
        val a = JSONArray()
        rows.filter { it.text.isNotEmpty() }.forEach { a.put(JSONObject().put("t", it.text).put("d", it.done)) }
        return o.put("items", a)
    }
    var before by remember { mutableStateOf(snapshot().toString()) }
    fun save() {
        val now = snapshot()
        if (deleted || now.toString() == before) return
        now.keys().forEach { note.put(it, now.get(it)) }
        Store.put(ctx, note.put("time", System.currentTimeMillis()))
        before = now.toString()
    }
    fun leave() { save(); close() }
    fun add(at: Int) { val item = Item(seq++, "", false); rows.add(at, item); focus = item.key }
    fun current() = Store.plain(snapshot())
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { save() }
    BackHandler { leave() }

    val entries = mutableListOf<Pair<String, () -> Unit>>("Salin teks" to {
        ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Nex Note", current()))
    })
    if (type == DURABLE) entries.add("Ulangi centang" to { rows.forEach { it.done = false } })
    if (type == CHECK) entries.add("Buang yang selesai" to { rows.removeAll { it.done }; Unit })

    Scaffold(topBar = {
        val head = (if (type == TEXT) body else title).trim().substringBefore('\n').ifEmpty { "Catatan baru" }
        TopAppBar(title = { Text(head, maxLines = 1, overflow = TextOverflow.Ellipsis) }, colors = barColors(),
            navigationIcon = { Act(R.drawable.i_back, "Kembali") { leave() } },
            actions = {
                Act(R.drawable.i_trash, "Hapus") { asking = true }
                Act(R.drawable.i_send, "Kirim") { ctx.share(current()) }
                Act(R.drawable.i_info, "Info") { info = true }
                Menu(R.drawable.i_more, "Menu", entries)
            })
    }) { pad ->
        val area = Modifier.padding(pad).consumeWindowInsets(pad).imePadding().fillMaxSize()
        if (type == TEXT) {
            val line = 28.sp
            val step = with(LocalDensity.current) { line.toPx() }
            BoxWithConstraints(area) {
                val height = maxHeight
                BasicTextField(body, { body = it },
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    textStyle = TextStyle(color = Ink, fontSize = 18.sp, lineHeight = line,
                        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    decorationBox = { field ->
                        Box(Modifier.fillMaxWidth().heightIn(min = height).drawBehind {
                            var y = step
                            while (y < size.height) {
                                drawLine(Line, Offset(8.dp.toPx(), y), Offset(size.width - 8.dp.toPx(), y), 1.dp.toPx())
                                y += step
                            }
                        }.padding(horizontal = 10.dp)) { field() }
                    })
            }
        } else Column(area) {
            TextField(title, { title = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Judul") })
            Text("${rows.count { it.done }} dari ${rows.size} selesai", Modifier.padding(14.dp, 6.dp), color = Sub)
            LazyColumn(Modifier.weight(1f)) {
                itemsIndexed(rows, key = { _, it -> it.key }) { i, item ->
                    val requester = remember { FocusRequester() }
                    Row(Modifier.animateItem(), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(item.done, { item.done = it })
                        BasicTextField(item.text, { item.text = it },
                            Modifier.weight(1f).focusRequester(requester),
                            textStyle = TextStyle(fontSize = 17.sp, color = if (item.done) Sub else Ink,
                                textDecoration = if (item.done) TextDecoration.LineThrough else null),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences,
                                imeAction = ImeAction.Next),
                            keyboardActions = KeyboardActions(onNext = { add(i + 1) }))
                        TextButton({ rows.remove(item) }) { Text("✕", color = Sub) }
                    }
                    HorizontalDivider(color = Line)
                    LaunchedEffect(focus) { if (focus == item.key) { requester.requestFocus(); focus = null } }
                }
            }
            FilledTonalButton({ add(rows.size) }, Modifier.fillMaxWidth().padding(12.dp)) { Text("+ Tambah item") }
        }
    }
    if (asking) Confirm({ asking = false }) { deleted = true; Store.delete(ctx, id); close() }
    if (info) {
        val f = DateFormat.getDateTimeInstance()
        AlertDialog(onDismissRequest = { info = false }, title = { Text("Info") },
            text = { Text("Dibuat: ${f.format(Date(id))}\nDiubah: ${f.format(Date(note.optLong("time", id)))}\nKarakter: ${current().length}") },
            confirmButton = { TextButton({ info = false }) { Text("Tutup") } })
    }
}
