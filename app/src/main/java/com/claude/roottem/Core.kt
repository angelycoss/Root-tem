package com.claude.roottem

import android.content.Context
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Ajustes por aparato. rateKb 0 = límite global; quotaMb 0 = sin cuota. */
class Dev(var name: String, var rateKb: Int, var quotaMb: Int) {
    var enabled = true
    var schedMode = 0          // 0 = horario global, 1 = propio, 2 = sin horario
    var schedStart = 480       // minutos desde medianoche
    var schedEnd = 1320
    var schedDays = 127        // bit 0 = lunes ... bit 6 = domingo
    var expiry = 0L            // epoch en segundos; 0 = sin vigencia
    var domains = ""           // dominios bloqueados solo para este aparato, separados por coma
    var vpnMode = 1            // 1 = VPN con lista de exclusión, 0 = todo por la VPN, 2 = sin VPN (sale directo)
    var icon = 0               // 0 móvil, 1 tablet, 2 TV, 3 PC, 4 otro
}

/**
 * Red WiFi guardada para la conexión persistente. sec: 0 abierta, 1 WPA/WPA2, 2 WPA3.
 * tier: 1 Principal, 2 Secundaria, 3 Respaldo. decisive: solo una puede serlo; si está
 * a la vista, el A12 vuelve siempre a ella, aunque haya otra de prioridad igual o mayor.
 */
class WNet(var ssid: String, var pass: String, var sec: Int) {
    var tier = 1
    var decisive = false
}

/** Perfil de dominios (una red social, un juego...). Velocidad 0 = sin límite / usa la del perfil. */
class Prof(var name: String, var enabled: Boolean, var rateKb: Int) {
    var open: Boolean = false
    val doms = LinkedHashMap<String, Int>()
}

object Presets {
    val neoMonsters = listOf(
        "prd.neomonstersserver.com", "neomonstersserver.com", "api.onesignal.com",
        "ldtkkf-launches.appsflyersdk.com", "ldtkkf-inapps.appsflyersdk.com", "firebaselogging.googleapis.com"
    )

    val roblox = listOf(
        "roblox.com", "www.roblox.com", "rbxcdn.com", "ecsv2.roblox.com", "locale.roblox.com", "apis.roblox.com",
        "realtime-signalr.roblox.com", "ephemeralcounters.api.roblox.com", "users.roblox.com", "friends.roblox.com",
        "thumbnails.roblox.com", "assetdelivery.roblox.com", "tr.rbxcdn.com", "games.roblox.com", "voice.roblox.com",
        "followings.roblox.com", "economy.roblox.com", "gamejoin.roblox.com", "notifications.roblox.com",
        "gameinternationalization.roblox.com", "metrics.roblox.com", "tracing.roblox.com", "fts.rbxcdn.com",
        "avatar.roblox.com", "groups.roblox.com", "contentdelivery.roblox.com", "clientsettingscdn.roblox.com",
        "sc7.rbxcdn.com", "auth.roblox.com", "catalog.roblox.com", "presence.roblox.com", "128.116.0.0/17"
    )
    val social = linkedMapOf(
        "TikTok" to listOf("tiktok.com", "tiktokv.com", "tiktokcdn.com", "tiktokcdn-us.com", "muscdn.com", "musical.ly", "byteoversea.com", "ibytedtos.com"),
        "Facebook" to listOf("facebook.com", "fbcdn.net", "fb.com", "facebook.net", "fbsbx.com", "messenger.com"),
        "Instagram" to listOf("instagram.com", "cdninstagram.com"),
        "YouTube" to listOf("youtube.com", "googlevideo.com", "ytimg.com", "youtu.be", "youtube-nocookie.com", "ggpht.com"),
        "WhatsApp" to listOf("whatsapp.com", "whatsapp.net"),
        "X (Twitter)" to listOf("twitter.com", "x.com", "twimg.com"),
        "Snapchat" to listOf("snapchat.com", "sc-cdn.net", "snapkit.com"),
        "Netflix" to listOf("netflix.com", "nflxvideo.net", "nflximg.net", "nflxso.net", "nflxext.com"),
        "Twitch" to listOf("twitch.tv", "ttvnw.net", "jtvnw.net"),
        "Telegram" to listOf("telegram.org", "t.me", "telegram.me"),
        "Discord" to listOf("discord.com", "discordapp.com", "discord.gg", "discordapp.net")
    )
}

