package com.claude.roottem

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var st: Store
    private lateinit var root: LinearLayout
    private lateinit var statusBox: LinearLayout
    private lateinit var listBox: LinearLayout
    private lateinit var banner: TextView
    private lateinit var rateEdit: EditText
    private lateinit var ifaceEdit: EditText
    private lateinit var rateSwitch: Switch

    private val green = Color.parseColor("#1B5E20")
    private val red = Color.parseColor("#B71C1C")
    private val grey = Color.parseColor("#757575")
    private val bg = Color.parseColor("#F4F6F4")

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        st = Store(this)
        val sv = ScrollView(this)
        sv.setBackgroundColor(bg)
        root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(16), dp(24), dp(16), dp(32))
        sv.addView(root)
        setContentView(sv)
        build()
        refresh()
    }

    override fun onResume() {
        super.onResume()
        if (::statusBox.isInitialized) refresh()
    }

    // ---------- UI ----------

    private fun card(): LinearLayout {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.setPadding(dp(16), dp(14), dp(16), dp(14))
        val d = GradientDrawable()
        d.setColor(Color.WHITE)
        d.cornerRadius = dp(12).toFloat()
        d.setStroke(dp(1), Color.parseColor("#E0E4E0"))
        c.background = d
        val lp = LinearLayout.LayoutParams(-1, -2)
        lp.topMargin = dp(12)
        c.layoutParams = lp
        root.addView(c)
        return c
    }

    private fun text(parent: LinearLayout, s: String, size: Float = 14f, bold: Boolean = false, color: Int = Color.parseColor("#212121")): TextView {
        val t = TextView(this)
        t.text = s
        t.textSize = size
        t.setTextColor(color)
        if (bold) t.setTypeface(null, Typeface.BOLD)
        parent.addView(t)
        return t
    }

    private fun btn(label: String, primary: Boolean, onClick: () -> Unit): Button {
        val b = Button(this)
        b.text = label
        b.isAllCaps = false
        b.setTextColor(if (primary) Color.WHITE else green)
        val d = GradientDrawable()
        d.cornerRadius = dp(10).toFloat()
        if (primary) d.setColor(green) else {
            d.setColor(Color.WHITE)
            d.setStroke(dp(1), green)
        }
        b.background = d
        b.setOnClickListener { onClick() }
        val lp = LinearLayout.LayoutParams(-1, dp(48))
        lp.topMargin = dp(8)
        b.layoutParams = lp
        return b
    }

    private fun build() {
        val title = TextView(this)
        title.text = "Root-tem"
        title.textSize = 26f
        title.setTypeface(null, Typeface.BOLD)
        title.setTextColor(green)
        root.addView(title)
        text(root, "Control del hotspot · v" + BuildConfig.VERSION_NAME, 13f, false, grey)

        // Estado
        val c1 = card()
        text(c1, "Estado", 16f, true)
        statusBox = LinearLayout(this)
        statusBox.orientation = LinearLayout.VERTICAL
        c1.addView(statusBox)
        banner = text(c1, "", 13f, true, Color.parseColor("#E65100"))
        banner.visibility = View.GONE
        c1.addView(btn("Actualizar estado", false) { refresh() })

        // Lista blanca
        val c2 = card()
        text(c2, "Lista blanca de MAC", 16f, true)
        text(c2, "Solo estos aparatos tendrán internet por el hotspot.", 12f, false, grey)
        listBox = LinearLayout(this)
        listBox.orientation = LinearLayout.VERTICAL
        c2.addView(listBox)
        c2.addView(btn("Añadir MAC", true) { addMacDialog("", "") })
        c2.addView(btn("Añadir desde conectados", false) { pickConnected() })

        // Límite
        val c3 = card()
        text(c3, "Límite de velocidad por aparato", 16f, true)
        rateSwitch = Switch(this)
        rateSwitch.text = "Activar límite"
        rateSwitch.isChecked = st.useRate
        rateSwitch.setOnCheckedChangeListener { _, v -> st.useRate = v; markDirty() }
        c3.addView(rateSwitch)
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        c3.addView(row)
        rateEdit = EditText(this)
        rateEdit.inputType = InputType.TYPE_CLASS_NUMBER
        rateEdit.setText(st.rateKb.toString())
        rateEdit.layoutParams = LinearLayout.LayoutParams(dp(110), -2)
        row.addView(rateEdit)
        text(row, "  KB/s  (" + String.format("%.2f", st.rateKb / 1000.0) + " MB/s)", 13f, false, grey)
        text(c3, "Se aplica a cada aparato, en subida y en bajada.", 12f, false, grey)

        // Ajustes
        val c4 = card()
        text(c4, "Interfaz del hotspot", 16f, true)
        ifaceEdit = EditText(this)
        ifaceEdit.setText(st.iface)
        ifaceEdit.setSingleLine(true)
        c4.addView(ifaceEdit)
        text(c4, "Normalmente swlan0 en el Galaxy A12.", 12f, false, grey)

        // Acciones
        val c5 = card()
        text(c5, "Acciones", 16f, true)
        c5.addView(btn("Aplicar cambios", true) { apply() })
        c5.addView(btn("Ver reglas activas y contadores", false) { showRules() })
        c5.addView(btn("Quitar todo (desactivar filtro)", false) { confirmRemove() })
    }

    private fun markDirty() {
        st.dirty = true
        refreshBanner()
    }

    private fun refreshBanner() {
        if (st.dirty) {
            banner.text = "Hay cambios sin aplicar. Toca \"Aplicar cambios\"."
            banner.visibility = View.VISIBLE
        } else {
            banner.visibility = View.GONE
        }
    }

    private fun dot(parent: LinearLayout, label: String, ok: Boolean?, detail: String) {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        r.setPadding(0, dp(4), 0, dp(4))
        val d = TextView(this)
        d.text = "●  "
        d.setTextColor(if (ok == null) grey else if (ok) green else red)
        r.addView(d)
        val t = TextView(this)
        t.text = label + ": " + detail
        t.textSize = 14f
        r.addView(t)
        parent.addView(r)
    }

    private fun renderList() {
        listBox.removeAllViews()
        val m = st.macs()
        if (m.isEmpty()) {
            val t = text(listBox, "Lista vacía: si aplicas el filtro, nadie tendrá internet.", 13f, true, red)
            t.setPadding(0, dp(8), 0, dp(4))
            return
        }
        for ((mac, name) in m) {
            val r = LinearLayout(this)
            r.orientation = LinearLayout.HORIZONTAL
            r.gravity = Gravity.CENTER_VERTICAL
            r.setPadding(0, dp(8), 0, dp(8))
            val col = LinearLayout(this)
            col.orientation = LinearLayout.VERTICAL
            col.layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            text(col, if (name.isEmpty()) "Sin nombre" else name, 15f, true)
            val sub = mac + if (Mac.isRandom(mac)) "  (MAC aleatoria)" else ""
            text(col, sub, 12f, false, if (Mac.isRandom(mac)) Color.parseColor("#E65100") else grey)
            r.addView(col)
            val del = Button(this)
            del.text = "Eliminar"
            del.isAllCaps = false
            del.setTextColor(red)
            del.setOnClickListener { confirmDelete(mac, name) }
            r.addView(del)
            listBox.addView(r)
        }
    }

    // ---------- Acciones ----------

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun refresh() {
        renderList()
        refreshBanner()
        statusBox.removeAllViews()
        val t = TextView(this)
        t.text = "Comprobando..."
        statusBox.addView(t)
        val iface = st.iface
        thread {
            val r = Root.runAsset(this, "status.sh", iface, 20)
            val kv = HashMap<String, String>()
            for (l in r.out.lines()) {
                val i = l.indexOf('=')
                if (i > 0) kv[l.substring(0, i).trim()] = l.substring(i + 1).trim()
            }
            runOnUiThread {
                statusBox.removeAllViews()
                if (kv["ROOT"] != "0") {
                    dot(statusBox, "Root", false, "sin acceso. Abre Magisk y permite Root-tem.")
                    if (r.out.isNotBlank() && kv["ROOT"] == null) {
                        text(statusBox, r.out.trim(), 12f, false, grey)
                    }
                    return@runOnUiThread
                }
                dot(statusBox, "Root", true, "concedido")
                dot(statusBox, "Hotspot (" + iface + ")", kv["HS"] == "1", if (kv["HS"] == "1") "encendido" else "apagado")
                dot(statusBox, "Filtro MAC", kv["F"] == "1", if (kv["F"] == "1") "activo" else "inactivo")
                val lim = kv["R"] == "1" && kv["L"] == "1"
                dot(statusBox, "Límite de velocidad", if (kv["R"] == "1" && kv["L"] != "1") null else lim,
                    if (lim) "activo" else if (kv["R"] == "1") "sin reglas (desactivado)" else "inactivo")
                dot(statusBox, "Arranque automático", kv["P"] == "1", if (kv["P"] == "1") "instalado" else "no instalado")
                dot(statusBox, "IPv6", if (kv["V6"] == "1") true else null, if (kv["V6"] == "1") "también filtrado" else "no disponible")
            }
        }
    }

    private fun addMacDialog(mac0: String, name0: String) {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), 0)
        val e1 = EditText(this)
        e1.hint = "MAC (aa:bb:cc:dd:ee:ff)"
        e1.setText(mac0)
        e1.setSingleLine(true)
        e1.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        val e2 = EditText(this)
        e2.hint = "Nombre (opcional)"
        e2.setText(name0)
        e2.setSingleLine(true)
        box.addView(e1)
        box.addView(e2)
        AlertDialog.Builder(this)
            .setTitle("Añadir a la lista blanca")
            .setView(box)
            .setPositiveButton("Añadir") { _, _ ->
                val mac = Mac.norm(e1.text.toString())
                if (mac == null) {
                    toast("MAC no válida. Formato: aa:bb:cc:dd:ee:ff")
                } else {
                    val m = st.macs()
                    m[mac] = e2.text.toString().trim()
                    st.saveMacs(m)
                    markDirty()
                    renderList()
                    if (Mac.isRandom(mac)) {
                        toast("Aviso: es una MAC aleatoria. Si el aparato olvida la red, cambiará.")
                    }
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun confirmDelete(mac: String, name: String) {
        AlertDialog.Builder(this)
            .setTitle("Eliminar de la lista")
            .setMessage((if (name.isEmpty()) mac else name + "\n" + mac) + "\n\nDejará de tener internet cuando apliques los cambios.")
            .setPositiveButton("Eliminar") { _, _ ->
                val m = st.macs()
                m.remove(mac)
                st.saveMacs(m)
                markDirty()
                renderList()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun pickConnected() {
        val iface = st.iface
        toast("Buscando aparatos conectados...")
        thread {
            val r = Root.runAsset(this, "neigh.sh", iface, 20)
            val found = LinkedHashMap<String, String>() // mac -> ip
            for (l in r.out.lines()) {
                if (l.contains("FAILED") || l.contains("INCOMPLETE")) continue
                val p = l.trim().split(Regex("\\s+"))
                val i = p.indexOf("lladdr")
                if (i > 0 && i + 1 < p.size) {
                    val mac = Mac.norm(p[i + 1]) ?: continue
                    found[mac] = p[0]
                }
            }
            runOnUiThread {
                if (found.isEmpty()) {
                    toast("No hay aparatos activos. Enciende el hotspot y abre una página en cada aparato.")
                    return@runOnUiThread
                }
                val macs = found.keys.toList()
                val known = st.macs()
                val labels = macs.map {
                    found[it] + "  " + it + (if (Mac.isRandom(it)) "  (aleatoria)" else "") + (if (known.containsKey(it)) "  ✓" else "")
                }.toTypedArray()
                val checked = BooleanArray(macs.size) { false }
                AlertDialog.Builder(this)
                    .setTitle("Aparatos conectados")
                    .setMultiChoiceItems(labels, checked) { _, which, isChecked -> checked[which] = isChecked }
                    .setPositiveButton("Añadir") { _, _ ->
                        val m = st.macs()
                        var n = 0
                        for (k in macs.indices) {
                            if (checked[k] && !m.containsKey(macs[k])) {
                                m[macs[k]] = ""
                                n++
                            }
                        }
                        if (n > 0) {
                            st.saveMacs(m)
                            markDirty()
                            renderList()
                        }
                        toast(if (n > 0) "Añadidos: " + n else "No se añadió ninguno")
                    }
                    .setNegativeButton("Cancelar", null)
                    .show()
            }
        }
    }

    private fun apply() {
        val kb = rateEdit.text.toString().trim().toIntOrNull()
        if (kb == null || kb < 10 || kb > 100000) {
            toast("Velocidad no válida (10 a 100000 KB/s)")
            return
        }
        val iface = ifaceEdit.text.toString().trim()
        if (!Regex("^[A-Za-z0-9_.-]{2,15}$").matches(iface)) {
            toast("Nombre de interfaz no válido")
            return
        }
        st.rateKb = kb
        st.iface = iface
        st.useRate = rateSwitch.isChecked
        val doIt = {
            toast("Aplicando...")
            thread {
                val r = ScriptGen.applyCmd(this, st)
                runOnUiThread {
                    if (r.out.contains("OK")) {
                        st.dirty = false
                        toast("Aplicado. Quedará activo también tras reiniciar.")
                    } else {
                        toast("Error: " + r.out.trim())
                    }
                    refresh()
                }
            }
            Unit
        }
        if (st.macs().isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("Lista vacía")
                .setMessage("Si aplicas el filtro sin ninguna MAC, nadie tendrá internet por el hotspot. ¿Continuar?")
                .setPositiveButton("Continuar") { _, _ -> doIt() }
                .setNegativeButton("Cancelar", null)
                .show()
        } else {
            doIt()
        }
    }

    private fun showRules() {
        val iface = st.iface
        thread {
            val r = Root.runAsset(this, "show.sh", iface, 20)
            runOnUiThread {
                val tv = TextView(this)
                tv.text = r.out.trim()
                tv.typeface = Typeface.MONOSPACE
                tv.textSize = 11f
                tv.setTextIsSelectable(true)
                tv.setPadding(dp(16), dp(8), dp(16), dp(8))
                val sv = ScrollView(this)
                sv.addView(tv)
                AlertDialog.Builder(this)
                    .setTitle("Reglas activas")
                    .setView(sv)
                    .setPositiveButton("Cerrar", null)
                    .show()
            }
        }
    }

    private fun confirmRemove() {
        AlertDialog.Builder(this)
            .setTitle("Quitar todo")
            .setMessage("Se borran las reglas y el arranque automático. Cualquier aparato conectado tendrá internet sin filtro. La lista de MAC de la app se conserva.")
            .setPositiveButton("Quitar") { _, _ ->
                val iface = st.iface
                thread {
                    val r = Root.runAsset(this, "remove.sh", iface, 30)
                    runOnUiThread {
                        toast(if (r.out.contains("OK")) "Filtro desactivado" else "Error: " + r.out.trim())
                        st.dirty = true
                        refresh()
                    }
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }
}
