package com.nik.tvlauncher;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Tiny self-contained HTTP server so a Mac / iPhone / iPad can upload files to the
 * Google TV's Downloads folder from any web browser (Safari, Chrome) — no app needed.
 * Plain Java, no external libraries.
 */
public class FileServer extends Thread {

    public static final int PORT = 8787;
    private static final long MIN_FREE = 200L * 1024 * 1024;   // refuse uploads below ~200 MB free
    private final Context ctx;
    private volatile ServerSocket server;
    private volatile boolean running = false;
    public volatile long lastActivity = System.currentTimeMillis();

    public FileServer(Context c) { this.ctx = c.getApplicationContext(); }

    public boolean isRunning() { return running; }

    public void stopServer() {
        running = false;
        try { if (server != null) server.close(); } catch (Exception e) {}
    }

    @Override
    public void run() {
        try {
            server = new ServerSocket(PORT);
            running = true;
            while (running) {
                final Socket s;
                try { s = server.accept(); } catch (Exception e) { break; }
                new Thread(new Runnable() { public void run() { handle(s); } }).start();
            }
        } catch (Exception e) {
            android.util.Log.e("TVL", "fileserver " + e);
        } finally {
            running = false;
            try { if (server != null) server.close(); } catch (Exception e) {}
        }
    }

    private void handle(Socket s) {
        try {
            lastActivity = System.currentTimeMillis();
            s.setSoTimeout(600000);
            BufferedInputStream in = new BufferedInputStream(s.getInputStream(), 65536);
            OutputStream rawOut = s.getOutputStream();

            String reqLine = readLine(in);
            if (reqLine == null) { s.close(); return; }
            String[] parts = reqLine.split(" ");
            String method = parts.length > 0 ? parts[0] : "";
            String path = parts.length > 1 ? parts[1] : "/";

            String contentType = null; long contentLength = -1;
            String line;
            while ((line = readLine(in)) != null && line.length() > 0) {
                int c = line.indexOf(':');
                if (c > 0) {
                    String k = line.substring(0, c).trim().toLowerCase();
                    String v = line.substring(c + 1).trim();
                    if (k.equals("content-type")) contentType = v;
                    else if (k.equals("content-length")) { try { contentLength = Long.parseLong(v); } catch (Exception e) {} }
                }
            }

            if (method.equals("POST") && path.startsWith("/upload") && contentType != null
                    && contentType.toLowerCase().contains("multipart/form-data")) {
                if (freeBytes() < MIN_FREE) {
                    byte[] body = ("{\"ok\":false,\"error\":\"low_space\",\"free\":\"" + freeHuman() + "\"}").getBytes("UTF-8");
                    writeResponse(rawOut, "507 Insufficient Storage", "application/json; charset=utf-8", body);
                    rawOut.flush(); s.close(); return;
                }
                List<String> saved = handleUpload(in, contentType);
                StringBuilder j = new StringBuilder("{\"ok\":true,\"saved\":[");
                for (int i = 0; i < saved.size(); i++) { if (i > 0) j.append(','); j.append('"').append(esc(saved.get(i))).append('"'); }
                j.append("]}");
                writeResponse(rawOut, "200 OK", "application/json; charset=utf-8", j.toString().getBytes("UTF-8"));
            } else if (method.equals("POST") && path.startsWith("/save")) {
                byte[] body = readBody(in, contentLength);
                boolean ok = saveConfig(new String(body, "UTF-8"));
                byte[] out = ("{\"ok\":" + ok + "}").getBytes("UTF-8");
                writeResponse(rawOut, ok ? "200 OK" : "400 Bad Request", "application/json; charset=utf-8", out);
            } else if (path.startsWith("/setup")) {
                writeResponse(rawOut, "200 OK", "text/html; charset=utf-8", setupPage().getBytes("UTF-8"));
            } else {
                writeResponse(rawOut, "200 OK", "text/html; charset=utf-8", page().getBytes("UTF-8"));
            }
            rawOut.flush();
            s.close();
        } catch (Exception e) {
            try { s.close(); } catch (Exception ig) {}
        }
    }

