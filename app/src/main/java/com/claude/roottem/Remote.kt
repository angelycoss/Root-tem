package com.claude.roottem

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.concurrent.thread

/** Cifrado de los mensajes entre admin y host: AES-GCM con una clave sacada del código de emparejamiento. */
object Cx {
    private val rnd = SecureRandom()

    fun key(secret: String): SecretKeySpec {
        val norm = secret.uppercase().filter { it.isLetterOrDigit() }
        val h = MessageDigest.getInstance("SHA-256").digest(("roottem-v1|" + norm).toByteArray())
        return SecretKeySpec(h, "AES")
    }

    fun enc(k: SecretKeySpec, plain: ByteArray): String {
        val bo = ByteArrayOutputStream()
        GZIPOutputStream(bo).use { it.write(plain) }
        val iv = ByteArray(12)
        rnd.nextBytes(iv)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, k, GCMParameterSpec(128, iv))
        val ct = c.doFinal(bo.toByteArray())
        return Base64.encodeToString(iv + ct, Base64.NO_WRAP)
    }

    fun dec(k: SecretKeySpec, b64: String): ByteArray? {
        return try {
            val all = Base64.decode(b64.trim(), Base64.NO_WRAP)
            if (all.size < 29) return null
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, all.copyOfRange(0, 12)))
            val gz = c.doFinal(all, 12, all.size - 12)
            GZIPInputStream(ByteArrayInputStream(gz)).use { it.readBytes() }
        } catch (e: Exception) {
            null
        }
    }

    fun randomCode(): String {
        val a = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        return (1..16).map { a[rnd.nextInt(a.length)] }.joinToString("")
    }

    fun randomHex(): String {
        val b = ByteArray(12)
        rnd.nextBytes(b)
        return b.joinToString("") { String.format("%02x", it) }
    }
}

/** Ajustes del modo host (en el teléfono A12). */
object HostCfg {
    const val PORT = 8787
    fun sp(ctx: Context): SharedPreferences = ctx.getSharedPreferences("roottem_host", Context.MODE_PRIVATE)
    fun enabled(ctx: Context) = sp(ctx).getBoolean("enabled", false)
    fun setEnabled(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("enabled", v).apply()
    fun secret(ctx: Context): String {
        var s = sp(ctx).getString("secret", "") ?: ""
        if (s.isEmpty()) { s = Cx.randomCode(); sp(ctx).edit().putString("secret", s).apply() }
        return s
    }
    fun newSecret(ctx: Context) { sp(ctx).edit().putString("secret", Cx.randomCode()).remove("sid").remove("sidName").apply() }
    fun sid(ctx: Context) = sp(ctx).getString("sid", "") ?: ""
    fun sidName(ctx: Context) = sp(ctx).getString("sidName", "") ?: ""
    fun endSession(ctx: Context) { sp(ctx).edit().remove("sid").remove("sidName").apply() }
    fun fmt(s: String) = s.chunked(4).joinToString("-")

    fun ips(): List<String> {
        val r = ArrayList<String>()
        try {
            for (n in NetworkInterface.getNetworkInterfaces()) {
                if (!n.isUp || n.isLoopback) continue
                for (a in n.inetAddresses) {
                    val h = a.hostAddress ?: continue
                    if (a is java.net.Inet4Address && !a.isLoopbackAddress) r.add(h + "  (" + n.name + ")")
                }
            }
        } catch (e: Exception) {
        }
        return r
    }

    fun start(ctx: Context) {
        val i = Intent(ctx, HostService::class.java)
        if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
    }

    fun stop(ctx: Context) {
        ctx.stopService(Intent(ctx, HostService::class.java))
    }
}

/** Mide la IP pública (del A12 y la de salida del hotspot). */
object IpProbe {
    fun info(bind: String?): JSONObject? {
        return try {
            val so = Socket()
            if (bind != null) so.bind(InetSocketAddress(java.net.InetAddress.getByName(bind), 0))
            so.connect(InetSocketAddress("ip-api.com", 80), 7000)
            so.soTimeout = 7000
            so.getOutputStream().write("GET /json/?fields=status,country,regionName,city,isp,query HTTP/1.0\r\nHost: ip-api.com\r\nConnection: close\r\n\r\n".toByteArray())
            val txt = so.getInputStream().readBytes().toString(Charsets.UTF_8)
            so.close()
            val i = txt.indexOf("\r\n\r\n")
            if (i < 0) null else JSONObject(txt.substring(i + 4)).takeIf { it.optString("status") == "success" }
        } catch (e: Exception) {
            null
        }
    }

