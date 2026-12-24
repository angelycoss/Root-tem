package com.claude.roottem

import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.text.SimpleDateFormat
import java.util.Date
import java.util.concurrent.Executors

/**
 * Proxy DNS con registro de tráfico. Se ejecuta como root con app_process
 * (lo arranca el servicio hotspot-filter.sh). Los aparatos del hotspot preguntan aquí
 * (iptables redirige su puerto 53), el proxy reenvía a un DNS real y apunta qué dominio
 * pidió cada aparato y a qué IP resolvió. Con esas IP, contadores de iptables (cadena HSDOM)
 * dan los bytes por dominio. Todo se guarda en /data/adb/roottem/traffic.tsv.
 */
object Daemon {
    private const val D = "/data/adb/roottem"
    private const val NONAME = "(sin nombre)"

    @Volatile private var port = 5354
    @Volatile private var upstream = "1.1.1.1"
    @Volatile private var iface = "swlan0"
    @Volatile private var useAgh = false
    @Volatile private var aghPort = 5353

    private class Stat { var up = 0L; var down = 0L; var q = 0L }
    private class PairInfo(val client: String, val remote: String, var domain: String, var seen: Long)

    private val lock = Any()
    private val stats = HashMap<String, Stat>()
    private val pairs = LinkedHashMap<String, PairInfo>()
    private var ipToMac = HashMap<String, String>()
    private var chainClients = HashSet<String>()
    private var dirty = true
    private val ring = ArrayDeque<String>()
    private val dayFmt = SimpleDateFormat("yyyyMMdd")
    private val timeFmt = SimpleDateFormat("HH:mm:ss")

    private fun log(s: String) {
        try {
            val f = File(D, "daemon.log")
            if (f.length() > 30000) f.writeText("")
            f.appendText(SimpleDateFormat("MM-dd HH:mm:ss").format(Date()) + " " + s + "\n")
        } catch (e: Exception) {
        }
    }

    @JvmStatic
    fun main(args: Array<String>) {
        loadConf()
        loadStats()
        val sock: DatagramSocket
        try {
            sock = DatagramSocket(null)
            sock.reuseAddress = true
            sock.bind(InetSocketAddress(port))
        } catch (e: Exception) {
            log("No se pudo abrir el puerto " + port + ": " + e.message)
            System.exit(1)
            return
        }
        log("Arrancado en el puerto " + port + ", DNS real " + upstream)
        val pool = Executors.newFixedThreadPool(24)
        Thread {
            val buf = ByteArray(4096)
            while (true) {
                try {
                    val p = DatagramPacket(buf, buf.size)
                    sock.receive(p)
                    val data = p.data.copyOf(p.length)
                    val addr = p.address
                    val cport = p.port
                    pool.execute { handle(sock, data, addr, cport) }
                } catch (e: Exception) {
                    log("recibir: " + e.message)
                }
            }
        }.start()

        var n = 0
        while (true) {
            try {
                File(D, "daemon.beat").writeText((System.currentTimeMillis() / 1000).toString())
                if (File(D, "traffic.reset").exists()) {
                    synchronized(lock) { stats.clear(); ring.clear() }
                    File(D, "traffic.reset").delete()
                }
                loadIpMap()
                counters()
                n++
                if (n % 3 == 0) loadConf()
                if (n % 6 == 0) save()
            } catch (e: Throwable) {
                log("ciclo: " + e)
            }
            Thread.sleep(10000)
        }
    }

    // ---------- configuración ----------

    private fun loadConf() {
        try {
            for (l in File(D, "settings.conf").readLines()) {
                val i = l.indexOf('=')
                if (i < 1) continue
                val k = l.substring(0, i).trim()
                val v = l.substring(i + 1).trim().trim('\'')
                when (k) {
                    "IF" -> iface = v
                    "TRAF_UP" -> if (v.isNotEmpty()) upstream = v
                    "REDIR_DNS" -> useAgh = v == "1"
                    "REDIR_PORT" -> aghPort = v.toIntOrNull() ?: 5353
                }
            }
        } catch (e: Exception) {
        }
    }

    private fun loadIpMap() {
        val m = HashMap<String, String>()
        try {
            for (l in File(D, "ipmap").readLines()) {
                val p = l.trim().split(" ")
                if (p.size >= 2) m[p[1]] = p[0]
            }
        } catch (e: Exception) {
        }
        synchronized(lock) {
            ipToMac = m
            val set = HashSet(m.keys)
            if (set != chainClients) {
                chainClients = set
                dirty = true
            }
        }
    }

    // ---------- DNS ----------

