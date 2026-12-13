package com.bloxforge.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.Editable
import android.text.InputType
import android.text.Spannable
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : Activity() {
    private lateinit var viewport: Viewport3D
    private lateinit var explorer: ListView
    private lateinit var props: ScrollView
    private lateinit var propsBox: LinearLayout
    private lateinit var scriptPane: LinearLayout
    private lateinit var editor: EditText
    private lateinit var scriptTitle: TextView
    private lateinit var adapter: ArrayAdapter<String>
    private var player: MediaPlayer? = null
    private var loading = false
    private val reqObj = 1; private val reqAudio = 2; private val reqExport = 3

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun btn(t: String, a: () -> Unit) = Button(this).apply {
        text = t; isAllCaps = false; textSize = 12f; setOnClickListener { a() }
    }
    private fun label(t: String) = TextView(this).apply {
        text = t; setTextColor(Color.WHITE); textSize = 14f; setPadding(dp(8), dp(6), dp(8), dp(2))
    }
    private fun fmt(f: Float) = if (f == f.toInt().toFloat()) f.toInt().toString() else String.format("%.2f", f)
    private fun num(e: EditText, d: Float) = e.text.toString().toFloatOrNull() ?: d
    private fun assetsDir() = File(filesDir, "assets").apply { mkdirs() }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Project.load(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.parseColor("#1E1E2E")) }

        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(
            "🧱 Part" to { addItem(Kind.PART) }, "◺ Cuña" to { addItem(Kind.WEDGE) },
            "🔺 Pirámide" to { addItem(Kind.PYRAMID) }, "📜 Script" to { addItem(Kind.SCRIPT) },
            "📦 Importar 3D (.obj)" to { pickFile("*/*", reqObj) }, "🔊 Importar audio" to { pickFile("audio/*", reqAudio) },
            "💾 Guardar" to { Project.save(this); toast("Guardado") },
            "📤 Exportar .rbxlx" to { export() }, "🚀 Publicar" to { publishDialog() }
        ).forEach { (t, a) -> bar.addView(btn(t, a)) }
        root.addView(HorizontalScrollView(this).apply { addView(bar) })

        viewport = Viewport3D(this).apply { onPick = { refreshAll() } }
        adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, ArrayList<String>())
        explorer = ListView(this).apply {
            this.adapter = this@MainActivity.adapter
            setOnItemClickListener { _, _, pos, _ ->
                val s = Project.items[pos]; Project.selected = s; refreshAll()
                if (s.kind == Kind.SCRIPT) show(3)
            }
            setOnItemLongClickListener { _, _, pos, _ -> confirmDelete(Project.items[pos]); true }
        }
        propsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        props = ScrollView(this).apply { addView(propsBox) }
        buildScriptPane()

        val frame = FrameLayout(this)
        for (v in listOf(viewport, explorer, props, scriptPane)) frame.addView(v, FrameLayout.LayoutParams(-1, -1))
        root.addView(frame, LinearLayout.LayoutParams(-1, 0, 1f))

        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("🌍 3D", "🗂 Explorer", "⚙ Propiedades", "📜 Script").forEachIndexed { i, t ->
            tabs.addView(btn(t) { show(i) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        root.addView(tabs)
        setContentView(root)
        refreshAll(); show(0)
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    private fun show(i: Int) {
        listOf<View>(viewport, explorer, props, scriptPane).forEachIndexed { k, v ->
            v.visibility = if (k == i) View.VISIBLE else View.GONE
        }
    }

    private fun addItem(kind: Kind) {
        val n = Project.items.count { it.kind == kind } + 1
        val item = Item(kind, kind.label.substringAfter(' ') + n)
        if (kind == Kind.SCRIPT) item.source = "print(\"Hola desde BloxForge\")\n"
        Project.items.add(item); Project.selected = item; refreshAll()
        toast("${item.name} añadido")
    }

    private fun refreshAll() {
        adapter.clear()
        adapter.addAll(Project.items.map { (if (it === Project.selected) "▶ " else "   ") + it.kind.label + "  " + it.name })
        adapter.notifyDataSetChanged()
        viewport.invalidate(); buildProps(); loadScript()
    }

    private fun confirmDelete(s: Item) {
        AlertDialog.Builder(this).setMessage("¿Eliminar ${s.name}?")
            .setPositiveButton("Sí") { _, _ ->
                Project.items.remove(s); if (Project.selected === s) Project.selected = null; refreshAll()
            }.setNegativeButton("No", null).show()
    }

    private fun row(name: String, v: String, numeric: Boolean): EditText {
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), 0, dp(8), 0) }
        r.addView(TextView(this).apply { text = name; setTextColor(Color.LTGRAY); setWidth(dp(100)) })
        val e = EditText(this).apply {
            setText(v); setTextColor(Color.WHITE); setSingleLine()
            if (numeric) inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
        }
        r.addView(e, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        propsBox.addView(r)
        return e
    }

    private fun buildProps() {
        propsBox.removeAllViews()
        val s = Project.selected
        if (s == null) { propsBox.addView(label("Toca un objeto en 3D o elígelo en el Explorer.")); return }
        propsBox.addView(label(s.kind.label))
        val nm = row("Name", s.name, false)
        val fx: List<EditText> = if (s.hasGeometry()) listOf(
            row("X", fmt(s.x), true), row("Y", fmt(s.y), true), row("Z", fmt(s.z), true),
            row("Size X", fmt(s.sx), true), row("Size Y", fmt(s.sy), true), row("Size Z", fmt(s.sz), true),
            row("Rotación Y", fmt(s.ry), true), row("Color", String.format("#%06X", s.color and 0xFFFFFF), false)
        ) else emptyList()
        if (s.kind == Kind.SOUND) {
            propsBox.addView(label("Archivo: ${s.source}"))
            propsBox.addView(btn("▶ Reproducir") { play(s) })
            propsBox.addView(btn("⏹ Parar") { player?.release(); player = null })
        }
        if (s.kind == Kind.SCRIPT) propsBox.addView(btn("Abrir en editor") { show(3) })
        propsBox.addView(btn("✔ Aplicar") {
            s.name = nm.text.toString().ifBlank { s.name }
            if (fx.isNotEmpty()) {
                s.x = num(fx[0], s.x); s.y = num(fx[1], s.y); s.z = num(fx[2], s.z)
                s.sx = num(fx[3], s.sx); s.sy = num(fx[4], s.sy); s.sz = num(fx[5], s.sz); s.ry = num(fx[6], s.ry)
                try { s.color = Color.parseColor(fx[7].text.toString().trim()) } catch (e: Exception) { toast("Color inválido (usa #RRGGBB)") }
            }
            refreshAll()
        })
        propsBox.addView(btn("⧉ Duplicar") { val c = s.copy(); Project.items.add(c); Project.selected = c; refreshAll() })
        propsBox.addView(btn("🗑 Eliminar") { confirmDelete(s) })
    }

    // ---------- Editor de scripts ----------
    private val kw = Regex("\\b(local|function|end|if|then|else|elseif|for|while|do|return|and|or|not|nil|true|false|in|repeat|until|break)\\b")
    private val api = Regex("\\b(game|workspace|script|Instance|Vector3|CFrame|Color3|task|print|wait|warn|math|string|table|Enum)\\b")
    private val numRe = Regex("\\b\\d+(\\.\\d+)?\\b")
    private val strRe = Regex("\"[^\"\\n]*\"|'[^'\\n]*'")
    private val comRe = Regex("--[^\\n]*")

    private fun highlight(e: Editable) {
        for (sp in e.getSpans(0, e.length, ForegroundColorSpan::class.java)) e.removeSpan(sp)
        val t = e.toString()
        fun paint(r: Regex, color: String) {
            for (m in r.findAll(t)) e.setSpan(ForegroundColorSpan(Color.parseColor(color)), m.range.first, m.range.last + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        paint(numRe, "#FAB387"); paint(api, "#89B4FA"); paint(kw, "#CBA6F7"); paint(strRe, "#A6E3A1"); paint(comRe, "#6C7086")
    }

    private fun buildScriptPane() {
        scriptPane = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scriptTitle = label("")
        scriptPane.addView(scriptTitle)
        editor = EditText(this).apply {
            typeface = Typeface.MONOSPACE; textSize = 13f; setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#11111B")); gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(e: Editable) {
                    if (loading) return
                    val sel = Project.selected
                    if (sel != null && sel.kind == Kind.SCRIPT) sel.source = e.toString()
                    highlight(e)
                }
            })
        }
        scriptPane.addView(editor, LinearLayout.LayoutParams(-1, 0, 1f))
        val sym = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("  ", "(", ")", "{", "}", "[", "]", "\"", "'", "=", "==", ".", ":", ",", "#", "local ", "function ", "end", "then", "do").forEach { t ->
            sym.addView(btn(if (t == "  ") "⇥" else t.trim()) { editor.text.insert(editor.selectionStart.coerceAtLeast(0), t) })
        }
        scriptPane.addView(HorizontalScrollView(this).apply { addView(sym) })
    }

    private fun loadScript() {
        val s = Project.selected
        loading = true
        if (s != null && s.kind == Kind.SCRIPT) {
            scriptTitle.text = "📜 ${s.name}"; editor.isEnabled = true; editor.setText(s.source)
        } else {
            scriptTitle.text = "Elige un Script en el Explorer (o añade uno con 📜 Script)"; editor.isEnabled = false; editor.setText("")
        }
        loading = false
        highlight(editor.text)
    }

    // ---------- Archivos ----------
    private fun pickFile(mime: String, req: Int) {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = mime }, req)
    }

    private fun queryName(uri: Uri): String? = contentResolver.query(uri, null, null, null, null)?.use { c ->
        val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (c.moveToFirst() && i >= 0) c.getString(i) else null
    }

    private fun copyIn(uri: Uri): File {
        val name = (queryName(uri) ?: "archivo").replace("/", "_")
        val f = File(assetsDir(), name)
        contentResolver.openInputStream(uri)?.use { inp -> f.outputStream().use { inp.copyTo(it) } }
        return f
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        val uri = data?.data
        if (res != RESULT_OK || uri == null) return
        try {
            when (req) {
                reqObj -> {
                    val f = copyIn(uri); toast("Leyendo modelo…")
                    Thread {
                        val m = ObjParser.parse(f)
                        runOnUiThread {
                            if (m == null) toast("No pude leer ese .obj") else {
                                val item = Item(Kind.MESH, f.nameWithoutExtension)
                                item.source = f.name; item.mesh = m; item.sx = 4f; item.sy = 4f; item.sz = 4f
                                Project.items.add(item); Project.selected = item; refreshAll()
                                if (m.faces.size > 6000) toast("Modelo pesado: ${m.faces.size} caras")
                            }
                        }
                    }.start()
                }
                reqAudio -> {
                    val f = copyIn(uri)
                    val item = Item(Kind.SOUND, f.nameWithoutExtension); item.source = f.name
                    Project.items.add(item); Project.selected = item; refreshAll(); show(2)
                }
                reqExport -> {
                    contentResolver.openOutputStream(uri)?.use { it.write(RbxExport.build(Project.items).toByteArray(Charsets.UTF_8)) }
                    toast("Exportado")
                }
            }
        } catch (e: Exception) { toast("Error: ${e.message}") }
    }

    private fun export() {
        startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "application/xml"; putExtra(Intent.EXTRA_TITLE, "BloxForge.rbxlx")
        }, reqExport)
    }

    private fun play(s: Item) {
        player?.release()
        try {
            player = MediaPlayer().apply { setDataSource(File(assetsDir(), s.source).path); prepare(); start() }
        } catch (e: Exception) { toast("No pude reproducir: ${e.message}") }
    }

    // ---------- Publicar con Open Cloud ----------
    private fun publishDialog() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), 0) }
        val key = EditText(this).apply { hint = "API key de Open Cloud"; setSingleLine() }
        val uni = EditText(this).apply { hint = "Universe ID"; inputType = InputType.TYPE_CLASS_NUMBER }
        val pl = EditText(this).apply { hint = "Place ID"; inputType = InputType.TYPE_CLASS_NUMBER }
        box.addView(key); box.addView(uni); box.addView(pl)
        AlertDialog.Builder(this).setTitle("Publicar: reemplaza la versión publicada de ese lugar").setView(box)
            .setPositiveButton("Publicar") { _, _ ->
                publish(key.text.toString().trim(), uni.text.toString().trim(), pl.text.toString().trim(), RbxExport.build(Project.items)) { msg ->
                    AlertDialog.Builder(this).setMessage(msg).setPositiveButton("OK", null).show()
                }
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun publish(apiKey: String, universe: String, place: String, xml: String, cb: (String) -> Unit) {
        Thread {
            val msg = try {
                val url = URL("https://apis.roblox.com/universes/v1/$universe/places/$place/versions?versionType=Published")
                val c = url.openConnection() as HttpURLConnection
                c.requestMethod = "POST"; c.doOutput = true
                c.setRequestProperty("x-api-key", apiKey)
                c.setRequestProperty("Content-Type", "application/xml")
                c.outputStream.use { it.write(xml.toByteArray(Charsets.UTF_8)) }
                val code = c.responseCode
                val body = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText() ?: ""
                "HTTP $code\n$body"
            } catch (e: Exception) { "Error: ${e.message}" }
            runOnUiThread { cb(msg) }
        }.start()
    }

    override fun onPause() {
        super.onPause()
        Project.save(this); player?.release(); player = null
    }
}