class Store(ctx: Context, prefs: android.content.SharedPreferences? = null) {
    private val p = prefs ?: ctx.getSharedPreferences("roottem", Context.MODE_PRIVATE)

    private fun s(k: String, d: String) = p.getString(k, d) ?: d
    private fun put(k: String, v: String) = p.edit().putString(k, v).apply()
    private fun b(k: String, d: Boolean) = p.getBoolean(k, d)
    private fun putB(k: String, v: Boolean) = p.edit().putBoolean(k, v).apply()

    var iface: String
        get() = s("iface", "swlan0")
        set(v) = put("iface", v)
    var rateKb: Int
        get() = p.getInt("rateKb", 300)
        set(v) = p.edit().putInt("rateKb", v).apply()
    var useRate: Boolean
        get() = b("useRate", true)
        set(v) = putB("useRate", v)
    var dirty: Boolean
        get() = b("dirty", false)
        set(v) = putB("dirty", v)

    // Horario global
    var schedOn: Boolean
        get() = b("schedOn", false)
        set(v) = putB("schedOn", v)
    var schedStart: Int
        get() = p.getInt("schedStart", 480)
        set(v) = p.edit().putInt("schedStart", v).apply()
    var schedEnd: Int
        get() = p.getInt("schedEnd", 1320)
        set(v) = p.edit().putInt("schedEnd", v).apply()
    var schedDays: Int
        get() = p.getInt("schedDays", 127)
        set(v) = p.edit().putInt("schedDays", v).apply()

    fun allowDomains(): LinkedHashSet<String> {
        val r = LinkedHashSet<String>()
        for (l in s("allowDomains", "").split("\n")) if (l.isNotBlank()) r.add(l.trim())
        return r
    }

    fun saveAllowDomains(d: Collection<String>) = put("allowDomains", d.joinToString("\n"))

    var allowRate: Int
        get() = p.getInt("allowRate", 0)
        set(v) = p.edit().putInt("allowRate", v).apply()

    fun allowRates(): LinkedHashMap<String, Int> {
        val m = LinkedHashMap<String, Int>()
        for (l in s("allowRates", "").split("\n")) {
            val x = l.trim().split(" ")
            if (x.size == 2) x[1].toIntOrNull()?.let { if (it > 0) m[x[0]] = it }
        }
        return m
    }

    fun setAllowRate(d: String, kb: Int) {
        val m = allowRates()
        if (kb <= 0) m.remove(d) else m[d] = kb
        put("allowRates", m.entries.joinToString("\n") { it.key + " " + it.value })
    }

    var trafficLog: Boolean
        get() = b("trafficLog", false)
        set(v) = putB("trafficLog", v)
    var trafUp: String
        get() = s("trafUp", "1.1.1.1")
        set(v) = put("trafUp", v)
    var meterOn: Boolean
        get() = b("meterOn", true)
        set(v) = putB("meterOn", v)
    var meterSrc: Int
        get() = p.getInt("meterSrc", 0)
        set(v) = p.edit().putInt("meterSrc", v).apply()
    var strict: Boolean
        get() = b("strict", false)
        set(v) = putB("strict", v)
    var kickMin: Int
        get() = p.getInt("kickMin", 5)
        set(v) = p.edit().putInt("kickMin", v).apply()
    var maxClients: Int
        get() = p.getInt("maxClients", 10)
        set(v) = p.edit().putInt("maxClients", v).apply()

    fun bypassList(): LinkedHashSet<String> {
        val r = LinkedHashSet<String>()
        for (l in s("bypass", "").split("\n")) if (l.isNotBlank()) r.add(l.trim())
        return r
    }

