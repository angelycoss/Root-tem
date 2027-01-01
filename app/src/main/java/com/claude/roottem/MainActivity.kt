package com.claude.roottem

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.Spinner
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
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
    private lateinit var errBox: LinearLayout
    private var diagNow = ""
    private var errLog = ArrayList<String>()
    private var errOpen = false
    private var portalActive = false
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
    private lateinit var homeConn: LinearLayout
    private lateinit var consBox: LinearLayout
    private lateinit var speedBox: LinearLayout
    private lateinit var histBox: LinearLayout
    private lateinit var histBtn: Button
    private var histOpen = false
    private var domOpen = false
    private var seenMacs = ArrayList<String>()
    private var netday = ArrayList<LongArray>()
    private lateinit var profBox: LinearLayout
    private val profOpen = HashSet<String>()
    private lateinit var slowBox: LinearLayout
    private lateinit var ipBox: LinearLayout
    private lateinit var trafBox: LinearLayout
    private lateinit var trafStatus: TextView
    private lateinit var trafUpEdit: EditText
    private lateinit var trafDevSp: Spinner
    private lateinit var trafPerSp: Spinner
    private lateinit var trafGroup: CheckBox
    private lateinit var graph: SpeedGraph
    private lateinit var netDot: View
    private lateinit var netLabel: TextView
    private val srcBtns = ArrayList<Button>()
    private var cbOk: Boolean? = null
    private var pingOk: Boolean? = null
    private var lastRx = -1L
    private var lastTx = -1L
    private var lastT = 0L
    private var sampling = false
    private class TRow(val day: String, val mac: String, val domain: String, val up: Long, val down: Long, val q: Long)
    private var trafRows = ArrayList<TRow>()
    private var trafMacs = ArrayList<String>()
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
            if (Remote.admin && Remote.ended) {
                Remote.forget()
                toast("El host terminó la sesión de administración.")
                recreate()
                return
            }
            if (cur == 1 || cur == 0) loadState()
            if (cur == 7 && ::hostBox.isInitialized) renderHost()
            updateModeTag()
            netCheck()
            if (Remote.admin && !Remote.online) thread {
                if (Remote.autoReconnect()) runOnUiThread { toast("Se recuperó la conexión con el host."); updateModeTag() }
            }
            h.postDelayed(this, 6000)
        }
    }

    private val meterTick = object : Runnable {
        override fun run() {
            if (cur == 0 && st.meterOn) sample()
            h.postDelayed(this, 1000)
        }
    }

    // ---------- círculo de internet ----------

    private fun updateDot() {
        val ok = (cbOk == true && !Remote.admin) || pingOk == true
        val known = cbOk != null || pingOk != null
        if (Remote.admin && !Remote.online) {
            val g = GradientDrawable()
            g.shape = GradientDrawable.OVAL
            g.setColor(Color.parseColor("#C62828"))
            netDot.background = g
            netLabel.text = "Host sin conexión"
            return
        }
        val g = GradientDrawable()
        g.shape = GradientDrawable.OVAL
        g.setColor(if (!known) grey else if (ok) Color.parseColor("#2E7D32") else Color.parseColor("#C62828"))
        netDot.background = g
        netLabel.text = if (!known) "Comprobando" else if (ok) "Con internet" else "Sin internet"
    }

    private fun netCheck() {
        if (cbOk == true && !Remote.admin) { pingOk = null; updateDot(); return }
        thread {
            val r = RootShell.exec("ping -c1 -W2 1.1.1.1 >/dev/null 2>&1 && echo OK")
            if (r != null) pingOk = r.contains("OK")
            runOnUiThread { updateDot() }
        }
    }

    private fun watchNet() {
        if (Remote.admin) return
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(n: Network, c: NetworkCapabilities) {
                    cbOk = c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                    runOnUiThread { updateDot() }
                }
                override fun onLost(n: Network) {
                    cbOk = false
                    runOnUiThread { updateDot(); netCheck() }
                }
            })
        } catch (e: Exception) {
        }
    }

    private var uiReady = false
    private lateinit var modeTag: TextView
    private lateinit var hostBox: LinearLayout
    private var qrShown = false
    private var pendingPair: android.net.Uri? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Remote.init(this)
        pendingPair = intent?.data
        if (AppLock.enabled(this)) showLock(true) { launchMain() } else launchMain()
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.data != null) {
            pendingPair = intent.data
            if (uiReady && lockView == null) handlePair()
        }
    }

    private fun handlePair() {
        val u = pendingPair ?: return
        pendingPair = null
        if (u.scheme != "roottem" || u.host != "pair") return
        val code = (u.getQueryParameter("c") ?: "").uppercase().replace("-", "")
        val ips = (u.getQueryParameter("i") ?: "").split(",").map { it.trim() }.filter { Regex("^[0-9]{1,3}(\\.[0-9]{1,3}){3}$").matches(it) }
        if (code.length < 8 || ips.isEmpty()) { toast("El QR no es válido."); return }
        if (HostCfg.enabled(this)) { toast("Este teléfono es host: apaga el modo host para administrar otro."); return }
        if (Remote.admin) { toast("Ya administras un host. Cierra esa sesión primero (Ajustes)."); return }
        AlertDialog.Builder(this).setTitle("Conectar como administrador")
            .setMessage("Vas a administrar el teléfono en " + ips.joinToString(", ") + ". Quien tiene ese QR controla su red y puede ejecutar órdenes como root allí. ¿Continuar?")
            .setPositiveButton("Conectar") { _, _ ->
                toast("Conectando...")
                thread {
                    var last = "sin respuesta"
                    for (ip in ips) {
                        val r = Remote.connect(ip, code, Build.MODEL)
                        if (r.first) { runOnUiThread { recreate() }; return@thread }
                        last = r.second
                    }
                    runOnUiThread { toast("No se pudo conectar: " + last) }
                }
            }.setNegativeButton("Cancelar", null).show()
    }

    private var lockView: View? = null
    private var stoppedAt = 0L

    override fun onStop() {
        super.onStop()
        stoppedAt = android.os.SystemClock.elapsedRealtime()
    }

    override fun onStart() {
        super.onStart()
        if (uiReady && lockView == null && AppLock.enabled(this) && android.os.SystemClock.elapsedRealtime() - stoppedAt > 30000) showLock(false) {}
    }

    private fun showLock(first: Boolean, onOk: () -> Unit) {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER
        box.setBackgroundColor(Color.WHITE)
        box.isClickable = true
        box.setPadding(dp(28), dp(28), dp(28), dp(28))
        text(box, "Root-tem bloqueada", 22f, true, green)
        text(box, "Escribe tu contraseña para entrar.", 13f, false, grey).setPadding(0, dp(6), 0, dp(12))
        val e = EditText(this)
        e.setSingleLine(true)
        e.hint = "Contraseña"
        e.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        box.addView(e)
        val msg = text(box, "", 12f, false, red)
        fun done() {
            val v = lockView
            if (v != null && !first) (v.parent as? android.view.ViewGroup)?.removeView(v)
            lockView = null
            onOk()
            if (!first && pendingPair != null) handlePair()
        }
        fun tryPw() {
            val w = AppLock.wait(this)
            if (w > 0) { msg.text = "Demasiados intentos. Espera " + w + " segundos."; return }
            if (AppLock.check(this, e.text.toString())) done()
            else { val w2 = AppLock.wait(this); msg.text = if (w2 > 0) "Contraseña incorrecta. Espera " + w2 + " segundos." else "Contraseña incorrecta."; e.setText("") }
        }
        box.addView(btn("Desbloquear", true) { tryPw() })
        e.setOnEditorActionListener { _, _, _ -> tryPw(); true }
        var bioBusy = false
        fun bio() {
            if (android.os.Build.VERSION.SDK_INT < 29) return
            if (bioBusy) return
            bioBusy = true
            try {
                val bp = android.hardware.biometrics.BiometricPrompt.Builder(this)
                    .setTitle("Desbloquear Root-tem")
                    .setNegativeButton("Usar contraseña", mainExecutor, android.content.DialogInterface.OnClickListener { _, _ -> })
                    .build()
                bp.authenticate(android.os.CancellationSignal(), mainExecutor, object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(r: android.hardware.biometrics.BiometricPrompt.AuthenticationResult?) { if (lockView != null) done() }
                    override fun onAuthenticationError(code: Int, m: CharSequence?) { bioBusy = false }
                })
            } catch (ex: Exception) {
                bioBusy = false
                msg.text = "No se pudo usar la huella: usa la contraseña."
            }
        }
        if (AppLock.bioOn(this) && AppLock.bioAvailable(this)) {
            box.addView(btn("Usar huella digital", false) { bio() })
            h.postDelayed({ if (lockView != null) bio() }, 300)
        }
        lockView = box
        if (first) setContentView(box) else addContentView(box, android.view.ViewGroup.LayoutParams(-1, -1))
    }

    private fun launchMain() {
        if (Remote.admin) {
            val tv = TextView(this)
            tv.text = "Conectando con el host " + Remote.hostIp() + "..."
            tv.textSize = 16f
            tv.setPadding(dp(24), dp(80), dp(24), 0)
            setContentView(tv)
            thread {
                var ok = Remote.loadPrefs()
                if (!ok) { Remote.autoReconnect(); ok = Remote.loadPrefs() }
                runOnUiThread { if (ok) startUi() else showConnectError() }
            }
        } else startUi()
    }

    private fun showConnectError() {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(24), dp(60), dp(24), dp(24))
        text(box, "Modo admin", 22f, true, Color.parseColor("#1565C0"))
        text(box, "No se pudo conectar con el host " + Remote.hostIp() + ". Comprueba que este teléfono esté en la misma red (el hotspot del A12 u otra) y que el modo host esté activo. Root-tem seguirá intentando reconectar solo, usando el código que ya tienes guardado (no hace falta volver a emparejar).", 14f).setPadding(0, dp(10), 0, dp(10))
        box.addView(btn("Reintentar ahora", true) {
            toast("Buscando el host...")
            thread {
                Remote.autoReconnect()
                val ok = Remote.loadPrefs()
                runOnUiThread { recreate() }
            }
        })
        box.addView(btn("Cerrar sesión de administración", false) {
            thread {
                val ok = Remote.close()
                runOnUiThread {
                    if (ok) recreate()
                    else AlertDialog.Builder(this).setTitle("No se pudo avisar al host")
                        .setMessage("La sesión seguirá abierta en el host hasta que la termines allí. ¿Olvidarla solo en este teléfono?")
                        .setPositiveButton("Olvidar") { _, _ -> Remote.forget(); recreate() }
                        .setNegativeButton("Cancelar", null).show()
                }
            }
        })
        setContentView(box)
    }

    private var uiStarted = false

    private fun startUi() {
        // Defensa contra una doble llamada (p. ej. una huella digital que se confirma dos
        // veces, o una recarga de prefs del host que termina después de otra): sin esto se
        // duplicaban la lista blanca y las tarjetas de Ajustes porque buildX() se ejecutaba
        // dos veces sobre el mismo "content".
        if (uiStarted) { show(cur); return }
        uiStarted = true
        st = if (Remote.admin) Store(this, Remote.prefs) else Store(this)
        if (!st.profInit) {
            val l = st.profiles()
            val rb = Prof("Roblox", true, 0)
            for (d in Presets.roblox) rb.doms[d] = 1000
            l.add(0, rb)
            st.saveProfiles(l)
            st.profInit = true
            st.dirty = true
        }
        if (!st.neoInit) {
            val l = st.profiles()
            if (l.none { it.name.equals("Neo Monsters", true) }) {
                val np = Prof("Neo Monsters", true, 0)
                for (d in Presets.neoMonsters) np.doms[d] = 0
                l.add(np)
                st.saveProfiles(l)
            }
            st.neoInit = true
            st.dirty = true
        }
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
        val trow = LinearLayout(this)
        trow.orientation = LinearLayout.HORIZONTAL
        trow.gravity = Gravity.CENTER_VERTICAL
        val left = LinearLayout(this)
        left.orientation = LinearLayout.HORIZONTAL
        left.gravity = Gravity.CENTER_VERTICAL
        left.addView(title)
        modeTag = TextView(this)
        modeTag.textSize = 12f
        modeTag.setTypeface(null, Typeface.BOLD)
        modeTag.setPadding(dp(10), 0, 0, 0)
        left.addView(modeTag)
        trow.addView(left, LinearLayout.LayoutParams(0, -2, 1f))
        netDot = View(this)
        trow.addView(netDot, LinearLayout.LayoutParams(dp(22), dp(22)))
        netLabel = TextView(this)
        netLabel.textSize = 12f
        netLabel.setTextColor(grey)
        netLabel.setPadding(dp(6), 0, 0, 0)
        trow.addView(netLabel)
        head.addView(trow)
        updateDot()
        text(head, "Control del hotspot · v" + BuildConfig.VERSION_NAME, 12f, false, grey)
        outer.addView(head)

        val tabRow = LinearLayout(this)
        tabRow.orientation = LinearLayout.HORIZONTAL
        tabRow.setPadding(dp(8), 0, dp(8), 0)
        val hs = HorizontalScrollView(this)
        hs.isHorizontalScrollBarEnabled = false
        hs.addView(tabRow)
        outer.addView(hs)
        val names = listOf("Inicio", "Dispositivos", "Tráfico", "Perfiles", "Dominios", "VPN", "Conexión", "Ajustes")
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
        newPage(); buildTraffic()
        newPage(); buildProfiles()
        newPage(); buildDomains()
        newPage(); buildVpn()
        newPage(); buildConexion()
        newPage(); buildSettings()
        show(0)
        watchNet()
        netCheck()
        updateModeTag()
        if (!Remote.admin && HostCfg.enabled(this)) HostCfg.start(this)
        uiReady = true
        if (pendingPair != null && lockView == null) handlePair()
        h.removeCallbacks(ticker)
        h.removeCallbacks(meterTick)
        h.postDelayed(ticker, 6000)
        h.postDelayed(meterTick, 1000)
    }

    override fun onResume() {
        super.onResume()
        if (uiReady) {
            h.removeCallbacks(ticker)
            h.removeCallbacks(meterTick)
            h.postDelayed(ticker, 6000)
            h.postDelayed(meterTick, 1000)
        }
    }

    private fun updateModeTag() {
        if (!::modeTag.isInitialized) return
        if (Remote.admin) {
            modeTag.text = if (Remote.online) "Modo admin" else "Modo admin · sin conexión"
            modeTag.setTextColor(Color.parseColor("#1565C0"))
            modeTag.visibility = View.VISIBLE
        } else if (HostCfg.enabled(this)) {
            val sn = HostCfg.sidName(this)
            modeTag.text = if (HostCfg.sid(this).isNotEmpty()) "Modo host · admin: " + sn else "Modo host"
            modeTag.setTextColor(green)
            modeTag.visibility = View.VISIBLE
        } else modeTag.visibility = View.GONE
    }

    override fun onPause() {
        super.onPause()
        h.removeCallbacks(ticker)
        h.removeCallbacks(meterTick)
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
            0 -> { refreshStatus(); loadState(); if (ipBox.childCount == 0) refreshIp() }
            1 -> loadState()
            2 -> loadTraffic()
            3 -> renderProfiles()
            4 -> { renderDomains(); refreshStatus() }
            5 -> refreshStatus()
            6 -> renderConexion()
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

        val ce = card()
        text(ce, "Registro de errores del internet compartido", 16f, true)
        text(ce, "Avisa cuando los aparatos del hotspot se quedan sin internet y dice dónde está probablemente el fallo. En rojo: el internet se cortó. En naranja: aviso o decisión de la app. En verde: restablecido.", 12f, false, grey)
        errBox = LinearLayout(this)
        errBox.orientation = LinearLayout.VERTICAL
        ce.addView(errBox)

        val cip = card()
        text(cip, "IP de Internet y ubicación", 16f, true)
        ipBox = LinearLayout(this)
        ipBox.orientation = LinearLayout.VERTICAL
        cip.addView(ipBox)
        cip.addView(btn("Actualizar IP", false) { refreshIp() })

        val cmt = card()
        text(cmt, "Medidor de velocidad", 16f, true)
        val msw = Switch(this)
        msw.text = "Mostrar el medidor"
        msw.isChecked = st.meterOn
        cmt.addView(msw)
        graph = SpeedGraph(this)
        val glp = LinearLayout.LayoutParams(-1, -2)
        glp.topMargin = dp(8)
        graph.layoutParams = glp
        graph.visibility = if (st.meterOn) View.VISIBLE else View.GONE
        cmt.addView(graph)
        val srcRow = LinearLayout(this)
        srcRow.orientation = LinearLayout.HORIZONTAL
        val srcNames = listOf("Hotspot", "Internet del A12", "VPN")
        for (i in srcNames.indices) {
            val b = small(srcNames[i], green) {
                st.meterSrc = i
                lastRx = -1L
                graph.clear()
                paintSrc()
            }
            srcBtns.add(b)
            srcRow.addView(b)
        }
        cmt.addView(srcRow)
        text(cmt, "Hotspot: lo que mueven todos tus aparatos juntos. Internet del A12: la conexión con el Starlink. Bajada en naranja, subida en azul.", 11f, false, grey)
        msw.setOnCheckedChangeListener { _, v ->
            st.meterOn = v
            graph.visibility = if (v) View.VISIBLE else View.GONE
            lastRx = -1L
        }
        paintSrc()

        val chc = card()
        text(chc, "Conectados ahora", 16f, true)
        homeConn = LinearLayout(this)
        homeConn.orientation = LinearLayout.VERTICAL
        chc.addView(homeConn)

        val cco = card()
        text(cco, "Consumo de internet del A12", 16f, true)
        text(cco, "Total que ha movido el teléfono por Wi-Fi y por datos móviles (incluye lo que reparte el hotspot).", 12f, false, grey)
        val consRow = LinearLayout(this)
        consRow.orientation = LinearLayout.HORIZONTAL
        val cb7 = small("1 semana", green) { st.consDays = 7; renderHome() }
        val cb30 = small("1 mes", green) { st.consDays = 30; renderHome() }
        consRow.addView(cb7); consRow.addView(cb30)
        cco.addView(consRow)
        consBox = LinearLayout(this)
        consBox.orientation = LinearLayout.VERTICAL
        cco.addView(consBox)

        val csp = card()
        text(csp, "Velocidad de la semana", 16f, true)
        speedBox = LinearLayout(this)
        speedBox.orientation = LinearLayout.VERTICAL
        csp.addView(speedBox)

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

    private fun levelColor(l: String): Int = when (l) {
        "R" -> Color.parseColor("#C62828")
        "N" -> Color.parseColor("#EF6C00")
        "V" -> Color.parseColor("#2E7D32")
        else -> grey
    }

    private fun renderErrors() {
        if (!::errBox.isInitialized) return
        errBox.removeAllViews()
        val fmt = java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.getDefault())
        val d = diagNow.split("|", limit = 3)
        if (d.size == 3) {
            val t = text(errBox, "● Ahora: " + d[2], 13f, true, levelColor(d[1]))
            t.setPadding(0, dp(8), 0, dp(4))
        } else text(errBox, "Aún no hay datos del diagnóstico (el servicio los genera cada 10 segundos; pulsa Aplicar cambios si nunca lo has hecho con esta versión).", 12f, false, grey).setPadding(0, dp(8), 0, 0)
        if (portalActive) text(errBox, "● Portal cautivo ACTIVO: los aparatos conectados ven «No tienes internet en este momento».", 12f, true, levelColor("N")).setPadding(0, dp(4), 0, dp(4))
        val items = ArrayList<List<String>>()
        for (l in errLog.reversed()) {
            val p = l.split("|", limit = 3)
            if (p.size == 3) items.add(p)
        }
        if (items.isEmpty()) {
            text(errBox, "El registro está vacío: no se ha detectado ningún corte.", 12f, false, grey)
            return
        }
        val show = if (errOpen) items else items.take(3)
        for (p in show) {
            val ts = (p[0].toLongOrNull() ?: 0L) * 1000
            val t = text(errBox, fmt.format(java.util.Date(ts)) + "  " + p[2], 13f, p[1] == "R", levelColor(p[1]))
            t.setPadding(0, dp(6), 0, 0)
        }
        if (items.size > 3) errBox.addView(btn(if (errOpen) "Ver solo lo último" else "Ver todo el registro (" + items.size + ")", false) { errOpen = !errOpen; renderErrors() })
        errBox.addView(btn("Borrar registro", false) {
            thread {
                Root.run("rm -f /data/adb/roottem/errors.log", 10)
                runOnUiThread { errLog = ArrayList(); renderErrors(); toast("Registro borrado.") }
            }
        })
    }

    private fun renderHome() {
        if (!::homeConn.isInitialized) return
        homeConn.removeAllViews()
        val devs = st.devices()
        if (neigh.isEmpty()) text(homeConn, "Ningún aparato conectado.", 13f, false, grey)
        for (n in neigh) {
            val d = devs[n.mac]
            val det = names[n.mac]
            val nm = d?.name?.takeIf { it.isNotEmpty() } ?: (if (det != null) Fmt.pretty(det) else n.mac)
            val r = LinearLayout(this)
            r.orientation = LinearLayout.HORIZONTAL
            r.setPadding(0, dp(3), 0, dp(3))
            val dt = TextView(this)
            dt.text = "●  "
            dt.setTextColor(if (d != null) green else orange)
            r.addView(dt)
            val t = TextView(this)
            t.text = nm + "  ·  " + n.ip + (if (d == null) "  (sin permiso)" else "")
            t.textSize = 13f
            r.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
            homeConn.addView(r)
        }
        // consumo
        consBox.removeAllViews()
        val days = st.consDays
        val cal = java.util.Calendar.getInstance()
        cal.add(java.util.Calendar.DAY_OF_YEAR, -(days - 1))
        val cut = java.text.SimpleDateFormat("yyyyMMdd").format(cal.time).toLong()
        var wr = 0L; var wt = 0L; var mr = 0L; var mt = 0L
        var actS = 0L; var actD = 0L; var actU = 0L; var maxD = 0L; var maxU = 0L
        var has = false
        for (x in netday) {
            if (x[0] < cut) continue
            has = true
            wr += x[1]; wt += x[2]; mr += x[3]; mt += x[4]
        }
        val cut7c = java.util.Calendar.getInstance()
        cut7c.add(java.util.Calendar.DAY_OF_YEAR, -6)
        val cut7 = java.text.SimpleDateFormat("yyyyMMdd").format(cut7c.time).toLong()
        var has7 = false
        for (x in netday) {
            if (x[0] < cut7) continue
            has7 = true
            actS += x[5]; actD += x[6]; actU += x[7]
            if (x[8] > maxD) maxD = x[8]
            if (x[9] > maxU) maxU = x[9]
        }
        if (!has) {
            text(consBox, "Aún no hay datos. El registro empieza al aplicar los cambios con esta versión.", 13f, false, grey).setPadding(0, dp(8), 0, 0)
        } else {
            text(consBox, "Últimos " + (if (days == 7) "7 días" else "30 días"), 12f, true, grey).setPadding(0, dp(8), 0, 0)
            text(consBox, "Wi-Fi:  ↓ " + Fmt.bytes(wr) + "   ↑ " + Fmt.bytes(wt), 14f)
            text(consBox, "Datos móviles:  ↓ " + Fmt.bytes(mr) + "   ↑ " + Fmt.bytes(mt), 14f)
            text(consBox, "Total: " + Fmt.bytes(wr + wt + mr + mt), 16f, true, green)
        }
        speedBox.removeAllViews()
        if (!has7 || actS <= 0L) {
            text(speedBox, "Aún no hay datos de velocidad.", 13f, false, grey)
        } else {
            text(speedBox, "Promedio de bajada: " + speedText(actD.toDouble() / actS), 14f, true)
            text(speedBox, "Promedio de subida: " + speedText(actU.toDouble() / actS), 14f)
            text(speedBox, "Máxima de bajada: " + speedText(maxD.toDouble()), 14f, true, green)
            text(speedBox, "Máxima de subida: " + speedText(maxU.toDouble()), 14f, false, green)
            text(speedBox, "El promedio cuenta solo los momentos en que había tráfico. Las máximas son el promedio de ventanas de unos 10 segundos, así que un pico muy corto puede quedar por debajo.", 11f, false, grey)
        }
    }

    private fun paintSrc() {
        for (i in srcBtns.indices) {
            srcBtns[i].setTextColor(if (st.meterSrc == i) Color.WHITE else green)
            val g = GradientDrawable()
            g.cornerRadius = dp(10).toFloat()
            g.setColor(if (st.meterSrc == i) green else Color.TRANSPARENT)
            srcBtns[i].background = g
        }
    }

    private fun sample() {
        if (sampling) return
        sampling = true
        val src = st.meterSrc
        val want = when (src) { 0 -> st.iface; 1 -> "wlan0"; else -> st.vpnIface }
        thread {
            var rx = -1L
            var tx = -1L
            try {
                val out = RootShell.exec("cat /proc/net/dev")
                if (out != null) {
                    for (l in out.lines()) {
                        val i = l.indexOf(':')
                        if (i < 0 || l.substring(0, i).trim() != want) continue
                        val f = l.substring(i + 1).trim().split(Regex("\\s+"))
                        if (f.size >= 9) { rx = f[0].toLongOrNull() ?: -1L; tx = f[8].toLongOrNull() ?: -1L }
                    }
                }
            } catch (e: Exception) {
            }
            val now = System.currentTimeMillis()
            runOnUiThread {
                sampling = false
                if (rx < 0 || src != st.meterSrc) { graph.push(0.0, 0.0); lastRx = -1L; return@runOnUiThread }
                if (lastRx >= 0 && now > lastT) {
                    val dt = (now - lastT) / 1000.0
                    val dr = Math.max(0L, rx - lastRx) / dt
                    val dtx = Math.max(0L, tx - lastTx) / dt
                    if (src == 0) graph.push(dtx, dr) else graph.push(dr, dtx)
                }
                lastRx = rx; lastTx = tx; lastT = now
            }
        }
    }

    private fun ipLine(j: org.json.JSONObject?): String =
        if (j == null) "no se pudo obtener"
        else j.optString("query") + "\n" + listOf(j.optString("city"), j.optString("regionName"), j.optString("country")).filter { it.isNotBlank() }.joinToString(", ") +
            (if (j.optString("isp").isNotBlank()) "\n" + j.optString("isp") else "")

    private fun refreshIp() {
        ipBox.removeAllViews()
        text(ipBox, "Consultando...", 13f, false, grey)
        val vpn = st.vpnOn
        val iface = st.iface
        thread {
            val res = IpProbe.probe(vpn, iface)
            val a = res.optJSONObject("a")
            val hot = res.optJSONObject("hot")
            val hotNote = res.optString("note")
            runOnUiThread {
                ipBox.removeAllViews()
                text(ipBox, "IP de Internet del A12 (Starlink)", 12f, true, green)
                text(ipBox, ipLine(a), 13f)
                val t = text(ipBox, "IP por la que salen los aparatos del hotspot", 12f, true, green)
                t.setPadding(0, dp(8), 0, 0)
                text(ipBox, ipLine(hot), 13f)
                text(ipBox, hotNote + (if (vpn) ". Los aparatos marcados \"Sin VPN\" salen con la IP de Starlink." else ""), 11f, false, grey)
                text(ipBox, "La ubicación sale de una base de datos pública y puede ser aproximada.", 11f, false, grey)
            }
        }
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
                if (st.trafficLog) dot(statusBox, "Registro de tráfico", if (kv["DAEMON"] == "1") true else null, if (kv["DAEMON"] == "1") "en marcha" else "esperando (aplica los cambios)")
            }
        }
    }

    // ---------- página: Dispositivos ----------

    private fun buildDevices() {
        val c2 = card()
        text(c2, "Conectados ahora", 16f, true)
        text(c2, "Se actualiza solo cada pocos segundos.", 12f, false, grey)
        connBox = LinearLayout(this)
        connBox.orientation = LinearLayout.VERTICAL
        c2.addView(connBox)
        c2.addView(btn("Actualizar", false) { loadState() })
    }

    /** El servicio antiguo contaba con 32 bits y los datos pasaban a negativo al superar 2 GB: se corrige al leer. */
    private fun fix32(v: Long): Long = if (v < 0) v + 4294967296L else v

    private fun loadState() {
        val iface = st.iface
        thread {
            val r = Root.runAsset(this, "state.sh", iface)
            val n = ArrayList<Neigh>()
            val u = HashMap<String, Pair<Long, Long>>()
            val b = HashMap<String, String>()
            val nm = HashMap<String, String>()
            val seenL = ArrayList<String>()
            val nd = ArrayList<LongArray>()
            var dnow = ""
            var pact = false
            val elog = ArrayList<String>()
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
                        if (p.size >= 3) u[p[0]] = Pair(fix32(p[1].toLongOrNull() ?: 0L), fix32(p[2].toLongOrNull() ?: 0L))
                    }
                    "##NAMES" -> {
                        val i = t.indexOf(' ')
                        if (i > 0) nm[t.substring(0, i)] = t.substring(i + 1).trim()
                    }
                    "##SEEN" -> { Mac.norm(t)?.let { seenL.add(it) } }
                    "##DIAG" -> dnow = t
                    "##PORTAL" -> pact = t == "1"
                    "##ERRLOG" -> elog.add(t)
                    "##NETDAY" -> {
                        val p = t.split(" ")
                        if (p.size >= 10) {
                            val a = LongArray(10)
                            for (k in 0 until 10) a[k] = (p[k].toLongOrNull() ?: 0L).let { v -> if (k in intArrayOf(1, 2, 3, 4, 6, 7)) fix32(v) else v }
                            nd.add(a)
                        }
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
                seenMacs = seenL
                netday = nd
                diagNow = dnow
                portalActive = pact
                errLog = elog
                renderErrors()
                updateHistory()
                renderDevices()
                renderHome()
            }
        }
        val cH = card()
        text(cH, "Historial de conectados", 16f, true)
        text(cH, "Aparatos que se han conectado alguna vez a tu red (sin fechas). Desde aquí puedes darles permiso de internet.", 12f, false, grey)
        histBtn = btn("Ver historial", false) { histOpen = !histOpen; renderHistory() }
        cH.addView(histBtn)
        histBox = LinearLayout(this)
        histBox.orientation = LinearLayout.VERTICAL
        cH.addView(histBox)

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
        text(c1, "Solo estos aparatos tienen internet, ordenados de más a menos consumo. Cada uno puede tener su límite de velocidad y su cuota de datos; al superar la cuota se le corta el internet.", 12f, false, grey)
        devBox = LinearLayout(this)
        devBox.orientation = LinearLayout.VERTICAL
        c1.addView(devBox)
        c1.addView(btn("Añadir MAC", true) { editDevice("", "", Dev("", 0, 0), true) })
        c1.addView(btn("Reiniciar el uso de todos", false) { resetUsage("all") })

    }

    private fun updateHistory() {
        val hh = st.hist()
        val devs = st.devices()
        val all = LinkedHashSet<String>()
        all.addAll(seenMacs)
        for (n in neigh) all.add(n.mac)
        var ch = false
        for (m in all) {
            val nm = devs[m]?.name?.takeIf { it.isNotEmpty() } ?: names[m]?.let { Fmt.pretty(it) } ?: hh[m] ?: ""
            if (!hh.containsKey(m) || hh[m] != nm) { hh[m] = nm; ch = true }
        }
        if (ch) st.saveHist(hh)
    }

    private fun renderHistory() {
        histBox.removeAllViews()
        val hh = st.hist()
        histBtn.text = (if (histOpen) "Ocultar historial" else "Ver historial") + " (" + hh.size + ")"
        if (!histOpen) return
        if (hh.isEmpty()) {
            text(histBox, "Aún no hay aparatos en el historial.", 13f, false, grey).setPadding(0, dp(8), 0, 0)
            return
        }
        val devs = st.devices()
        for ((m, nm) in hh.entries.sortedBy { (if (it.value.isEmpty()) "~" else it.value.lowercase()) }.map { Pair(it.key, it.value) }) {
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(0, dp(6), 0, dp(6))
            val ok = devs.containsKey(m)
            val ic = DevIcon(this, devs[m]?.icon ?: 0)
            val iclp = LinearLayout.LayoutParams(dp(44), dp(44))
            iclp.rightMargin = dp(10)
            row.addView(ic, iclp)
            val col = LinearLayout(this)
            col.orientation = LinearLayout.VERTICAL
            text(col, if (nm.isEmpty()) "Sin nombre" else nm, 14f, true)
            text(col, m + (if (Mac.isRandom(m)) "  · aleatoria" else ""), 11f, false, grey)
            row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            if (ok) {
                val t = TextView(this)
                t.text = "✓ con permiso"
                t.setTextColor(green)
                t.textSize = 12f
                row.addView(t)
            } else {
                val b = small("Dar permiso", orange) { editDevice(m, nm, Dev("", 0, 0), true) }
                b.layoutParams = LinearLayout.LayoutParams(dp(110), dp(40))
                row.addView(b)
            }
            histBox.addView(row)
        }
    }

    private fun renderDevices() {
        devBox.removeAllViews()
        val devs = st.devices()
        if (devs.isEmpty()) {
            val t = text(devBox, "Lista vacía: si aplicas el filtro, nadie tendrá internet.", 13f, true, red)
            t.setPadding(0, dp(8), 0, dp(4))
        }
        for ((mac, d) in devs.entries.sortedByDescending { (usage[it.key]?.first ?: 0L) + (usage[it.key]?.second ?: 0L) }.map { Pair(it.key, it.value) }) {
            val box = LinearLayout(this)
            box.orientation = LinearLayout.VERTICAL
            box.setPadding(dp(14), dp(12), dp(14), dp(10))
            val cbg = GradientDrawable()
            cbg.setColor(Color.parseColor("#F7FAF7"))
            cbg.cornerRadius = dp(14).toFloat()
            cbg.setStroke(dp(1), Color.parseColor("#C5D0C5"))
            box.background = cbg
            val top = LinearLayout(this)
            top.orientation = LinearLayout.HORIZONTAL
            top.gravity = Gravity.CENTER_VERTICAL
            val ic = DevIcon(this, d.icon)
            ic.setOnClickListener { pickIcon(mac) }
            val iclp = LinearLayout.LayoutParams(dp(44), dp(44))
            iclp.rightMargin = dp(10)
            top.addView(ic, iclp)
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
            text(box, "VPN: " + when (d.vpnMode) { 2 -> "sin VPN (sale directo por Starlink)"; 0 -> "todo por la VPN, sin exclusiones"; else -> "por la VPN con lista de exclusión" }, 12f, false, if (d.vpnMode == 2) orange else grey)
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
            val blp = LinearLayout.LayoutParams(-1, -2)
            blp.topMargin = dp(12)
            devBox.addView(box, blp)
        }
        renderHistory()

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
            if (ok) {
                val ic = DevIcon(this, devs[n.mac]?.icon ?: 0)
                val iclp = LinearLayout.LayoutParams(dp(44), dp(44))
                iclp.rightMargin = dp(10)
                row.addView(ic, iclp)
            }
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
        text(box, "Icono del aparato", 12f, false, grey).setPadding(0, dp(10), 0, 0)
        var iconSel = d0.icon
        box.addView(iconRow(iconSel) { iconSel = it })
        text(box, "Uso de la VPN", 12f, false, grey).setPadding(0, dp(10), 0, 0)
        val vsp = Spinner(this)
        vsp.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item,
            listOf("Por la VPN, con lista de exclusión", "Todo por la VPN, sin exclusiones", "Sin VPN: sale directo por Starlink"))
        vsp.setSelection(when (d0.vpnMode) { 0 -> 1; 2 -> 2; else -> 0 })
        box.addView(vsp)
        text(box, "\"Sin VPN\" da permiso a este aparato de usar internet sin pasar por la VPN (solo importa si la VPN del hotspot está activa). Su tráfico no va cifrado por la VPN.", 11f, false, grey)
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
                    if (st.smartSpeed && rate != old.rateKb) {
                        val ov = st.smartOverrides(); ov.add(mac); st.saveSmartOverrides(ov)
                        toast("Velocidad fijada a mano: manda sobre la velocidad inteligente mientras esté activa, y se perderá al apagarla.")
                    }
                    old.rateKb = rate
                    old.vpnMode = when (vsp.selectedItemPosition) { 1 -> 0; 2 -> 2; else -> 1 }
                    old.icon = iconSel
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

    private fun iconRow(initial: Int, onSel: (Int) -> Unit): LinearLayout {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        val list = ArrayList<DevIcon>()
        for (k in 0..4) {
            val col = LinearLayout(this)
            col.orientation = LinearLayout.VERTICAL
            col.gravity = Gravity.CENTER_HORIZONTAL
            col.setPadding(dp(3), dp(4), dp(3), 0)
            val ic = DevIcon(this, k, k == initial)
            list.add(ic)
            ic.setOnClickListener {
                for (x in list) { x.chosen = x.kind == k; x.invalidate() }
                onSel(k)
            }
            col.addView(ic)
            text(col, DevIcon.names[k], 10f, false, grey)
            row.addView(col)
        }
        return row
    }

    private fun pickIcon(mac: String) {
        val m = st.devices()
        val d = m[mac] ?: return
        var sel = d.icon
        val box = LinearLayout(this)
        box.setPadding(dp(16), dp(12), dp(16), 0)
        box.addView(iconRow(sel) { sel = it })
        AlertDialog.Builder(this).setTitle("Icono del aparato").setView(box)
            .setPositiveButton("Guardar") { _, _ ->
                d.icon = sel
                st.saveDevices(m)
                renderDevices()
            }
            .setNegativeButton("Cancelar", null).show()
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
        c1.addView(btn("Añadir lista EXTENSA de anuncios y rastreadores", true) { addBigAds() })
        c1.addView(btn("Vaciar lista", false) { st.saveDomains(emptyList()); markDirty(); renderDomains() })
        sw(c1, "Bloqueo extra por nombre en HTTPS (SNI)", st.sniBlock) { st.sniBlock = it }
        text(c1, "Además del bloqueo por DNS, corta las conexiones HTTPS/HTTP cuyo nombre de sitio esté en esta lista, aunque el aparato use otro DNS o DNS cifrado. Solo se aplica si la lista tiene 80 dominios o menos (con la lista extensa de anuncios se desactiva para no frenar el teléfono). Los dominios de perfiles apagados siempre se cortan así.", 11f, false, grey)
        text(c1, "Para bloquear dominios solo a un aparato, usa el botón \"Dominios\" de ese aparato en la pestaña Dispositivos.", 11f, false, grey)

        val cA = card()
        text(cA, "Dominios permitidos sin acceso", 16f, true)
        text(cA, "Lista global de páginas a las que pueden entrar los aparatos que NO tienen internet: los que no están en la lista blanca, los apagados, fuera de horario, sin datos o con el plan vencido. Útil para dejar abierta, por ejemplo, la página donde renuevan su plan o una app de mensajes.", 12f, false, grey)
        allowBox = LinearLayout(this)
        allowBox.orientation = LinearLayout.VERTICAL
        cA.addView(allowBox)
        val allowRateBtn = btn("", false) {}
        fun allowRateLabel() { allowRateBtn.text = if (st.allowRate > 0) "Velocidad máxima global: " + st.allowRate + " KB/s (" + String.format("%.2f", st.allowRate / 1000.0) + " MB/s)" else "Velocidad máxima global: sin límite" }
        allowRateLabel()
        allowRateBtn.setOnClickListener {
            askRate("Velocidad máxima de los dominios permitidos", st.allowRate) { v -> st.allowRate = v; markDirty(); allowRateLabel() }
        }
        cA.addView(allowRateBtn)
        text(cA, "Se aplica por aparato, en subida y en bajada, a los aparatos sin acceso (no registrados, bloqueados o cortados). Cada dominio puede tener su propia velocidad con el botón «Velocidad» de su fila.", 11f, false, grey)
        cA.addView(btn("Permitir dominio", true) { addDomainDialog(1) })
        cA.addView(btn("Pegar lista de dominios permitidos", false) { pasteDomains(1) })
        cA.addView(btn("Vaciar lista", false) { st.saveAllowDomains(emptyList()); markDirty(); renderDomains() })
        text(cA, "Cómo funciona: la app averigua las direcciones IP de cada dominio (y de su versión con www) cada 5 minutos y las deja pasar. Los sitios que usan muchas direcciones distintas (grandes redes de contenido) pueden cargar a medias; añade también los dominios auxiliares que use la página.", 11f, false, grey)
        val cS = card()
        text(cS, "Dominios con velocidad reducida", 16f, true)
        text(cS, "Limita la velocidad de cada aparato solo cuando entra a estos dominios (por ejemplo, un sitio de vídeo). El resto de internet va a la velocidad normal. Se aplica en subida y en bajada, por aparato.", 12f, false, grey)
        slowBox = LinearLayout(this)
        slowBox.orientation = LinearLayout.VERTICAL
        cS.addView(slowBox)
        cS.addView(btn("Añadir dominio lento", true) { slowDialog() })
        text(cS, "Cómo se aplica: la app reconoce la conexión por el nombre del sitio que el aparato pide en HTTPS/HTTP (SNI o cabecera Host), así que funciona aunque el sitio use muchas IP distintas. Además usa las IP que averigua cada 5 minutos como apoyo. Aplica a los dominios de la lista de arriba y a los de los perfiles.", 11f, false, grey)
        sw(cS, "Bloquear QUIC (UDP 443)", st.blockQuic) { st.blockQuic = it }
        text(cS, "Chrome, YouTube y otras apps de Google usan QUIC, que va cifrado y no deja ver el nombre del sitio. Si activas esto, esas apps vuelven a HTTPS normal y el límite por dominio sí les funciona. Afecta a todos los aparatos.", 11f, false, grey)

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

    private fun renderSlow() {
        slowBox.removeAllViews()
        val m = st.slowList()
        if (m.isEmpty()) {
            text(slowBox, "Sin dominios lentos.", 13f, false, grey).setPadding(0, dp(8), 0, dp(4))
            return
        }
        for ((d, kb) in m) {
            val r = LinearLayout(this)
            r.orientation = LinearLayout.HORIZONTAL
            r.gravity = Gravity.CENTER_VERTICAL
            val t = TextView(this)
            t.text = d + "  ·  " + Fmt.rate(kb)
            t.textSize = 14f
            r.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
            val b = small("Quitar", red) {
                val x = st.slowList(); x.remove(d); st.saveSlow(x)
                markDirty(); renderSlow()
            }
            b.layoutParams = LinearLayout.LayoutParams(dp(90), dp(38))
            r.addView(b)
            slowBox.addView(r)
        }
    }

    private fun slowDialog() {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), 0)
        val e1 = EditText(this)
        e1.hint = "dominio (ej. youtube.com)"
        e1.setSingleLine(true)
        box.addView(e1)
        val e2 = EditText(this)
        e2.hint = "Velocidad máx. en KB/s (ej. 100)"
        e2.inputType = InputType.TYPE_CLASS_NUMBER
        box.addView(e2)
        text(box, "100 KB/s = 0.10 MB/s · 1000 KB/s = 1 MB/s", 11f, false, grey)
        AlertDialog.Builder(this).setTitle("Dominio lento").setView(box)
            .setPositiveButton("Añadir") { _, _ ->
                val d = cleanDomain(e1.text.toString())
                val kb = e2.text.toString().trim().toIntOrNull()
                if (d == null) toast("Dominio no válido")
                else if (kb == null || kb < 5 || kb > 100000) toast("Velocidad no válida (5 a 100000 KB/s)")
                else {
                    val x = st.slowList(); x[d] = kb; st.saveSlow(x)
                    markDirty(); renderSlow()
                }
            }
            .setNegativeButton("Cancelar", null).show()
    }

    private val domRe = Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$")

    private fun cleanDomain(s: String): String? {
        var t = s.trim().lowercase()
        t = t.removePrefix("http://").removePrefix("https://").removePrefix("www.")
        t = t.substringBefore("/").trim()
        return if (domRe.matches(t) && t.length <= 100) t else null
    }

    private fun addBigAds() {
        thread {
            val l = try {
                assets.open("ads-domains.txt").bufferedReader().readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
            } catch (e: Exception) { emptyList() }
            runOnUiThread {
                val n = addDomains(l, 0)
                toast(n.toString() + " dominios añadidos. Toca \"Aplicar cambios\".")
                renderDomains()
            }
        }
    }

    private fun renderBlocked() {
        domBox.removeAllViews()
        val ds = st.domains()
        val bt = btn((if (domOpen) "Ocultar lista" else "Ver lista") + " (" + ds.size + " dominios)", false) { domOpen = !domOpen; renderBlocked() }
        domBox.addView(bt)
        if (!domOpen) return
        if (ds.isEmpty()) { text(domBox, "Sin dominios bloqueados.", 13f, false, grey).setPadding(0, dp(8), 0, dp(4)); return }
        val sorted = java.util.TreeSet<String>(ds)
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        domBox.addView(box)
        renderDomList(box, sorted, "Sin dominios bloqueados.") { d ->
            val x = st.domains(); x.remove(d); st.saveDomains(x)
            markDirty(); renderBlocked()
        }
    }

    private fun renderDomains() {
        renderBlocked()
        renderDomList(allowBox, st.allowDomains(), "Ningún dominio permitido.", { d ->
            val r = st.allowRates()[d] ?: 0
            if (r > 0) r.toString() + " KB/s" else if (st.allowRate > 0) "global " + st.allowRate + " KB/s" else "sin límite"
        }, { d ->
            askRate("Velocidad de " + d, st.allowRates()[d] ?: 0) { v -> st.setAllowRate(d, v); markDirty(); renderDomains() }
        }) { d ->
            val x = st.allowDomains(); x.remove(d); st.saveAllowDomains(x); st.setAllowRate(d, 0)
        }
        if (::slowBox.isInitialized) renderSlow()
        if (::bypassBox.isInitialized) {
            renderDomList(bypassBox, st.bypassList(), "Sin exclusiones: todo sale por la VPN.") { d ->
                val x = st.bypassList(); x.remove(d); st.saveBypass(x)
            }
        }
    }

    private fun renderDomList(box: LinearLayout, ds: Set<String>, empty: String, remove: (String) -> Unit) = renderDomList(box, ds, empty, null, null, remove)

    private fun renderDomList(box: LinearLayout, ds: Set<String>, empty: String, info: ((String) -> String)?, speed: ((String) -> Unit)?, remove: (String) -> Unit) {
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
            t.text = if (info != null) d + "\n" + info(d) else d
            t.textSize = 14f
            r.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
            if (speed != null) {
                val sb = small("Velocidad", green) { speed(d) }
                sb.layoutParams = LinearLayout.LayoutParams(dp(90), dp(38))
                r.addView(sb)
            }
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
            if (s.size >= 3000) break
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

    private fun plainEdit(parent: LinearLayout, value: String, hint: String): EditText {
        val e = EditText(this)
        e.setSingleLine(true)
        e.hint = hint
        e.setText(value)
        parent.addView(e)
        return e
    }

    private fun gatewayGuess(): String {
        try {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager
            val g = wm.dhcpInfo.gateway
            if (g != 0) return (g and 0xff).toString() + "." + ((g shr 8) and 0xff) + "." + ((g shr 16) and 0xff) + "." + ((g shr 24) and 0xff)
        } catch (e: Exception) {
        }
        return ""
    }

    private fun buildRemoteCard() {
        val c = card()
        val blue = Color.parseColor("#1565C0")
        if (Remote.admin) {
            text(c, "Modo admin", 16f, true, blue)
            text(c, "Estás administrando el host " + Remote.hostIp() + (if (Remote.online) " (conectado)." else " (sin conexión ahora)."), 13f)
            text(c, "Todo lo que cambies aquí se aplica en el Galaxy A12. Este teléfono no necesita root. La sesión NO se cierra sola: seguirá abierta aunque cierres la app o se corte la red, hasta que pulses el botón de abajo (o la termine el host).", 12f, false, grey).setPadding(0, dp(6), 0, 0)
            text(c, "Administración persistente: este teléfono vuelve a conectarse solo (misma red), aunque el host cambie de IP o reinicie, usando el código que ya quedó guardado; no hace falta volver a escanear el QR. Si el host pulsa \"Cerrar sesión\", este teléfono se reconectará solo igualmente: para quitarle de verdad el acceso, el host debe generar un \"Nuevo código\" en su Ajustes.", 11f, false, orange).setPadding(0, dp(4), 0, 0)
            c.addView(btn("Cerrar sesión de administración", true) {
                AlertDialog.Builder(this).setTitle("Cerrar la sesión de administración")
                    .setMessage("Se terminará la sesión en el host y este teléfono volverá a su modo normal.")
                    .setPositiveButton("Cerrar sesión") { _, _ ->
                        thread {
                            val ok = Remote.close()
                            runOnUiThread {
                                if (ok) recreate()
                                else AlertDialog.Builder(this).setTitle("No se pudo avisar al host")
                                    .setMessage("La sesión seguirá abierta en el host hasta que la termines allí. ¿Olvidarla solo en este teléfono?")
                                    .setPositiveButton("Olvidar") { _, _ -> Remote.forget(); recreate() }
                                    .setNegativeButton("Cancelar", null).show()
                            }
                        }
                    }.setNegativeButton("Cancelar", null).show()
            })
            return
        }
        text(c, "Modo host / Modo admin", 16f, true)
        text(c, "Host: este teléfono (el A12 con root) deja que otro teléfono con Root-tem lo administre a distancia, por el hotspot o por cualquier red en la que estén los dos. Se mantiene activo en segundo plano con una notificación fija.", 12f, false, grey)
        val hs = Switch(this)
        hs.text = "Modo host"
        hs.isChecked = HostCfg.enabled(this)
        hs.setPadding(0, dp(6), 0, dp(6))
        c.addView(hs)
        hostBox = LinearLayout(this)
        hostBox.orientation = LinearLayout.VERTICAL
        c.addView(hostBox)
        hs.setOnCheckedChangeListener { _, v ->
            HostCfg.setEnabled(this, v)
            if (v) {
                HostCfg.start(this)
                thread { RootShell.execLocal("dumpsys deviceidle whitelist +com.claude.roottem") }
            } else {
                HostCfg.endSession(this)
                HostCfg.stop(this)
            }
            renderHost()
            updateModeTag()
        }
        renderHost()
        val d = card()
        text(d, "Conectar como administrador", 16f, true, blue)
        text(d, "Para administrar otro teléfono que tenga el modo host activo. Escribe su IP (en el hotspot del A12 suele ser la puerta de enlace) y el código de emparejamiento que muestra el host.", 12f, false, grey)
        val ipE = plainEdit(d, Remote.lastIp().ifEmpty { gatewayGuess() }, "IP del host, por ejemplo 192.168.115.1")
        val codeE = plainEdit(d, "", "Código de emparejamiento")
        val nameE = plainEdit(d, Remote.lastName().ifEmpty { Build.MODEL }, "Nombre de este teléfono")
        d.addView(btn("Conectar como administrador", true) {
            val ip = ipE.text.toString().trim()
            val code = codeE.text.toString().trim().uppercase().replace("-", "").replace(" ", "")
            val nm = nameE.text.toString().trim().ifEmpty { Build.MODEL }
            if (ip.isEmpty() || code.length < 8) { toast("Escribe la IP del host y el código."); return@btn }
            if (HostCfg.enabled(this)) { toast("Apaga el modo host de este teléfono antes de administrar otro."); return@btn }
            toast("Conectando...")
            thread {
                val r = Remote.connect(ip, code, nm)
                runOnUiThread {
                    if (r.first) recreate() else toast(r.second)
                }
            }
        })
    }

    private fun pwDialog(title: String, labels: List<String>, ok: String, onOk: (List<String>) -> Unit) {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), 0)
        val es = ArrayList<EditText>()
        for (l in labels) {
            val e = EditText(this)
            e.setSingleLine(true)
            e.hint = l
            e.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            box.addView(e)
            es.add(e)
        }
        AlertDialog.Builder(this).setTitle(title).setView(box)
            .setPositiveButton(ok) { _, _ -> onOk(es.map { it.text.toString() }) }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun buildLockCard() {
        val c = card()
        text(c, "Bloqueo de la app", 16f, true)
        if (!AppLock.enabled(this)) {
            text(c, "Desactivado. Si lo activas, la app pide contraseña (y huella si quieres) al abrirla y cuando vuelves a ella tras más de 30 segundos fuera.", 12f, false, grey)
            c.addView(btn("Activar bloqueo con contraseña", true) {
                pwDialog("Crear contraseña", listOf("Contraseña (mínimo 4 caracteres)", "Repite la contraseña"), "Activar") { v ->
                    if (v[0].length < 4) toast("La contraseña es muy corta (mínimo 4 caracteres).")
                    else if (v[0] != v[1]) toast("Las contraseñas no coinciden.")
                    else { AppLock.set(this, v[0]); toast("Bloqueo activado."); recreateSettings() }
                }
            })
            return
        }
        text(c, "Activado.", 13f, true, green)
        val bioOk = AppLock.bioAvailable(this)
        if (bioOk) {
            val bs = Switch(this)
            bs.text = "Desbloquear también con huella digital"
            bs.isChecked = AppLock.bioOn(this)
            bs.setPadding(0, dp(6), 0, dp(6))
            bs.setOnCheckedChangeListener { _, v -> AppLock.setBio(this, v) }
            c.addView(bs)
        } else text(c, "La huella digital no está disponible (necesita Android 10 o más y una huella registrada en el teléfono).", 11f, false, grey)
        c.addView(btn("Cambiar contraseña", false) {
            pwDialog("Cambiar contraseña", listOf("Contraseña actual", "Nueva contraseña (mínimo 4)", "Repite la nueva"), "Cambiar") { v ->
                if (!AppLock.check(this, v[0])) toast("La contraseña actual no es correcta.")
                else if (v[1].length < 4) toast("La nueva contraseña es muy corta.")
                else if (v[1] != v[2]) toast("Las contraseñas nuevas no coinciden.")
                else { AppLock.set(this, v[1]); toast("Contraseña cambiada.") }
            }
        })
        c.addView(btn("Bloquear ahora", false) { if (lockView == null) showLock(false) {} })
        c.addView(btn("Quitar el bloqueo", false) {
            pwDialog("Quitar el bloqueo", listOf("Contraseña actual"), "Quitar") { v ->
                if (AppLock.check(this, v[0])) { AppLock.remove(this); toast("Bloqueo quitado."); recreateSettings() }
                else toast("Contraseña incorrecta.")
            }
        })
        text(c, "Si olvidas la contraseña, la única salida es borrar los datos de la app en Ajustes de Android (se pierde la configuración de la app; las reglas del A12 siguen aplicadas).", 11f, false, grey)
    }

    private fun recreateSettings() { recreate() }

    private fun buildPortalCard() {
        val c = card()
        text(c, "Portal cautivo sin internet", 16f, true)
        text(c, "Si el A12 se queda sin internet durante 1 minuto, los aparatos conectados reciben el aviso «Inicia sesión en la red» y, al abrirlo, ven «No tienes internet en este momento». Se quita solo cuando vuelve el internet.", 12f, false, grey)
        sw(c, "Activar el portal cautivo", st.portalOn) { st.portalOn = it }
        c.addView(btn("Probar el portal durante 60 segundos", false) {
            thread {
                val r = Root.run("echo \$(( \$(date +%s) + 60 )) > /data/adb/roottem/portal.test", 10)
                runOnUiThread { toast(if (r.code == 0) "Prueba iniciada: en unos 10 segundos los aparatos verán el aviso. Dura 60 segundos." else "No se pudo iniciar la prueba (¿hay root?).") }
            }
        })
        text(c, "Qué esperar: el aviso depende de cada teléfono (Android muestra una notificación de «iniciar sesión»). Los aparatos que ya tienen páginas abiertas pueden tardar en notarlo, y al volver el internet Android puede tardar un poco en quitar el aviso. Pulsa «Aplicar cambios» para instalar el servicio actualizado.", 11f, false, grey)
    }

    private fun vcmp(a: String, b: String): Int {
        val x = a.split(".").map { it.toIntOrNull() ?: 0 }
        val y = b.split(".").map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = (x.getOrElse(i) { 0 }).compareTo(y.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }

    private fun canInstallHere(): Boolean {
        if (packageManager.canRequestPackageInstalls()) return true
        toast("Permite a Root-tem instalar apps: activa el permiso en la pantalla que se abre y vuelve a intentarlo.")
        try {
            startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:" + packageName)))
        } catch (e: Exception) {
        }
        return false
    }

    private fun buildUpdateCard() {
        val c = card()
        text(c, "Actualización de la app", 16f, true)
        text(c, "Versión instalada: " + Upd.name() + " (" + Upd.code(this) + ")", 13f)
        val msg = text(c, "Pulsa «Buscar actualización» para comparar versiones.", 12f, false, grey)
        msg.setPadding(0, dp(4), 0, dp(4))
        val acts = LinearLayout(this)
        acts.orientation = LinearLayout.VERTICAL
        c.addView(acts)
        fun say(t: String) = runOnUiThread { msg.text = t }
        fun installFile(f: java.io.File) {
            runOnUiThread {
                if (!canInstallHere()) { say("Falta el permiso de instalación. Actívalo y pulsa de nuevo."); return@runOnUiThread }
                val e = Upd.install(this, f)
                msg.text = if (e == null) "Android te pedirá confirmar la instalación." else "No se pudo instalar: " + e
            }
        }
        c.addView(btn("Buscar actualización", true) {
            acts.removeAllViews()
            msg.text = "Buscando..."
            thread {
                val myCode = Upd.code(this)
                val lines = ArrayList<String>()
                val todo = ArrayList<Pair<String, () -> Unit>>()
                if (Remote.admin) {
                    val hv = Upd.hostVersion()
                    if (hv == null) lines.add("Host: no responde.")
                    else {
                        lines.add("Host: versión " + hv.second + " (" + hv.first + ").")
                        if (hv.first > myCode) todo.add(Pair("Actualizar ESTE teléfono desde el host (" + hv.second + ")") {
                            thread {
                                val r = Upd.pull(this) { say(it) }
                                if (r.first == null) say("Falló la descarga: " + r.second) else installFile(r.first!!)
                            }
                        })
                        else if (hv.first < myCode) todo.add(Pair("Actualizar el HOST desde este teléfono (" + Upd.name() + ")") {
                            say("Enviando al host...")
                            thread {
                                val e = Upd.push(this) { say(it) }
                                if (e.isNotEmpty()) { say("Falló: " + e); return@thread }
                                say("El host está instalando la nueva versión. Espera unos 30 segundos...")
                                var ok = false
                                for (k in 1..24) {
                                    Thread.sleep(5000)
                                    val v = Upd.hostVersion()
                                    if (v != null && v.first >= myCode) { ok = true; break }
                                }
                                say(if (ok) "Host actualizado a la versión " + Upd.name() + "." else "No pude confirmar la actualización del host. Revisa el host o vuelve a comprobar en un minuto.")
                            }
                        })
                        else lines.add("Los dos teléfonos tienen la misma versión.")
                    }
                } else lines.add("Para actualizar entre dos teléfonos, conecta uno como administrador del otro (Modo host / Modo admin).")
                val g = Upd.github()
                if (g == null) lines.add("GitHub: no se pudo consultar (¿sin internet?).")
                else {
                    lines.add("GitHub: última versión " + g.name + ".")
                    if (vcmp(g.name, Upd.name()) > 0) todo.add(Pair("Descargar e instalar " + g.name + " desde GitHub") {
                        thread {
                            val r = Upd.download(this, g.url) { say(it) }
                            if (r.first == null) say("Falló la descarga: " + r.second) else installFile(r.first!!)
                        }
                    })
                }
                runOnUiThread {
                    msg.text = lines.joinToString("\n") + (if (todo.isEmpty()) "\nNo hay nada que actualizar." else "")
                    for (t in todo) acts.addView(btn(t.first, false) { t.second() })
                }
            }
        })
        text(c, "Solo se aceptan APK de Root-tem con la misma firma. Android pide confirmación al instalar en este teléfono; en el host (con root) se instala sin preguntar y el modo host se reactiva solo.", 11f, false, grey)
    }

    private fun renderHost() {
        if (!::hostBox.isInitialized) return
        hostBox.removeAllViews()
        if (!HostCfg.enabled(this)) return
        val g = grey
        val code = HostCfg.fmt(HostCfg.secret(this))
        text(hostBox, "Código de emparejamiento", 12f, false, g)
        val t = text(hostBox, code, 22f, true, green)
        t.setTextIsSelectable(true)
        text(hostBox, "Puerto " + HostCfg.PORT + " · IP de este teléfono:", 12f, false, g)
        val ips = HostCfg.ips()
        text(hostBox, if (ips.isEmpty()) "(sin red)" else ips.joinToString("\n"), 13f)
        val sid = HostCfg.sid(this)
        text(hostBox, if (sid.isEmpty()) "Sesión de administración: ninguna." else "Sesión de administración abierta por: " + HostCfg.sidName(this) + ". No se cierra sola.", 13f, true, if (sid.isEmpty()) g else Color.parseColor("#1565C0")).setPadding(0, dp(8), 0, 0)
        if (sid.isNotEmpty()) hostBox.addView(btn("Terminar sesión de administración", false) {
            HostCfg.endSession(this)
            toast("Sesión terminada.")
            renderHost()
            updateModeTag()
        })
        text(hostBox, "El administrador se reconecta solo con el código actual, aunque termines su sesión o este teléfono cambie de IP. Para quitarle el acceso de verdad, genera un código nuevo.", 11f, false, orange).setPadding(0, dp(6), 0, 0)
        hostBox.addView(btn("Nuevo código (quita el acceso y cierra la sesión)", false) {
            HostCfg.newSecret(this)
            renderHost()
            updateModeTag()
        })
        hostBox.addView(btn(if (qrShown) "Ocultar código QR" else "Mostrar código QR para conectar otro teléfono", false) { qrShown = !qrShown; renderHost() })
        if (qrShown) {
            val ipl = HostCfg.ips().map { it.trim().split(" ")[0] }.filter { it.matches(Regex("^[0-9.]+$")) }.take(3)
            if (ipl.isEmpty()) text(hostBox, "No hay red para generar el QR.", 12f, false, g)
            else {
                val payload = "roottem://pair?c=" + HostCfg.secret(this) + "&i=" + ipl.joinToString(",")
                val img = android.widget.ImageView(this)
                try {
                    val q = QrCode.encode(payload)
                    val sc = 10; val quiet = 4
                    val n = (q.size + quiet * 2) * sc
                    val px = IntArray(n * n) { Color.WHITE }
                    for (y in 0 until q.size) for (x in 0 until q.size) if (q.get(x, y)) {
                        for (dy in 0 until sc) for (dx in 0 until sc) px[((y + quiet) * sc + dy) * n + (x + quiet) * sc + dx] = Color.BLACK
                    }
                    val bmp = android.graphics.Bitmap.createBitmap(px, n, n, android.graphics.Bitmap.Config.ARGB_8888)
                    val bd = android.graphics.drawable.BitmapDrawable(resources, bmp)
                    bd.isFilterBitmap = false
                    img.setImageDrawable(bd)
                    val lp = LinearLayout.LayoutParams(dp(280), dp(280))
                    lp.topMargin = dp(8)
                    lp.gravity = Gravity.CENTER_HORIZONTAL
                    hostBox.addView(img, lp)
                    text(hostBox, "En el otro teléfono, con Root-tem instalada, abre la cámara y apunta a este QR; toca el enlace que aparece y confirma. Se conecta solo como administrador. El QR contiene el código: no lo muestres a nadie más.", 11f, false, g)
                } catch (e: Exception) {
                    text(hostBox, "No se pudo generar el QR.", 12f, false, red)
                }
            }
        }
        text(hostBox, "No compartas el código: quien lo tenga y esté en la misma red puede cambiar la configuración y ejecutar órdenes como root en este teléfono.", 11f, false, g).setPadding(0, dp(6), 0, 0)
    }

    // ---------- página: Conexión (conexión persistente) ----------

    private lateinit var wnetBox: LinearLayout
    private lateinit var lockBox: LinearLayout

    private fun buildConexion() {
        val c1 = card()
        text(c1, "Wi-Fi guardadas (conexión persistente)", 16f, true)
        text(c1, "Hasta 50 redes. El A12 se reconecta solo si se desconecta de la que esté usando. Prioridad: 1 = Principal, 2 = Secundaria, 3 = Respaldo (se prueban en ese orden, de menor a mayor número). Una sola red puede marcarse \"decisiva\": si está al alcance, gana siempre, aunque otra de más prioridad también lo esté.", 12f, false, grey)
        sw(c1, "Activar conexión persistente", st.persistentWifi) { st.persistentWifi = it; markDirty() }
        wnetBox = LinearLayout(this)
        wnetBox.orientation = LinearLayout.VERTICAL
        c1.addView(wnetBox)
        c1.addView(btn("Añadir Wi-Fi", true) { wnetDialog(null) })
        text(c1, "La reconexión usa la orden del sistema para cambiar de red (cmd wifi connect-network); en algunos teléfonos puede tardar unos segundos o no funcionar igual según el Android y la capa de Samsung.", 11f, false, grey)

        val c2 = card()
        text(c2, "Respaldo por datos móviles", 16f, true)
        text(c2, "Si ninguna Wi-Fi guardada está al alcance, usa los datos móviles mientras tanto (y vuelve a la Wi-Fi en cuanto una esté disponible).", 12f, false, grey)
        sw(c2, "Activar respaldo por datos móviles", st.mobileFallback) { st.mobileFallback = it; markDirty() }
        val modes = listOf("auto", "2g", "3g", "4g")
        val sp2 = Spinner(this)
        sp2.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, listOf("Automática", "Solo 2G", "Solo 3G", "Solo 4G"))
        sp2.setSelection(modes.indexOf(st.mobileFallbackMode).coerceAtLeast(0))
        sp2.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) { st.mobileFallbackMode = modes[pos]; markDirty() }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        c2.addView(sp2)
        text(c2, "Forzar el tipo de red es aproximado: depende del Android y puede no tener efecto en todos los teléfonos.", 11f, false, grey)
        text(c2, "Velocidad de bajada del propio A12 por datos móviles (0 = sin límite)", 12f, false, grey)
        val mobEdit = edit(c2, st.mobileDownKb.toString(), "0", true)
        c2.addView(btn("Guardar velocidad de datos móviles", false) {
            val v = mobEdit.text.toString().trim().toIntOrNull()
            if (v == null || v < 0) toast("Velocidad no válida") else { st.mobileDownKb = v; markDirty(); toast("Guardado. Toca \"Aplicar cambios\".") }
        })

        val c3 = card()
        text(c3, "Ciclo de la señal móvil (para problemas de conexión en Cuba)", 16f, true)
        text(c3, "Apaga y enciende los datos móviles cada cierto tiempo. Manual: lo controlas tú con el botón de abajo, con efecto al momento. Automática: se activa sola siempre que el A12 esté usando datos móviles (sin Wi-Fi guardada al alcance).", 12f, false, grey)
        val sigModes = listOf("Apagado", "Manual", "Automático")
        val sp3 = Spinner(this)
        sp3.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, sigModes)
        sp3.setSelection(st.signalCycleMode.coerceIn(0, 2))
        val manualBtn = btn("", true) {}
        fun manualLabel() { manualBtn.text = if (st.signalCycleManualOn) "Detener ciclo (encendido ahora)" else "Iniciar ciclo ahora" }
        manualLabel()
        sp3.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                st.signalCycleMode = pos; markDirty()
                manualBtn.visibility = if (pos == 1) View.VISIBLE else View.GONE
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        c3.addView(sp3)
        manualBtn.visibility = if (st.signalCycleMode == 1) View.VISIBLE else View.GONE
        manualBtn.setOnClickListener {
            st.signalCycleManualOn = !st.signalCycleManualOn
            manualLabel()
            thread { Root.run("mkdir -p /data/adb/roottem; echo '" + (if (st.signalCycleManualOn) 1 else 0) + "' > /data/adb/roottem/sigcycle.conf") }
            toast(if (st.signalCycleManualOn) "Ciclo encendido (efecto inmediato, sin esperar a Aplicar cambios)." else "Ciclo detenido.")
        }
        c3.addView(manualBtn)
        text(c3, "Segundos entre apagar y encender", 12f, false, grey)
        val secEdit = edit(c3, st.signalCycleSec.toString(), "3", true)
        c3.addView(btn("Guardar segundos", false) {
            val v = secEdit.text.toString().trim().toIntOrNull()
            if (v == null || v < 1 || v > 300) toast("Usa un número de 1 a 300") else { st.signalCycleSec = v; markDirty(); toast("Guardado. Toca \"Aplicar cambios\".") }
        })

        val c4 = card()
        text(c4, "Uso de datos (bloqueo por datos móviles)", 16f, true)
        text(c4, "Con esto activado, mientras el A12 use datos móviles SOLO se deja pasar tráfico hacia los dominios de la lista de abajo (para el propio A12 y para todos los aparatos del hotspot), cada uno con la misma velocidad máxima compartida. Todo lo demás se corta. Esta regla manda por encima de cualquier otra de la app mientras esté activa.", 12f, false, orange)
        sw(c4, "Activar bloqueo de uso de datos", st.dataLockdown) { st.dataLockdown = it; markDirty() }
        text(c4, "Velocidad compartida por dominio (KB/s)", 12f, false, grey)
        val lrEdit = edit(c4, st.lockdownRateKb.toString(), "300", true)
        c4.addView(btn("Guardar velocidad", false) {
            val v = lrEdit.text.toString().trim().toIntOrNull()
            if (v == null || v < 1) toast("Velocidad no válida") else { st.lockdownRateKb = v; markDirty(); toast("Guardado. Toca \"Aplicar cambios\".") }
        })
        lockBox = LinearLayout(this)
        lockBox.orientation = LinearLayout.VERTICAL
        c4.addView(lockBox)
        val lockEdit = EditText(this)
        lockEdit.hint = "ejemplo.com"
        lockEdit.setSingleLine(true)
        c4.addView(lockEdit, LinearLayout.LayoutParams(-1, -2))
        c4.addView(btn("Añadir dominio permitido", false) {
            val d = cleanDomain(lockEdit.text.toString())
            if (d == null) toast("Dominio no válido") else {
                val s = st.lockdownDomains(); s.add(d); st.saveLockdownDomains(s)
                lockEdit.setText(""); markDirty(); renderConexion()
            }
        })
        renderConexion()
    }

    private fun renderConexion() {
        if (!::wnetBox.isInitialized) return
        wnetBox.removeAllViews()
        val nets = st.wifiNets()
        if (nets.isEmpty()) text(wnetBox, "Ninguna Wi-Fi guardada.", 12f, false, grey)
        for (n in nets.sortedBy { it.tier }) {
            val row = card()
            text(row, n.ssid + (if (n.decisive) "  ★ decisiva" else ""), 14f, true)
            text(row, "Prioridad " + n.tier + (if (n.sec == 0) " · abierta" else if (n.sec == 1) " · WPA2" else " · WPA3"), 12f, false, grey)
            val br = LinearLayout(this)
            br.orientation = LinearLayout.HORIZONTAL
            br.addView(small("Editar", green) { wnetDialog(n) })
            br.addView(small("Eliminar", Color.parseColor("#C62828")) {
                val l = st.wifiNets().toMutableList(); l.removeAll { it.ssid == n.ssid }
                st.saveWifiNets(l); markDirty(); renderConexion()
            })
            row.addView(br)
        }
        if (!::lockBox.isInitialized) return
        lockBox.removeAllViews()
        renderDomList(lockBox, st.lockdownDomains(), "Ningún dominio permitido todavía.") { d ->
            val s = st.lockdownDomains(); s.remove(d); st.saveLockdownDomains(s); markDirty(); renderConexion()
        }
    }

    private fun wnetDialog(existing: WNet?) {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), 0)
        val eS = EditText(this); eS.hint = "Nombre de la red (SSID)"; eS.setText(existing?.ssid ?: "")
        val eP = EditText(this); eP.hint = "Contraseña (vacío si es abierta)"; eP.setText(existing?.pass ?: "")
        box.addView(eS, LinearLayout.LayoutParams(-1, -2))
        box.addView(eP, LinearLayout.LayoutParams(-1, -2))
        val secs = listOf("Abierta", "WPA2", "WPA3")
        val spS = Spinner(this); spS.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, secs); spS.setSelection(existing?.sec ?: 1)
        box.addView(spS)
        val tiers = listOf("1 · Principal", "2 · Secundaria", "3 · Respaldo")
        val spT = Spinner(this); spT.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, tiers); spT.setSelection((existing?.tier ?: 1) - 1)
        box.addView(spT)
        val swDec = android.widget.Switch(this); swDec.text = "Red decisiva (gana siempre si está al alcance)"; swDec.isChecked = existing?.decisive ?: false
        box.addView(swDec)
        AlertDialog.Builder(this)
            .setTitle(if (existing == null) "Añadir Wi-Fi" else "Editar Wi-Fi")
            .setView(box)
            .setPositiveButton("Guardar") { _, _ ->
                val ssid = eS.text.toString().trim()
                if (ssid.isEmpty()) { toast("Pon el nombre de la red"); return@setPositiveButton }
                val l = st.wifiNets().toMutableList()
                if (existing != null) l.removeAll { it.ssid == existing.ssid }
                if (l.size >= 50 && existing == null) { toast("Ya hay 50 redes guardadas (el máximo)"); return@setPositiveButton }
                val wn = WNet(ssid, eP.text.toString(), spS.selectedItemPosition)
                wn.tier = spT.selectedItemPosition + 1
                wn.decisive = swDec.isChecked
                l.add(wn)
                st.saveWifiNets(l)
                markDirty(); renderConexion()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun buildSettings() {
        buildRemoteCard()
        buildUpdateCard()
        buildLockCard()
        buildPortalCard()
        val csm = card()
        text(csm, "Velocidad inteligente", 16f, true)
        text(csm, "Reparte sola una bolsa total de velocidad entre los aparatos conectados: con pocos aparatos da más a cada uno, con muchos da menos. A un aparato que lleva un rato sin usar internet le reserva una velocidad más alta por si la necesita; en cuanto empieza a consumir de forma sostenida, pasa a recibir la parte justa que le toca. Se recalcula cada pocos segundos.", 12f, false, grey)
        text(csm, "Si cambias a mano la velocidad de un aparato mientras esto está activo, ese cambio manda sobre el cálculo automático para ese aparato. Al apagar la velocidad inteligente, TODOS los aparatos (incluidos los que tocaste a mano) vuelven a la velocidad que tenían antes de activarla.", 11f, false, orange)
        sw(csm, "Activar velocidad inteligente", st.smartSpeed) {
            if (it) { st.smartOn(); toast("Activada. Se guardó la velocidad actual de cada aparato para poder restaurarla.") }
            else { st.smartOff(); toast("Apagada. Se restauró la velocidad de cada aparato."); renderDevices() }
            markDirty()
        }
        text(csm, "Bolsa total de velocidad (KB/s)", 12f, false, grey)
        val smEdit = edit(csm, st.smartPoolKb.toString(), "2500", true)
        csm.addView(btn("Guardar bolsa total", false) {
            val v = smEdit.text.toString().trim().toIntOrNull()
            if (v == null || v < 50 || v > 100000) toast("Velocidad no válida (50 a 100000 KB/s)")
            else { st.smartPoolKb = v; markDirty(); toast("Guardado. Toca \"Aplicar cambios\".") }
        })
        text(csm, "Ejemplo: 2500 KB/s = 2.5 MB/s. El A12 como repetidor da unos 1900 a 3100 KB/s en total, así que no pongas una bolsa mayor que eso.", 11f, false, grey)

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

        val cn = card()
        text(cn, "Red del hotspot (puerta de enlace y rango)", 16f, true)
        text(cn, "Aquí puedes ver la IP del A12 en el hotspot (la puerta de enlace) y el rango que reparte. Cambiarlos o fijar una IP por aparato no es posible desde root en el Android 12 del A12: el servidor DHCP es del sistema y no tiene ajustes. Por eso esta versión solo lo muestra.", 12f, false, grey)
        cn.addView(btn("Ver red del hotspot", false) {
            val ifc = ifaceEdit.text.toString().trim()
            if (!Regex("^[A-Za-z0-9_.-]{2,15}$").matches(ifc)) { toast("Interfaz no válida"); return@btn }
            thread {
                val r = Root.run("ip -4 addr show " + ifc + "; echo; ip route show dev " + ifc + "; echo; ip neigh show dev " + ifc)
                runOnUiThread { dialogText("Red del hotspot", r.out) }
            }
        })

        val c3 = card()
        text(c3, "Acerca de", 16f, true)
        text(c3, "Root-tem v" + BuildConfig.VERSION_NAME + "\nRequiere root (Magisk). Los ajustes se guardan en /data/adb/roottem y el servicio en /data/adb/service.d/hotspot-filter.sh.", 12f, false, grey)
    }

    // ---------- página: Perfiles ----------

    private fun rateTxt(r: Int, pr: Int): String =
        if (r > 0) Fmt.rate(r) else if (pr > 0) "usa la del perfil: " + Fmt.rate(pr) else "sin límite"

    private fun buildProfiles() {
        val c0 = card()
        text(c0, "Perfiles de dominios", 16f, true)
        text(c0, "Un perfil agrupa los dominios de una red social, un juego o un servicio. Puedes apagar o encender todo su tráfico, bajar la velocidad de todo el perfil o de cada dominio por separado. Los cambios se aplican con \"Aplicar cambios\".", 12f, false, grey)
        text(c0, "La velocidad es por aparato y por dirección IP del dominio (subida y bajada). Un dominio con muchas IP que cambian (redes de contenido) se limita solo en parte. Apagar un perfil bloquea su DNS y corta las IP conocidas.", 11f, false, grey)
        c0.addView(btn("Nuevo perfil", true) { newProfileDialog() })
        c0.addView(btn("Añadir perfil de red social o juego", false) {
            val names = ArrayList<String>()
            names.add("Roblox (1 MB/s por dominio)")
            names.add("Neo Monsters")
            names.addAll(Presets.social.keys)
            AlertDialog.Builder(this).setTitle("Añadir perfil").setItems(names.toTypedArray()) { _, i ->
                if (i == 0) addPreset2("Roblox", Presets.roblox, 1000)
                else if (i == 1) addPreset2("Neo Monsters", Presets.neoMonsters, 0)
                else { val k = Presets.social.keys.toList()[i - 2]; addPreset2(k, Presets.social[k]!!, 0) }
            }.setNegativeButton("Cancelar", null).show()
        })
        profBox = LinearLayout(this)
        profBox.orientation = LinearLayout.VERTICAL
        page.addView(profBox)
    }

    private fun addPreset2(name: String, doms: List<String>, rate: Int) {
        val l = st.profiles()
        var p = l.firstOrNull { it.name.equals(name, true) }
        if (p == null) { p = Prof(name, true, 0); l.add(p) }
        for (d in doms) if (!p.doms.containsKey(d)) p.doms[d] = rate
        st.saveProfiles(l)
        markDirty()
        renderProfiles()
    }

    private fun mutProf(k: Int, f: (Prof) -> Unit) {
        val l = st.profiles()
        if (k !in l.indices) return
        f(l[k])
        st.saveProfiles(l)
        markDirty()
        renderProfiles()
    }

    private fun askRate(title: String, cur: Int, onOk: (Int) -> Unit) {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), 0)
        val e = EditText(this)
        e.inputType = InputType.TYPE_CLASS_NUMBER
        e.hint = "KB/s (0 = sin límite)"
        if (cur > 0) e.setText(cur.toString())
        box.addView(e)
        text(box, "100 KB/s = 0.10 MB/s · 500 KB/s = 0.50 MB/s · 1000 KB/s = 1 MB/s. Deja 0 o vacío para quitar el límite.", 11f, false, grey)
        AlertDialog.Builder(this).setTitle(title).setView(box)
            .setPositiveButton("Guardar") { _, _ ->
                val v = e.text.toString().trim().ifEmpty { "0" }.toIntOrNull()
                if (v == null || (v != 0 && (v < 5 || v > 100000))) toast("Velocidad no válida (0, o de 5 a 100000 KB/s)")
                else onOk(v)
            }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun askText(title: String, hint: String, init: String, multi: Boolean, onOk: (String) -> Unit) {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), 0)
        val e = EditText(this)
        e.hint = hint
        e.setText(init)
        if (multi) { e.minLines = 4; e.gravity = Gravity.TOP } else e.setSingleLine(true)
        box.addView(e)
        AlertDialog.Builder(this).setTitle(title).setView(box)
            .setPositiveButton("Aceptar") { _, _ -> onOk(e.text.toString()) }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun newProfileDialog() {
        askText("Nuevo perfil", "Nombre (ej. Facebook)", "", false) { n ->
            val nm = n.trim()
            if (nm.isEmpty() || nm.length > 40) { toast("Nombre no válido"); return@askText }
            val l = st.profiles()
            if (l.any { it.name.equals(nm, true) }) { toast("Ya existe un perfil con ese nombre"); return@askText }
            l.add(Prof(nm, true, 0))
            st.saveProfiles(l)
            profOpen.add(nm)
            markDirty()
            renderProfiles()
        }
    }

    private fun renderProfiles() {
        if (!::profBox.isInitialized) return
        profBox.removeAllViews()
        val l = st.profiles()
        if (l.isEmpty()) {
            val c = LinearLayout(this)
            c.orientation = LinearLayout.VERTICAL
            c.setPadding(0, dp(16), 0, 0)
            text(c, "Aún no hay perfiles.", 13f, false, grey)
            profBox.addView(c)
            return
        }
        for ((k, p) in l.withIndex()) {
            val c = LinearLayout(this)
            c.orientation = LinearLayout.VERTICAL
            c.setPadding(dp(16), dp(14), dp(16), dp(14))
            val bg = GradientDrawable()
            bg.setColor(Color.WHITE)
            bg.cornerRadius = dp(12).toFloat()
            bg.setStroke(dp(1), if (p.enabled) Color.parseColor("#E0E4E0") else Color.parseColor("#E5A9A9"))
            c.background = bg
            val lp = LinearLayout.LayoutParams(-1, -2)
            lp.topMargin = dp(12)
            profBox.addView(c, lp)
            text(c, p.name, 17f, true, if (p.enabled) green else red)
            sw(c, "Tráfico activado", p.enabled) { v -> mutProf(k) { it.enabled = v } }
            sw(c, "Dar acceso a quienes no tienen internet", p.open) { v -> mutProf(k) { it.open = v } }
            if (p.open) text(c, "Los aparatos sin permiso (no registrados, cortados por plan, horario o apagados) pueden abrir estos dominios" + (if (st.allowRate > 0) ", a un máximo de " + st.allowRate + " KB/s (velocidad global de dominios permitidos)" else "") + ". Hay que pulsar \"Aplicar cambios\".", 11f, false, grey)
            text(c, "Velocidad de todo el perfil: " + (if (p.rateKb > 0) Fmt.rate(p.rateKb) else "sin límite") + "  ·  " + p.doms.size + " dominios", 13f)
            val r1 = LinearLayout(this)
            r1.orientation = LinearLayout.HORIZONTAL
            r1.addView(small("Velocidad del perfil", green) { askRate("Velocidad de " + p.name, p.rateKb) { v -> mutProf(k) { it.rateKb = v } } })
            val open = profOpen.contains(p.name)
            r1.addView(small(if (open) "Ocultar dominios" else "Ver dominios", green) {
                if (open) profOpen.remove(p.name) else profOpen.add(p.name)
                renderProfiles()
            })
            c.addView(r1)
            if (open) {
                val sorted = p.doms.entries.sortedBy { it.key }
                for ((d, r) in sorted) {
                    val row = LinearLayout(this)
                    row.orientation = LinearLayout.HORIZONTAL
                    row.gravity = Gravity.CENTER_VERTICAL
                    row.setPadding(0, dp(6), 0, dp(2))
                    val col = LinearLayout(this)
                    col.orientation = LinearLayout.VERTICAL
                    text(col, d, 13f, true)
                    text(col, rateTxt(r, p.rateKb), 11f, false, grey)
                    row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
                    val b1 = small("Velocidad", green) { askRate(d, r) { v -> mutProf(k) { it.doms[d] = v } } }
                    b1.layoutParams = LinearLayout.LayoutParams(dp(96), dp(38))
                    val b2 = small("Quitar", red) { mutProf(k) { it.doms.remove(d) } }
                    b2.layoutParams = LinearLayout.LayoutParams(dp(80), dp(38))
                    row.addView(b1); row.addView(b2)
                    c.addView(row)
                }
                val r2 = LinearLayout(this)
                r2.orientation = LinearLayout.HORIZONTAL
                r2.addView(small("Añadir dominio", orange) {
                    askText("Añadir a " + p.name, "dominio o IP (ej. tiktok.com)", "", false) { x ->
                        val t = cleanTarget(x)
                        if (t == null) toast("Dominio no válido") else mutProf(k) { if (!it.doms.containsKey(t)) it.doms[t] = 0 }
                    }
                })
                r2.addView(small("Pegar lista", orange) {
                    askText("Pegar dominios en " + p.name, "uno por línea o separados por coma", "", true) { x ->
                        var n = 0
                        mutProf(k) { pf ->
                            for (w in x.split(Regex("[\\s,;]+"))) {
                                val t = cleanTarget(w) ?: continue
                                if (!pf.doms.containsKey(t)) { pf.doms[t] = 0; n++ }
                            }
                        }
                        toast(n.toString() + " dominios añadidos")
                    }
                })
                c.addView(r2)
                val r3 = LinearLayout(this)
                r3.orientation = LinearLayout.HORIZONTAL
                r3.addView(small("Velocidad a todos", orange) {
                    askRate("Velocidad de cada dominio de " + p.name, 0) { v -> mutProf(k) { pf -> for (key in pf.doms.keys.toList()) pf.doms[key] = v } }
                })
                r3.addView(small("Renombrar", green) {
                    askText("Renombrar perfil", "Nombre", p.name, false) { n ->
                        val nm = n.trim()
                        if (nm.isEmpty() || nm.length > 40) toast("Nombre no válido")
                        else { profOpen.remove(p.name); profOpen.add(nm); mutProf(k) { it.name = nm } }
                    }
                })
                c.addView(r3)
            }
            val r4 = LinearLayout(this)
            r4.orientation = LinearLayout.HORIZONTAL
            r4.addView(small("Eliminar perfil", red) {
                AlertDialog.Builder(this).setTitle("Eliminar " + p.name).setMessage("Se borra el perfil y su lista de dominios.")
                    .setPositiveButton("Eliminar") { _, _ ->
                        val x = st.profiles(); if (k in x.indices) x.removeAt(k)
                        st.saveProfiles(x); markDirty(); renderProfiles()
                    }.setNegativeButton("Cancelar", null).show()
            })
            c.addView(r4)
        }
    }

    // ---------- página: Tráfico ----------

    private fun buildTraffic() {
        val c1 = card()
        text(c1, "Registro de tráfico por dominio", 16f, true)
        text(c1, "El A12 pasa a ser un proxy de nombres: apunta qué dominios visita cada aparato y cuántos datos gasta en cada uno, y guarda el historial 90 días. Al activarlo, las consultas DNS de los aparatos pasan por un servicio de Root-tem (puerto 5354).", 12f, false, grey)
        sw(c1, "Registrar el tráfico", st.trafficLog) { st.trafficLog = it }
        text(c1, "DNS al que consulta el registro (hasta 3 IP, separadas por coma). Si AdGuard Home está redirigido, se usa primero.", 12f, false, grey)
        trafUpEdit = edit(c1, st.trafUp, "1.1.1.1,8.8.8.8", false)
        trafStatus = text(c1, "", 12f, true, grey)
        text(c1, "Límites: el dominio sale de las respuestas DNS, así que es aproximado. Los sitios que comparten IP (grandes redes de contenido) pueden aparecer bajo otro nombre, y lo que va por IP directa o DNS cifrado aparece como \"(sin nombre)\". No ve el contenido de las páginas, solo cuántos datos mueve cada dominio.", 11f, false, grey)

        val c2 = card()
        text(c2, "Consumo", 16f, true)
        trafDevSp = Spinner(this)
        trafPerSp = Spinner(this)
        trafPerSp.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, listOf("Hoy", "Últimos 7 días", "Últimos 30 días", "Todo el historial"))
        trafGroup = CheckBox(this)
        trafGroup.text = "Agrupar por dominio principal"
        trafGroup.isChecked = true
        val lis = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(a: AdapterView<*>?, v: View?, pos: Int, id: Long) { renderTraffic() }
            override fun onNothingSelected(a: AdapterView<*>?) {}
        }
        trafDevSp.onItemSelectedListener = lis
        trafPerSp.onItemSelectedListener = lis
        trafGroup.setOnCheckedChangeListener { _, _ -> renderTraffic() }
        c2.addView(trafDevSp)
        c2.addView(trafPerSp)
        c2.addView(trafGroup)
        trafBox = LinearLayout(this)
        trafBox.orientation = LinearLayout.VERTICAL
        c2.addView(trafBox)
        c2.addView(btn("Actualizar", true) { loadTraffic() })
        c2.addView(btn("Consultas DNS recientes", false) {
            thread {
                val r = Root.runAsset(this, "traffic.sh", "log")
                runOnUiThread { dialogText("Consultas DNS recientes", if (r.out.isBlank()) "Aún no hay consultas registradas." else r.out) }
            }
        })
        c2.addView(btn("Borrar historial", false) {
            AlertDialog.Builder(this).setTitle("Borrar historial").setMessage("Se borra todo el registro de tráfico. No se puede deshacer.")
                .setPositiveButton("Borrar") { _, _ ->
                    thread { Root.runAsset(this, "traffic.sh", "reset"); runOnUiThread { loadTraffic() } }
                }.setNegativeButton("Cancelar", null).show()
        })
    }

    private fun devLabel(mac: String): String {
        val d = st.devices()[mac]
        if (d != null && d.name.isNotEmpty()) return d.name
        val n = names[mac]
        return if (n != null) Fmt.pretty(n) else mac
    }

    private fun loadTraffic() {
        thread {
            val r = Root.runAsset(this, "traffic.sh", "show")
            val age = Root.run("[ -f /data/adb/roottem/daemon.beat ] && echo \$(( \$(date +%s) - \$(cat /data/adb/roottem/daemon.beat) ))").out.trim().toLongOrNull()
            val rows = ArrayList<TRow>()
            for (l in r.out.lines()) {
                val f = l.split("\t")
                if (f.size < 6) continue
                rows.add(TRow(f[0], f[1], f[2], f[3].toLongOrNull() ?: 0L, f[4].toLongOrNull() ?: 0L, f[5].toLongOrNull() ?: 0L))
            }
            runOnUiThread {
                trafRows = rows
                trafStatus.text = if (!st.trafficLog) "Registro apagado."
                    else if (age != null && age < 30) "Servicio de registro en marcha."
                    else "Servicio parado: toca \"Aplicar cambios\" y espera unos segundos."
                trafStatus.setTextColor(if (age != null && age < 30) green else grey)
                val macs = ArrayList<String>()
                for (x in rows) if (!macs.contains(x.mac)) macs.add(x.mac)
                val keep = trafDevSp.selectedItemPosition
                trafMacs = macs
                trafDevSp.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item,
                    listOf("Todos los dispositivos") + macs.map { devLabel(it) })
                if (keep in 0..macs.size) trafDevSp.setSelection(keep)
                renderTraffic()
            }
        }
    }

    private fun mainDomain(d: String): String {
        if (!d.contains('.') || d.startsWith("(")) return d
        val p = d.split(".")
        if (p.size >= 3 && p[p.size - 1].length == 2 && p[p.size - 2].length <= 3) return p.takeLast(3).joinToString(".")
        return p.takeLast(2).joinToString(".")
    }

    private fun renderTraffic() {
        if (!::trafBox.isInitialized) return
        trafBox.removeAllViews()
        val per = trafPerSp.selectedItemPosition
        val days = when (per) { 0 -> 1; 1 -> 7; 2 -> 30; else -> 0 }
        var cutoff = ""
        if (days > 0) {
            val cal = java.util.Calendar.getInstance()
            cal.add(java.util.Calendar.DAY_OF_YEAR, -(days - 1))
            cutoff = java.text.SimpleDateFormat("yyyyMMdd").format(cal.time)
        }
        val sel = trafDevSp.selectedItemPosition
        val mac = if (sel > 0 && sel - 1 < trafMacs.size) trafMacs[sel - 1] else null
        val grp = trafGroup.isChecked
        val byDom = HashMap<String, LongArray>()
        val byDev = HashMap<String, LongArray>()
        var up = 0L
        var down = 0L
        for (x in trafRows) {
            if (cutoff.isNotEmpty() && x.day < cutoff) continue
            val dv = byDev.getOrPut(x.mac) { LongArray(2) }
            dv[0] += x.up; dv[1] += x.down
            if (mac != null && x.mac != mac) continue
            up += x.up; down += x.down
            val k = if (grp) mainDomain(x.domain) else x.domain
            val a = byDom.getOrPut(k) { LongArray(3) }
            a[0] += x.up; a[1] += x.down; a[2] += x.q
        }
        if (trafRows.isEmpty()) {
            text(trafBox, "Aún no hay datos. Activa el registro, toca \"Aplicar cambios\" y navega desde algún aparato.", 13f, false, grey).setPadding(0, dp(8), 0, dp(4))
            return
        }
        text(trafBox, "Total: ↓ " + Fmt.bytes(down) + "   ↑ " + Fmt.bytes(up) + "   (" + Fmt.bytes(down + up) + ")", 14f, true, green).setPadding(0, dp(8), 0, dp(4))
        if (mac == null) {
            text(trafBox, "Por dispositivo", 12f, true, grey)
            for ((m, v) in byDev.entries.sortedByDescending { it.value[0] + it.value[1] }.take(15)) {
                text(trafBox, devLabel(m) + "  ·  ↓ " + Fmt.bytes(v[1]) + "  ↑ " + Fmt.bytes(v[0]), 13f)
            }
        }
        val t = text(trafBox, "Por dominio", 12f, true, grey)
        t.setPadding(0, dp(10), 0, 0)
        for ((d, v) in byDom.entries.sortedByDescending { it.value[0] + it.value[1] }.take(60)) {
            text(trafBox, d, 13f, true)
            text(trafBox, "↓ " + Fmt.bytes(v[1]) + "   ↑ " + Fmt.bytes(v[0]) + "   ·  " + v[2] + " consultas", 11f, false, grey)
        }
    }

    // ---------- acciones ----------

    private fun apply() {
        val kb = rateEdit.text.toString().trim().toIntOrNull()
        if (kb == null || kb < 10 || kb > 100000) {
            show(6); toast("Velocidad global no válida (10 a 100000 KB/s)"); return
        }
        val iface = ifaceEdit.text.toString().trim()
        val vif = vifEdit.text.toString().trim()
        val ifRe = Regex("^[A-Za-z0-9_.-]{2,15}$")
        if (!ifRe.matches(iface)) { show(6); toast("Interfaz del hotspot no válida"); return }
        if (!ifRe.matches(vif)) { show(5); toast("Interfaz de la VPN no válida"); return }
        val port = portEdit.text.toString().trim().toIntOrNull()
        if (port == null || port < 1 || port > 65535) { show(4); toast("Puerto no válido"); return }
        val dir = aghEdit.text.toString().trim()
        if (!Regex("^[A-Za-z0-9_./-]*$").matches(dir)) { show(4); toast("Ruta de AdGuard Home no válida"); return }
        val ups = trafUpEdit.text.toString().split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (ups.isEmpty() || ups.size > 3 || ups.any { !Regex("^[0-9]{1,3}(\\.[0-9]{1,3}){3}$").matches(it) }) { show(2); toast("DNS del registro no válido (hasta 3 IP separadas por coma)"); return }
        st.trafUp = ups.joinToString(",")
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