    // ---- multipart ----
    private List<String> handleUpload(BufferedInputStream in, String contentType) throws Exception {
        List<String> saved = new ArrayList<>();
        String b = null;
        for (String p : contentType.split(";")) {
            p = p.trim();
            if (p.toLowerCase().startsWith("boundary=")) { b = p.substring(9); if (b.startsWith("\"")) b = b.substring(1, b.length() - 1); }
        }
        if (b == null) return saved;
        byte[] delim = ("\r\n--" + b).getBytes("UTF-8");

        // consume the preamble up to the first boundary line
        String first = readLine(in);           // --boundary
        while (first != null && !first.startsWith("--" + b)) first = readLine(in);

        boolean more = true;
        while (more) {
            String filename = null, partType = null;
            String h;
            while ((h = readLine(in)) != null && h.length() > 0) {
                String hl = h.toLowerCase();
                if (hl.startsWith("content-disposition")) {
                    int fi = h.indexOf("filename=");
                    if (fi >= 0) {
                        String fn = h.substring(fi + 9).trim();
                        int q1 = fn.indexOf('"');
                        if (q1 >= 0) { int q2 = fn.indexOf('"', q1 + 1); if (q2 > q1) filename = fn.substring(q1 + 1, q2); }
                    }
                } else if (hl.startsWith("content-type")) {
                    partType = h.substring(h.indexOf(':') + 1).trim();
                }
            }
            OutputStream out = null; Uri uri = null; File legacy = null;
            if (filename != null && filename.length() > 0) {
                String name = sanitize(filename);
                String mime = (partType != null && partType.length() > 0) ? partType : guessMime(name);
                try {
                    if (Build.VERSION.SDK_INT >= 29) {
                        ContentValues v = new ContentValues();
                        v.put(MediaStore.Downloads.DISPLAY_NAME, name);
                        v.put(MediaStore.Downloads.MIME_TYPE, mime);
                        v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                        uri = ctx.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                        if (uri != null) out = ctx.getContentResolver().openOutputStream(uri);
                    }
                    if (out == null) {
                        File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                        dir.mkdirs();
                        legacy = uniqueFile(dir, name);
                        out = new FileOutputStream(legacy);
                    }
                } catch (Exception e) { out = null; }
            }
            OutputStream bo = out != null ? new BufferedOutputStream(out, 65536) : null;
            copyUntil(in, bo, delim);
            if (bo != null) { bo.flush(); bo.close(); }
            if (out != null && out != bo) try { out.close(); } catch (Exception e) {}
            if (filename != null && (uri != null || legacy != null)) saved.add(sanitize(filename));

            // after the boundary: "--" => end, "\r\n" => another part
            int c1 = in.read(), c2 = in.read();
            if (c1 == '-' && c2 == '-') more = false;   // closing boundary
            // else the \r\n is consumed; continue
        }
        return saved;
    }

    /** Copy bytes from in to out (out may be null to discard) until delim is seen; delim is consumed. */
    private void copyUntil(InputStream in, OutputStream out, byte[] delim) throws Exception {
        int match = 0; int bbyte;
        while ((bbyte = in.read()) != -1) {
            if (bbyte == (delim[match] & 0xff)) {
                match++;
                if (match == delim.length) return;      // matched full delimiter
            } else {
                if (match > 0) {
                    if (out != null) out.write(delim, 0, match);   // flush the partial match
                    match = (bbyte == (delim[0] & 0xff)) ? 1 : 0;
                    if (match == 0 && out != null) out.write(bbyte);
                } else {
                    if (out != null) out.write(bbyte);
                }
            }
        }
    }

