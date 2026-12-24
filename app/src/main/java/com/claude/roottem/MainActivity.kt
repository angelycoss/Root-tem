package com.claude.roottem

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var st: Store
    private lateinit var content: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var page: LinearLayout
    private lateinit var banner: TextView
    private lateinit var statusBox: LinearLayout
    private lateinit var devBox: LinearLayout
    private lateinit var connBox: LinearLayout
    private lateinit var domBox: LinearLayout
    private lateinit var allowBox: LinearLayout
    private lateinit var bypassBox: LinearLayout
    private lateinit var kickEdit: EditText
    private lateinit var maxEdit: EditText
    private var names = HashMap<String, String>()
    private lateinit var rateEdit: EditText
    private lateinit var ifaceEdit: EditText
    private lateinit var portEdit: EditText
    private lateinit var aghEdit: EditText
    private lateinit var vifEdit: EditText
    private val pages = ArrayList<LinearLayout>()
    private val tabs = ArrayList<Button>()
    private var cur = 0
    private val h = Handler(Looper.getMainLooper())

    // estado leído del teléfono
    private class Neigh(val ip: String, val mac: String, val state: String)
    private var neigh = ArrayList<Neigh>()
    private var usage = HashMap<String, Pair<Long, Long>>()
    private var blocked = HashMap<String, String>()

    private val green = Color.parseColor("#1B5E20")
    private val red = Color.parseColor("#B71C1C")
    private val grey = Color.parseColor("#757575")
    private val orange = Color.parseColor("#E65100")
    private val bg = Color.parseColor("#F4F6F4")

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private val ticker = object : Runnable {
        override fun run() {
            if (cur == 1) loadState()
            h.postDelayed(this, 6000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        st = Store(this)
        val outer = LinearLayout(this)
        outer.orientation = LinearLayout.VERTICAL
        outer.setBackgroundColor(bg)

        val head = LinearLayout(this)
        head.orientation = LinearLayout.VERTICAL
        head.setPadding(dp(16), dp(20), dp(16), dp(4))
        val title = TextView(this)
        title.text = "Root-tem"
        title.textSize = 24f
        title.setTypeface(null, Typeface.BOLD)
        title.setTextColor(green)
        head.addView(title)
        text(head, "Control del hotspot · v" + BuildConfig.VERSION_NAME, 12f, false, grey)
        outer.addView(head)

        val tabRow = LinearLayout(this)
        tabRow.orientation = LinearLayout.HORIZONTAL
        tabRow.setPadding(dp(8), 0, dp(8), 0)
        val hs = HorizontalScrollView(this)
        hs.isHorizontalScrollBarEnabled = false
        hs.addView(tabRow)
        outer.addView(hs)
        val names = listOf("Inicio", "Dispositivos", "Dominios", "VPN", "Ajustes")
        for (i in names.indices) {
            val t = Button(this)
            t.text = names[i]
            t.isAllCaps = false
            t.setOnClickListener { show(i) }
            tabRow.addView(t, LinearLayout.LayoutParams(-2, dp(44)))
            tabs.add(t)
        }

        scroll = ScrollView(this)
        content = LinearLayout(this)
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(dp(16), dp(4), dp(16), dp(24))
        scroll.addView(content)
        outer.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.VERTICAL
        bar.setPadding(dp(16), dp(6), dp(16), dp(10))
        bar.setBackgroundColor(Color.WHITE)
        banner = text(bar, "", 12f, true, orange)
        banner.visibility = View.GONE
        bar.addView(btn("Aplicar cambios", true) { apply() })
        outer.addView(bar)
        setContentView(outer)

        newPage(); buildHome()
        newPage(); buildDevices()
        newPage(); buildDomains()
        newPage(); buildVpn()
        newPage(); buildSettings()
        show(0)
    }

    override fun onResume() {
        super.onResume()
        h.postDelayed(ticker, 6000)
    }

    override fun onPause() {
        super.onPause()
        h.removeCallbacks(ticker)
    }

    private fun newPage() {
        page = LinearLayout(this)
        page.orientation = LinearLayout.VERTICAL
        content.addView(page)
        pages.add(page)
    }

    private fun show(i: Int) {
        cur = i
        for (k in pages.indices) {
            pages[k].visibility = if (k == i) View.VISIBLE else View.GONE
            tabs[k].setTextColor(if (k == i) Color.WHITE else green)
            val d = GradientDrawable()
            d.cornerRadius = dp(18).toFloat()
            d.setColor(if (k == i) green else Color.TRANSPARENT)
            tabs[k].background = d
        }
        scroll.scrollTo(0, 0)
        when (i) {
            0 -> refreshStatus()
            1 -> loadState()
            2 -> { renderDomains(); refreshStatus() }
            3 -> refreshStatus()
        }
        refreshBanner()
    }

    // ---------- helpers de UI ----------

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
        page.addView(c)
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
        val lp = LinearLayout.LayoutParams(-1, dp(46))
        lp.topMargin = dp(8)
        b.layoutParams = lp
        return b
    }

    private fun small(label: String, color: Int, onClick: () -> Unit): Button {
        val b = Button(this)
        b.text = label
        b.isAllCaps = false
        b.textSize = 12f
        b.setTextColor(color)
        b.setOnClickListener { onClick() }
        b.layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f)
        return b
    }

    private fun sw(parent: LinearLayout, label: String, on: Boolean, f: (Boolean) -> Unit): Switch {
        val s = Switch(this)
        s.text = label
        s.isChecked = on
        s.setPadding(0, dp(6), 0, dp(6))
        s.setOnCheckedChangeListener { _, v -> f(v); markDirty() }
        parent.addView(s)
        return s
    }

    private fun watch(e: EditText) {
        e.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { markDirty() }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
    }

    private fun edit(parent: LinearLayout, value: String, hint: String, number: Boolean): EditText {
        val e = EditText(this)
        e.setSingleLine(true)
        e.hint = hint
        e.setText(value)
        if (number) e.inputType = InputType.TYPE_CLASS_NUMBER
        parent.addView(e)
        watch(e)
        return e
    }

    private fun dot(parent: LinearLayout, label: String, ok: Boolean?, detail: String) {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        r.setPadding(0, dp(3), 0, dp(3))
        val d = TextView(this)
        d.text = "●  "
        d.setTextColor(if (ok == null) grey else if (ok) green else red)
        r.addView(d)
        val t = TextView(this)
        t.text = label + ": " + detail
        t.textSize = 14f
        r.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        parent.addView(r)
    }

    private fun markDirty() {
        if (!st.dirty) st.dirty = true
        refreshBanner()
    }

    private fun refreshBanner() {
        if (st.dirty) {
            banner.text = "Hay cambios sin aplicar."
            banner.visibility = View.VISIBLE
        } else {
            banner.visibility = View.GONE
        }
    }

    private fun info(title: String, msg: String) {
        AlertDialog.Builder(this).setTitle(title).setMessage(msg).setPositiveButton("Cerrar", null).show()
    }

    // ---------- página: Inicio ----------

    private fun buildHome() {
        val c1 = card()
        text(c1, "Estado", 16f, true)
        statusBox = LinearLayout(this)
        statusBox.orientation = LinearLayout.VERTICAL
        c1.addView(statusBox)
        c1.addView(btn("Actualizar estado", false) { refreshStatus() })

        val c2 = card()
        text(c2, "Cómo se usa", 16f, true)
        text(c2, "1. Dispositivos: añade las MAC permitidas, pon límites de velocidad y de datos.\n" +
            "2. Dominios: bloquea páginas o anuncios.\n" +
            "3. VPN: saca el tráfico del hotspot por tu VPN.\n" +
            "4. Toca \"Aplicar cambios\" (abajo). Queda activo también tras reiniciar.", 13f, false, grey)

        val c3 = card()
        text(c3, "Herramientas", 16f, true)
        c3.addView(btn("Ver reglas activas y contadores", false) { showRules() })
        c3.addView(btn("Quitar todo (desactivar filtros)", false) { confirmRemove() })
    }

    private fun refreshStatus() {
        statusBox.removeAllViews()
        val w = TextView(this)
        w.text = "Comprobando..."
        statusBox.addView(w)
        val iface = st.iface
        val vif = st.vpnIface
        thread {
            val r = Root.runAsset(this, "status.sh", iface, vif)
            val kv = HashMap<String, String>()
            for (l in r.out.lines()) {
                val i = l.indexOf('=')
                if (i > 0) kv[l.substring(0, i).trim()] = l.substring(i + 1).trim()
            }
            runOnUiThread {
                statusBox.removeAllViews()
                if (kv["ROOT"] != "0") {
                    dot(statusBox, "Root", false, "sin acceso. Abre Magisk y permite Root-tem.")
                    if (kv["ROOT"] == null && r.out.isNotBlank()) text(statusBox, r.out.trim(), 12f, false, grey)
                    return@runOnUiThread
                }
                dot(statusBox, "Root", true, "concedido")
                dot(statusBox, "Hotspot (" + iface + ")", kv["HS"] == "1", if (kv["HS"] == "1") "encendido" else "apagado")
                dot(statusBox, "Servicio permanente", kv["SVC"] == "1" && kv["P"] == "1",
                    if (kv["P"] != "1") "no instalado" else if (kv["SVC"] == "1") "en marcha" else "instalado, detenido")
                dot(statusBox, "Filtro MAC", kv["F"] == "1", if (kv["F"] == "1") "activo" else "inactivo")
                val lim = kv["R"] == "1" && kv["L"] == "1"
                dot(statusBox, "Límites de velocidad", if (kv["R"] == "1" && kv["L"] != "1") null else lim,
                    if (lim) "activos" else if (kv["R"] == "1") "sin reglas" else "inactivos")
                val dn = kv["DNSR"]?.toIntOrNull() ?: 0
                dot(statusBox, "Filtro de dominios", if (kv["STR"] == "1") (if (dn > 0) true else null) else false,
                    if (kv["STR"] != "1") "tu kernel no lo soporta" else if (dn > 0) dn.toString() + " reglas" else "sin reglas")
                dot(statusBox, "AdGuard Home", if (kv["AGH"] == "1") true else null, if (kv["AGH"] == "1") "en marcha" else "apagado")
                dot(statusBox, "VPN (" + vif + ")", if (kv["VUP"] == "1") true else null, if (kv["VUP"] == "1") "interfaz activa" else "interfaz no encontrada")
                if (st.vpnOn) dot(statusBox, "Hotspot por la VPN", kv["VRT"] == "1", if (kv["VRT"] == "1") "ruta activa" else "ruta no activa")
                dot(statusBox, "IPv6", if (kv["V6"] == "1") true else null, if (kv["V6"] == "1") "filtrado también" else "no disponible")
            }
        }
    }

    // ---------- página: Dispositivos ----------

    private fun buildDevices() {
        val c0 = card()
        text(c0, "Acceso a la red", 16f, true)
        sw(c0, "Solo dispositivos registrados", st.strict) { st.strict = it }
        text(c0, "Si lo activas, cualquier aparato que no esté en la lista blanca es expulsado de la red y no puede volver a entrar (solo se le deja pedir una dirección para que la app vea su nombre). Si tu teléfono no permite desconectar aparatos a la fuerza, quedan sin ninguna conexión aunque sigan apareciendo conectados.", 12f, false, grey)
        text(c0, "Minutos de bloqueo al expulsar a mano", 12f, true, grey).setPadding(0, dp(8), 0, 0)
        kickEdit = EditText(this)
        kickEdit.setSingleLine(true)
        kickEdit.inputType = InputType.TYPE_CLASS_NUMBER
        kickEdit.setText(st.kickMin.toString())
        c0.addView(kickEdit)
        c0.addView(btn("Usar nombres detectados en los aparatos sin nombre", false) { fillNames() })
        c0.addView(btn("Diagnóstico de nombres", false) { namesDiag() })

        val c1 = card()
        text(c1, "Lista blanca", 16f, true)
        text(c1, "Solo estos aparatos tienen internet. Cada uno puede tener su límite de velocidad y su cuota de datos; al superar la cuota se le corta el internet.", 12f, false, grey)
        devBox = LinearLayout(this)
        devBox.orientation = LinearLayout.VERTICAL
        c1.addView(devBox)
        c1.addView(btn("Añadir MAC", true) { editDevice("", "", Dev("", 0, 0), true) })
        c1.addView(btn("Reiniciar el uso de todos", false) { resetUsage("all") })

        val c2 = card()
        text(c2, "Conectados ahora", 16f, true)
        text(c2, "Se actualiza solo cada pocos segundos.", 12f, false, grey)
        connBox = LinearLayout(this)
        connBox.orientation = LinearLayout.VERTICAL
        c2.addView(connBox)
        c2.addView(btn("Actualizar", false) { loadState() })
    }

    private fun loadState() {
        val iface = st.iface
        thread {
            val r = Root.runAsset(this, "state.sh", iface)
            val n = ArrayList<Neigh>()
            val u = HashMap<String, Pair<Long, Long>>()
            val b = HashMap<String, String>()
            val nm = HashMap<String, String>()
            var sec = ""
            for (l in r.out.lines()) {
                val t = l.trim()
                if (t.startsWith("##")) { sec = t; continue }
                if (t.isEmpty()) continue
                when (sec) {
                    "##NEIGH" -> {
                        if (t.contains("FAILED") || t.contains("INCOMPLETE")) continue
                        val p = t.split(Regex("\\s+"))
                        val i = p.indexOf("lladdr")
                        if (i > 0 && i + 1 < p.size && !p[0].contains(":")) {
                            val mac = Mac.norm(p[i + 1])
                            if (mac != null) n.add(Neigh(p[0], mac, p.last()))
                        }
                    }
                    "##USAGE" -> {
                        val p = t.split(" ")
                        if (p.size >= 3) u[p[0]] = Pair(p[1].toLongOrNull() ?: 0L, p[2].toLongOrNull() ?: 0L)
                    }
                    "##NAMES" -> {
                        val i = t.indexOf(' ')
                        if (i > 0) nm[t.substring(0, i)] = t.substring(i + 1).trim()
                    }
                    "##BLOCKED" -> {
                        val p = t.split(" ")
                        b[p[0]] = if (p.size > 1) p[1] else "cuota"
                    }
                }
            }
            runOnUiThread {
                neigh = n
                usage = u
                blocked = b
                names = nm
                renderDevices()
            }
        }
    }

    private fun renderDevices() {
        devBox.removeAllViews()
        val devs = st.devices()
        if (devs.isEmpty()) {
            val t = text(devBox, "Lista vacía: si aplicas el filtro, nadie tendrá internet.", 13f, true, red)
            t.setPadding(0, dp(8), 0, dp(4))
        }
        for ((mac, d) in devs) {
            val box = LinearLayout(this)
            box.orientation = LinearLayout.VERTICAL
            box.setPadding(0, dp(10), 0, dp(6))
            val top = LinearLayout(this)
            top.orientation = LinearLayout.HORIZONTAL
            top.gravity = Gravity.CENTER_VERTICAL
            val nameTv = TextView(this)
            val det = names[mac]
            nameTv.text = if (d.name.isNotEmpty()) d.name else if (det != null) Fmt.pretty(det) + " (detectado)" else "Sin nombre"
            nameTv.textSize = 15f
            nameTv.setTypeface(null, Typeface.BOLD)
            top.addView(nameTv, LinearLayout.LayoutParams(0, -2, 1f))
            val onOff = Switch(this)
            onOff.text = "Internet "
            onOff.isChecked = d.enabled
            onOff.setOnCheckedChangeListener { _, v ->
                val m = st.devices()
                m[mac]?.enabled = v
                st.saveDevices(m)
                markDirty()
                apply()
            }
            top.addView(onOff)
            box.addView(top)
            val rnd = Mac.isRandom(mac)
            text(box, mac + (if (rnd) "  (MAC aleatoria)" else ""), 12f, false, if (rnd) orange else grey)
            val reason = blocked[mac]
            if (!d.enabled) {
                text(box, "SIN INTERNET: apagado a mano", 12f, true, red)
            } else if (reason != null) {
                val why = when (reason) {
                    "horario" -> "fuera del horario permitido"
                    "vencido" -> "el plan venció"
                    "cuota" -> "se acabaron los datos del plan"
                    else -> reason
                }
                text(box, "SIN INTERNET: " + why, 12f, true, red)
            } else {
                text(box, "Con internet", 12f, true, green)
            }
            val ip = neigh.firstOrNull { it.mac == mac }?.ip
            val us = usage[mac] ?: Pair(0L, 0L)
            text(box, (if (ip != null) "IP " + ip + " · " else "Sin conexión · ") +
                "↑ " + Fmt.bytes(us.first) + "  ↓ " + Fmt.bytes(us.second) + "  (total " + Fmt.bytes(us.first + us.second) + ")", 12f)
            text(box, "Velocidad: " + (if (d.rateKb > 0) Fmt.rate(d.rateKb) else if (st.useRate) "global, " + Fmt.rate(st.rateKb) else "sin límite"), 12f, false, grey)
            text(box, "Datos del plan: " + (if (d.quotaMb > 0) Fmt.bytes(us.first + us.second) + " de " + Fmt.quota(d.quotaMb) else "sin cuota"), 12f, false, grey)
            text(box, "Vigencia: " + expiryText(d.expiry), 12f, false, grey)
            text(box, "Horario: " + schedText(d), 12f, false, grey)
            val nd = d.domains.split(",").count { it.isNotBlank() }
            text(box, "Dominios bloqueados solo para él: " + nd, 12f, false, grey)
            val row1 = LinearLayout(this)
            row1.orientation = LinearLayout.HORIZONTAL
            row1.addView(small("Editar", green) { editDevice(mac, d.name, d, false) })
            row1.addView(small("Plan y datos", green) { planDialog(mac) })
            row1.addView(small("Horario", green) { scheduleDialog(mac) })
            box.addView(row1)
            val row2 = LinearLayout(this)
            row2.orientation = LinearLayout.HORIZONTAL
            row2.addView(small("Dominios", green) { devDomainsDialog(mac) })
            row2.addView(small("Reiniciar uso", green) { resetUsage(mac) })
            row2.addView(small("Eliminar", red) { confirmDelete(mac, d.name) })
            box.addView(row2)
            val row3 = LinearLayout(this)
            row3.orientation = LinearLayout.HORIZONTAL
            row3.addView(small("Expulsar ahora", red) { kickDevice(mac, if (d.name.isEmpty()) mac else d.name) })
            box.addView(row3)
            devBox.addView(box)
        }

        connBox.removeAllViews()
        if (neigh.isEmpty()) {
            text(connBox, "Ningún aparato activo (enciende el hotspot).", 13f, false, grey)
        }
        for (n in neigh) {
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(0, dp(6), 0, dp(6))
            val ok = devs.containsKey(n.mac)
            val det = names[n.mac]
            val name = devs[n.mac]?.name?.takeIf { it.isNotEmpty() } ?: (if (det != null) Fmt.pretty(det) else "")
            val col = LinearLayout(this)
            col.orientation = LinearLayout.VERTICAL
            text(col, n.ip + (if (name.isNotEmpty()) "  ·  " + name else ""), 14f, true)
            text(col, n.mac + "  ·  " + n.state + (if (Mac.isRandom(n.mac)) "  · aleatoria" else ""), 11f, false, grey)
            row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            if (ok) {
                val t = TextView(this)
                t.text = "✓ autorizado"
                t.setTextColor(green)
                t.textSize = 12f
                row.addView(t)
            } else {
                val b = small("Autorizar", orange) { editDevice(n.mac, "", Dev("", 0, 0), true) }
                b.layoutParams = LinearLayout.LayoutParams(dp(100), dp(40))
                row.addView(b)
            }
            val kb = small("Expulsar", red) { kickDevice(n.mac, if (name.isEmpty()) n.ip else name) }
            kb.layoutParams = LinearLayout.LayoutParams(dp(90), dp(40))
            row.addView(kb)
            connBox.addView(row)
        }
    }

    private fun editDevice(mac0: String, name0: String, d0: Dev, isNew: Boolean) {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), 0)
        val e1 = EditText(this)
        e1.hint = "MAC (aa:bb:cc:dd:ee:ff)"
        e1.setText(mac0)
        e1.setSingleLine(true)
        e1.isEnabled = isNew || mac0.isEmpty()
        box.addView(e1)
        val e2 = EditText(this)
        e2.hint = "Nombre (opcional)"
        e2.setText(if (name0.isNotEmpty()) name0 else names[mac0]?.let { Fmt.pretty(it) } ?: "")
        e2.setSingleLine(true)
        box.addView(e2)
        val e3 = EditText(this)
        e3.hint = "Velocidad máx. en KB/s (vacío = límite global)"
        e3.inputType = InputType.TYPE_CLASS_NUMBER
        if (d0.rateKb > 0) e3.setText(d0.rateKb.toString())
        box.addView(e3)
        val cb = android.widget.CheckBox(this)
        cb.text = "Aplicar la lista de exclusión de la VPN"
        cb.isChecked = d0.vpnBypass
        box.addView(cb)
        text(box, "1000 KB/s = 1 MB/s. Los datos del plan y la vigencia se cambian en \"Plan y datos\".", 11f, false, grey)
        val sv = ScrollView(this)
        sv.addView(box)
        AlertDialog.Builder(this)
            .setTitle(if (isNew) "Añadir a la lista blanca" else "Editar aparato")
            .setView(sv)
            .setPositiveButton("Guardar") { _, _ ->
                val mac = Mac.norm(e1.text.toString())
                val rate = e3.text.toString().trim().toIntOrNull() ?: 0
                if (mac == null) {
                    toast("MAC no válida. Formato: aa:bb:cc:dd:ee:ff")
                } else if (rate < 0 || rate > 100000 || (rate in 1..9)) {
                    toast("Velocidad no válida (10 a 100000 KB/s)")
                } else {
                    val m = st.devices()
                    val old = m[mac] ?: d0
                    old.name = e2.text.toString().trim()
                    old.rateKb = rate
                    old.vpnBypass = cb.isChecked
                    m[mac] = old
                    st.saveDevices(m)
                    markDirty()
                    renderDevices()
                    if (isNew && Mac.isRandom(mac)) toast("Aviso: MAC aleatoria. Si el aparato olvida la red, cambiará.")
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun kickDevice(mac: String, label: String) {
        val min = kickEdit.text.toString().trim().toIntOrNull() ?: st.kickMin
        val mins = if (min in 1..1440) min else 5
        AlertDialog.Builder(this)
            .setTitle("Expulsar")
            .setMessage(label + "\n\nSe desconecta de la red y no podrá volver a entrar durante " + mins + " minutos.")
            .setPositiveButton("Expulsar") { _, _ ->
                st.kickMin = mins
                thread {
                    val r = Root.runAsset(this, "kick.sh", mac, (mins * 60).toString())
                    runOnUiThread {
                        val ok = r.out.contains("METHOD=hostapd_cli") || r.out.contains("METHOD=iw")
                        toast(if (ok) "Expulsado." else "Bloqueado " + mins + " min. Este teléfono no permite desconectarlo a la fuerza: seguirá apareciendo conectado, pero sin red.")
                        loadState()
                    }
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun fillNames() {
        val m = st.devices()
        var n = 0
        for ((mac, d) in m) {
            val det = names[mac]
            if (d.name.isEmpty() && det != null) { d.name = Fmt.pretty(det); n++ }
        }
        if (n > 0) { st.saveDevices(m); renderDevices() }
        toast(if (n > 0) "Nombres puestos: " + n else "No hay nombres nuevos detectados")
    }

    private fun namesDiag() {
        thread {
            val r = Root.runAsset(this, "names.sh")
            runOnUiThread { dialogText("Nombres detectados", r.out.trim()) }
        }
    }

    private fun applyMaxClients() {
        val n = maxEdit.text.toString().trim().toIntOrNull()
        if (n == null || n < 1 || n > 50) {
            toast("Pon un número entre 1 y 50")
            return
        }
        st.maxClients = n
        thread {
            val r = Root.runAsset(this, "maxclients.sh", n.toString())
            runOnUiThread {
                if (r.out.contains("NOFILE")) {
                    info("No se pudo cambiar", "No encontré el archivo de ajustes del hotspot en este teléfono. Esta opción no está disponible aquí.")
                } else {
                    AlertDialog.Builder(this)
                        .setTitle("Máximo cambiado a " + n)
                        .setMessage(r.out.trim() + "\n\nReinicia el teléfono para que Android lea el ajuste. Si Android lo sobrescribe o el chip no admite más, volverá al valor anterior.")
                        .setPositiveButton("Reiniciar ahora") { _, _ -> thread { Root.run("reboot") } }
                        .setNegativeButton("Más tarde", null)
                        .show()
                }
            }
        }
    }

    private fun confirmDelete(mac: String, name: String) {
        AlertDialog.Builder(this)
            .setTitle("Eliminar de la lista")
            .setMessage((if (name.isEmpty()) mac else name + "\n" + mac) + "\n\nDejará de tener internet cuando apliques los cambios.")
            .setPositiveButton("Eliminar") { _, _ ->
                val m = st.devices()
                m.remove(mac)
                st.saveDevices(m)
                markDirty()
                renderDevices()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun resetUsage(who: String) {
        AlertDialog.Builder(this)
            .setTitle("Reiniciar uso")
            .setMessage(if (who == "all") "Se pone a cero el uso de todos los aparatos." else "Se pone a cero el uso de este aparato (y se restablece su internet si estaba cortado por cuota).")
            .setPositiveButton("Reiniciar") { _, _ ->
                thread {
                    val r = Root.runAsset(this, "reset.sh", who)
                    runOnUiThread {
                        toast(if (r.out.contains("OK")) "Uso reiniciado" else "Error: " + r.out.trim())
                        loadState()
                    }
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ---------- página: Dominios ----------

    private val presetSocial = listOf("tiktok.com", "tiktokv.com", "facebook.com", "fbcdn.net", "instagram.com", "twitter.com", "x.com", "snapchat.com")
    private val presetAds = listOf("doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google.com", "adnxs.com", "taboola.com", "outbrain.com", "moatads.com", "applovin.com", "mopub.com", "unityads.unity3d.com", "ads.tiktok.com")

    private fun buildDomains() {
        val c1 = card()
        text(c1, "Bloqueo de dominios", 16f, true)
        text(c1, "Bloquea nombres de páginas para todos los aparatos del hotspot, sin instalar nada. Funciona sobre las consultas DNS que pasan por el A12. Cada dominio incluye sus subdominios (tiktok.com bloquea también www.tiktok.com).", 12f, false, grey)
        sw(c1, "Activar bloqueo de dominios", st.dnsBlock) { st.dnsBlock = it }
        domBox = LinearLayout(this)
        domBox.orientation = LinearLayout.VERTICAL
        c1.addView(domBox)
        c1.addView(btn("Añadir dominio", true) { addDomainDialog(0) })
        c1.addView(btn("Pegar lista de dominios", false) { pasteDomains(0) })
        c1.addView(btn("Añadir lista: redes sociales", false) { addPreset(presetSocial) })
        c1.addView(btn("Añadir lista: anuncios y rastreo", false) { addPreset(presetAds) })
        c1.addView(btn("Vaciar lista", false) { st.saveDomains(emptyList()); markDirty(); renderDomains() })
        text(c1, "Para bloquear dominios solo a un aparato, usa el botón \"Dominios\" de ese aparato en la pestaña Dispositivos.", 11f, false, grey)

        val cA = card()
        text(cA, "Dominios permitidos sin acceso", 16f, true)
        text(cA, "Lista global de páginas a las que pueden entrar los aparatos que NO tienen internet: los que no están en la lista blanca, los apagados, fuera de horario, sin datos o con el plan vencido. Útil para dejar abierta, por ejemplo, la página donde renuevan su plan o una app de mensajes.", 12f, false, grey)
        allowBox = LinearLayout(this)
        allowBox.orientation = LinearLayout.VERTICAL
        cA.addView(allowBox)
        cA.addView(btn("Permitir dominio", true) { addDomainDialog(1) })
        cA.addView(btn("Pegar lista de dominios permitidos", false) { pasteDomains(1) })
        cA.addView(btn("Vaciar lista", false) { st.saveAllowDomains(emptyList()); markDirty(); renderDomains() })
        text(cA, "Cómo funciona: la app averigua las direcciones IP de cada dominio (y de su versión con www) cada 5 minutos y las deja pasar. Los sitios que usan muchas direcciones distintas (grandes redes de contenido) pueden cargar a medias; añade también los dominios auxiliares que use la página.", 11f, false, grey)
        val c2 = card()
        text(c2, "Cierra las salidas", 16f, true)
        sw(c2, "Bloquear DNS privado (puerto 853)", st.blockDot) { st.blockDot = it }
        text(c2, "Android y Chrome pueden usar DNS cifrado y saltarse el bloqueo. Esto corta el DNS privado clásico (DoT) y fuerza a usar el DNS normal. No frena el DNS sobre HTTPS dentro del navegador: en cada aparato conviene desactivar \"DNS seguro\" en Chrome.", 12f, false, grey)

        val c3 = card()
        text(c3, "AdGuard Home (opcional, bloqueo avanzado)", 16f, true)
        text(c3, "Con AdGuard Home en Termux tienes listas enormes de anuncios y rastreadores. Pasos:\n" +
            "1. En Termux (sin su): pkg update -y && pkg install -y curl tar\n" +
            "2. cd ~ && curl -L -o agh.tar.gz https://github.com/AdguardTeam/AdGuardHome/releases/latest/download/AdGuardHome_linux_arm64.tar.gz\n" +
            "3. tar xzf agh.tar.gz && cd AdGuardHome && ./AdGuardHome\n" +
            "4. En el navegador abre http://127.0.0.1:3000 y en el asistente pon el servidor DNS en el puerto indicado abajo (5353). Cierra Termux con Ctrl+C cuando termines: la app lo arrancará sola.\n" +
            "5. Aquí activa las dos opciones de abajo y toca \"Aplicar cambios\".", 12f, false, grey).setTextIsSelectable(true)
        sw(c3, "Redirigir el DNS del hotspot a AdGuard Home", st.redirDns) { st.redirDns = it }
        text(c3, "Si AdGuard Home no está en marcha, los aparatos se quedan sin DNS. Apaga esta opción para recuperarlo.", 11f, false, red)
        text(c3, "Puerto DNS de AdGuard Home", 12f, false, grey)
        portEdit = edit(c3, st.redirPort.toString(), "5353", true)
        sw(c3, "Arrancar AdGuard Home automáticamente", st.aghAuto) { st.aghAuto = it }
        text(c3, "Carpeta donde está AdGuard Home", 12f, false, grey)
        aghEdit = edit(c3, st.aghDir, "/data/data/com.termux/files/home/AdGuardHome", false)
        renderDomains()
    }

    private val domRe = Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$")

    private fun cleanDomain(s: String): String? {
        var t = s.trim().lowercase()
        t = t.removePrefix("http://").removePrefix("https://").removePrefix("www.")
        t = t.substringBefore("/").trim()
        return if (domRe.matches(t) && t.length <= 100) t else null
    }

    private fun renderDomains() {
        renderDomList(domBox, st.domains(), "Sin dominios bloqueados.") { d ->
            val x = st.domains(); x.remove(d); st.saveDomains(x)
        }
        renderDomList(allowBox, st.allowDomains(), "Ningún dominio permitido.") { d ->
            val x = st.allowDomains(); x.remove(d); st.saveAllowDomains(x)
        }
        if (::bypassBox.isInitialized) {
            renderDomList(bypassBox, st.bypassList(), "Sin exclusiones: todo sale por la VPN.") { d ->
                val x = st.bypassList(); x.remove(d); st.saveBypass(x)
            }
        }
    }

    private fun renderDomList(box: LinearLayout, ds: Set<String>, empty: String, remove: (String) -> Unit) {
        box.removeAllViews()
        if (ds.isEmpty()) {
            text(box, empty, 13f, false, grey).setPadding(0, dp(8), 0, dp(4))
            return
        }
        text(box, ds.size.toString() + " dominios", 12f, true, green).setPadding(0, dp(8), 0, 0)
        for (d in ds) {
            val r = LinearLayout(this)
            r.orientation = LinearLayout.HORIZONTAL
            r.gravity = Gravity.CENTER_VERTICAL
            val t = TextView(this)
            t.text = d
            t.textSize = 14f
            r.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
            val b = small("Quitar", red) {
                remove(d)
                markDirty()
                renderDomains()
            }
            b.layoutParams = LinearLayout.LayoutParams(dp(90), dp(38))
            r.addView(b)
            box.addView(r)
        }
    }

    private val ipRe = Regex("^[0-9]{1,3}(\\.[0-9]{1,3}){3}(/[0-9]{1,2})?$")

    private fun cleanTarget(x: String): String? {
        val t = x.trim()
        return if (ipRe.matches(t)) t else cleanDomain(x)
    }

    private fun addDomains(list: List<String>, kind: Int = 0): Int {
        val s = when (kind) { 1 -> st.allowDomains(); 2 -> st.bypassList(); else -> st.domains() }
        var n = 0
        for (x in list) {
            val c = (if (kind == 2) cleanTarget(x) else cleanDomain(x)) ?: continue
            if (s.size >= 300) break
            if (s.add(c)) n++
        }
        if (n > 0) {
            when (kind) { 1 -> st.saveAllowDomains(s); 2 -> st.saveBypass(s); else -> st.saveDomains(s) }
            markDirty()
            renderDomains()
        }
        return n
    }

    private fun addPreset(l: List<String>) {
        toast("Añadidos: " + addDomains(l))
    }

    private fun addDomainDialog(kind: Int = 0) {
        val e = EditText(this)
        e.hint = "ejemplo.com"
        e.setSingleLine(true)
        e.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        val box = LinearLayout(this)
        box.setPadding(dp(20), dp(8), dp(20), 0)
        box.addView(e, LinearLayout.LayoutParams(-1, -2))
        AlertDialog.Builder(this)
            .setTitle(when (kind) { 1 -> "Permitir dominio"; 2 -> "Excluir de la VPN"; else -> "Bloquear dominio" })
            .setView(box)
            .setPositiveButton("Añadir") { _, _ ->
                if (addDomains(listOf(e.text.toString()), kind) == 0) toast("Dominio no válido o ya está en la lista")
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun pasteDomains(kind: Int = 0) {
        val e = EditText(this)
        e.hint = "Un dominio por línea"
        e.minLines = 5
        e.gravity = Gravity.TOP
        val box = LinearLayout(this)
        box.setPadding(dp(20), dp(8), dp(20), 0)
        box.addView(e, LinearLayout.LayoutParams(-1, -2))
        AlertDialog.Builder(this)
            .setTitle("Pegar lista")
            .setView(box)
            .setPositiveButton("Añadir") { _, _ ->
                val parts = e.text.toString().split(Regex("[\\s,;]+"))
                toast("Añadidos: " + addDomains(parts, kind))
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ---------- plan, horario y dominios por aparato ----------

    private fun expiryText(exp: Long): String {
        if (exp <= 0L) return "sin vencimiento"
        val now = System.currentTimeMillis() / 1000
        val date = java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale.getDefault()).format(java.util.Date(exp * 1000))
        if (exp <= now) return "VENCIDO el " + date
        val left = (exp - now) / 86400
        return "hasta " + date + " (quedan " + (if (left >= 1) left.toString() + " días" else "menos de 1 día") + ")"
    }

    private fun schedText(d: Dev): String = when (d.schedMode) {
        1 -> Fmt.hm(d.schedStart) + " a " + Fmt.hm(d.schedEnd) + ", " + Fmt.days(d.schedDays)
        2 -> "sin horario"
        else -> if (st.schedOn) "global, " + Fmt.hm(st.schedStart) + " a " + Fmt.hm(st.schedEnd) + ", " + Fmt.days(st.schedDays) else "global (desactivado)"
    }

    private fun planDialog(mac: String) {
        val d = st.devices()[mac] ?: return
        val us = usage[mac] ?: Pair(0L, 0L)
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), 0)
        text(box, "Usado: " + Fmt.bytes(us.first + us.second) + " · Vigencia: " + expiryText(d.expiry), 12f, false, grey)
        val e1 = EditText(this)
        e1.hint = "Datos del plan: 500, 500mb, 2gb (vacío = sin cuota)"
        e1.setSingleLine(true)
        if (d.quotaMb > 0) e1.setText(d.quotaMb.toString() + "mb")
        box.addView(e1)
        val e2 = EditText(this)
        e2.hint = "Renovar vigencia: días desde hoy (0 = quitar)"
        e2.inputType = InputType.TYPE_CLASS_NUMBER
        e2.setSingleLine(true)
        box.addView(e2)
        text(box, "Si dejas los días vacíos, la vigencia actual no cambia. Al vencer el plan o agotarse los datos se corta el internet de ese aparato.", 11f, false, grey)
        val ck = android.widget.CheckBox(this)
        ck.text = "Reiniciar el uso (plan nuevo)"
        box.addView(ck)
        val sv = ScrollView(this)
        sv.addView(box)
        AlertDialog.Builder(this)
            .setTitle("Plan de " + (if (d.name.isEmpty()) mac else d.name))
            .setView(sv)
            .setPositiveButton("Guardar") { _, _ ->
                val q = Fmt.parseMb(e1.text.toString())
                val days = e2.text.toString().trim()
                if (q == null) {
                    toast("Cantidad no válida")
                } else {
                    val m = st.devices()
                    val x = m[mac] ?: return@setPositiveButton
                    x.quotaMb = q
                    if (days.isNotEmpty()) {
                        val n = days.toLongOrNull() ?: 0L
                        x.expiry = if (n <= 0L) 0L else System.currentTimeMillis() / 1000 + n * 86400
                    }
                    st.saveDevices(m)
                    markDirty()
                    if (ck.isChecked) {
                        thread {
                            Root.runAsset(this, "reset.sh", mac)
                            runOnUiThread { apply() }
                        }
                    } else {
                        apply()
                    }
                }
            }
            .setNeutralButton("Añadir más datos") { _, _ -> addDataDialog(mac) }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun addDataDialog(mac: String) {
        val d = st.devices()[mac] ?: return
        val us = usage[mac] ?: Pair(0L, 0L)
        val e = EditText(this)
        e.hint = "Datos a añadir: 500, 500mb, 2gb"
        e.setSingleLine(true)
        val e2 = EditText(this)
        e2.hint = "Días extra de vigencia (opcional)"
        e2.inputType = InputType.TYPE_CLASS_NUMBER
        e2.setSingleLine(true)
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), 0)
        text(box, if (d.quotaMb > 0) "Plan actual: " + Fmt.quota(d.quotaMb) + ", usado " + Fmt.bytes(us.first + us.second) + "." else "Ahora no tiene cuota. Lo que añadas será lo que le queda desde este momento.", 12f, false, grey)
        box.addView(e)
        box.addView(e2)
        text(box, "Se suma al plan actual; no borra lo que ya usó. Si tenía el internet cortado por falta de datos, vuelve en unos segundos.", 11f, false, grey)
        AlertDialog.Builder(this)
            .setTitle("Añadir datos")
            .setView(box)
            .setPositiveButton("Añadir") { _, _ ->
                val add = Fmt.parseMb(e.text.toString())
                val extra = e2.text.toString().trim().toLongOrNull() ?: 0L
                if (add == null || add <= 0) {
                    toast("Cantidad no válida")
                } else {
                    val m = st.devices()
                    val x = m[mac] ?: return@setPositiveButton
                    val usedMb = ((us.first + us.second) / 1048576L).toInt() + 1
                    x.quotaMb = if (x.quotaMb > 0) x.quotaMb + add else usedMb + add
                    if (extra > 0) {
                        val base = if (x.expiry > System.currentTimeMillis() / 1000) x.expiry else System.currentTimeMillis() / 1000
                        x.expiry = base + extra * 86400
                    }
                    st.saveDevices(m)
                    markDirty()
                    apply()
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    /** Selector de horario reutilizable: dos horas y siete días. */
    private class SchedUi(val view: LinearLayout, val get: () -> Triple<Int, Int, Int>)

    private fun schedUi(start0: Int, end0: Int, days0: Int, onChange: () -> Unit): SchedUi {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        var start = start0
        var end = end0
        var days = days0
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        val b1 = Button(this)
        val b2 = Button(this)
        b1.isAllCaps = false
        b2.isAllCaps = false
        b1.text = "Desde " + Fmt.hm(start)
        b2.text = "Hasta " + Fmt.hm(end)
        b1.setOnClickListener {
            android.app.TimePickerDialog(this, { _, hh, mm ->
                start = hh * 60 + mm
                b1.text = "Desde " + Fmt.hm(start)
                onChange()
            }, start / 60, start % 60, true).show()
        }
        b2.setOnClickListener {
            android.app.TimePickerDialog(this, { _, hh, mm ->
                end = hh * 60 + mm
                b2.text = "Hasta " + Fmt.hm(end)
                onChange()
            }, end / 60, end % 60, true).show()
        }
        row.addView(b1, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(b2, LinearLayout.LayoutParams(0, -2, 1f))
        box.addView(row)
        val dr = LinearLayout(this)
        dr.orientation = LinearLayout.HORIZONTAL
        val labels = listOf("L", "M", "X", "J", "V", "S", "D")
        for (i in labels.indices) {
            val c = android.widget.CheckBox(this)
            c.text = labels[i]
            c.isChecked = (days shr i) and 1 == 1
            c.setOnCheckedChangeListener { _, v ->
                days = if (v) days or (1 shl i) else days and (1 shl i).inv()
                onChange()
            }
            dr.addView(c, LinearLayout.LayoutParams(0, -2, 1f))
        }
        box.addView(dr)
        text(box, "Si la hora de inicio y de fin son iguales, el horario cubre todo el día. Si el fin es menor que el inicio, el horario cruza la medianoche.", 11f, false, grey)
        return SchedUi(box) { Triple(start, end, days) }
    }

    private fun scheduleDialog(mac: String) {
        val d = st.devices()[mac] ?: return
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), 0)
        val rg = android.widget.RadioGroup(this)
        val r0 = android.widget.RadioButton(this)
        r0.text = "Usar el horario global"
        r0.id = View.generateViewId()
        val r1 = android.widget.RadioButton(this)
        r1.text = "Horario propio"
        r1.id = View.generateViewId()
        val r2 = android.widget.RadioButton(this)
        r2.text = "Sin horario (siempre permitido)"
        r2.id = View.generateViewId()
        rg.addView(r0)
        rg.addView(r1)
        rg.addView(r2)
        rg.check(when (d.schedMode) { 1 -> r1.id; 2 -> r2.id; else -> r0.id })
        box.addView(rg)
        val ui = schedUi(d.schedStart, d.schedEnd, d.schedDays) { }
        box.addView(ui.view)
        val sv = ScrollView(this)
        sv.addView(box)
        AlertDialog.Builder(this)
            .setTitle("Horario de " + (if (d.name.isEmpty()) mac else d.name))
            .setView(sv)
            .setPositiveButton("Guardar") { _, _ ->
                val m = st.devices()
                val x = m[mac] ?: return@setPositiveButton
                val t = ui.get()
                x.schedMode = if (rg.checkedRadioButtonId == r1.id) 1 else if (rg.checkedRadioButtonId == r2.id) 2 else 0
                x.schedStart = t.first
                x.schedEnd = t.second
                x.schedDays = if (t.third == 0) 127 else t.third
                st.saveDevices(m)
                markDirty()
                apply()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun devDomainsDialog(mac: String) {
        val d = st.devices()[mac] ?: return
        val e = EditText(this)
        e.hint = "Un dominio por línea"
        e.minLines = 6
        e.gravity = Gravity.TOP
        e.setText(d.domains.split(",").filter { it.isNotBlank() }.joinToString("\n"))
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), 0)
        text(box, "Estos dominios se bloquean solo para este aparato (además de la lista general). Incluyen sus subdominios.", 12f, false, grey)
        box.addView(e, LinearLayout.LayoutParams(-1, -2))
        val sv = ScrollView(this)
        sv.addView(box)
        AlertDialog.Builder(this)
            .setTitle("Dominios de " + (if (d.name.isEmpty()) mac else d.name))
            .setView(sv)
            .setPositiveButton("Guardar") { _, _ ->
                val list = LinkedHashSet<String>()
                for (x in e.text.toString().split(Regex("[\\s,;]+"))) {
                    val c = cleanDomain(x)
                    if (c != null && list.size < 100) list.add(c)
                }
                val m = st.devices()
                m[mac]?.domains = list.joinToString(",")
                st.saveDevices(m)
                markDirty()
                renderDevices()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ---------- página: VPN ----------

    private fun buildVpn() {
        val c0 = card()
        text(c0, "Hotspot por la VPN", 16f, true)
        text(c0, "Hace que todo lo que usen los aparatos de tu hotspot salga cifrado por tu VPN (Proton VPN u otra), y no solo las apps del A12. Es una función experimental: depende de tu Android y de la app de VPN. Si algo falla, apaga el interruptor, toca \"Aplicar cambios\" y todo vuelve a la normalidad.", 12f, false, grey)

        val c1 = card()
        text(c1, "Qué hay que hacer, paso a paso", 16f, true)
        text(c1, "1. Instala la app de Proton VPN (o WireGuard) en el A12 y entra con tu cuenta.\n\n" +
            "2. En la app, elige el protocolo WireGuard: gasta menos procesador. Desactiva \"Split tunneling\" (túnel dividido) para que no haya apps fuera de la VPN.\n\n" +
            "3. Conecta la VPN en el A12 y comprueba que el icono de llave aparece arriba.\n\n" +
            "4. Ajustes de Android → Conexiones → Más ajustes de conexión → VPN → engranaje junto a Proton VPN: activa \"VPN siempre activada\" y \"Bloquear conexiones sin VPN\".\n\n" +
            "5. Vuelve aquí, toca \"Detectar interfaz\" y elige la interfaz que aparece (suele ser tun0 o wg0).\n\n" +
            "6. Activa \"Enrutar hotspot por la VPN\" y \"Kill switch del hotspot\", y toca \"Aplicar cambios\".\n\n" +
            "7. Toca \"Comprobar VPN\": debe mostrar la interfaz, la regla de ruta, la tabla 200 con una ruta default y respuesta al ping.\n\n" +
            "8. En un aparato del hotspot abre una página que muestre tu IP pública: debe salir la del servidor de Proton, no la de Starlink.", 12f)

        val c2 = card()
        text(c2, "Opciones", 16f, true)
        sw(c2, "Enrutar hotspot por la VPN", st.vpnOn) { st.vpnOn = it }
        text(c2, "Crea una ruta especial (tabla 200) y una regla NAT para que el tráfico de swlan0 salga por la VPN.", 11f, false, grey)
        sw(c2, "Kill switch del hotspot", st.vpnKill) { st.vpnKill = it }
        text(c2, "Si la VPN se cae, los aparatos del hotspot se quedan sin internet en lugar de salir sin cifrar. Recomendado.", 11f, false, grey)
        text(c2, "Interfaz de la VPN", 12f, true, grey).setPadding(0, dp(8), 0, 0)
        vifEdit = edit(c2, st.vpnIface, "tun0", false)
        c2.addView(btn("Detectar interfaz", false) { detectVpn() })
        c2.addView(btn("Comprobar VPN", false) { checkVpn() })

        val cx = card()
        text(cx, "Excluir de la VPN", 16f, true)
        text(cx, "Dominios (o rangos de IP) que saldrán directo por Starlink aunque la VPN esté activa. Útil para páginas que fallan o van lentas con VPN. Se aplica a todos los aparatos; en \"Editar\" de un aparato puedes quitarle esta exclusión. Solo funciona con \"Enrutar hotspot por la VPN\" activado.", 12f, false, grey)
        bypassBox = LinearLayout(this)
        bypassBox.orientation = LinearLayout.VERTICAL
        cx.addView(bypassBox)
        cx.addView(btn("Añadir dominio o IP", true) { addDomainDialog(2) })
        cx.addView(btn("Pegar lista", false) { pasteDomains(2) })
        cx.addView(btn("Añadir lista: YouTube (dominios)", false) {
            toast("Añadidos: " + addDomains(listOf("youtube.com", "youtu.be", "googlevideo.com", "ytimg.com", "ggpht.com"), 2))
        })
        cx.addView(btn("Añadir lista: rangos de IP de Google/YouTube", false) {
            toast("Añadidos: " + addDomains(listOf("74.125.0.0/16", "173.194.0.0/16", "172.217.0.0/16", "142.250.0.0/15", "216.58.192.0/19", "209.85.128.0/17", "108.177.0.0/17", "208.65.152.0/22", "208.117.224.0/19"), 2))
        })
        cx.addView(btn("Vaciar lista", false) { st.saveBypass(emptyList()); markDirty(); renderDomains() })
        text(cx, "Aviso: los vídeos de YouTube salen de muchísimos servidores que cambian; por nombre la app solo conoce algunos, y por eso existe la lista de rangos de IP. Esos rangos son de Google en general (también Gmail, Búsqueda, Maps...), así que todo eso saldrá sin VPN. Saltarse la VPN no quita los anuncios de YouTube.", 11f, false, orange)

        val c3 = card()
        text(c3, "Ten en cuenta", 16f, true)
        text(c3, "• Velocidad: con VPN el A12 reparte unos 1 a 2 MB/s (1000 a 2000 KB/s) en total entre todos los aparatos.\n" +
            "• Tus aparatos mostrarán la IP del servidor de Proton, no la de Puerto Rico; cambian los anuncios y la región de algunos servicios.\n" +
            "• Si cambias de servidor en Proton, la interfaz suele seguir siendo la misma.\n" +
            "• Con el kill switch activo y la VPN apagada, el hotspot no da internet. Es lo esperado.\n" +
            "• El DNS de los aparatos pasa por el A12: con AdGuard Home sus consultas también salen por la VPN.", 12f, false, grey)
        renderDomains()
    }

    private fun detectVpn() {
        thread {
            val r = Root.runAsset(this, "vpnif.sh")
            val list = r.out.lines().map { it.trim() }.filter { it.isNotEmpty() }
            runOnUiThread {
                if (list.isEmpty()) {
                    info("Sin interfaces de VPN", "No hay ninguna VPN activa. Conecta Proton VPN en el A12 y vuelve a intentarlo.")
                } else {
                    AlertDialog.Builder(this)
                        .setTitle("Elige la interfaz")
                        .setItems(list.toTypedArray()) { _, i -> vifEdit.setText(list[i]) }
                        .show()
                }
            }
        }
    }

    private fun checkVpn() {
        val vif = vifEdit.text.toString().trim()
        if (!Regex("^[A-Za-z0-9_.-]{2,15}$").matches(vif)) {
            toast("Nombre de interfaz no válido")
            return
        }
        val iface = st.iface
        toast("Comprobando...")
        thread {
            val r = Root.runAsset(this, "vpncheck.sh", vif, iface, "200")
            runOnUiThread { dialogText("Comprobación de la VPN", r.out.trim()) }
        }
    }

    // ---------- página: Ajustes ----------

    private fun buildSettings() {
        val c1 = card()
        text(c1, "Límite de velocidad global", 16f, true)
        text(c1, "Se aplica a cada aparato que no tenga su propio límite, en subida y en bajada.", 12f, false, grey)
        sw(c1, "Activar límite global", st.useRate) { st.useRate = it }
        text(c1, "Velocidad máxima por aparato (KB/s)", 12f, false, grey)
        rateEdit = edit(c1, st.rateKb.toString(), "300", true)
        text(c1, "Referencia: 300 KB/s = 0.30 MB/s · 500 KB/s = 0.50 MB/s · 1000 KB/s = 1 MB/s. El A12 como repetidor da unos 1.9 a 3.1 MB/s (1900 a 3100 KB/s) en total.", 11f, false, grey)

        val cs = card()
        text(cs, "Horario de internet global", 16f, true)
        text(cs, "Los aparatos solo tienen internet dentro de este horario. Cada aparato puede usar el global, uno propio o ninguno (botón \"Horario\" en Dispositivos). Usa la hora y los días del teléfono.", 12f, false, grey)
        sw(cs, "Activar horario global", st.schedOn) { st.schedOn = it }
        val gs = schedUi(st.schedStart, st.schedEnd, st.schedDays) { }
        cs.addView(gs.view)
        cs.addView(btn("Guardar horario global", false) {
            val t = gs.get()
            st.schedStart = t.first
            st.schedEnd = t.second
            st.schedDays = if (t.third == 0) 127 else t.third
            markDirty()
            toast("Horario guardado. Toca \"Aplicar cambios\".")
        })

        val c2 = card()
        text(c2, "Interfaz del hotspot", 16f, true)
        ifaceEdit = edit(c2, st.iface, "swlan0", false)
        text(c2, "Normalmente swlan0 en el Galaxy A12.", 11f, false, grey)

        val cm = card()
        text(cm, "Máximo de dispositivos del hotspot", 16f, true)
        text(cm, "Sube el número de aparatos que acepta el Mobile Hotspot (hasta 50). Cambia el ajuste del sistema y hay que reiniciar el teléfono. Ojo: algunos modelos limitan los aparatos por el chip Wi-Fi y no aceptarán más de 8 a 10 por mucho que lo subas; en ese caso el cambio no tendrá efecto.", 12f, false, grey)
        maxEdit = EditText(this)
        maxEdit.setSingleLine(true)
        maxEdit.inputType = InputType.TYPE_CLASS_NUMBER
        maxEdit.setText(st.maxClients.toString())
        cm.addView(maxEdit)
        cm.addView(btn("Aplicar máximo de dispositivos", false) { applyMaxClients() })

        val c3 = card()
        text(c3, "Acerca de", 16f, true)
        text(c3, "Root-tem v" + BuildConfig.VERSION_NAME + "\nRequiere root (Magisk). Los ajustes se guardan en /data/adb/roottem y el servicio en /data/adb/service.d/hotspot-filter.sh.", 12f, false, grey)
    }

    // ---------- acciones ----------

    private fun apply() {
        val kb = rateEdit.text.toString().trim().toIntOrNull()
        if (kb == null || kb < 10 || kb > 100000) {
            show(4); toast("Velocidad global no válida (10 a 100000 KB/s)"); return
        }
        val iface = ifaceEdit.text.toString().trim()
        val vif = vifEdit.text.toString().trim()
        val ifRe = Regex("^[A-Za-z0-9_.-]{2,15}$")
        if (!ifRe.matches(iface)) { show(4); toast("Interfaz del hotspot no válida"); return }
        if (!ifRe.matches(vif)) { show(3); toast("Interfaz de la VPN no válida"); return }
        val port = portEdit.text.toString().trim().toIntOrNull()
        if (port == null || port < 1 || port > 65535) { show(2); toast("Puerto no válido"); return }
        val dir = aghEdit.text.toString().trim()
        if (!Regex("^[A-Za-z0-9_./-]*$").matches(dir)) { show(2); toast("Ruta de AdGuard Home no válida"); return }
        st.rateKb = kb
        st.iface = iface
        st.vpnIface = vif
        st.redirPort = port
        st.aghDir = dir
        val doIt = {
            toast("Aplicando...")
            thread {
                val r = ConfGen.applyAll(this, st)
                runOnUiThread {
                    if (r.out.contains("OK")) {
                        st.dirty = false
                        toast("Aplicado. Queda activo también tras reiniciar.")
                    } else {
                        toast("Error: " + r.out.trim())
                    }
                    refreshBanner()
                    refreshStatus()
                    if (cur == 1) loadState()
                }
            }
            Unit
        }
        if (st.devices().isEmpty()) {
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

    private fun dialogText(title: String, body: String) {
        val tv = TextView(this)
        tv.text = body
        tv.typeface = Typeface.MONOSPACE
        tv.textSize = 11f
        tv.setTextIsSelectable(true)
        tv.setPadding(dp(16), dp(8), dp(16), dp(8))
        val sv = ScrollView(this)
        sv.addView(tv)
        AlertDialog.Builder(this).setTitle(title).setView(sv).setPositiveButton("Cerrar", null).show()
    }

    private fun showRules() {
        thread {
            val r = Root.runAsset(this, "show.sh")
            runOnUiThread { dialogText("Reglas activas", r.out.trim()) }
        }
    }

    private fun confirmRemove() {
        AlertDialog.Builder(this)
            .setTitle("Quitar todo")
            .setMessage("Se borran las reglas, el servicio y el arranque automático. Los aparatos tendrán internet sin filtro. Tus listas y ajustes de la app se conservan.")
            .setPositiveButton("Quitar") { _, _ ->
                thread {
                    val r = Root.runAsset(this, "remove.sh")
                    runOnUiThread {
                        toast(if (r.out.contains("OK")) "Filtros desactivados" else "Error: " + r.out.trim())
                        st.dirty = true
                        refreshBanner()
                        refreshStatus()
                    }
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }
}
