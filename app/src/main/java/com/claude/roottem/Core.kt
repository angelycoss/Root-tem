package com.claude.roottem

import android.content.Context
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Preferencias de la app: lista blanca, interfaz y límite. */
class Store(ctx: Context) {
    private val p = ctx.getSharedPreferences("roottem", Context.MODE_PRIVATE)

    var iface: String
        get() = p.getString("iface", "swlan0") ?: "swlan0"
        set(v) { p.edit().putString("iface", v).apply() }

    var rateKb: Int
        get() = p.getInt("rateKb", 300)
        set(v) { p.edit().putInt("rateKb", v).apply() }

    var useRate: Boolean
        get() = p.getBoolean("useRate", true)
        set(v) { p.edit().putBoolean("useRate", v).apply() }

    var dirty: Boolean
        get() = p.getBoolean("dirty", false)
        set(v) { p.edit().putBoolean("dirty", v).apply() }

    fun macs(): LinkedHashMap<String, String> {
        val m = LinkedHashMap<String, String>()
        for (line in (p.getString("macs", "") ?: "").split("\n")) {
            if (line.isBlank()) continue
            val i = line.indexOf('|')
            if (i < 0) m[line] = "" else m[line.substring(0, i)] = line.substring(i + 1)
        }
        return m
    }

    fun saveMacs(m: Map<String, String>) {
        val text = m.entries.joinToString("\n") {
            it.key + "|" + it.value.replace("\n", " ").replace("|", "/")
        }
        p.edit().putString("macs", text).apply()
    }
}

object Mac {
    private val re = Regex("^([0-9a-f]{2}:){5}[0-9a-f]{2}$")

    /** Devuelve la MAC en minúsculas con ":" o null si no es válida. */
    fun norm(s: String): String? {
        val t = s.trim().lowercase().replace('-', ':')
        return if (re.matches(t)) t else null
    }

    /** MAC aleatoria/administrada localmente (bit 2 del primer byte). */
    fun isRandom(mac: String): Boolean {
        val first = mac.substring(0, 2).toInt(16)
        return (first and 0x02) != 0
    }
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

    /** Copia un asset a la caché y devuelve su ruta. */
    fun asset(ctx: Context, name: String): String {
        val f = File(ctx.cacheDir, name)
        ctx.assets.open(name).use { i -> f.outputStream().use { o -> i.copyTo(o) } }
        return f.absolutePath
    }

    fun runAsset(ctx: Context, name: String, arg: String = "", timeoutSec: Long = 30): Res {
        val path = asset(ctx, name)
        val a = if (arg.isEmpty()) "" else " '" + arg.replace("'", "") + "'"
        return run("sh '" + path + "'" + a, timeoutSec)
    }
}

/** Genera el script permanente a partir de la plantilla. */
object ScriptGen {
    fun build(ctx: Context, st: Store): String {
        val tpl = ctx.assets.open("hotspot-filter.tpl").bufferedReader().use { it.readText() }
        val kb = st.rateKb
        return tpl
            .replace("@VERSION@", BuildConfig.VERSION_NAME)
            .replace("@MACS@", st.macs().keys.joinToString(" "))
            .replace("@IF@", st.iface)
            .replace("@RATE@", kb.toString() + "kb/s")
            .replace("@BURST@", kb.toString() + "kb")
            .replace("@USE_RATE@", if (st.useRate) "1" else "0")
    }

    fun applyCmd(ctx: Context, st: Store): Root.Res {
        val gen = File(ctx.cacheDir, "gen.sh")
        gen.writeText(build(ctx, st))
        val apply = Root.asset(ctx, "apply.sh")
        return Root.run("sh '" + apply + "' '" + gen.absolutePath + "'", 40)
    }
}
