@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.nex.note

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color as AColor
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.foundation.lazy.rememberLazyListState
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
            primaryContainer = Soft, surfaceContainerHighest = Soft, secondaryContainer = Soft)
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
    val picked = remember { mutableStateListOf<Long>() }
    var confirmMany by remember { mutableStateOf(false) }
    fun reload() { notes = Store.load(ctx).objects() }

    val txt = rememberLauncherForActivityResult(OpenDocumentTree()) {
        ctx.exportFolder(it, Store.load(ctx).objects())
    }
    val zip = rememberLauncherForActivityResult(CreateDocument("application/zip")) {
        ctx.exportZip(it, Store.load(ctx).objects())
    }
    val fromTxt = rememberLauncherForActivityResult(OpenDocumentTree()) { ctx.importFolder(it); reload() }
    val fromZip = rememberLauncherForActivityResult(OpenDocument()) { ctx.importZip(it); reload() }
    val shown = notes.filter { (filter < 0 || it.optInt("type") == filter) && Store.plain(it).contains(query, true) }
        .sortedByDescending { it.optLong("time") }
    val dates = remember { SimpleDateFormat("dd/MM/yy h.mm a", Locale.US) }
    BackHandler(searching) { searching = false; query = "" }
    val selecting = picked.isNotEmpty() && !grid
    BackHandler(selecting) { picked.clear() }

    Scaffold(bottomBar = {
        if (selecting) Row(Modifier.fillMaxWidth().background(Soft)
            .windowInsetsPadding(WindowInsets.navigationBars).padding(12.dp)) {
            Button({ confirmMany = true }, Modifier.fillMaxWidth()) { Text("Hapus (${picked.size})") }
        }
    }, topBar = {
        TopAppBar(title = { Text("Nex Note") }, colors = barColors(), actions = {
            Menu(R.drawable.i_add, "Catatan baru", Kinds.mapIndexed { i, k -> k to { open(System.currentTimeMillis(), i) } })
            Menu(R.drawable.i_folder, "Folder",
                (listOf("Semua catatan") + Kinds).mapIndexed { i, k -> k to { onFilter(i - 1) } })
            Act(R.drawable.i_search, "Cari") { searching = !searching; query = "" }
            Menu(R.drawable.i_more, "Menu", listOf(
                (if (grid) "Tampilan list" else "Tampilan grid") to {
                    grid = !grid
                    picked.clear()
                    prefs.edit().putBoolean("grid", grid).apply()
                },
                "Ekspor semua (.txt ke folder)" to { txt.launch(null) },
                "Ekspor semua (.zip)" to { zip.launch("NexNote-${System.currentTimeMillis()}.zip") },
                "Impor TXT (dari folder)" to { fromTxt.launch(null) },
                "Impor ZIP (pilih file)" to { fromZip.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) }))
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
                    val id = n.getLong("id")
                    fun toggle() { if (id in picked) picked.remove(id) else picked.add(id) }
                    Column(Modifier.animateItem()
                        .background(if (selecting && id in picked) Soft else Color.Transparent)
                        .then(if (grid) Modifier.border(1.dp, Line, MaterialTheme.shapes.medium) else Modifier)
                        /* Geser ke kanan di mode list: pilih catatan dan masuk mode hapus. */
                        .pointerInput(grid, id) {
                            if (!grid) {
                                var dx = 0f
                                detectHorizontalDragGestures(onDragStart = { dx = 0f },
                                    onDragEnd = { if (dx > 72.dp.toPx() && id !in picked) picked.add(id) }) { _, d -> dx += d }
                            }
                        }
                        .combinedClickable(onClick = { if (selecting) toggle() else open(id, n.optInt("type")) },
                            onLongClick = { if (selecting) toggle() else selected = n })) {
                        val date = dates.format(Date(n.optLong("time")))
                        if (grid) Column(Modifier.padding(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(painterResource(R.drawable.i_note), null, Modifier.size(20.dp), tint = Blue)
                                Text(Store.title(n), Modifier.padding(start = 8.dp), fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(Store.preview(n), Modifier.padding(top = 6.dp), color = Sub, fontSize = 13.sp,
                                lineHeight = 18.sp, minLines = 4, maxLines = 4, overflow = TextOverflow.Ellipsis)
                            Text(date, Modifier.fillMaxWidth().padding(top = 6.dp), color = Sub, fontSize = 11.sp,
                                textAlign = TextAlign.End)
                        } else Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (selecting) Checkbox(id in picked, { toggle() }, Modifier.padding(end = 8.dp))
                            Icon(painterResource(R.drawable.i_note), null, Modifier.size(38.dp), tint = Blue)
                            Column(Modifier.padding(start = 14.dp)) {
                                Text(Store.title(n), fontSize = 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(date, Modifier.fillMaxWidth().padding(top = 8.dp), color = Sub, fontSize = 13.sp,
                                    textAlign = TextAlign.End)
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
    if (confirmMany) AlertDialog(onDismissRequest = { confirmMany = false },
        text = { Text("Hapus ${picked.size} catatan?") },
        confirmButton = {
            TextButton({
                val keep = JSONArray()
                Store.load(ctx).objects().filter { it.getLong("id") !in picked }.forEach { keep.put(it) }
                Store.save(ctx, keep)
                picked.clear(); confirmMany = false; reload()
            }) { Text("Hapus") }
        },
        dismissButton = { TextButton({ confirmMany = false }) { Text("Batal") } })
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
    val isNew = remember { !note.has("time") }
    val first = remember {
        if (!isNew) Store.title(note).take(60)
        else {
            val notes = Store.load(ctx).objects()
            val names = notes.map { it.optString("title") }.toSet()
            var n = notes.size + 1
            while ("Note $n" in names) n++
            "Note $n"
        }
    }
    var title by remember { mutableStateOf(TextFieldValue(first, TextRange(0, if (isNew) first.length else 0))) }
    val titleFocus = remember { FocusRequester() }
    var body by remember { mutableStateOf(TextFieldValue(note.optString("body"))) }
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
        val o = JSONObject().put("type", type).put("title", title.text.ifBlank { first })
        if (type == TEXT) return o.put("body", body.text)
        val a = JSONArray()
        rows.filter { it.text.isNotEmpty() }.forEach { a.put(JSONObject().put("t", it.text).put("d", it.done)) }
        return o.put("items", a)
    }
    var before by remember { mutableStateOf(if (isNew) "" else snapshot().toString()) }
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

    var finding by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var cur by remember { mutableIntStateOf(0) }
    var askRevert by remember { mutableStateOf(false) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val scroll = rememberScrollState()
    val listState = rememberLazyListState()
    BackHandler(finding) { finding = false; query = "" }

    fun applySaved() {
        val o = if (before.isEmpty()) null else JSONObject(before)
        title = TextFieldValue(o?.optString("title") ?: first)
        body = TextFieldValue(o?.optString("body") ?: "")
        rows.clear()
        o?.optJSONArray("items")?.objects()?.forEach { rows.add(Item(seq++, it.optString("t"), it.optBoolean("d"))) }
        if (type != TEXT && rows.isEmpty()) rows.add(Item(seq++, "", false))
    }

    val hits: List<Int> = when {
        !finding || query.isEmpty() -> emptyList()
        type == TEXT -> Regex(Regex.escape(query), RegexOption.IGNORE_CASE).findAll(body.text).map { it.range.first }.toList()
        else -> rows.indices.filter { rows[it].text.contains(query, true) }
    }
    val at = if (hits.isEmpty()) -1 else cur.coerceIn(0, hits.size - 1)
    fun step(d: Int) { if (hits.isNotEmpty()) cur = (at + d + hits.size) % hits.size }
    LaunchedEffect(at, query, finding) {
        if (at < 0) return@LaunchedEffect
        if (type == TEXT) layout?.let { scroll.animateScrollTo(it.getLineTop(it.getLineForOffset(hits[at])).toInt()) }
        else listState.animateScrollToItem(hits[at])
    }
    val transform = remember(query, at, hits) {
        if (hits.isEmpty() || type != TEXT) VisualTransformation.None
        else VisualTransformation { t ->
            TransformedText(buildAnnotatedString {
                append(t)
                hits.forEachIndexed { i, st ->
                    addStyle(SpanStyle(background = if (i == at) Color(0xFFFFE082) else Soft), st, st + query.length)
                }
            }, OffsetMapping.Identity)
        }
    }

    /* Menu titik tiga: Revert dan Search (checklist punya satu aksi tambahan). */
    val entries = mutableListOf<Pair<String, () -> Unit>>("Kembalikan" to { askRevert = true }, "Cari" to { finding = true })
    if (type == DURABLE) entries.add("Ulangi centang" to { rows.forEach { it.done = false } })
    if (type == CHECK) entries.add("Buang yang selesai" to { rows.removeAll { it.done }; Unit })

    Scaffold(bottomBar = {
        if (finding) {
            val focus = remember { FocusRequester() }
            Row(Modifier.fillMaxWidth().background(Soft).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                .padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextField(query, { query = it; cur = 0 }, Modifier.weight(1f).focusRequester(focus), singleLine = true,
                    placeholder = { Text("Ketik untuk mencari…") })
                Text(if (hits.isEmpty()) "0" else "${at + 1}/${hits.size}", color = Sub)
                Act(R.drawable.i_down, "Berikutnya") { step(1) }
                Act(R.drawable.i_up, "Sebelumnya") { step(-1) }
            }
            LaunchedEffect(Unit) { focus.requestFocus() }
        }
    }, topBar = {
        TopAppBar(title = {
            val colors = TextSelectionColors(Color.White, Color.White.copy(alpha = 0.35f))
            CompositionLocalProvider(LocalTextSelectionColors provides colors) {
                BasicTextField(title, { title = it }, Modifier.fillMaxWidth().focusRequester(titleFocus),
                    singleLine = true, textStyle = TextStyle(color = Color.White, fontSize = 20.sp),
                    cursorBrush = SolidColor(Color.White))
            }
            LaunchedEffect(Unit) { if (isNew) titleFocus.requestFocus() }
        }, colors = barColors(),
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
            val dens = LocalDensity.current
            val step = with(dens) { line.toPx() }
            BoxWithConstraints(area) {
                val height = maxHeight
                BasicTextField(body, { body = it },
                    Modifier.fillMaxWidth().verticalScroll(scroll),
                    textStyle = TextStyle(color = Ink, fontSize = 18.sp, lineHeight = line,
                        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    visualTransformation = transform, onTextLayout = { layout = it },
                    decorationBox = { field ->
                        /* Baris pertama diberi ruang atas supaya tingginya sama dengan baris lain,
                           dan garis digambar nempel di dasar huruf. */
                        val gap = with(dens) { 1.dp.toPx() }
                        val base = layout?.getLineBaseline(0) ?: 0f
                        val top = if (layout == null) 0f else (step - base - gap).coerceAtLeast(0f)
                        Box(Modifier.fillMaxWidth().heightIn(min = height).drawBehind {
                            var y = top + base + gap
                            while (y < size.height) {
                                drawLine(Line, Offset(8.dp.toPx(), y), Offset(size.width - 8.dp.toPx(), y), 1.dp.toPx())
                                y += step
                            }
                        }.padding(start = 10.dp, end = 10.dp, top = with(dens) { top.toDp() })) { field() }
                    })
            }
        } else Column(area) {
            Text("${rows.count { it.done }} dari ${rows.size} selesai", Modifier.padding(14.dp, 6.dp), color = Sub)
            LazyColumn(Modifier.weight(1f), listState) {
                itemsIndexed(rows, key = { _, it -> it.key }) { i, item ->
                    val requester = remember { FocusRequester() }
                    Row(Modifier.animateItem().background(if (i == hits.getOrNull(at)) Soft else Color.Transparent), verticalAlignment = Alignment.CenterVertically) {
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
    if (askRevert) AlertDialog(onDismissRequest = { askRevert = false },
        text = { Text("Kembalikan catatan ini ke kondisi terakhir yang tersimpan?") },
        confirmButton = { TextButton({ askRevert = false; applySaved() }) { Text("Kembalikan") } },
        dismissButton = { TextButton({ askRevert = false }) { Text("Batal") } })
    if (asking) Confirm({ asking = false }) { deleted = true; Store.delete(ctx, id); close() }
    if (info) {
        val f = DateFormat.getDateTimeInstance()
        AlertDialog(onDismissRequest = { info = false }, title = { Text("Info") },
            text = { Text("Dibuat: ${f.format(Date(id))}\nDiubah: ${f.format(Date(note.optLong("time", id)))}\nKarakter: ${current().length}") },
            confirmButton = { TextButton({ info = false }) { Text("Tutup") } })
    }
}