    private fun probeLocal(vpn: Boolean, iface: String): JSONObject {
        val a = info(null)
        var hot: JSONObject? = a
        var note = "sale por la misma conexión que el A12"
        if (vpn && Regex("^[A-Za-z0-9_.-]{2,15}$").matches(iface)) {
            note = "sale por la VPN (medición experimental)"
            val r = Root.run("HS=$(ip -4 addr show " + iface + " | grep -o 'inet [0-9.]*' | head -1 | cut -d' ' -f2); [ -n \"\$HS\" ] && ip rule add from \$HS lookup 200 pref 4971 && echo HS=\$HS")
            val hs = r.out.lines().firstOrNull { it.startsWith("HS=") }?.substring(3)?.trim()
            hot = if (hs != null) info(hs) else null
            Root.run("ip rule del pref 4971")
        }
        val o = JSONObject()
        o.put("a", a ?: JSONObject.NULL)
        o.put("hot", hot ?: JSONObject.NULL)
        o.put("note", note)
        return o
    }

    fun probe(vpn: Boolean, iface: String): JSONObject {
        if (Remote.admin) {
            val a = JSONObject()
            a.put("vpn", vpn); a.put("iface", iface)
            val r = Remote.call("ipinfo", a, 40000)
            return r.optJSONObject("res") ?: JSONObject().put("a", JSONObject.NULL).put("hot", JSONObject.NULL).put("note", "sin conexión con el host")
        }
        return probeLocal(vpn, iface)
    }

    fun probeHost(vpn: Boolean, iface: String): JSONObject = probeLocal(vpn, iface)
}

/** Preferencias respaldadas por el host: lo que se lee y se escribe va al teléfono A12. */
class RemotePrefs(initial: Map<String, Any>) : SharedPreferences {
    private val map = java.util.concurrent.ConcurrentHashMap<String, Any>(initial)

    override fun getAll(): MutableMap<String, *> = HashMap(map)
    override fun getString(key: String?, defValue: String?): String? = (map[key] as? String) ?: defValue
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = (map[key] as? Set<String>)?.toMutableSet() ?: defValues
    override fun getInt(key: String?, defValue: Int): Int = (map[key] as? Int) ?: defValue
    override fun getLong(key: String?, defValue: Long): Long = (map[key] as? Long) ?: defValue
    override fun getFloat(key: String?, defValue: Float): Float = (map[key] as? Float) ?: defValue
    override fun getBoolean(key: String?, defValue: Boolean): Boolean = (map[key] as? Boolean) ?: defValue
    override fun contains(key: String?): Boolean = map.containsKey(key)
    override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        val sets = HashMap<String, Any>()
        val dels = ArrayList<String>()
        var clear = false
        override fun putString(key: String?, value: String?): SharedPreferences.Editor { if (key != null) { if (value == null) dels.add(key) else sets[key] = value }; return this }
        override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor { if (key != null) { if (values == null) dels.add(key) else sets[key] = HashSet(values) }; return this }
        override fun putInt(key: String?, value: Int): SharedPreferences.Editor { if (key != null) sets[key] = value; return this }
        override fun putLong(key: String?, value: Long): SharedPreferences.Editor { if (key != null) sets[key] = value; return this }
        override fun putFloat(key: String?, value: Float): SharedPreferences.Editor { if (key != null) sets[key] = value; return this }
        override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor { if (key != null) sets[key] = value; return this }
        override fun remove(key: String?): SharedPreferences.Editor { if (key != null) dels.add(key); return this }
        override fun clear(): SharedPreferences.Editor { clear = true; return this }
        override fun commit(): Boolean { flush(); return true }
        override fun apply() { flush() }
        private fun flush() {
            if (clear) { dels.addAll(map.keys); map.clear() }
            for (d in dels) map.remove(d)
            for ((k, v) in sets) { map[k] = v; dels.remove(k) }
            Remote.push(HashMap(sets), ArrayList(dels))
        }
    }
}

