package com.claude.roottem

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.util.Base64
import android.widget.Toast
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Actualización de la app: entre teléfonos emparejados (admin y host) y desde GitHub. */
object Upd {
    const val CHUNK = 90000

    fun code(ctx: Context): Long = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode
    } catch (e: Exception) { BuildConfig.VERSION_CODE.toLong() }

    fun name(): String = BuildConfig.VERSION_NAME

    fun myApk(ctx: Context): File = File(ctx.applicationInfo.sourceDir)

    fun sha(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { i ->
            val b = ByteArray(65536)
            while (true) { val n = i.read(b); if (n <= 0) break; md.update(b, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun dir(ctx: Context): File { val d = File(ctx.cacheDir, "upd"); d.mkdirs(); return d }

    // ---------- lado host: atender órdenes ----------
    fun hostGet(ctx: Context, a: JSONObject): JSONObject {
        val f = myApk(ctx)
        val off = a.optLong("off")
        val total = f.length()
        val r = JSONObject()
        if (off < 0 || off >= total) return r.put("ok", false).put("err", "posición no válida")
        val len = minOf(CHUNK.toLong(), total - off).toInt()
        val buf = ByteArray(len)
        RandomAccessFile(f, "r").use { it.seek(off); it.readFully(buf) }
        r.put("ok", true).put("total", total).put("data", Base64.encodeToString(buf, Base64.NO_WRAP))
        if (off == 0L) r.put("sha", sha(f)).put("code", code(ctx))
        return r
    }

    fun hostPut(ctx: Context, a: JSONObject): JSONObject {
        val r = JSONObject()
        val f = File(dir(ctx), "in.apk")
        val off = a.optLong("off")
        val total = a.optLong("total")
        if (total <= 0 || total > 24L * 1024 * 1024) return r.put("ok", false).put("err", "tamaño no válido")
        if (off == 0L) f.delete()
        if (f.length() != off) return r.put("ok", false).put("err", "fragmento fuera de orden")
        val data = Base64.decode(a.optString("data"), Base64.NO_WRAP)
        f.appendBytes(data)
        if (f.length() > total) { f.delete(); return r.put("ok", false).put("err", "archivo demasiado grande") }
        r.put("ok", true)
        if (f.length() == total) {
            if (sha(f) != a.optString("sha")) { f.delete(); return r.put("ok", false).put("err", "la suma de control no coincide") }
            r.put("complete", true)
        }
        return r
    }

    fun hostInstall(ctx: Context): JSONObject {
        val r = JSONObject()
        val f = File(dir(ctx), "in.apk")
        if (!f.exists()) return r.put("ok", false).put("err", "no hay APK recibida")
        val info = try { ctx.packageManager.getPackageArchiveInfo(f.absolutePath, 0) } catch (e: Exception) { null }
        if (info == null || info.packageName != ctx.packageName) { f.delete(); return r.put("ok", false).put("err", "el archivo no es Root-tem") }
        if (info.longVersionCode <= code(ctx)) { f.delete(); return r.put("ok", false).put("err", "esa versión no es más nueva que la del host") }
        val o = RootShell.execLocal("cp '" + f.absolutePath + "' /data/local/tmp/rt-upd.apk && chmod 644 /data/local/tmp/rt-upd.apk && (nohup sh -c 'sleep 2; pm install -r /data/local/tmp/rt-upd.apk > /data/adb/roottem/update.out 2>&1; rm -f /data/local/tmp/rt-upd.apk' >/dev/null 2>&1 &) ; echo LANZADO")
        f.delete()
        if (o == null || !o.contains("LANZADO")) return r.put("ok", false).put("err", "el host no tiene root")
        return r.put("ok", true)
    }

    // ---------- lado admin ----------
    /** Versión del host (código y nombre) o null. */
    fun hostVersion(): Pair<Long, String>? {
        val r = Remote.call("ver", JSONObject(), 10000)
        if (!r.optBoolean("ok")) return null
        return Pair(r.optLong("code"), r.optString("version"))
    }

    /** Baja la APK del host a la caché. Devuelve el archivo o un texto de error en la segunda posición. */
    fun pull(ctx: Context, say: (String) -> Unit): Pair<File?, String> {
        val f = File(dir(ctx), "host.apk")
        f.delete()
        var off = 0L
        var total = 0L
        var sha = ""
        while (true) {
            val a = JSONObject().put("off", off)
            val r = Remote.call("getapk", a, 40000)
            if (!r.optBoolean("ok")) return Pair(null, r.optString("err"))
            if (off == 0L) sha = r.optString("sha")
            total = r.optLong("total")
            val d = Base64.decode(r.optString("data"), Base64.NO_WRAP)
            if (d.isEmpty()) return Pair(null, "el host envió un fragmento vacío")
            f.appendBytes(d)
            off += d.size
            say("Descargando del host: " + (off / 1024) + " de " + (total / 1024) + " KB")
            if (off >= total) break
        }
        if (sha(f) != sha) { f.delete(); return Pair(null, "la suma de control no coincide") }
        return Pair(f, "")
    }

    /** Envía la APK de este teléfono al host y lanza la instalación allí. Devuelve "" si todo fue bien. */
    fun push(ctx: Context, say: (String) -> Unit): String {
        val f = myApk(ctx)
        val total = f.length()
        val sh = sha(f)
        var off = 0L
        RandomAccessFile(f, "r").use { raf ->
            while (off < total) {
                val len = minOf(CHUNK.toLong(), total - off).toInt()
                val b = ByteArray(len)
                raf.seek(off); raf.readFully(b)
                val a = JSONObject().put("off", off).put("total", total).put("sha", sh).put("data", Base64.encodeToString(b, Base64.NO_WRAP))
                val r = Remote.call("putapk", a, 40000)
                if (!r.optBoolean("ok")) return r.optString("err")
                off += len
                say("Enviando al host: " + (off / 1024) + " de " + (total / 1024) + " KB")
            }
        }
        val r = Remote.call("installapk", JSONObject(), 20000)
        if (!r.optBoolean("ok")) return r.optString("err")
        return ""
    }

    // ---------- GitHub ----------
    class Rel(val name: String, val code: Long, val url: String)

    fun github(): Rel? {
        return try {
            val c = URL("https://api.github.com/repos/angelycoss/Root-tem/releases/latest").openConnection() as HttpURLConnection
            c.setRequestProperty("User-Agent", "Root-tem")
            c.connectTimeout = 8000; c.readTimeout = 15000
            val j = JSONObject(c.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8))
            val nm = j.optString("tag_name").removePrefix("v")
            val arr = j.optJSONArray("assets") ?: return null
            var url = ""
            for (i in 0 until arr.length()) {
                val x = arr.getJSONObject(i)
                if (x.optString("name").endsWith(".apk")) url = x.optString("browser_download_url")
            }
            if (url.isEmpty()) return null
            val code = nm.split(".").lastOrNull()?.toLongOrNull() ?: 0L
            Rel(nm, code, url)
        } catch (e: Exception) { null }
    }

    fun download(ctx: Context, url: String, say: (String) -> Unit): Pair<File?, String> {
        return try {
            val f = File(dir(ctx), "github.apk")
            f.delete()
            val c = URL(url).openConnection() as HttpURLConnection
            c.setRequestProperty("User-Agent", "Root-tem")
            c.connectTimeout = 10000; c.readTimeout = 30000
            var n = 0L
            c.inputStream.use { i -> f.outputStream().use { o ->
                val b = ByteArray(32768)
                while (true) {
                    val k = i.read(b); if (k <= 0) break
                    o.write(b, 0, k); n += k
                    say("Descargando de GitHub: " + (n / 1024) + " KB")
                }
            } }
            Pair(f, "")
        } catch (e: Exception) { Pair(null, e.message ?: "error de descarga") }
    }

    /** Pide a Android que instale la APK (el usuario confirma). Devuelve null si se lanzó bien. */
    fun install(ctx: Context, f: File): String? {
        return try {
            val info = ctx.packageManager.getPackageArchiveInfo(f.absolutePath, 0)
            if (info == null || info.packageName != ctx.packageName) return "el archivo no es Root-tem"
            val pi = ctx.packageManager.packageInstaller
            val id = pi.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL))
            pi.openSession(id).use { s ->
                f.inputStream().use { i -> s.openWrite("roottem", 0, f.length()).use { o -> i.copyTo(o); s.fsync(o) } }
                val it = Intent(ctx, InstallReceiver::class.java).setAction("com.claude.roottem.INSTALL_RESULT")
                val pend = PendingIntent.getBroadcast(ctx, id, it, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                s.commit(pend.intentSender)
            }
            null
        } catch (e: Exception) { e.message ?: "error al instalar" }
    }
}

class InstallReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(c: Context, i: Intent) {
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val a = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (a != null) { a.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); c.startActivity(a) }
            }
            PackageInstaller.STATUS_SUCCESS -> Toast.makeText(c, "Root-tem actualizada.", Toast.LENGTH_LONG).show()
            else -> Toast.makeText(c, "No se pudo instalar: " + (i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "error"), Toast.LENGTH_LONG).show()
        }
    }
}
