package com.claude.roottem

import android.content.Context
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Ajustes por aparato. rateKb 0 = límite global; quotaMb 0 = sin cuota. */
class Dev(var name: String, var rateKb: Int, var quotaMb: Int)

class Store(ctx: Context) {
    private val p = ctx.getSharedPreferences("roottem", Context.MODE_PRIVATE)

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
        for (line in s("macs", "").split("\n")) {
            if (line.isBlank()) continue
            val a = line.split("|")
            m[a[0]] = Dev(
                a.getOrElse(1) { "" },
                a.getOrElse(2) { "0" }.toIntOrNull() ?: 0,
                a.getOrElse(3) { "0" }.toIntOrNull() ?: 0
            )
        }
        return m
    }

    fun saveDevices(m: Map<String, Dev>) {
        val t = m.entries.joinToString("\n") {
            it.key + "|" + it.value.name.replace("\n", " ").replace("|", "/") + "|" + it.value.rateKb + "|" + it.value.quotaMb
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

    fun run(cmd: String, timeoutSec: Long = 30): Res {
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

    fun runAsset(ctx: Context, name: String, vararg args: String): Res {
        val path = asset(ctx, name)
        val a = args.joinToString("") { " '" + it.replace("'", "") + "'" }
        return run("sh '" + path + "'" + a, 30)
    }
}

/** Escribe los archivos de configuración que lee el servicio del teléfono. */
object ConfGen {
    fun applyAll(ctx: Context, st: Store): Root.Res {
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
                "AGH_AUTO=" + (if (st.aghAuto) 1 else 0) + "\n" +
                "AGH_DIR='" + st.aghDir + "'\n"
        )
        File(dir, "devices.conf").writeText(
            st.devices().entries.joinToString("") { it.key + " " + it.value.rateKb + " " + it.value.quotaMb + "\n" }
        )
        File(dir, "domains.conf").writeText(st.domains().joinToString("") { it + "\n" })
        Root.asset(ctx, "hotspot-filter.sh")
        val apply = Root.asset(ctx, "apply.sh")
        return Root.run("sh '" + apply + "' '" + dir.absolutePath + "'", 45)
    }
}