/** Lado del administrador: guarda la sesión y manda las órdenes al host. */
object Remote {
    @Volatile var admin = false
    @Volatile var online = true
    @Volatile var ended = false
    var prefs: RemotePrefs? = null
    private lateinit var sp: SharedPreferences
    private val pushEx = Executors.newSingleThreadExecutor()

    fun init(ctx: Context) {
        sp = ctx.applicationContext.getSharedPreferences("roottem_remote", Context.MODE_PRIVATE)
        admin = (sp.getString("sid", "") ?: "").isNotEmpty() && (sp.getString("ip", "") ?: "").isNotEmpty()
    }

    fun hostIp(): String = sp.getString("ip", "") ?: ""
    fun lastIp(): String = hostIp()
    fun lastName(): String = sp.getString("name", "") ?: ""

    private fun encode(v: Any): JSONObject {
        val o = JSONObject()
        when (v) {
            is String -> { o.put("t", "s"); o.put("v", v) }
            is Int -> { o.put("t", "i"); o.put("v", v) }
            is Long -> { o.put("t", "l"); o.put("v", v) }
            is Float -> { o.put("t", "f"); o.put("v", v.toDouble()) }
            is Boolean -> { o.put("t", "b"); o.put("v", v) }
            is Set<*> -> { o.put("t", "ss"); o.put("v", JSONArray(v.map { it.toString() })) }
            else -> { o.put("t", "s"); o.put("v", v.toString()) }
        }
        return o
    }

    fun decode(o: JSONObject): Any? = when (o.optString("t")) {
        "s" -> o.optString("v")
        "i" -> o.optInt("v")
        "l" -> o.optLong("v")
        "f" -> o.optDouble("v").toFloat()
        "b" -> o.optBoolean("v")
        "ss" -> { val a = o.optJSONArray("v"); val s = HashSet<String>(); if (a != null) for (i in 0 until a.length()) s.add(a.getString(i)); s }
        else -> null
    }

    fun encodeAll(m: Map<String, *>): JSONObject {
        val o = JSONObject()
        for ((k, v) in m) if (v != null) o.put(k, encode(v))
        return o
    }

