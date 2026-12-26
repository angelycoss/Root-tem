package com.claude.roottem;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * Portal cautivo para cuando el A12 no tiene internet. Se ejecuta como root con app_process:
 * un DNS que responde siempre con la IP del hotspot y un servidor HTTP que redirige al aviso
 * "No tienes internet en este momento". Uso: Portal IP_HOTSPOT [puerto_http] [puerto_dns]
 */
public final class Portal {
    private static final String PAGE =
        "<!doctype html><html lang=\"es\"><head><meta charset=\"utf-8\">"
        + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
        + "<title>Sin internet</title><style>"
        + "body{margin:0;min-height:100vh;display:flex;align-items:center;justify-content:center;"
        + "font-family:sans-serif;background:#fff;color:#212121;text-align:center}"
        + ".b{padding:24px;max-width:420px}.d{width:72px;height:72px;border-radius:50%;background:#C62828;margin:0 auto 20px}"
        + "h1{font-size:26px;margin:0 0 12px}p{color:#616161;font-size:15px;line-height:1.4;margin:0}"
        + "</style></head><body><div class=\"b\"><div class=\"d\"></div>"
        + "<h1>No tienes internet en este momento</h1>"
        + "<p>La conexi&oacute;n del Galaxy A12 est&aacute; ca&iacute;da. Se restablecer&aacute; sola; puedes cerrar esta ventana.</p>"
        + "</div></body></html>";

    public static void main(String[] args) throws Exception {
        final String ip = args.length > 0 ? args[0] : "192.168.115.1";
        final int httpPort = args.length > 1 ? Integer.parseInt(args[1]) : 8099;
        final int dnsPort = args.length > 2 ? Integer.parseInt(args[2]) : 8053;
        Thread dns = new Thread(new Runnable() { public void run() { try { dns(ip, dnsPort); } catch (Exception e) { } } });
        dns.setDaemon(true);
        dns.start();
        ServerSocket ss = new ServerSocket(httpPort, 50);
        ss.setReuseAddress(true);
        while (true) {
            final Socket s = ss.accept();
            Thread t = new Thread(new Runnable() { public void run() { handle(s, httpPort); } });
            t.setDaemon(true);
            t.start();
        }
    }

    static void handle(Socket s, int port) {
        try {
            s.setSoTimeout(5000);
            InputStream in = s.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            int prev = 0, c, n = 0;
            while (n < 8192 && (c = in.read()) >= 0) {
                bo.write(c);
                n++;
                if (prev == 0x0A0D0A0D || (c == '\n' && (prev & 0xFFFF) == 0x0A0A)) break;
                prev = (prev << 8) | c;
                if ((prev & 0xFFFFFFFFL) == 0x0D0A0D0AL) break;
            }
            String req = new String(bo.toByteArray(), StandardCharsets.ISO_8859_1);
            String host = "";
            for (String l : req.split("\r?\n")) {
                if (l.toLowerCase().startsWith("host:")) host = l.substring(5).trim();
            }
            String local = s.getLocalAddress().getHostAddress();
            String hostOnly = host;
            int p = hostOnly.indexOf(':');
            if (p >= 0) hostOnly = hostOnly.substring(0, p);
            String portalHost = local + ":" + port;
            OutputStream out = s.getOutputStream();
            byte[] body;
            String head;
            if (host.equals(portalHost) || hostOnly.equals(local) && !host.isEmpty() && host.contains(":")) {
                body = PAGE.getBytes(StandardCharsets.UTF_8);
                head = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\n";
            } else {
                body = new byte[0];
                head = "HTTP/1.1 302 Found\r\nLocation: http://" + portalHost + "/\r\n";
            }
            head += "Content-Length: " + body.length + "\r\nCache-Control: no-store, no-cache\r\nConnection: close\r\n\r\n";
            out.write(head.getBytes(StandardCharsets.ISO_8859_1));
            out.write(body);
            out.flush();
        } catch (Exception e) {
        } finally {
            try { s.close(); } catch (Exception e) { }
        }
    }

    static void dns(String ip, int port) throws Exception {
        String[] o = ip.split("\\.");
        byte[] addr = new byte[4];
        for (int i = 0; i < 4; i++) addr[i] = (byte) Integer.parseInt(o[i]);
        DatagramSocket ds = new DatagramSocket(port);
        byte[] buf = new byte[1500];
        while (true) {
            DatagramPacket pk = new DatagramPacket(buf, buf.length);
            ds.receive(pk);
            try {
                byte[] r = answer(buf, pk.getLength(), addr);
                if (r != null) ds.send(new DatagramPacket(r, r.length, pk.getAddress(), pk.getPort()));
            } catch (Exception e) { }
        }
    }

    /** Responde a una consulta DNS: tipo A con la IP del hotspot; el resto, vacío sin error. */
    static byte[] answer(byte[] q, int len, byte[] addr) {
        if (len < 12) return null;
        int qd = ((q[4] & 0xFF) << 8) | (q[5] & 0xFF);
        if (qd != 1) return null;
        int i = 12;
        while (i < len && q[i] != 0) i += (q[i] & 0xFF) + 1;
        i += 1;
        if (i + 4 > len) return null;
        int qtype = ((q[i] & 0xFF) << 8) | (q[i + 1] & 0xFF);
        int qend = i + 4;
        boolean a = qtype == 1;
        byte[] r = new byte[qend + (a ? 16 : 0)];
        System.arraycopy(q, 0, r, 0, qend);
        r[2] = (byte) (0x80 | (q[2] & 0x01));
        r[3] = (byte) 0x80;
        r[6] = 0; r[7] = (byte) (a ? 1 : 0);
        r[8] = 0; r[9] = 0; r[10] = 0; r[11] = 0;
        if (a) {
            int k = qend;
            r[k++] = (byte) 0xC0; r[k++] = 0x0C;
            r[k++] = 0; r[k++] = 1;
            r[k++] = 0; r[k++] = 1;
            r[k++] = 0; r[k++] = 0; r[k++] = 0; r[k++] = 5;
            r[k++] = 0; r[k++] = 4;
            System.arraycopy(addr, 0, r, k, 4);
        }
        return r;
    }
}