    // ---- helpers ----
    private static String readLine(InputStream in) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        int c; boolean any = false;
        while ((c = in.read()) != -1) {
            any = true;
            if (c == '\n') break;
            if (c != '\r') bo.write(c);
        }
        if (!any) return null;
        return new String(bo.toByteArray(), "UTF-8");
    }

    private void writeResponse(OutputStream out, String status, String type, byte[] body) throws Exception {
        StringBuilder h = new StringBuilder();
        h.append("HTTP/1.1 ").append(status).append("\r\n");
        h.append("Content-Type: ").append(type).append("\r\n");
        h.append("Content-Length: ").append(body.length).append("\r\n");
        h.append("Access-Control-Allow-Origin: *\r\n");
        h.append("Connection: close\r\n\r\n");
        out.write(h.toString().getBytes("UTF-8"));
        out.write(body);
    }

    private static String sanitize(String n) {
        n = n.replace("\\", "/");
        int sl = n.lastIndexOf('/'); if (sl >= 0) n = n.substring(sl + 1);
        n = n.replaceAll("[\\r\\n\\t]", "").trim();
        if (n.isEmpty()) n = "upload_" + System.currentTimeMillis();
        return n;
    }

    private static File uniqueFile(File dir, String name) {
        File f = new File(dir, name);
        if (!f.exists()) return f;
        String base = name, ext = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) { base = name.substring(0, dot); ext = name.substring(dot); }
        for (int i = 1; i < 10000; i++) { File g = new File(dir, base + " (" + i + ")" + ext); if (!g.exists()) return g; }
        return new File(dir, System.currentTimeMillis() + "_" + name);
    }

    private static String guessMime(String n) {
        String l = n.toLowerCase();
        if (l.endsWith(".jpg") || l.endsWith(".jpeg")) return "image/jpeg";
        if (l.endsWith(".png")) return "image/png";
        if (l.endsWith(".gif")) return "image/gif";
        if (l.endsWith(".heic")) return "image/heic";
        if (l.endsWith(".mp4") || l.endsWith(".m4v")) return "video/mp4";
        if (l.endsWith(".mov")) return "video/quicktime";
        if (l.endsWith(".mkv")) return "video/x-matroska";
        if (l.endsWith(".mp3")) return "audio/mpeg";
        if (l.endsWith(".pdf")) return "application/pdf";
        if (l.endsWith(".apk")) return "application/vnd.android.package-archive";
        if (l.endsWith(".zip")) return "application/zip";
        if (l.endsWith(".txt")) return "text/plain";
        return "application/octet-stream";
    }

    private static String esc(String s) { return s.replace("\\", "\\\\").replace("\"", "\\\""); }

    private static String htmlEsc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    /** Read exactly `len` bytes of request body (or until EOF if len < 0). */
    private static byte[] readBody(InputStream in, long len) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        if (len >= 0) {
            for (long i = 0; i < len; i++) { int c = in.read(); if (c == -1) break; bo.write(c); }
        } else {
            int c; while ((c = in.read()) != -1) bo.write(c);
        }
        return bo.toByteArray();
    }

    /** Parse a urlencoded body (base/token/rooms) and save to Prefs. Blank fields are left unchanged. */
    private boolean saveConfig(String body) {
        try {
            String base = null, token = null, rooms = null;
            for (String pair : body.split("&")) {
                int eq = pair.indexOf('=');
                if (eq < 0) continue;
                String k = pair.substring(0, eq);
                String v = java.net.URLDecoder.decode(pair.substring(eq + 1), "UTF-8");
                if (k.equals("base")) base = v;
                else if (k.equals("token")) token = v;
                else if (k.equals("rooms")) rooms = v;
            }
            android.content.SharedPreferences.Editor e = Prefs.get(ctx).edit();
            if (base != null && base.trim().length() > 0) e.putString(Prefs.K_BASE, base.trim());
            if (token != null && token.trim().length() > 0) e.putString(Prefs.K_TOKEN, token.trim());
            if (rooms != null && rooms.trim().length() > 0) e.putString(Prefs.K_ROOMS, rooms);
            e.apply();
            return true;
        } catch (Exception e) { return false; }
    }

    /** Remote-setup page: paste the HA base URL + token (and rooms) from a phone/computer. */
    private String setupPage() {
        String ip = localIp();
        String base = htmlEsc(Prefs.base(ctx));
        String rooms = htmlEsc(Prefs.roomsRaw(ctx));
        return "<!doctype html><html lang=el><head><meta charset=utf-8>"
            + "<meta name=viewport content=\"width=device-width,initial-scale=1,viewport-fit=cover\">"
            + "<title>Ρύθμιση TV</title><style>"
            + "*{box-sizing:border-box}body{margin:0;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif;"
            + "background:#0c1016;color:#eef2f7;display:flex;justify-content:center;padding:28px 16px}"
            + ".card{width:100%;max-width:520px;background:#161c26;border:1px solid #232c3a;border-radius:20px;padding:26px}"
            + "h1{font-size:20px;margin:0 0 4px}.sub{color:#8c97a6;font-size:13px;margin-bottom:18px}"
            + "label{display:block;font-size:13px;color:#9aa6b2;margin:16px 0 6px}"
            + "input,textarea{width:100%;background:#0f141c;border:1px solid #2a3443;border-radius:10px;color:#eef2f7;font-size:15px;padding:12px}"
            + "textarea{min-height:90px;resize:vertical}"
            + ".btn{display:block;width:100%;margin-top:18px;padding:14px;border:0;border-radius:12px;background:#68e0c4;color:#06231d;font-size:16px;font-weight:600;cursor:pointer}"
            + ".btn:disabled{opacity:.5}.msg{margin-top:14px;font-size:14px}.ok{color:#57c98a}.err{color:#e2574b}"
            + ".dest{margin-top:18px;color:#6e7a88;font-size:12px}a{color:#68e0c4}"
            + "</style></head><body><div class=card>"
            + "<h1>Ρύθμιση Home Assistant</h1>"
            + "<div class=sub>Επικόλλησε εδώ από κινητό/υπολογιστή — αποθηκεύεται απευθείας στην τηλεόραση, χωρίς πληκτρολόγηση με το τηλεχειριστήριο.</div>"
            + "<label>HA base URL</label><input id=base value=\"" + base + "\" placeholder=\"http://100.x.x.x:8123\" autocapitalize=off autocorrect=off spellcheck=false>"
            + "<label>Long-lived token</label><textarea id=token placeholder=\"επικόλλησε το token (αφήνοντάς το κενό διατηρείται το υπάρχον)\" autocapitalize=off autocorrect=off spellcheck=false></textarea>"
            + "<label>Δωμάτια (Name=temp_entity,humidity_entity)</label><textarea id=rooms>" + rooms + "</textarea>"
            + "<button class=btn id=save>Αποθήκευση στην τηλεόραση</button>"
            + "<div id=msg class=msg></div>"
            + "<div class=dest>TV: http://" + ip + ":" + PORT + " &nbsp;·&nbsp; <a href='/'>Αποστολή αρχείων</a></div>"
            + "</div><script>"
            + "var save=document.getElementById('save'),msg=document.getElementById('msg');"
            + "save.addEventListener('click',function(){"
            + "var body='base='+encodeURIComponent(document.getElementById('base').value)"
            + "+'&token='+encodeURIComponent(document.getElementById('token').value)"
            + "+'&rooms='+encodeURIComponent(document.getElementById('rooms').value);"
            + "var x=new XMLHttpRequest();x.open('POST','/save');x.setRequestHeader('Content-Type','application/x-www-form-urlencoded');"
            + "save.disabled=true;msg.textContent='';"
            + "x.onload=function(){save.disabled=false;if(x.status==200){msg.className='msg ok';msg.textContent='✓ Αποθηκεύτηκε! Επίστρεψε στην τηλεόραση και άνοιξε ξανά τις ρυθμίσεις.';}else{msg.className='msg err';msg.textContent='Σφάλμα '+x.status;}};"
            + "x.onerror=function(){save.disabled=false;msg.className='msg err';msg.textContent='Σφάλμα σύνδεσης';};"
            + "x.send(body);});"
            + "</script></body></html>";
    }

    /** Best reachable IPv4 for this device: prefer LAN (192.168/10/172), then Tailscale (100.x), then any. */
    public static String localIp() {
        String lan = null, ts = null, any = null;
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (!(a instanceof Inet4Address) || a.isLoopbackAddress()) continue;
                    String ip = a.getHostAddress();
                    if (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")) { if (lan == null) lan = ip; }
                    else if (ip.startsWith("100.")) { if (ts == null) ts = ip; }
                    else if (any == null) any = ip;
                }
            }
        } catch (Exception e) {}
        if (lan != null) return lan;
        if (ts != null) return ts;
        if (any != null) return any;
        return "0.0.0.0";
    }

    static long freeBytes() {
        try {
            android.os.StatFs sf = new android.os.StatFs(
                    Environment.getExternalStorageDirectory().getPath());
            return sf.getAvailableBytes();
        } catch (Exception e) { return Long.MAX_VALUE; }
    }

    static String freeHuman() {
        long b = freeBytes();
        if (b >= 1024L * 1024 * 1024) return String.format(java.util.Locale.US, "%.1f GB", b / 1073741824.0);
        return String.format(java.util.Locale.US, "%.0f MB", b / 1048576.0);
    }

    private String page() {
        String ip = localIp();
        String free = freeHuman();
        return "<!doctype html><html lang=el><head><meta charset=utf-8>"
            + "<meta name=viewport content=\"width=device-width,initial-scale=1,viewport-fit=cover\">"
            + "<title>Αποστολή στο TV</title><style>"
            + "*{box-sizing:border-box}body{margin:0;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif;"
            + "background:#0c1016;color:#eef2f7;display:flex;justify-content:center;padding:28px 16px}"
            + ".card{width:100%;max-width:520px;background:#161c26;border:1px solid #232c3a;border-radius:20px;padding:26px}"
            + "h1{font-size:20px;margin:0 0 4px}.sub{color:#8c97a6;font-size:13px;margin-bottom:20px}"
            + ".drop{border:2px dashed #3a4760;border-radius:16px;padding:30px 16px;text-align:center;color:#9fb0c6;cursor:pointer;transition:.2s}"
            + ".drop.hot{border-color:#68e0c4;background:#122a28}"
            + "input[type=file]{display:none}"
            + ".btn{display:block;width:100%;margin-top:16px;padding:14px;border:0;border-radius:12px;background:#68e0c4;color:#06231d;font-size:16px;font-weight:600;cursor:pointer}"
            + ".btn:disabled{opacity:.5}"
            + ".row{margin-top:14px;font-size:14px}.bar{height:8px;background:#232c3a;border-radius:6px;overflow:hidden;margin-top:6px}"
            + ".fill{height:100%;width:0;background:#68e0c4;transition:width .15s}"
            + ".ok{color:#57c98a}.err{color:#e2574b}.dest{margin-top:18px;color:#6e7a88;font-size:12px}"
            + "</style></head><body><div class=card>"
            + "<h1>Αποστολή αρχείων στο Google TV</h1>"
            + "<div class=sub>Επιλέξτε αρχεία — αποθηκεύονται στον φάκελο Λήψεις (Downloads) της τηλεόρασης.</div>"
            + "<label class=drop id=drop>Αγγίξτε για επιλογή<br>ή σύρετε αρχεία εδώ"
            + "<input type=file id=f multiple></label>"
            + "<div id=list class=row></div>"
            + "<button class=btn id=send disabled>Αποστολή</button>"
            + "<div id=prog class=row style=display:none><div id=pct>0%</div><div class=bar><div class=fill id=fill></div></div></div>"
            + "<div id=msg class=row></div>"
            + "<div class=dest>TV: http://" + ip + ":" + PORT + " &nbsp;·&nbsp; <a href='/setup' style='color:#68e0c4'>Ρύθμιση HA</a> &nbsp;·&nbsp; Ελεύθερος χώρος: " + free + "</div>"
            + "</div><script>"
            + "var f=document.getElementById('f'),drop=document.getElementById('drop'),send=document.getElementById('send'),"
            + "list=document.getElementById('list'),prog=document.getElementById('prog'),fill=document.getElementById('fill'),"
            + "pct=document.getElementById('pct'),msg=document.getElementById('msg');"
            + "function show(){var n=f.files.length;list.textContent=n?(n+' αρχείο(α) επιλεγμένα'):'';send.disabled=!n;msg.textContent='';}"
            + "f.addEventListener('change',show);"
            + "['dragover','dragenter'].forEach(function(e){drop.addEventListener(e,function(ev){ev.preventDefault();drop.classList.add('hot');});});"
            + "['dragleave','drop'].forEach(function(e){drop.addEventListener(e,function(ev){ev.preventDefault();drop.classList.remove('hot');});});"
            + "drop.addEventListener('drop',function(ev){if(ev.dataTransfer&&ev.dataTransfer.files.length){f.files=ev.dataTransfer.files;show();}});"
            + "send.addEventListener('click',function(){if(!f.files.length)return;var fd=new FormData();for(var i=0;i<f.files.length;i++)fd.append('f',f.files[i]);"
            + "var x=new XMLHttpRequest();x.open('POST','/upload');send.disabled=true;prog.style.display='block';msg.textContent='';"
            + "x.upload.onprogress=function(e){if(e.lengthComputable){var p=Math.round(e.loaded/e.total*100);fill.style.width=p+'%';pct.textContent=p+'%';}};"
            + "x.onload=function(){prog.style.display='none';if(x.status==200){msg.className='row ok';msg.textContent='✓ Στάλθηκε στην τηλεόραση!';f.value='';show();}else if(x.status==507){msg.className='row err';msg.textContent='Ανεπαρκής χώρος στην τηλεόραση';send.disabled=false;}else{msg.className='row err';msg.textContent='Σφάλμα '+x.status;send.disabled=false;}};"
            + "x.onerror=function(){prog.style.display='none';msg.className='row err';msg.textContent='Σφάλμα σύνδεσης';send.disabled=false;};"
            + "x.send(fd);});"
            + "</script></body></html>";
    }
}
