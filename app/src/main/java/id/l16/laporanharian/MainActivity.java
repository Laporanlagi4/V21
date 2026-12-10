package id.l16.laporanharian;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ContentValues;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.print.PdfExporter;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintManager;
import android.provider.MediaStore;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.JsPromptResult;
import android.webkit.JsResult;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Locale;

/**
 * Pembungkus (WebView) untuk aplikasi Laporan Harian & Time Sheet.
 * Seluruh logika aplikasi ada di app/src/main/assets/index.html.
 * Jembatan JavaScript "AndroidApp":
 *   savePdf(nama, folder)  -> simpan PDF landscape langsung (tanpa dialog)
 *   savePdfP(nama, folder) -> simpan PDF portrait langsung
 *   saveFile(nama, mime, base64, folder) -> simpan Excel dll. ke Download/L16/<folder>
 *   hasFile(nama) / shareFiles(jsonNama) -> dipakai tombol Bagikan di History
 */
public class MainActivity extends Activity {

    private static final int REQ_FILE = 1001;

    private WebView web;
    private boolean pageReady = false;
    private String pendingFile = null;
    private ValueCallback<Uri[]> filePathCallback;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#050914"));
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setBuiltInZoomControls(false);
        s.setSupportZoom(false);
        s.setTextZoom(100);
        // WebView Android membulatkan font kecil ke minimal 8px -> teks PDF TS/ROB membesar dan keluar garis. Matikan batas itu.
        s.setMinimumFontSize(1);
        s.setMinimumLogicalFontSize(1);

