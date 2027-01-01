package ir.rubi2drive;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.view.WindowManager;
import android.widget.*;
import java.io.*;
import java.net.*;
import org.json.*;

public class MainActivity extends Activity {
  static final int PART = 45 * 1024 * 1024;
  SharedPreferences p;
  JSONArray files;
  LinearLayout list;
  TextView status;
  EditText token;
  int saving = -1;
  boolean busy;

  interface Job { void run() throws Exception; }

  @Override public void onCreate(Bundle b) {
    super.onCreate(b);
    p = getSharedPreferences("r", 0);
    try { files = new JSONArray(p.getString("files", "[]")); } catch (JSONException e) { files = new JSONArray(); }
    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setPadding(32, 32, 32, 32);
    root.setFitsSystemWindows(true);
    token = new EditText(this);
    token.setHint("توکن بازوی روبیکا");
    token.setSingleLine();
    token.setText(p.getString("token", ""));
    root.addView(token);
    button(root, "اتصال (اول به بازو یک پیام بده)", () -> job(this::connect));
    button(root, "آپلود فایل", () -> {
      Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
      i.addCategory(Intent.CATEGORY_OPENABLE);
      i.setType("*/*");
      startActivityForResult(i, 1);
    });
    status = new TextView(this);
    root.addView(status);
    list = new LinearLayout(this);
    list.setOrientation(LinearLayout.VERTICAL);
    ScrollView s = new ScrollView(this);
    s.addView(list);
    root.addView(s);
    setContentView(root);
    refresh();
  }

  void button(LinearLayout to, String text, Runnable r) {
    Button b = new Button(this);
    b.setText(text);
    b.setAllCaps(false);
    b.setOnClickListener(v -> r.run());
    to.addView(b);
  }

  void say(String s) { runOnUiThread(() -> status.setText(s)); }

  void job(Job j) {
    if (busy) return;
    busy = true;
    p.edit().putString("token", token.getText().toString().trim()).apply();
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    new Thread(() -> {
      try { j.run(); } catch (Exception e) { say("خطا: " + e.getMessage()); }
      runOnUiThread(() -> {
        busy = false;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        refresh();
      });
    }).start();
  }

  void refresh() {
    list.removeAllViews();
    for (int n = files.length() - 1; n >= 0; n--) {
      final int i = n;
      JSONObject f = files.optJSONObject(i);
      button(list, f.optString("name") + "  (" + f.optLong("size") / 1024 + " KB)", () -> {
        if (busy) return;
        saving = i;
        Intent in = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        in.addCategory(Intent.CATEGORY_OPENABLE);
        in.setType("application/octet-stream");
        in.putExtra(Intent.EXTRA_TITLE, f.optString("name"));
        startActivityForResult(in, 2);
      });
    }
  }

  @Override protected void onActivityResult(int req, int res, Intent d) {
    if (res != RESULT_OK || d == null) return;
    Uri u = d.getData();
    if (req == 1) job(() -> upload(u));
    else job(() -> download(u, files.getJSONObject(saving)));
  }

  static String read(HttpURLConnection c) throws IOException {
    int code = c.getResponseCode();
    if (code != 200) throw new IOException("HTTP " + code);
    try (InputStream in = c.getInputStream()) {
      ByteArrayOutputStream o = new ByteArrayOutputStream();
      copy(in, o);
      return o.toString("UTF-8");
    }
  }

  static void copy(InputStream in, OutputStream o) throws IOException {
    byte[] b = new byte[65536];
    for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
  }

  static HttpURLConnection open(String url) throws IOException {
    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
    c.setConnectTimeout(30000);
    c.setReadTimeout(120000);
    return c;
  }

  static JSONObject data(String body) throws Exception {
    JSONObject o = new JSONObject(body);
    if (o.has("status") && !"OK".equals(o.optString("status"))) throw new IOException(body);
    return o.getJSONObject("data");
  }

  JSONObject api(String method, JSONObject body) throws Exception {
    HttpURLConnection c = open("https://botapi.rubika.ir/v3/" + p.getString("token", "") + "/" + method);
    c.setDoOutput(true);
    c.setRequestProperty("Content-Type", "application/json");
    try (OutputStream o = c.getOutputStream()) { o.write(body.toString().getBytes("UTF-8")); }
    return data(read(c));
  }

  void connect() throws Exception {
    JSONArray ups = api("getUpdates", new JSONObject().put("limit", 100)).getJSONArray("updates");
    for (int i = ups.length() - 1; i >= 0; i--) {
      String id = ups.getJSONObject(i).optString("chat_id");
      if (!id.isEmpty()) {
        p.edit().putString("chat", id).apply();
        say("وصل شد");
        return;
      }
    }
    say("پیامی پیدا نشد. به بازو پیام بده و دوباره بزن.");
  }

  void upload(Uri u) throws Exception {
    String chat = p.getString("chat", "");
    if (chat.isEmpty()) throw new IOException("اول اتصال را بزن");
    String name = "file";
    try (Cursor c = getContentResolver().query(u, null, null, null, null)) {
      if (c != null && c.moveToFirst()) name = c.getString(c.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME));
    }
    JSONArray parts = new JSONArray();
    long size = 0;
    File tmp = new File(getCacheDir(), "part");
    try (InputStream in = getContentResolver().openInputStream(u)) {
      byte[] b = new byte[65536];
      boolean more = true;
      while (more) {
        int got = 0;
        try (OutputStream o = new FileOutputStream(tmp)) {
          while (got < PART) {
            int n = in.read(b, 0, Math.min(b.length, PART - got));
            if (n < 0) { more = false; break; }
            o.write(b, 0, n);
            got += n;
          }
        }
        if (got == 0) break;
        say("آپلود تکه " + (parts.length() + 1) + " …");
        parts.put(send(chat, tmp));
        size += got;
      }
    } finally { tmp.delete(); }
    if (size == 0) throw new IOException("فایل خالی است");
    files.put(new JSONObject().put("name", name).put("size", size).put("parts", parts));
    p.edit().putString("files", files.toString()).apply();
    say("آپلود شد");
  }

  String send(String chat, File f) throws Exception {
    String url = api("requestSendFile", new JSONObject().put("type", "File")).getString("upload_url");
    String edge = "----r2d" + System.nanoTime();
    byte[] head = ("--" + edge + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"part.bin\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes("UTF-8");
    byte[] tail = ("\r\n--" + edge + "--\r\n").getBytes("UTF-8");
    HttpURLConnection c = open(url);
    c.setDoOutput(true);
    c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + edge);
    c.setFixedLengthStreamingMode(head.length + f.length() + tail.length);
    try (OutputStream o = c.getOutputStream(); InputStream in = new FileInputStream(f)) {
      o.write(head);
      copy(in, o);
      o.write(tail);
    }
    String id = data(read(c)).getString("file_id");
    api("sendFile", new JSONObject().put("chat_id", chat).put("file_id", id));
    return id;
  }

  void download(Uri u, JSONObject f) throws Exception {
    JSONArray parts = f.getJSONArray("parts");
    try (OutputStream o = getContentResolver().openOutputStream(u)) {
      for (int i = 0; i < parts.length(); i++) {
        say("دانلود تکه " + (i + 1) + " از " + parts.length());
        String url = api("getFile", new JSONObject().put("file_id", parts.getString(i))).getString("download_url");
        HttpURLConnection c = open(url);
        if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
        try (InputStream in = c.getInputStream()) { copy(in, o); }
      }
    }
    say("ذخیره شد");
  }
}