    /** Dominios con velocidad reducida: "dominio|KB/s" por línea. */
    fun slowList(): LinkedHashMap<String, Int> {
        val r = LinkedHashMap<String, Int>()
        for (l in s("slow", "").split("\n")) {
            val a = l.split("|")
            if (a.size == 2) r[a[0].trim()] = a[1].trim().toIntOrNull() ?: continue
        }
        return r
    }

    fun saveSlow(m: Map<String, Int>) = put("slow", m.entries.joinToString("\n") { it.key + "|" + it.value })

    /** Historial de aparatos vistos en la red (sin fechas): "mac|nombre" por línea. */
    fun hist(): LinkedHashMap<String, String> {
        val r = LinkedHashMap<String, String>()
        for (l in s("hist", "").split("\n")) {
            val i = l.indexOf('|')
            if (i > 0) r[l.substring(0, i)] = l.substring(i + 1)
        }
        return r
    }

    fun saveHist(m: Map<String, String>) = put("hist", m.entries.joinToString("\n") { it.key + "|" + it.value.replace("\n", " ").replace("|", "/") })

    var consDays: Int
        get() = p.getInt("consDays", 7)
        set(v) = p.edit().putInt("consDays", v).apply()

    var neoInit: Boolean
        get() = b("neoInit", false)
        set(v) = putB("neoInit", v)

    var blockQuic: Boolean
        get() = b("blockQuic", false)
        set(v) = putB("blockQuic", v)

    var sniBlock: Boolean
        get() = b("sniBlock", true)
        set(v) = putB("sniBlock", v)

    var portalOn: Boolean
        get() = b("portalOn", true)
        set(v) = putB("portalOn", v)

    // ---------- velocidad inteligente ----------
    var smartSpeed: Boolean
        get() = b("smartOn", false)
        set(v) = putB("smartOn", v)
    var smartPoolKb: Int
        get() = p.getInt("smartPool", 2500)
        set(v) = p.edit().putInt("smartPool", v.coerceIn(50, 100000)).apply()
    // snapshot "mac=rate" tomado al activar la velocidad inteligente, para restaurar al apagarla
    fun smartBaseline(): HashMap<String, Int> {
        val m = HashMap<String, Int>()
        for (line in s("smartBaseline", "").split("\n")) {
            if (line.isBlank()) continue
            val a = line.split("=")
            val mac = Mac.norm(a.getOrElse(0) { "" }) ?: continue
            m[mac] = a.getOrElse(1) { "0" }.toIntOrNull() ?: 0
        }
        return m
    }
    fun saveSmartBaseline(m: Map<String, Int>) { put("smartBaseline", m.entries.joinToString("\n") { it.key + "=" + it.value }) }
    // MAC cuya velocidad el usuario cambió a mano MIENTRAS la velocidad inteligente estaba activa: manda sobre el cálculo automático
    fun smartOverrides(): LinkedHashSet<String> {
        val st = LinkedHashSet<String>()
        for (line in s("smartOverrides", "").split("\n")) { val m = Mac.norm(line); if (m != null) st.add(m) }
        return st
    }
    fun saveSmartOverrides(st: Set<String>) { put("smartOverrides", st.joinToString("\n")) }

    /** Activa la velocidad inteligente: guarda la velocidad actual de cada aparato como punto de partida. */
    fun smartOn() {
        val m = devices()
        saveSmartBaseline(m.mapValues { it.value.rateKb })
        saveSmartOverrides(emptySet())
        smartSpeed = true
    }
    /** La apaga: restaura en cada aparato la velocidad que tenía antes de activarla (se pierden los ajustes manuales hechos mientras estaba activa). */
    fun smartOff() {
        val base = smartBaseline()
        val m = devices()
        for ((mac, r) in base) m[mac]?.rateKb = r
        saveDevices(m)
        smartSpeed = false
        saveSmartOverrides(emptySet())
        put("smartBaseline", "")
    }

    // ---------- Conexión persistente ----------

    var persistentWifi: Boolean
        get() = b("pwifiOn", false)
        set(v) = putB("pwifiOn", v)

