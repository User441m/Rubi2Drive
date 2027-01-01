package ir.rubi2drive;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.*;
import android.view.*;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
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
  String query = "", cat = "همه";
  ProgressBar bar;
  static final String[] CATS = {"همه", "★", "عکس", "ویدیو", "صدا", "سند", "سایر"};

  interface Job { void run() throws Exception; }

  @Override public void onCreate(Bundle b) {
    super.onCreate(b);
    p = getSharedPreferences("r", 0);
    try { files = new JSONArray(p.getString("files", "[]")); } catch (JSONException e) { files = new JSONArray(); }
    LinearLayout root = column();
    root.setBackgroundColor(0xFF0F1020);
    root.setFitsSystemWindows(true);
    root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
    LinearLayout head = column();
    head.setPadding(48, 48, 48, 32);
    head.setBackground(shape(0xFF7C3AED, 0xFF2563EB));
    head.addView(label("☁️ Rubi2Drive", 28));
    status = label("فضای ابری تو روی روبیکا", 14);
    head.addView(status);
    bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
    bar.setIndeterminate(true);
    bar.setVisibility(View.GONE);
    head.addView(bar);
    root.addView(head);
    token = input("توکن بازوی روبیکا");
    token.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
    token.setText(p.getString("token", ""));
    LinearLayout settings = column();
    settings.addView(token);
    button(settings, "اتصال (اول به بازو پیام بده)", () -> job(this::connect));
    button(settings, "پشتیبان‌گیری از فهرست", () -> pick(Intent.ACTION_CREATE_DOCUMENT, 3));
    button(settings, "بازیابی فهرست", () -> pick(Intent.ACTION_OPEN_DOCUMENT, 4));
    settings.setVisibility(p.getString("chat", "").isEmpty() ? View.VISIBLE : View.GONE);
    button(root, "⚙️ تنظیمات", () -> settings.setVisibility(settings.getVisibility() == View.GONE ? View.VISIBLE : View.GONE));
    root.addView(settings);
    EditText search = input("🔍 جستجو");
    search.addTextChangedListener(new TextWatcher() {
      public void beforeTextChanged(CharSequence c, int a, int b, int d) {}
      public void onTextChanged(CharSequence c, int a, int b, int d) {}
      public void afterTextChanged(Editable e) { query = e.toString().toLowerCase(); refresh(); }
    });
    root.addView(search);
    LinearLayout chips = new LinearLayout(this);
    for (String c : CATS) button(chips, c, () -> { cat = c; refresh(); });
    HorizontalScrollView h = new HorizontalScrollView(this);
    h.addView(chips);
    root.addView(h);
    list = column();
    ScrollView sv = new ScrollView(this);
    sv.addView(list);
    root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
    button(root, "＋ آپلود فایل", () -> pick(Intent.ACTION_OPEN_DOCUMENT, 1));
    setContentView(root);
    refresh();
    onNewIntent(getIntent());
  }

  @Override protected void onNewIntent(Intent i) {
    Uri u = Intent.ACTION_SEND.equals(i.getAction()) ? i.getParcelableExtra(Intent.EXTRA_STREAM) : null;
    i.setAction(null);
    if (u != null) job(() -> upload(u));
  }

  void pick(String action, int code) {
    if (busy) return;
    Intent i = new Intent(action);
    i.addCategory(Intent.CATEGORY_OPENABLE);
    i.setType(code == 3 ? "application/json" : "*/*");
    if (code == 1) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
    if (code == 3) i.putExtra(Intent.EXTRA_TITLE, "rubi2drive-index.json");
    startActivityForResult(i, code);
  }

  LinearLayout column() {
    LinearLayout l = new LinearLayout(this);
    l.setOrientation(LinearLayout.VERTICAL);
    return l;
  }

  TextView label(String t, int sp) {
    TextView v = new TextView(this);
    v.setText(t);
    v.setTextSize(sp);
    v.setTextColor(Color.WHITE);
    return v;
  }

  EditText input(String hint) {
    EditText e = new EditText(this);
    e.setHint(hint);
    e.setSingleLine();
    e.setTextColor(Color.WHITE);
    e.setHintTextColor(Color.GRAY);
    e.setPadding(48, 32, 48, 32);
    return e;
  }

  GradientDrawable shape(int a, int b) {
    GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{a, b});
    g.setCornerRadius(48);
    return g;
  }

  Button button(LinearLayout to, String text, Runnable r) {
    Button b = new Button(this);
    b.setText(text);
    b.setAllCaps(false);
    b.setTextColor(Color.WHITE);
    b.setBackground(shape(0xFF312E81, 0xFF1E3A8A));
    b.setPadding(32, 16, 32, 16);
    b.setOnClickListener(v -> r.run());
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(to.getOrientation() == LinearLayout.VERTICAL ? -1 : -2, -2);
    lp.setMargins(16, 8, 16, 8);
    to.addView(b, lp);
    return b;
  }

  static String kind(String n) {
    String e = n.substring(n.lastIndexOf('.') + 1).toLowerCase();
    if (e.matches("jpe?g|png|gif|webp|heic")) return "عکس";
    if (e.matches("mp4|mkv|mov|avi|webm")) return "ویدیو";
    if (e.matches("mp3|m4a|ogg|wav|flac")) return "صدا";
    if (e.matches("pdf|docx?|xlsx?|pptx?|txt")) return "سند";
    return "سایر";
  }

  void save() { p.edit().putString("files", files.toString()).apply(); }

  void say(String s) { runOnUiThread(() -> status.setText(s)); }

  void job(Job j) {
    if (busy) return;
    busy = true;
    bar.setVisibility(View.VISIBLE);
    p.edit().putString("token", token.getText().toString().trim()).apply();
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    new Thread(() -> {
      try { j.run(); } catch (Exception e) { say("خطا: " + e.getMessage()); }
      runOnUiThread(() -> {
        busy = false;
        bar.setVisibility(View.GONE);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        refresh();
      });
    }).start();
  }

  void refresh() {
    list.removeAllViews();
    long total = 0;
    for (int n = files.length() - 1; n >= 0; n--) {
      final int i = n;
      JSONObject f = files.optJSONObject(i);
      String name = f.optString("name"), k = kind(name);
      total += f.optLong("size");
      boolean star = f.optBoolean("star");
      if (!name.toLowerCase().contains(query) || !(cat.equals("همه") || cat.equals(k) || (cat.equals("★") && star))) continue;
      button(list, (star ? "★ " : "") + name + "\n" + k + " • " + android.text.format.Formatter.formatFileSize(this, f.optLong("size")), () -> menu(i));
    }
    if (list.getChildCount() == 0) list.addView(label("\n   📂 فایلی نیست", 16));
    if (!busy && files.length() > 0) status.setText(files.length() + " فایل • " + android.text.format.Formatter.formatFileSize(this, total));
  }

  void menu(int i) {
    if (busy) return;
    JSONObject f = files.optJSONObject(i);
    new AlertDialog.Builder(this).setTitle(f.optString("name"))
      .setItems(new String[]{"دانلود", "تغییر نام", "ستاره", "حذف"}, (d, w) -> {
        if (w == 0) {
          saving = i;
          Intent in = new Intent(Intent.ACTION_CREATE_DOCUMENT);
          in.addCategory(Intent.CATEGORY_OPENABLE);
          in.setType("application/octet-stream");
          in.putExtra(Intent.EXTRA_TITLE, f.optString("name"));
          startActivityForResult(in, 2);
        } else if (w == 1) {
          EditText e = new EditText(this);
          e.setText(f.optString("name"));
          new AlertDialog.Builder(this).setView(e).setPositiveButton("ذخیره", (x, y) -> {
            try { f.put("name", e.getText().toString()); } catch (JSONException ignored) {}
            save(); refresh();
          }).show();
        } else if (w == 2) {
          try { f.put("star", !f.optBoolean("star")); } catch (JSONException ignored) {}
          save(); refresh();
        } else new AlertDialog.Builder(this).setMessage("حذف شود؟").setNegativeButton("نه", null)
          .setPositiveButton("بله", (x, y) -> job(() -> delete(i))).show();
      }).show();
  }

  void delete(int i) throws Exception {
    JSONObject f = files.getJSONObject(i);
    JSONArray m = f.optJSONArray("msgs");
    for (int n = 0; m != null && n < m.length(); n++)
      api("deleteMessage", new JSONObject().put("chat_id", p.getString("chat", "")).put("message_id", m.getString(n)));
    files.remove(i);
    save();
    say("حذف شد");
  }

  @Override protected void onActivityResult(int req, int res, Intent d) {
    if (res != RESULT_OK || d == null) return;
    Uri u = d.getData();
    ClipData many = d.getClipData();
    if (req == 1) job(() -> {
      if (many == null) upload(u);
      else for (int i = 0; i < many.getItemCount(); i++) upload(many.getItemAt(i).getUri());
    });
    else if (req == 2) job(() -> download(u, files.getJSONObject(saving)));
    else if (req == 3) job(() -> {
      try (OutputStream o = getContentResolver().openOutputStream(u)) { o.write(files.toString().getBytes("UTF-8")); }
      say("پشتیبان ذخیره شد");
    });
    else job(() -> {
      try (InputStream in = getContentResolver().openInputStream(u)) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        copy(in, o);
        files = new JSONArray(o.toString("UTF-8"));
        save();
        say("بازیابی شد");
      }
    });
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
    JSONArray parts = new JSONArray(), msgs = new JSONArray();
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
        parts.put(send(chat, tmp, msgs));
        size += got;
      }
    } finally { tmp.delete(); }
    if (size == 0) throw new IOException("فایل خالی است");
    files.put(new JSONObject().put("name", name).put("size", size).put("parts", parts).put("msgs", msgs));
    save();
    say("آپلود شد");
  }

  String send(String chat, File f, JSONArray msgs) throws Exception {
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
    msgs.put(api("sendFile", new JSONObject().put("chat_id", chat).put("file_id", id)).optString("message_id"));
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
