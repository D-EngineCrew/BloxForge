package com.bloxforge.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class Kind(val label: String) {
    PART("🧱 Part"), WEDGE("◺ Cuña"), PYRAMID("🔺 Pirámide"),
    MESH("📦 Malla"), SCRIPT("📜 Script"), SOUND("🔊 Sonido")
}

class Mesh(val verts: FloatArray, val faces: List<IntArray>)

class Item(var kind: Kind, var name: String) {
    var x = 0f; var y = 3f; var z = 0f
    var sx = 4f; var sy = 2f; var sz = 4f
    var ry = 0f
    var color = 0xFFA3A2A5.toInt()
    var source = ""
    var mesh: Mesh? = null
    fun hasGeometry() = kind != Kind.SCRIPT && kind != Kind.SOUND
    fun copy(): Item {
        val c = Item(kind, name + "2")
        c.x = x + 1f; c.y = y; c.z = z; c.sx = sx; c.sy = sy; c.sz = sz; c.ry = ry
        c.color = color; c.source = source; c.mesh = mesh
        return c
    }
}

object Shapes {
    val cube = Mesh(
        floatArrayOf(-.5f,-.5f,-.5f, .5f,-.5f,-.5f, .5f,.5f,-.5f, -.5f,.5f,-.5f,
            -.5f,-.5f,.5f, .5f,-.5f,.5f, .5f,.5f,.5f, -.5f,.5f,.5f),
        listOf(intArrayOf(0,1,2,3), intArrayOf(4,5,6,7), intArrayOf(0,1,5,4),
            intArrayOf(2,3,7,6), intArrayOf(1,2,6,5), intArrayOf(0,3,7,4)))
    val wedge = Mesh(
        floatArrayOf(-.5f,-.5f,-.5f, .5f,-.5f,-.5f, .5f,-.5f,.5f, -.5f,-.5f,.5f, -.5f,.5f,.5f, .5f,.5f,.5f),
        listOf(intArrayOf(0,1,2,3), intArrayOf(3,2,5,4), intArrayOf(0,1,5,4), intArrayOf(0,3,4), intArrayOf(1,2,5)))
    val pyramid = Mesh(
        floatArrayOf(-.5f,-.5f,-.5f, .5f,-.5f,-.5f, .5f,-.5f,.5f, -.5f,-.5f,.5f, 0f,.5f,0f),
        listOf(intArrayOf(0,1,2,3), intArrayOf(0,1,4), intArrayOf(1,2,4), intArrayOf(2,3,4), intArrayOf(3,0,4)))
}

object ObjParser {
    fun parse(file: File): Mesh? {
        try {
            val v = ArrayList<Float>(); val faces = ArrayList<IntArray>()
            file.forEachLine { line ->
                val p = line.trim().split(Regex("\\s+"))
                if (p[0] == "v" && p.size >= 4) {
                    v.add(p[1].toFloat()); v.add(p[2].toFloat()); v.add(p[3].toFloat())
                } else if (p[0] == "f" && p.size >= 4) {
                    val n = v.size / 3
                    faces.add(IntArray(p.size - 1) { i ->
                        val idx = p[i + 1].substringBefore('/').toInt()
                        if (idx < 0) n + idx else idx - 1
                    })
                }
            }
            if (v.isEmpty() || faces.isEmpty()) return null
            val a = v.toFloatArray(); val n = a.size / 3
            val mn = FloatArray(3) { Float.MAX_VALUE }; val mx = FloatArray(3) { -Float.MAX_VALUE }
            for (k in 0 until n) for (d in 0..2) { mn[d] = minOf(mn[d], a[3*k+d]); mx[d] = maxOf(mx[d], a[3*k+d]) }
            val ext = maxOf(mx[0]-mn[0], mx[1]-mn[1], mx[2]-mn[2]).coerceAtLeast(1e-6f)
            for (k in 0 until n) for (d in 0..2) a[3*k+d] = (a[3*k+d] - (mn[d]+mx[d])/2f) / ext
            val ok = faces.filter { f -> f.all { it in 0 until n } }
            return if (ok.isEmpty()) null else Mesh(a, ok)
        } catch (e: Exception) { return null }
    }
}

object Project {
    val items = ArrayList<Item>()
    var selected: Item? = null