    fun wifiNets(): ArrayList<WNet> {
        val r = ArrayList<WNet>()
        for (line in s("wifinets", "").split("\n")) {
            if (line.isBlank()) continue
            val a = line.split("|")
            if (a.size < 2) continue
            val w = WNet(a[0], a.getOrElse(1) { "" }, a.getOrElse(2) { "1" }.toIntOrNull() ?: 1)
            w.tier = a.getOrElse(3) { "1" }.toIntOrNull() ?: 1
            w.decisive = a.getOrElse(4) { "0" } == "1"
            r.add(w)
        }
        return r
    }

    fun saveWifiNets(l: List<WNet>) {
        // Solo puede haber una red "decisiva"; si marcan varias, se queda la última.
        var dec = -1
        for (i in l.indices) if (l[i].decisive) dec = i
        for (i in l.indices) l[i].decisive = (i == dec)
        put("wifinets", l.take(50).joinToString("\n") {
            it.ssid.replace("|", "/").replace("\n", " ") + "|" + it.pass.replace("|", "/") + "|" + it.sec + "|" + it.tier + "|" + (if (it.decisive) 1 else 0)
        })
    }

    var mobileFallback: Boolean
        get() = b("mobFallback", false)
        set(v) = putB("mobFallback", v)

    // "auto", "2g", "3g", "4g"
    var mobileFallbackMode: String
        get() = s("mobMode", "auto")
        set(v) = put("mobMode", v)

    // 0 = apagado, 1 = manual (botón en la app), 2 = automático (solo con datos y sin wifi)
    var signalCycleMode: Int
        get() = p.getInt("sigMode", 0)
        set(v) = p.edit().putInt("sigMode", v).apply()

    var signalCycleSec: Int
        get() = p.getInt("sigSec", 3)
        set(v) = p.edit().putInt("sigSec", v.coerceIn(1, 300)).apply()

    // Interruptor en vivo del modo manual (lo cambia el botón "Activar/Detener" de la app)
    var signalCycleManualOn: Boolean
        get() = b("sigManualOn", false)
        set(v) = putB("sigManualOn", v)

    // Límite de bajada de los datos móviles del propio A12, en KB/s (0 = sin límite)
    var mobileDownKb: Int
        get() = p.getInt("mobDownKb", 0)
        set(v) = p.edit().putInt("mobDownKb", v.coerceIn(0, 100000)).apply()

    // "Uso de datos": candado que solo permite ciertos dominios por datos móviles
    var dataLockdown: Boolean
        get() = b("lockdownOn", false)
        set(v) = putB("lockdownOn", v)

    var lockdownRateKb: Int
        get() = p.getInt("lockdownRateKb", 300)
        set(v) = p.edit().putInt("lockdownRateKb", v.coerceIn(0, 100000)).apply()

    fun lockdownDomains(): LinkedHashSet<String> {
        val r = LinkedHashSet<String>()
        for (l in s("lockdownDomains", "").split("\n")) if (l.isNotBlank()) r.add(l.trim())
        return r
    }

    fun saveLockdownDomains(d: Collection<String>) = put("lockdownDomains", d.joinToString("\n"))

    var profInit: Boolean
        get() = b("profInit", false)
        set(v) = putB("profInit", v)