        web.addJavascriptInterface(new Bridge(), "AndroidApp");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                pageReady = true;
                if (pendingFile != null) {
                    String x = pendingFile;
                    pendingFile = null;
                    deliverFile(x);
                }
            }
        });
        web.setWebChromeClient(new ChromeClient());
        web.loadUrl("file:///android_asset/index.html");
        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    /** Membuka file .l16 dari WhatsApp / pengelola file: isinya dikirim ke halaman untuk pratinjau pemulihan. */
    private void handleIntent(Intent intent) {
        if (intent == null || !Intent.ACTION_VIEW.equals(intent.getAction()) || intent.getData() == null) {
            return;
        }
        try {
            InputStream in = getContentResolver().openInputStream(intent.getData());
            if (in == null) {
                return;
            }
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            long total = 0;
            while ((n = in.read(buf)) > 0) {
                bo.write(buf, 0, n);
                total += n;
                if (total > 30L * 1024 * 1024) {
                    break;
                }
            }
            in.close();
            deliverFile(new String(bo.toByteArray(), "UTF-8"));
        } catch (Exception e) {
            toast("Gagal membuka file: " + e.getMessage());
        }
    }

    private void deliverFile(final String text) {
        if (!pageReady || web == null) {
            pendingFile = text;
            return;
        }
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (web != null) {
                    web.evaluateJavascript("window.__fileIn&&window.__fileIn(" + JSONObject.quote(text) + ")", null);
                }
            }
        });
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) {
            web.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_FILE) {
            if (filePathCallback != null) {
                Uri[] result = WebChromeClient.FileChooserParams.parseResult(resultCode, data);
                filePathCallback.onReceiveValue(result);
                filePathCallback = null;
            }
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    protected void onDestroy() {
        netStop();
        if (web != null) {
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }

    private void toast(final String msg) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                Toast.makeText(MainActivity.this, msg, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void pdfDone(final boolean ok) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (web != null) {
                    web.evaluateJavascript("window.__pdfDone&&window.__pdfDone(" + (ok ? "true" : "false") + ")", null);
                }
            }
        });
    }

    // ---------- Penyimpanan file & History ----------

    private static final String ROOT_FOLDER = "L16";
    private static final int MAX_STORED_FILES = 80;

    private File historyDir() {
        File d = new File(getFilesDir(), "history");
        if (!d.exists()) {
            d.mkdirs();
        }
        return d;
    }

    private static String safeName(String name) {
        String n = (name == null || name.length() == 0) ? "Laporan" : name;
        return n.replaceAll("[\\\\/:*?\"<>|]", "_");
    }

    private static String mimeOf(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.endsWith(".pdf")) {
            return "application/pdf";
        }
        if (n.endsWith(".xlsx")) {
            return "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
        }
        if (n.endsWith(".png")) {
            return "image/png";
        }
        if (n.endsWith(".txt")) {
            return "text/plain";
        }
        return "application/octet-stream";
    }

    private void trimStoredFiles() {
        File[] list = historyDir().listFiles();
        if (list == null || list.length <= MAX_STORED_FILES) {
            return;
        }
        Arrays.sort(list, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return Long.compare(a.lastModified(), b.lastModified());
            }
        });
        for (int i = 0; i < list.length - MAX_STORED_FILES; i++) {
            list[i].delete();
        }
    }

    /** Menyalin file ke Download/L16/<folder> lewat MediaStore (tanpa izin tambahan, Android 10+). */
    private boolean copyToDownloads(File src, String name, String mime, String folder) {
        try {
            String sub = (folder == null || folder.length() == 0) ? "" : "/" + safeName(folder);
            // Hapus salinan lama bernama sama, kalau tidak Android membuat "nama (1).xlsx" dan file lama yang terbuka.
            try {
                getContentResolver().delete(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                        MediaStore.Downloads.DISPLAY_NAME + "=? AND " + MediaStore.Downloads.RELATIVE_PATH + "=?",
                        new String[]{name, Environment.DIRECTORY_DOWNLOADS + "/" + ROOT_FOLDER + sub + "/"});
            } catch (Exception ignored) {
                // tidak boleh dihapus (mis. dibuat oleh instalasi lain); lanjut simpan
            }
            ContentValues v = new ContentValues();
            v.put(MediaStore.Downloads.DISPLAY_NAME, name);
            v.put(MediaStore.Downloads.MIME_TYPE, mime);
            v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + ROOT_FOLDER + sub);
            Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            if (uri == null) {
                return false;
            }
            OutputStream os = getContentResolver().openOutputStream(uri);
            if (os == null) {
                return false;
            }
            InputStream in = new FileInputStream(src);
            try {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    os.write(buf, 0, n);
                }
                os.flush();
            } finally {
                in.close();
                os.close();
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Simpan file ke penyimpanan aplikasi (untuk Bagikan) dan ke folder Download. */
    private void storeFile(File privateFile, String name, String mime, String folder) {
        boolean ok = copyToDownloads(privateFile, name, mime, folder);
        trimStoredFiles();
        String sub = (folder == null || folder.length() == 0) ? "" : "/" + folder;
        if (ok) {
            toast("Tersimpan di Download/" + ROOT_FOLDER + sub + ": " + name);
        } else {
            toast("File tersimpan di aplikasi, tetapi gagal disalin ke folder Download.");
        }
    }

    private void saveBase64(String name, String mime, String b64, String folder) {
        try {
            String fname = safeName(name);
            byte[] data = Base64.decode(b64, Base64.DEFAULT);
            File out = new File(historyDir(), fname);
            FileOutputStream fos = new FileOutputStream(out);
            try {
                fos.write(data);
                fos.flush();
            } finally {
                fos.close();
            }
            String m = (mime == null || mime.length() == 0) ? mimeOf(fname) : mime;
            storeFile(out, fname, m, folder);
        } catch (Exception e) {
            toast("Gagal menyimpan file: " + e.getMessage());
        }
    }

    private void printPdf(final String name, final String folder, final boolean landscape) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    String fname = safeName(name);
                    if (!fname.toLowerCase(Locale.ROOT).endsWith(".pdf")) {
                        fname = fname + ".pdf";
                    }
                    final String finalName = fname;
                    final File out = new File(historyDir(), finalName);
                    final String dir = folder;
                    PrintDocumentAdapter adapter = web.createPrintDocumentAdapter(finalName.replaceAll("(?i)\\.pdf$", ""));
                    PrintAttributes.MediaSize size = PrintAttributes.MediaSize.ISO_A4;
                    PrintAttributes attrs = new PrintAttributes.Builder()
                            .setMediaSize(landscape ? size.asLandscape() : size.asPortrait())
                            .setResolution(new PrintAttributes.Resolution("pdf", "pdf", 300, 300))
                            .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                            .build();
                    Toast.makeText(MainActivity.this, "Menyimpan PDF...", Toast.LENGTH_SHORT).show();
                    PdfExporter.export(adapter, attrs, out, new PdfExporter.Listener() {
                        @Override
                        public void onFinished(boolean ok, String message) {
                            if (ok) {
                                storeFile(out, finalName, "application/pdf", dir);
                                pdfDone(true);
                            } else {
                                toast("Gagal membuat PDF: " + message);
                                pdfDone(false);
                            }
                        }
                    });
                } catch (Exception e) {
                    toast("Gagal membuat PDF: " + e.getMessage());
                    pdfDone(false);
                }
            }
        });
    }

    /** Menghapus file terpilih (salinan privat + salinan di Download/L16/<folder>). */
    private void deleteFromDownloadsQ(String fname, String sub) {
        String rel = Environment.DIRECTORY_DOWNLOADS + "/" + ROOT_FOLDER + sub + "/";
        getContentResolver().delete(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                MediaStore.Downloads.DISPLAY_NAME + "=? AND " + MediaStore.Downloads.RELATIVE_PATH + "=?",
                new String[]{fname, rel});
    }

    private void deleteFiles(String json) {
        int count = 0;
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                String fname = safeName(o.optString("n", ""));
                String folder = o.optString("f", "");
                File f = new File(historyDir(), fname);
                if (f.exists() && f.delete()) {
                    count++;
                }
                try {
                    String sub = (folder.length() == 0) ? "" : "/" + safeName(folder);
                    deleteFromDownloadsQ(fname, sub);
                } catch (Exception ignored) {
                    // file Download mungkin dibuat ulang oleh sistem / tidak boleh dihapus; abaikan
                }
            }
        } catch (Exception e) {
            Toast.makeText(this, "Gagal menghapus: " + e.getMessage(), Toast.LENGTH_LONG).show();
            return;
        }
        Toast.makeText(this, "File terhapus", Toast.LENGTH_SHORT).show();
    }

    private void shareFiles(final String jsonNames) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONArray arr = new JSONArray(jsonNames);
                    ArrayList<Uri> uris = new ArrayList<Uri>();
                    boolean allPdf = true;
                    boolean allXlsx = true;
                    for (int i = 0; i < arr.length(); i++) {
                        String fname = safeName(arr.getString(i));
                        File f = new File(historyDir(), fname);
                        if (!f.exists()) {
                            continue;
                        }
                        uris.add(FileProvider.getUriForFile(MainActivity.this, getPackageName() + ".fileprovider", f));
                        String m = mimeOf(fname);
                        if (!m.equals("application/pdf")) {
                            allPdf = false;
                        }
                        if (!fname.toLowerCase(Locale.ROOT).endsWith(".xlsx")) {
                            allXlsx = false;
                        }
                    }
                    if (uris.isEmpty()) {
                        Toast.makeText(MainActivity.this, "File tidak ditemukan di perangkat. Download ulang lalu bagikan.", Toast.LENGTH_LONG).show();
                        return;
                    }
                    String type = allPdf ? "application/pdf"
                            : (allXlsx ? "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" : "*/*");
                    Intent intent;
                    if (uris.size() == 1) {
                        intent = new Intent(Intent.ACTION_SEND);
                        intent.putExtra(Intent.EXTRA_STREAM, uris.get(0));
                    } else {
                        intent = new Intent(Intent.ACTION_SEND_MULTIPLE);
                        intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
                    }
                    intent.setType(type);
                    ClipData clip = ClipData.newRawUri("files", uris.get(0));
                    for (int i = 1; i < uris.size(); i++) {
                        clip.addItem(new ClipData.Item(uris.get(i)));
                    }
                    intent.setClipData(clip);
                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(Intent.createChooser(intent, "Bagikan"));
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "Gagal membagikan: " + e.getMessage(), Toast.LENGTH_LONG).show();
                }
            }
        });
    }


    // ---------- Serah terima langsung lewat jaringan lokal (hotspot / Wi-Fi yang sama) ----------

    private static final int NET_PORT = 8716;
    private volatile String netId = "";
    private volatile String netName = "";
    private volatile ServerSocket netServer;

    private void netStart() {
        if (netServer != null) {
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    ServerSocket ss = new ServerSocket();
                    ss.setReuseAddress(true);
                    ss.bind(new InetSocketAddress(NET_PORT));
                    netServer = ss;
                    while (!ss.isClosed()) {
                        final Socket c = ss.accept();
                        new Thread(new Runnable() {
                            @Override
                            public void run() {
                                handleConn(c);
                            }
                        }).start();
                    }
                } catch (Exception e) {
                    netServer = null;
                }
            }
        }).start();
    }

    private void netStop() {
        try {
            if (netServer != null) {
                netServer.close();
            }
        } catch (Exception ignored) {
            // abaikan
        }
        netServer = null;
    }

    private static String readLine(InputStream in) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) >= 0) {
            if (b == '\n') {
                break;
            }
            if (b != '\r') {
                bo.write(b);
            }
            if (bo.size() > 8192) {
                break;
            }
        }
        if (b < 0 && bo.size() == 0) {
            return null;
        }
        return bo.toString("UTF-8");
    }

    private static void respond(OutputStream out, int code, String body) throws Exception {
        byte[] b = body.getBytes("UTF-8");
        String head = "HTTP/1.1 " + code + (code == 200 ? " OK" : " ERR") + "\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: " + b.length + "\r\nConnection: close\r\n\r\n";
        out.write(head.getBytes("UTF-8"));
        out.write(b);
        out.flush();
    }

    private void handleConn(Socket c) {
        try {
            c.setSoTimeout(15000);
            InputStream in = new BufferedInputStream(c.getInputStream());
            OutputStream out = c.getOutputStream();
            String req = readLine(in);
            if (req == null) {
                return;
            }
            int len = 0;
            String line;
            while ((line = readLine(in)) != null && line.length() > 0) {
                if (line.toLowerCase(Locale.ROOT).startsWith("content-length:")) {
                    len = Integer.parseInt(line.substring(15).trim());
                }
            }
            if (req.startsWith("GET /ping")) {
                JSONObject o = new JSONObject();
                o.put("app", "L16");
                o.put("id", netId);
                o.put("name", netName);
                respond(out, 200, o.toString());
            } else if (req.startsWith("POST /push") && len > 0 && len <= 30 * 1024 * 1024) {
                byte[] buf = new byte[len];
                int off = 0;
                while (off < len) {
                    int r = in.read(buf, off, len - off);
                    if (r < 0) {
                        break;
                    }
                    off += r;
                }
                if (off == len) {
                    final String body = new String(buf, "UTF-8");
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (web != null) {
                                web.evaluateJavascript("window.__netIn&&window.__netIn(" + JSONObject.quote(body) + ")", null);
                            }
                        }
                    });
                    respond(out, 200, "{\"ok\":true}");
                } else {
                    respond(out, 400, "{\"ok\":false}");
                }
            } else {
                respond(out, 404, "{}");
            }
        } catch (Exception ignored) {
            // koneksi putus / tidak valid; abaikan
        } finally {
            try {
                c.close();
            } catch (Exception ignored) {
                // abaikan
            }
        }
    }

    private void jsCallback(final String token, final String json) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (web != null) {
                    web.evaluateJavascript("window.__netCb&&window.__netCb(" + JSONObject.quote(token) + "," + JSONObject.quote(json) + ")", null);
                }
            }
        });
    }

    private JSONObject probe(String ip) {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(ip, NET_PORT), 500);
            s.setSoTimeout(1500);
            OutputStream out = s.getOutputStream();
            out.write("GET /ping HTTP/1.1\r\nHost: l16\r\nConnection: close\r\n\r\n".getBytes("UTF-8"));
            out.flush();
            InputStream in = new BufferedInputStream(s.getInputStream());
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[1024];
            int n;
            while ((n = in.read(buf)) > 0 && bo.size() < 4096) {
                bo.write(buf, 0, n);
            }
            String all = bo.toString("UTF-8");
            int i = all.indexOf("\r\n\r\n");
            if (i < 0) {
                return null;
            }
            JSONObject o = new JSONObject(all.substring(i + 4));
            if (!"L16".equals(o.optString("app"))) {
                return null;
            }
            o.put("ip", ip);
            return o;
        } catch (Exception e) {
            return null;
        } finally {
            try {
                s.close();
            } catch (Exception ignored) {
                // abaikan
            }
        }
    }

    private void netScan(final String token) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final Map<String, JSONObject> found = new LinkedHashMap<String, JSONObject>();
                try {
                    Set<String> self = new HashSet<String>();
                    ArrayList<String> prefixes = new ArrayList<String>();
                    Enumeration<NetworkInterface> en = NetworkInterface.getNetworkInterfaces();
                    while (en != null && en.hasMoreElements()) {
                        NetworkInterface ni = en.nextElement();
                        if (!ni.isUp() || ni.isLoopback()) {
                            continue;
                        }
                        String nm = ni.getName().toLowerCase(Locale.ROOT);
                        if (!(nm.startsWith("wlan") || nm.startsWith("ap") || nm.startsWith("swlan") || nm.startsWith("eth") || nm.startsWith("softap") || nm.startsWith("wl"))) {
                            continue;
                        }
                        for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                            InetAddress a = ia.getAddress();
                            if (a instanceof Inet4Address && a.isSiteLocalAddress()) {
                                String ip = a.getHostAddress();
                                self.add(ip);
                                String pre = ip.substring(0, ip.lastIndexOf('.') + 1);
                                if (!prefixes.contains(pre)) {
                                    prefixes.add(pre);
                                }
                            }
                        }
                    }
                    ExecutorService ex = Executors.newFixedThreadPool(48);
                    for (final String pre : prefixes) {
                        for (int i = 1; i <= 254; i++) {
                            final String ip = pre + i;
                            if (self.contains(ip)) {
                                continue;
                            }
                            ex.submit(new Runnable() {
                                @Override
                                public void run() {
                                    JSONObject o = probe(ip);
                                    if (o != null && !netId.equals(o.optString("id"))) {
                                        synchronized (found) {
                                            found.put(o.optString("id", ip), o);
                                        }
                                    }
                                }
                            });
                        }
                    }
                    ex.shutdown();
                    ex.awaitTermination(15, TimeUnit.SECONDS);
                } catch (Exception ignored) {
                    // hasil sebagian tetap dikirim
                }
                JSONArray arr = new JSONArray();
                synchronized (found) {
                    for (JSONObject o : found.values()) {
                        arr.put(o);
                    }
                }
                jsCallback(token, arr.toString());
            }
        }).start();
    }

    private void netSend(final String ip, final String body, final String token) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                Socket s = new Socket();
                boolean ok = false;
                String err = "";
                try {
                    s.connect(new InetSocketAddress(ip, NET_PORT), 3000);
                    s.setSoTimeout(15000);
                    byte[] b = body.getBytes("UTF-8");
                    OutputStream out = s.getOutputStream();
                    out.write(("POST /push HTTP/1.1\r\nHost: l16\r\nContent-Type: application/json\r\nContent-Length: " + b.length + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
                    out.write(b);
                    out.flush();
                    InputStream in = new BufferedInputStream(s.getInputStream());
                    String st = readLine(in);
                    ok = st != null && st.contains(" 200");
                } catch (Exception e) {
                    err = String.valueOf(e.getMessage());
                } finally {
                    try {
                        s.close();
                    } catch (Exception ignored) {
                        // abaikan
                    }
                }
                try {
                    JSONObject r = new JSONObject();
                    r.put("ok", ok);
                    r.put("err", err);
                    jsCallback(token, r.toString());
                } catch (Exception ignored) {
                    jsCallback(token, "{\"ok\":false}");
                }
            }
        }).start();
    }

    /** Jembatan JavaScript -> Android. Dipanggil dari thread latar, jadi UI dikerjakan lewat runOnUiThread. */
    public class Bridge {
        @JavascriptInterface
        public void savePdf(String name, String folder) {
            printPdf(name, folder, true);
        }

        @JavascriptInterface
        public void savePdfP(String name, String folder) {
            printPdf(name, folder, false);
        }

        @JavascriptInterface
        public void saveFile(String name, String mime, String base64, String folder) {
            saveBase64(name, mime, base64, folder);
        }

        @JavascriptInterface
        public boolean hasFile(String name) {
            return new File(historyDir(), safeName(name)).exists();
        }

        @JavascriptInterface
        public void shareFiles(String jsonNames) {
            MainActivity.this.shareFiles(jsonNames);
        }

        @JavascriptInterface
        public void deleteFiles(String json) {
            MainActivity.this.deleteFiles(json);
        }

        @JavascriptInterface
        public void netStart() {
            MainActivity.this.netStart();
        }

        @JavascriptInterface
        public void netInfo(String json) {
            try {
                JSONObject o = new JSONObject(json);
                netId = o.optString("id", "");
                netName = o.optString("name", "");
            } catch (Exception ignored) {
                // abaikan
            }
        }

        @JavascriptInterface
        public void netScan(String token) {
            MainActivity.this.netScan(token);
        }

        @JavascriptInterface
        public void netSend(String ip, String body, String token) {
            MainActivity.this.netSend(ip, body, token);
        }
    }

    /** Memunculkan alert/confirm/prompt JavaScript (WebView tidak menampilkannya secara bawaan) dan pemilih file. */
    private class ChromeClient extends WebChromeClient {

        @Override
        public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
            if (filePathCallback != null) {
                filePathCallback.onReceiveValue(null);
            }
            filePathCallback = callback;
            try {
                startActivityForResult(params.createIntent(), REQ_FILE);
            } catch (Exception e) {
                filePathCallback = null;
                return false;
            }
            return true;
        }

        @Override
        public boolean onJsAlert(WebView view, String url, String message, final JsResult result) {
            new AlertDialog.Builder(MainActivity.this)
                    .setMessage(message)
                    .setCancelable(false)
                    .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            result.confirm();
                        }
                    })
                    .show();
            return true;
        }

        @Override
        public boolean onJsConfirm(WebView view, String url, String message, final JsResult result) {
            new AlertDialog.Builder(MainActivity.this)
                    .setMessage(message)
                    .setCancelable(false)
                    .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            result.confirm();
                        }
                    })
                    .setNegativeButton(android.R.string.cancel, new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            result.cancel();
                        }
                    })
                    .show();
            return true;
        }

        @Override
        public boolean onJsPrompt(WebView view, String url, String message, String defaultValue, final JsPromptResult result) {
            final EditText input = new EditText(MainActivity.this);
            if (defaultValue != null) {
                input.setText(defaultValue);
            }
            new AlertDialog.Builder(MainActivity.this)
                    .setMessage(message)
                    .setView(input)
                    .setCancelable(false)
                    .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            result.confirm(input.getText().toString());
                        }
                    })
                    .setNegativeButton(android.R.string.cancel, new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            result.cancel();
                        }
                    })
                    .show();
            return true;
        }
    }
}