    private fun readName(b: ByteArray, start: Int, sb: StringBuilder): Int {
        var off = start
        var end = -1
        var jumps = 0
        while (off < b.size) {
            val len = b[off].toInt() and 0xFF
            if (len == 0) {
                off++
                break
            }
            if ((len and 0xC0) == 0xC0) {
                if (off + 1 >= b.size) return -1
                if (end < 0) end = off + 2
                off = ((len and 0x3F) shl 8) or (b[off + 1].toInt() and 0xFF)
                if (++jumps > 40) return -1
                continue
            }
            if (off + 1 + len > b.size) return -1
            if (sb.isNotEmpty()) sb.append('.')
            for (k in 0 until len) sb.append((b[off + 1 + k].toInt() and 0xFF).toChar())
            off += 1 + len
        }
        return if (end >= 0) end else off
    }

    private fun u16(b: ByteArray, o: Int): Int = ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)

    private fun handle(sock: DatagramSocket, q: ByteArray, addr: InetAddress, cport: Int) {
        var client = addr.hostAddress ?: return
        if (client.startsWith("::ffff:")) client = client.substring(7)
        var qname = ""
        var qtype = 0
        try {
            if (q.size > 12) {
                val sb = StringBuilder()
                val o = readName(q, 12, sb)
                if (o > 0 && o + 4 <= q.size) {
                    qname = sb.toString().lowercase()
                    qtype = u16(q, o)
                }
            }
        } catch (e: Exception) {
        }
        val resp = forward(q) ?: return
        if (qname.isNotEmpty()) {
            record(client, qname, qtype, resp)
        }
        try {
            sock.send(DatagramPacket(resp, resp.size, addr, cport))
        } catch (e: Exception) {
        }
    }

    private fun forward(q: ByteArray): ByteArray? {
        val targets = ArrayList<Pair<String, Int>>()
        if (useAgh) targets.add(Pair("127.0.0.1", aghPort))
        for (u in upstream.split(",")) if (u.isNotBlank()) targets.add(Pair(u.trim(), 53))
        for (t in targets) {
            try {
                DatagramSocket().use { s ->
                    s.soTimeout = 3000
                    s.send(DatagramPacket(q, q.size, InetAddress.getByName(t.first), t.second))
                    val buf = ByteArray(4096)
                    val r = DatagramPacket(buf, buf.size)
                    s.receive(r)
                    return buf.copyOf(r.length)
                }
            } catch (e: Exception) {
            }
        }
        return null
    }

    private fun record(client: String, qname: String, qtype: Int, resp: ByteArray) {
        val now = System.currentTimeMillis()
        val day = dayFmt.format(Date(now))
        val ips = ArrayList<String>()
        try {
            if (resp.size > 12) {
                val an = u16(resp, 6)
                var o = 12
                val qd = u16(resp, 4)
                for (i in 0 until qd) {
                    o = readName(resp, o, StringBuilder())
                    if (o < 0) break
                    o += 4
                }
                if (o > 0) {
                    for (i in 0 until an) {
                        o = readName(resp, o, StringBuilder())
                        if (o < 0 || o + 10 > resp.size) break
                        val type = u16(resp, o)
                        val rdlen = u16(resp, o + 8)
                        o += 10
                        if (o + rdlen > resp.size) break
                        if (type == 1 && rdlen == 4) {
                            ips.add((resp[o].toInt() and 0xFF).toString() + "." + (resp[o + 1].toInt() and 0xFF) + "." +
                                (resp[o + 2].toInt() and 0xFF) + "." + (resp[o + 3].toInt() and 0xFF))
                        }
                        o += rdlen
                    }
                }
            }
        } catch (e: Exception) {
        }
        synchronized(lock) {
            val mac = ipToMac[client] ?: client
            val key = day + "\t" + mac + "\t" + qname
            val st = stats.getOrPut(key) { Stat() }
            st.q++
            for (ip in ips) {
                val pk = client + "|" + ip
                val pi = pairs[pk]
                if (pi == null) {
                    pairs[pk] = PairInfo(client, ip, qname, now)
                    dirty = true
                } else {
                    pi.domain = qname
                    pi.seen = now
                }
            }
            if (pairs.size > 2500) {
                val oldest = pairs.entries.sortedBy { x -> x.value.seen }.take(pairs.size - 2500)
                for (e in oldest) pairs.remove(e.key)
                dirty = true
            }
            ring.addLast(timeFmt.format(Date(now)) + " " + mac + " " + client + " " + qname + " T" + qtype)
            while (ring.size > 400) ring.removeFirst()
        }
    }

    // ---------- contadores por dominio ----------

    private fun run(vararg cmd: String, input: String? = null): String {
        return try {
            val pr = ProcessBuilder(*cmd).redirectErrorStream(true).start()
            if (input != null) {
                pr.outputStream.write(input.toByteArray())
            }
            pr.outputStream.close()
            val out = pr.inputStream.bufferedReader().readText()
            pr.waitFor()
            out
        } catch (e: Exception) {
            "ERR " + e.message
        }
    }

    private fun counters() {
        val out = run("iptables", "-L", "HSDOM", "-n", "-v", "-x", "-Z")
        val now = System.currentTimeMillis()
        val day = dayFmt.format(Date(now))
        synchronized(lock) {
            for (line in out.lines()) {
                val f = line.trim().split(Regex("\\s+"))
                if (f.size < 9) continue
                val by = f[1].toLongOrNull() ?: continue
                if (f[0].toLongOrNull() == null || by <= 0L) continue
                val inIf = f[5]
                val outIf = f[6]
                val src = f[7]
                val dst = f[8]
                val up = inIf == iface
                val down = outIf == iface
                if (!up && !down) continue
                val client = if (up) src else dst
                val remote = if (up) dst else src
                val pi = pairs[client + "|" + remote]
                val domain = pi?.domain ?: NONAME
                if (pi != null) pi.seen = now
                val mac = ipToMac[client] ?: client
                val st = stats.getOrPut(day + "\t" + mac + "\t" + domain) { Stat() }
                if (up) st.up += by else st.down += by
            }
            // caducan los pares sin actividad en 2 horas
            val old = pairs.entries.filter { now - it.value.seen > 2 * 3600 * 1000L }
            if (old.isNotEmpty()) {
                for (e in old) pairs.remove(e.key)
                dirty = true
            }
            if (!dirty) return
            dirty = false
            val sb = StringBuilder("*filter\n:HSDOM - [0:0]\n")
            for (p in pairs.values) {
                sb.append("-A HSDOM -i ").append(iface).append(" -s ").append(p.client).append(" -d ").append(p.remote).append(" -j RETURN\n")
                sb.append("-A HSDOM -o ").append(iface).append(" -s ").append(p.remote).append(" -d ").append(p.client).append(" -j RETURN\n")
            }
            for (c in chainClients) {
                sb.append("-A HSDOM -i ").append(iface).append(" -s ").append(c).append(" -j RETURN\n")
                sb.append("-A HSDOM -o ").append(iface).append(" -d ").append(c).append(" -j RETURN\n")
            }
            sb.append("COMMIT\n")
            var r = run("iptables-restore", "-w", "--noflush", input = sb.toString())
            if (r.isNotBlank()) r = run("iptables-restore", "--noflush", input = sb.toString())
            if (r.isNotBlank()) log("iptables-restore: " + r.take(200))
        }
    }

    // ---------- guardado ----------

    private fun loadStats() {
        try {
            val f = File(D, "traffic.tsv")
            if (!f.exists()) return
            for (l in f.readLines()) {
                val p = l.split("\t")
                if (p.size < 6) continue
                val st = Stat()
                st.up = p[3].toLongOrNull() ?: 0L
                st.down = p[4].toLongOrNull() ?: 0L
                st.q = p[5].toLongOrNull() ?: 0L
                stats[p[0] + "\t" + p[1] + "\t" + p[2]] = st
            }
        } catch (e: Exception) {
            log("cargar: " + e.message)
        }
    }

    private fun save() {
        try {
            val sb = StringBuilder()
            val cutoff = dayFmt.format(Date(System.currentTimeMillis() - 90L * 86400000L))
            synchronized(lock) {
                val it = stats.entries.iterator()
                while (it.hasNext()) {
                    val e = it.next()
                    if (e.key.substring(0, 8) < cutoff) it.remove()
                }
                if (stats.size > 40000) {
                    val small = stats.entries.sortedBy { it.value.up + it.value.down }.take(stats.size - 40000)
                    for (e in small) stats.remove(e.key)
                }
                for ((k, v) in stats) sb.append(k).append('\t').append(v.up).append('\t').append(v.down).append('\t').append(v.q).append('\n')
                File(D, "dnslog.txt").writeText(ring.joinToString("\n") + "\n")
            }
            val tmp = File(D, "traffic.tmp")
            tmp.writeText(sb.toString())
            tmp.renameTo(File(D, "traffic.tsv"))
        } catch (e: Exception) {
            log("guardar: " + e.message)
        }
    }
}