    fun profiles(): ArrayList<Prof> {
        val r = ArrayList<Prof>()
        try {
            val arr = org.json.JSONArray(s("profiles", "[]"))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val p = Prof(o.optString("n"), o.optBoolean("e", true), o.optInt("r", 0))
                p.open = o.optBoolean("o", false)
                val ds = o.optJSONArray("d")
                if (ds != null) for (j in 0 until ds.length()) {
                    val x = ds.getJSONObject(j)
                    p.doms[x.optString("h")] = x.optInt("r", 0)
                }
                r.add(p)
            }
        } catch (e: Exception) {
        }
        return r
    }

    fun saveProfiles(l: List<Prof>) {
        val arr = org.json.JSONArray()
        for (p in l) {
            val o = org.json.JSONObject()
            o.put("n", p.name); o.put("e", p.enabled); o.put("r", p.rateKb); o.put("o", p.open)
            val ds = org.json.JSONArray()
            for ((h, r) in p.doms) { val x = org.json.JSONObject(); x.put("h", h); x.put("r", r); ds.put(x) }
            o.put("d", ds)
            arr.put(o)
        }
        put("profiles", arr.toString())
    }

    fun saveBypass(d: Collection<String>) = put("bypass", d.joinToString("\n"))

    // Dominios
    var dnsBlock: Boolean
        get() = b("dnsBlock", true)
        set(v) = putB("dnsBlock", v)
    var blockDot: Boolean
        get() = b("blockDot", false)
        set(v) = putB("blockDot", v)
    var redirDns: Boolean
        get() = b("redirDns", false)
        set(v) = putB("redirDns", v)
    var redirPort: Int
        get() = p.getInt("redirPort", 5353)
        set(v) = p.edit().putInt("redirPort", v).apply()
    var aghAuto: Boolean
        get() = b("aghAuto", false)
        set(v) = putB("aghAuto", v)
    var aghDir: String
        get() = s("aghDir", "/data/data/com.termux/files/home/AdGuardHome")
        set(v) = put("aghDir", v)

    // VPN
    var vpnOn: Boolean
        get() = b("vpnOn", false)
        set(v) = putB("vpnOn", v)
    var vpnIface: String
        get() = s("vpnIface", "tun0")
        set(v) = put("vpnIface", v)
    var vpnKill: Boolean
        get() = b("vpnKill", true)
        set(v) = putB("vpnKill", v)

    fun domains(): LinkedHashSet<String> {
        val r = LinkedHashSet<String>()
        for (l in s("domains", "").split("\n")) if (l.isNotBlank()) r.add(l.trim())
        return r
    }

    fun saveDomains(d: Collection<String>) = put("domains", d.joinToString("\n"))

    fun devices(): LinkedHashMap<String, Dev> {
        val m = LinkedHashMap<String, Dev>()
        var dupes = false
        for (line in s("macs", "").split("\n")) {
            if (line.isBlank()) continue
            val a = line.split("|")
            val raw = a.getOrElse(0) { "" }
            // Normaliza la MAC (minúsculas, guiones -> dos puntos) para que una
            // línea antigua guardada con otro formato no cree un aparato duplicado.
            val mac = Mac.norm(raw) ?: raw.trim().lowercase().replace('-', ':')
            if (mac.isEmpty()) continue
            val d = Dev(
                a.getOrElse(1) { "" },
                a.getOrElse(2) { "0" }.toIntOrNull() ?: 0,
                a.getOrElse(3) { "0" }.toIntOrNull() ?: 0
            )
            d.enabled = a.getOrElse(4) { "1" } != "0"
            d.schedMode = a.getOrElse(5) { "0" }.toIntOrNull() ?: 0
            d.schedStart = a.getOrElse(6) { "480" }.toIntOrNull() ?: 480
            d.schedEnd = a.getOrElse(7) { "1320" }.toIntOrNull() ?: 1320
            d.schedDays = a.getOrElse(8) { "127" }.toIntOrNull() ?: 127
            d.expiry = a.getOrElse(9) { "0" }.toLongOrNull() ?: 0L
            d.domains = a.getOrElse(10) { "" }
            d.vpnMode = a.getOrElse(11) { "1" }.toIntOrNull() ?: 1
            d.icon = a.getOrElse(12) { "0" }.toIntOrNull() ?: 0
            val prev = m[mac]
            if (prev != null) {
                dupes = true
                // Ya había una línea con esta misma MAC (normalizada): se
                // combinan en una sola, sin perder un nombre que tuviera la
                // anterior y la nueva dejara en blanco.
                if (d.name.isEmpty() && prev.name.isNotEmpty()) d.name = prev.name
            }
            m[mac] = d
        }
        if (dupes) saveDevices(m) // limpia de una vez las líneas repetidas en el archivo
        return m
    }

    fun saveDevices(m: Map<String, Dev>) {
        val t = m.entries.joinToString("\n") {
            it.key + "|" + it.value.name.replace("\n", " ").replace("|", "/") + "|" + it.value.rateKb + "|" + it.value.quotaMb +
                "|" + (if (it.value.enabled) 1 else 0) + "|" + it.value.schedMode + "|" + it.value.schedStart +
                "|" + it.value.schedEnd + "|" + it.value.schedDays + "|" + it.value.expiry + "|" + it.value.domains + "|" + it.value.vpnMode + "|" + it.value.icon
        }
        put("macs", t)
    }
}