    /** Envía una orden cifrada al host. Nunca lanza excepciones: devuelve {ok:false, err:...}. */
    fun call(cmd: String, args: JSONObject = JSONObject(), timeoutMs: Int = 30000): JSONObject {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            var r: JSONObject = JSONObject().put("ok", false).put("err", "tiempo agotado")
            val t = thread { r = callNow(cmd, args, timeoutMs) }
            t.join(timeoutMs + 2000L)
            return r
        }
        return callNow(cmd, args, timeoutMs)
    }

    private fun callNow(cmd: String, args: JSONObject, timeoutMs: Int): JSONObject {
        val ip = hostIp()
        val secret = sp.getString("secret", "") ?: ""
        if (ip.isEmpty() || secret.isEmpty()) return JSONObject().put("ok", false).put("err", "sin sesión")
        return try {
            val k = Cx.key(secret)
            val p = JSONObject()
            p.put("t", System.currentTimeMillis()); p.put("n", Cx.randomHex()); p.put("c", cmd)
            p.put("sid", sp.getString("sid", "") ?: ""); p.put("a", args)
            val body = Cx.enc(k, p.toString().toByteArray()).toByteArray()
            val con = URL("http://" + ip + ":" + HostCfg.PORT + "/rpc").openConnection() as HttpURLConnection
            con.requestMethod = "POST"
            con.doOutput = true
            con.connectTimeout = 5000
            con.readTimeout = timeoutMs
            con.setFixedLengthStreamingMode(body.size)
            con.outputStream.use { it.write(body) }
            val code = con.responseCode
            if (code != 200) { online = true; return JSONObject().put("ok", false).put("err", if (code == 429) "demasiados intentos fallidos, espera un minuto" else "el host rechazó el mensaje (código incorrecto o reloj muy distinto)") }
            val txt = con.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8)
            val plain = Cx.dec(k, txt) ?: return JSONObject().put("ok", false).put("err", "respuesta no válida")
            online = true
            val r = JSONObject(String(plain))
            if (!r.optBoolean("ok") && r.optString("err") == "nosession") ended = true
            r
        } catch (e: Exception) {
            online = false
            JSONObject().put("ok", false).put("err", "sin conexión con el host (" + (e.message ?: "error") + ")")
        }
    }

    fun connect(ip: String, code: String, name: String): Pair<Boolean, String> {
        sp.edit().putString("ip", ip).putString("secret", code).putString("name", name).remove("sid").apply()
        val a = JSONObject()
        a.put("name", name); a.put("sid", "")
        val r = callNow("hello", a, 15000)
        if (!r.optBoolean("ok")) {
            val e = r.optString("err")
            sp.edit().remove("secret").apply()
            return Pair(false, if (e == "busy") "Ya hay otra sesión de administración abierta en ese host. Termínala desde el host." else e)
        }
        sp.edit().putString("sid", r.optString("sid")).apply()
        ended = false
        admin = true
        val hv = r.optString("version")
        if (!loadPrefs()) { forget(); return Pair(false, "No se pudo leer la configuración del host") }
        return Pair(true, if (hv != BuildConfig.VERSION_NAME) "Aviso: el host tiene la versión " + hv + " y este teléfono la " + BuildConfig.VERSION_NAME else "")
    }

    fun loadPrefs(): Boolean {
        val r = call("prefs")
        if (!r.optBoolean("ok")) return false
        val o = r.optJSONObject("prefs") ?: return false
        val m = HashMap<String, Any>()
        for (k in o.keys()) { val v = decode(o.getJSONObject(k)); if (v != null) m[k] = v }
        prefs = RemotePrefs(m)
        return true
    }

    /**
     * Reconexion automatica del administrador: usa el codigo ya guardado (no hace falta
     * volver a escanear el QR ni escribirlo). Primero reintenta en la ultima IP conocida;
     * si no responde, busca el host en la misma subred (prueba el puerto en paralelo y
     * solo intenta el saludo cifrado en las IP que respondieron). Esto es lo que mantiene
     * la administracion persistente cuando el host cambia de IP o de puerta de enlace.
     */
    @Volatile private var scanning = false
    fun autoReconnect(): Boolean {
        if (!admin || scanning) return false
        val code = sp.getString("secret", "") ?: ""
        val name = sp.getString("name", "") ?: android.os.Build.MODEL
        if (code.isEmpty()) return false
        scanning = true
        try {
            val ip0 = hostIp()
            if (ip0.isNotEmpty() && tryHello(ip0, code, name)) return true
            for (ip in subnetCandidates(ip0)) if (tryHello(ip, code, name)) return true
            return false
        } finally { scanning = false }
    }

    private fun tryHello(ip: String, code: String, name: String): Boolean {
        sp.edit().putString("ip", ip).putString("secret", code).apply()
        val a = JSONObject(); a.put("name", name); a.put("sid", "")
        val r = callNow("hello", a, 2500)
        if (r.optBoolean("ok")) {
            sp.edit().putString("sid", r.optString("sid")).apply()
            ended = false; online = true
            return true
        }
        return false
    }

    private fun portOpen(ip: String, timeoutMs: Int = 200): Boolean = try {
        val s = java.net.Socket()
        s.connect(java.net.InetSocketAddress(ip, HostCfg.PORT), timeoutMs)
        s.close(); true
    } catch (e: Exception) { false }

    private fun subnetCandidates(prefer: String): List<String> {
        var base = ""
        try {
            for (n in NetworkInterface.getNetworkInterfaces()) {
                if (!n.isUp || n.isLoopback) continue
                for (a in n.inetAddresses) if (a is java.net.Inet4Address && !a.isLoopbackAddress) { base = a.hostAddress ?: ""; if (base.isNotEmpty()) break }
                if (base.isNotEmpty()) break
            }
        } catch (e: Exception) { }
        val parts = base.split(".")
        if (parts.size != 4) return emptyList()
        val prefix = parts[0] + "." + parts[1] + "." + parts[2] + "."
        val all = (1..254).map { prefix + it }.filter { it != prefer }
        // prueba el puerto en paralelo (rapido) y solo intenta el saludo cifrado en los que respondieron
        val open = java.util.Collections.synchronizedList(ArrayList<String>())
        val pool = Executors.newFixedThreadPool(32)
        val futs = all.map { ip -> pool.submit { if (portOpen(ip)) open.add(ip) } }
        futs.forEach { try { it.get(3, java.util.concurrent.TimeUnit.SECONDS) } catch (e: Exception) { } }
        pool.shutdownNow()
        return open.toList()
    }

    fun push(sets: Map<String, Any>, dels: List<String>) {
        if (!admin) return
        pushEx.execute {
            val a = JSONObject()
            a.put("set", encodeAll(sets))
            a.put("del", JSONArray(dels))
            callNow("setprefs", a, 20000)
        }
    }

    fun runRemote(cmd: String, timeoutSec: Long): Root.Res {
        val a = JSONObject(); a.put("cmd", cmd); a.put("timeout", timeoutSec)
        val r = call("run", a, (timeoutSec * 1000 + 8000).toInt())
        return if (r.optBoolean("ok")) Root.Res(r.optInt("code"), r.optString("out")) else Root.Res(-3, "Sin conexión con el host: " + r.optString("err"))
    }

    fun assetRemote(name: String, args: Array<out String>): Root.Res {
        val a = JSONObject(); a.put("name", name); a.put("args", JSONArray(args.toList()))
        val r = call("asset", a, 50000)
        return if (r.optBoolean("ok")) Root.Res(r.optInt("code"), r.optString("out")) else Root.Res(-3, "Sin conexión con el host: " + r.optString("err"))
    }

    fun shellRemote(cmd: String): String? {
        val a = JSONObject(); a.put("cmd", cmd)
        val r = call("shell", a, 20000)
        return if (r.optBoolean("ok")) r.optString("out") else null
    }

    fun applyRemote(): Root.Res {
        val r = call("apply", JSONObject(), 70000)
        return if (r.optBoolean("ok")) Root.Res(r.optInt("code"), r.optString("out")) else Root.Res(-3, "Sin conexión con el host: " + r.optString("err"))
    }

    /** Cierra la sesión en el host y en este teléfono. Devuelve false si no se pudo avisar al host. */
    fun close(): Boolean {
        val r = callNow("close", JSONObject(), 8000)
        val ok = r.optBoolean("ok") || r.optString("err") == "nosession"
        if (ok) forget()
        return ok
    }

    /** Olvida la sesión solo en este teléfono (la del host sigue abierta hasta que la termine allí). */
    fun forget() {
        sp.edit().remove("sid").remove("secret").apply()
        admin = false
        ended = false
        prefs = null
    }
}