    fun reset() {
        items.clear()
        val b = Item(Kind.PART, "Baseplate")
        b.y = -0.5f; b.sx = 60f; b.sy = 1f; b.sz = 60f; b.color = 0xFF3F8F3F.toInt()
        items.add(b); selected = null
    }

    fun geometry(i: Item): Mesh? = when (i.kind) {
        Kind.PART -> Shapes.cube
        Kind.WEDGE -> Shapes.wedge
        Kind.PYRAMID -> Shapes.pyramid
        Kind.MESH -> i.mesh
        else -> null
    }

    fun save(ctx: Context) {
        val arr = JSONArray()
        for (i in items) arr.put(JSONObject().apply {
            put("kind", i.kind.name); put("name", i.name)
            put("x", i.x.toDouble()); put("y", i.y.toDouble()); put("z", i.z.toDouble())
            put("sx", i.sx.toDouble()); put("sy", i.sy.toDouble()); put("sz", i.sz.toDouble())
            put("ry", i.ry.toDouble()); put("color", i.color); put("source", i.source)
        })
        File(ctx.filesDir, "project.json").writeText(arr.toString())
    }

    fun load(ctx: Context) {
        reset()
        val f = File(ctx.filesDir, "project.json")
        if (!f.exists()) return
        try {
            val arr = JSONArray(f.readText())
            items.clear()
            for (n in 0 until arr.length()) {
                val o = arr.getJSONObject(n)
                val i = Item(Kind.valueOf(o.getString("kind")), o.getString("name"))
                i.x = o.getDouble("x").toFloat(); i.y = o.getDouble("y").toFloat(); i.z = o.getDouble("z").toFloat()
                i.sx = o.getDouble("sx").toFloat(); i.sy = o.getDouble("sy").toFloat(); i.sz = o.getDouble("sz").toFloat()
                i.ry = o.getDouble("ry").toFloat(); i.color = o.getInt("color"); i.source = o.getString("source")
                if (i.kind == Kind.MESH) i.mesh = ObjParser.parse(File(File(ctx.filesDir, "assets"), i.source))
                items.add(i)
            }
        } catch (e: Exception) { reset() }
    }
}

object RbxExport {
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    fun build(items: List<Item>): String {
        val sb = StringBuilder("<roblox version=\"4\">\n")
        var id = 0
        sb.append("<Item class=\"Workspace\" referent=\"RBX${id++}\"><Properties><string name=\"Name\">Workspace</string></Properties>\n")
        for (i in items) {
            val cls = when (i.kind) { Kind.PART -> "Part"; Kind.WEDGE -> "WedgePart"; else -> continue }
            val r = Math.toRadians(i.ry.toDouble()); val c = Math.cos(r); val s = Math.sin(r)
            val col = i.color.toLong() and 0xFFFFFFFFL
            sb.append("<Item class=\"$cls\" referent=\"RBX${id++}\"><Properties>")
            sb.append("<string name=\"Name\">${esc(i.name)}</string>")
            sb.append("<CoordinateFrame name=\"CFrame\"><X>${i.x}</X><Y>${i.y}</Y><Z>${i.z}</Z>")
            sb.append("<R00>$c</R00><R01>0</R01><R02>$s</R02><R10>0</R10><R11>1</R11><R12>0</R12>")
            sb.append("<R20>${-s}</R20><R21>0</R21><R22>$c</R22></CoordinateFrame>")
            sb.append("<Vector3 name=\"size\"><X>${i.sx}</X><Y>${i.sy}</Y><Z>${i.sz}</Z></Vector3>")
            sb.append("<Color3uint8 name=\"Color3uint8\">$col</Color3uint8><bool name=\"Anchored\">true</bool>")
            sb.append("</Properties></Item>\n")
        }
        sb.append("</Item>\n")
        sb.append("<Item class=\"ServerScriptService\" referent=\"RBX${id++}\"><Properties><string name=\"Name\">ServerScriptService</string></Properties>\n")
        for (i in items) {
            if (i.kind != Kind.SCRIPT) continue
            sb.append("<Item class=\"Script\" referent=\"RBX${id++}\"><Properties><string name=\"Name\">${esc(i.name)}</string>")
            sb.append("<ProtectedString name=\"Source\"><![CDATA[${i.source.replace("]]>", "]]]]><![CDATA[>")}]]></ProtectedString>")
            sb.append("</Properties></Item>\n")
        }
        sb.append("</Item>\n</roblox>\n")
        return sb.toString()
    }
}