object Mac {
    private val re = Regex("^([0-9a-f]{2}:){5}[0-9a-f]{2}$")

    fun norm(s: String): String? {
        val t = s.trim().lowercase().replace('-', ':')
        return if (re.matches(t)) t else null
    }

    fun isRandom(mac: String): Boolean = (mac.substring(0, 2).toInt(16) and 0x02) != 0
}

object Fmt {
    /** "Galaxy-A15-de-Angel" -> "Galaxy A15 de Angel" */
    fun pretty(n: String): String = if (n.contains(" ")) n else n.replace('-', ' ').replace('_', ' ')

    /** Convierte "500", "500mb", "2g", "1.5gb" a MB. */
    fun parseMb(raw: String): Int? {
        val t = raw.trim().lowercase().replace(" ", "")
        if (t.isEmpty()) return 0
        val mult = if (t.endsWith("gb") || t.endsWith("g")) 1024.0 else 1.0
        val num = t.removeSuffix("gb").removeSuffix("mb").removeSuffix("g").removeSuffix("m")
        val v = num.toDoubleOrNull() ?: return null
        if (v < 0) return null
        val mb = Math.round(v * mult)
        return if (mb > 10000000L) null else mb.toInt()
    }

    fun hm(min: Int): String = String.format("%02d:%02d", min / 60, min % 60)

    fun days(mask: Int): String {
        if (mask == 127) return "todos los días"
        val n = listOf("lun", "mar", "mié", "jue", "vie", "sáb", "dom")
        return n.filterIndexed { i, _ -> (mask shr i) and 1 == 1 }.joinToString(" ")
    }

    fun bytes(b: Long): String = when {
        b >= 1073741824L -> String.format("%.2f GB", b / 1073741824.0)
        b >= 1048576L -> String.format("%.1f MB", b / 1048576.0)
        b >= 1024L -> (b / 1024).toString() + " KB"
        else -> b.toString() + " B"
    }

    fun rate(kb: Int): String = kb.toString() + " KB/s (" + String.format("%.2f", kb / 1000.0) + " MB/s)"

    fun quota(mb: Int): String = if (mb >= 1024) String.format("%.2f GB", mb / 1024.0) else mb.toString() + " MB"
}

object Root {
    class Res(val code: Int, val out: String)

    fun run(cmd: String, timeoutSec: Long = 30): Res =
        if (Remote.admin) Remote.runRemote(cmd, timeoutSec) else runLocal(cmd, timeoutSec)

    fun runLocal(cmd: String, timeoutSec: Long = 30): Res {
        return try {
            val pr = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
            val sb = StringBuilder()
            val reader = thread {
                try {
                    pr.inputStream.bufferedReader().forEachLine { sb.append(it).append('\n') }
                } catch (e: Exception) {
                }
            }
            val done = pr.waitFor(timeoutSec, TimeUnit.SECONDS)
            if (!done) {
                pr.destroyForcibly()
                return Res(-2, sb.toString() + "\n(tiempo agotado)")
            }
            reader.join(2000)
            Res(pr.exitValue(), sb.toString())
        } catch (e: Exception) {
            Res(-1, "No se pudo ejecutar su: " + e.message)
        }
    }

    fun asset(ctx: Context, name: String): String {
        val f = File(ctx.cacheDir, name)
        ctx.assets.open(name).use { i -> f.outputStream().use { o -> i.copyTo(o) } }
        return f.absolutePath
    }

    fun runAsset(ctx: Context, name: String, vararg args: String): Res =
        if (Remote.admin) Remote.assetRemote(name, args) else runAssetLocal(ctx, name, *args)