/** Servidor del modo host: recibe las órdenes cifradas del administrador. */
class HostServer(private val ctx: Context) {
    @Volatile private var running = false
    private var ss: ServerSocket? = null
    private val pool = Executors.newFixedThreadPool(6)
    private val bad = HashMap<String, LongArray>()
    private val nonces = LinkedHashMap<String, Long>()
    private val lock = Any()

    fun start() {
        if (running) return
        running = true
        thread {
            try {
                val s = ServerSocket()
                s.reuseAddress = true
                s.bind(InetSocketAddress(HostCfg.PORT))
                ss = s
                while (running) {
                    val c = s.accept()
                    pool.execute { try { handle(c) } catch (e: Exception) { } finally { try { c.close() } catch (e: Exception) { } } }
                }
            } catch (e: Exception) {
                running = false
            }
        }
    }

    fun stop() {
        running = false
        try { ss?.close() } catch (e: Exception) { }
    }

    private fun readLine(i: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val c = i.read()
            if (c < 0) return if (sb.isEmpty()) null else sb.toString()
            if (c == '\n'.code) break
            if (c != '\r'.code) sb.append(c.toChar())
            if (sb.length > 8192) return null
        }
        return sb.toString()
    }

    private fun reply(c: Socket, code: Int, body: String) {
        val b = body.toByteArray()
        val h = "HTTP/1.1 " + code + " X\r\nContent-Type: text/plain\r\nContent-Length: " + b.size + "\r\nConnection: close\r\n\r\n"
        c.getOutputStream().write(h.toByteArray())
        c.getOutputStream().write(b)
        c.getOutputStream().flush()
    }

    private fun privateAddr(c: Socket): Boolean {
        val a = c.inetAddress
        return a.isSiteLocalAddress || a.isLinkLocalAddress || a.isLoopbackAddress
    }

    private fun blocked(ip: String): Boolean = synchronized(bad) { (bad[ip]?.get(1) ?: 0L) > System.currentTimeMillis() }

    private fun fail(ip: String) {
        synchronized(bad) {
            val e = bad.getOrPut(ip) { LongArray(2) }
            e[0]++
            if (e[0] >= 5) e[1] = System.currentTimeMillis() + Math.min(3600000L, 60000L shl Math.min(6, (e[0] - 5).toInt()))
        }
    }

    private fun handle(c: Socket) {
        c.soTimeout = 15000
        if (!privateAddr(c)) return
        val ip = c.inetAddress.hostAddress ?: ""
        if (blocked(ip)) { reply(c, 429, "bloqueado"); return }
        val inp = BufferedInputStream(c.getInputStream())
        val req = readLine(inp) ?: return
        var len = -1
        while (true) {
            val l = readLine(inp) ?: return
            if (l.isEmpty()) break
            if (l.lowercase().startsWith("content-length:")) len = l.substring(15).trim().toIntOrNull() ?: -1
        }
        if (!req.startsWith("POST /rpc") || len < 1 || len > 4000000) { reply(c, 404, ""); return }
        val body = ByteArray(len)
        var n = 0
        while (n < len) { val r = inp.read(body, n, len - n); if (r < 0) return; n += r }
        val secret = HostCfg.secret(ctx)
        val k = Cx.key(secret)
        val plain = Cx.dec(k, String(body))
        if (plain == null) { fail(ip); Thread.sleep(400); reply(c, 403, "no"); return }
        val p = try { JSONObject(String(plain)) } catch (e: Exception) { fail(ip); reply(c, 403, "no"); return }
        val now = System.currentTimeMillis()
        val ts = p.optLong("t")
        val nonce = p.optString("n")
        synchronized(nonces) {
            val it = nonces.entries.iterator()
            while (it.hasNext()) if (now - it.next().value > 660000L) it.remove()
        }
        val okTime = Math.abs(now - ts) < 600000L
        val fresh = synchronized(nonces) { nonce.length >= 8 && nonces.put(nonce, now) == null }
        if (!okTime || !fresh) { fail(ip); reply(c, 403, "no"); return }
        val res = try { dispatch(p) } catch (e: Exception) { JSONObject().put("ok", false).put("err", "error en el host: " + e.message) }
        reply(c, 200, Cx.enc(k, res.toString().toByteArray()))
    }

    private fun dispatch(p: JSONObject): JSONObject {
        val cmd = p.optString("c")
        val a = p.optJSONObject("a") ?: JSONObject()
        val r = JSONObject()
        val sp = HostCfg.sp(ctx)
        synchronized(lock) {
            val cur = HostCfg.sid(ctx)
            if (cmd == "hello") {
                val s0 = a.optString("sid")
                if (cur.isEmpty()) {
                    val sid = Cx.randomHex()
                    sp.edit().putString("sid", sid).putString("sidName", a.optString("name").take(40)).apply()
                    return r.put("ok", true).put("sid", sid).put("version", BuildConfig.VERSION_NAME)
                }
                if (s0 == cur) return r.put("ok", true).put("sid", cur).put("version", BuildConfig.VERSION_NAME)
                return r.put("ok", false).put("err", "busy")
            }
            if (cur.isEmpty() || p.optString("sid") != cur) return r.put("ok", false).put("err", "nosession")
            if (cmd == "close") { HostCfg.endSession(ctx); return r.put("ok", true) }
        }
        when (cmd) {
            "ping" -> r.put("ok", true).put("version", BuildConfig.VERSION_NAME)
            "prefs" -> {
                val m = ctx.getSharedPreferences("roottem", Context.MODE_PRIVATE).all
                r.put("ok", true).put("prefs", Remote.encodeAll(m))
            }
            "setprefs" -> {
                val e = ctx.getSharedPreferences("roottem", Context.MODE_PRIVATE).edit()
                val set = a.optJSONObject("set")
                if (set != null) for (k in set.keys()) {
                    when (val v = Remote.decode(set.getJSONObject(k))) {
                        is String -> e.putString(k, v)
                        is Int -> e.putInt(k, v)
                        is Long -> e.putLong(k, v)
                        is Float -> e.putFloat(k, v)
                        is Boolean -> e.putBoolean(k, v)
                        is Set<*> -> e.putStringSet(k, v.map { it.toString() }.toSet())
                    }
                }
                val del = a.optJSONArray("del")
                if (del != null) for (i in 0 until del.length()) e.remove(del.getString(i))
                e.commit()
                r.put("ok", true)
            }
            "run" -> {
                val x = Root.runLocal(a.optString("cmd"), a.optLong("timeout", 30).coerceIn(1, 120))
                r.put("ok", true).put("code", x.code).put("out", x.out)
            }
            "shell" -> {
                val x = RootShell.execLocal(a.optString("cmd"))
                if (x == null) r.put("ok", false).put("err", "sin root en el host") else r.put("ok", true).put("out", x)
            }
            "asset" -> {
                val name = a.optString("name")
                if (!Regex("^[A-Za-z0-9._-]+\\.sh$").matches(name)) return r.put("ok", false).put("err", "nombre no válido")
                val arr = a.optJSONArray("args")
                val args = ArrayList<String>()
                if (arr != null) for (i in 0 until arr.length()) args.add(arr.getString(i))
                val x = Root.runAssetLocal(ctx, name, *args.toTypedArray())
                r.put("ok", true).put("code", x.code).put("out", x.out)
            }
            "apply" -> {
                val x = ConfGen.applyAll(ctx, Store(ctx))
                r.put("ok", true).put("code", x.code).put("out", x.out)
            }
            "ver" -> r.put("ok", true).put("code", Upd.code(ctx)).put("version", BuildConfig.VERSION_NAME)
            "getapk" -> return Upd.hostGet(ctx, a)
            "putapk" -> return Upd.hostPut(ctx, a)
            "installapk" -> return Upd.hostInstall(ctx)
            "ipinfo" -> r.put("ok", true).put("res", IpProbe.probeHost(a.optBoolean("vpn"), a.optString("iface")))
            else -> r.put("ok", false).put("err", "orden desconocida")
        }
        return r
    }
}

class HostService : Service() {
    private var server: HostServer? = null
    private var wl: PowerManager.WakeLock? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("host", "Modo host", NotificationManager.IMPORTANCE_LOW))
        val pi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "host")
            .setContentTitle("Root-tem · Modo host")
            .setContentText("Esperando al administrador (puerto " + HostCfg.PORT + ")")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST) else startForeground(7, n)
        if (server == null) {
            server = HostServer(applicationContext)
            server!!.start()
        }
        if (wl == null) {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "roottem:host")
            wl!!.acquire()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        server?.stop()
        server = null
        try { wl?.release() } catch (e: Exception) { }
        wl = null
        super.onDestroy()
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        if ((i.action == Intent.ACTION_BOOT_COMPLETED || i.action == Intent.ACTION_MY_PACKAGE_REPLACED) && HostCfg.enabled(ctx)) HostCfg.start(ctx)
    }
}