    fun runAssetLocal(ctx: Context, name: String, vararg args: String): Res {
        val path = asset(ctx, name)
        val a = args.joinToString("") { " '" + it.replace("'", "") + "'" }
        return runLocal("sh '" + path + "'" + a, 30)
    }
}

/** Escribe los archivos de configuración que lee el servicio del teléfono. */
object ConfGen {
    fun applyAll(ctx: Context, st: Store): Root.Res {
        if (Remote.admin) return Remote.applyRemote()
        val dir = ctx.cacheDir
        File(dir, "settings.conf").writeText(
            "IF='" + st.iface + "'\n" +
                "USE_RATE=" + (if (st.useRate) 1 else 0) + "\n" +
                "RATE=" + st.rateKb + "\n" +
                "VPN_ON=" + (if (st.vpnOn) 1 else 0) + "\n" +
                "VIF='" + st.vpnIface + "'\n" +
                "VPN_KILL=" + (if (st.vpnKill) 1 else 0) + "\n" +
                "VPN_TABLE=200\n" +
                "DNS_BLOCK=" + (if (st.dnsBlock) 1 else 0) + "\n" +
                "BLOCK_DOT=" + (if (st.blockDot) 1 else 0) + "\n" +
                "REDIR_DNS=" + (if (st.redirDns) 1 else 0) + "\n" +
                "REDIR_PORT=" + st.redirPort + "\n" +
                "TRAFFIC_LOG=" + (if (st.trafficLog) 1 else 0) + "\n" +
                "TRAF_PORT=5354\n" +
                "TRAF_UP='" + st.trafUp + "'\n" +
                "ALLOW_RATE=" + st.allowRate + "\n" +
                "PORTAL=" + (if (st.portalOn) 1 else 0) + "\n" +
                "BLOCK_QUIC=" + (if (st.blockQuic) 1 else 0) + "\n" +
                "SNI_BLOCK=" + (if (st.sniBlock) 1 else 0) + "\n" +
                "STRICT=" + (if (st.strict) 1 else 0) + "\n" +
                "SCHED_ON=" + (if (st.schedOn) 1 else 0) + "\n" +
                "SCHED_START=" + st.schedStart + "\n" +
                "SCHED_END=" + st.schedEnd + "\n" +
                "SCHED_DAYS=" + st.schedDays + "\n" +
                "AGH_AUTO=" + (if (st.aghAuto) 1 else 0) + "\n" +
                "AGH_DIR='" + st.aghDir + "'\n" +
                "PWIFI_ON=" + (if (st.persistentWifi) 1 else 0) + "\n" +
                "MOB_FALLBACK=" + (if (st.mobileFallback) 1 else 0) + "\n" +
                "MOB_MODE='" + st.mobileFallbackMode + "'\n" +
                "SIG_MODE=" + st.signalCycleMode + "\n" +
                "SIG_SEC=" + st.signalCycleSec + "\n" +
                "MOB_DOWN_KB=" + st.mobileDownKb + "\n" +
                "LOCKDOWN_ON=" + (if (st.dataLockdown) 1 else 0) + "\n" +
                "LOCKDOWN_RATE=" + st.lockdownRateKb + "\n" +
                "SMART_ON=" + (if (st.smartSpeed) 1 else 0) + "\n" +
                "SMART_POOL_KB=" + st.smartPoolKb + "\n"
        )
        File(dir, "smartover.conf").writeText(st.smartOverrides().joinToString("") { it + "\n" })
        File(dir, "sigcycle.conf").writeText(if (st.signalCycleManualOn) "1" else "0")
        File(dir, "wifinets.conf").writeText(
            st.wifiNets().joinToString("") {
                it.ssid.replace("\n", " ") + "\t" + it.pass + "\t" + it.sec + "\t" + it.tier + "\t" + (if (it.decisive) 1 else 0) + "\n"
            }
        )
        File(dir, "lockdown.conf").writeText(st.lockdownDomains().joinToString("") { it + "\n" })
        File(dir, "devices.conf").writeText(
            st.devices().entries.joinToString("") {
                val v = it.value
                it.key + " " + v.rateKb + " " + v.quotaMb + " " + (if (v.enabled) 1 else 0) + " " + v.schedMode + " " +
                    v.schedStart + " " + v.schedEnd + " " + v.schedDays + " " + v.expiry + " " + v.vpnMode + "\n"
            }
        )
        File(dir, "devdom.conf").writeText(
            st.devices().entries.joinToString("") { e ->
                e.value.domains.split(",").filter { it.isNotBlank() }.joinToString("") { d -> e.key + " " + d.trim() + "\n" }
            }
        )
        File(dir, "bypass.conf").writeText(st.bypassList().joinToString("") { it + "\n" })
        val slowSb = StringBuilder()
        val slowSeen = LinkedHashSet<String>()
        fun slowAdd(d: String, r: Int, g: String) { if (slowSeen.add(d)) slowSb.append(d).append(' ').append(r).append(' ').append(g).append('\n') }
        val profs = st.profiles()
        val offDomains = ArrayList<String>()
        for ((k, pf) in profs.withIndex()) if (!pf.enabled) for (d in pf.doms.keys) { slowAdd(d, 0, "b" + k); if (!d.contains('/') && !d.matches(Regex("^[0-9.]+$"))) offDomains.add(d) }
        for ((k, pf) in profs.withIndex()) if (pf.enabled) {
            for ((j, e) in pf.doms.entries.withIndex()) {
                if (e.value > 0) slowAdd(e.key, e.value, "i" + k + "x" + j)
                else if (pf.rateKb > 0) slowAdd(e.key, pf.rateKb, "p" + k)
            }
        }
        var gi = 0
        for ((d, r) in st.slowList()) slowAdd(d, r, "g" + (gi++))
        File(dir, "slow.conf").writeText(slowSb.toString())
        File(dir, "slowd.conf").writeText(slowSeen.joinToString("") { it + "\n" })
        val sniList = st.domains().filter { !it.contains('/') && !it.matches(Regex("^[0-9.]+$")) }
        File(dir, "sniblock.conf").writeText(if (sniList.size <= 80) sniList.joinToString("") { it + "\n" } else "")
        val allowAll = LinkedHashSet<String>(st.allowDomains())
        for (pf in profs) if (pf.enabled && pf.open) allowAll.addAll(pf.doms.keys)
        File(dir, "allow.conf").writeText(allowAll.joinToString("") { it + "\n" })
        File(dir, "allowrate.conf").writeText(st.allowRates().entries.joinToString("") { it.key + " " + it.value + "\n" })
        File(dir, "domains.conf").writeText((st.domains() + offDomains).joinToString("") { it + "\n" })
        Root.asset(ctx, "hotspot-filter.sh")
        Root.asset(ctx, "kick.sh")
        val apply = Root.asset(ctx, "apply.sh")
        return Root.run("sh '" + apply + "' '" + dir.absolutePath + "'", 45)
    }
}

/** Shell de root persistente (para consultas rápidas y repetidas, como el medidor). */
object RootShell {
    private var proc: Process? = null
    private var out: java.io.OutputStreamWriter? = null
    private var inp: java.io.BufferedReader? = null

    @Synchronized
    private fun reset() {
        try { proc?.destroy() } catch (e: Exception) { }
        proc = null
        out = null
        inp = null
    }

    fun exec(cmd: String): String? = if (Remote.admin) Remote.shellRemote(cmd) else execLocal(cmd)

    @Synchronized
    fun execLocal(cmd: String): String? {
        return try {
            if (proc == null) {
                val p = ProcessBuilder("su").redirectErrorStream(true).start()
                proc = p
                out = java.io.OutputStreamWriter(p.outputStream)
                inp = java.io.BufferedReader(java.io.InputStreamReader(p.inputStream))
            }
            val o = out!!
            val i = inp!!
            o.write(cmd + "\necho __RT_END__\n")
            o.flush()
            val sb = StringBuilder()
            while (true) {
                val l = i.readLine()
                if (l == null) {
                    reset()
                    return null
                }
                if (l == "__RT_END__") break
                sb.append(l).append('\n')
            }
            sb.toString()
        } catch (e: Exception) {
            reset()
            null
        }
    }
}
