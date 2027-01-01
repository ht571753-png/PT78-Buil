package vn.pt78.offline.pro;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.Toast;
import java.io.*;
import java.util.*;
import java.util.regex.*;
import java.util.zip.*;
import org.json.*;

/** Chọn phiếu .docx, cho xem lại, rồi chuyển sang màn hình hồ sơ của ứng dụng để lưu. */
public final class NhapPhieu extends Activity {
    static JSONObject cho;      // dữ liệu chờ đưa vào biểu mẫu
    static String capNhatId;    // null: hồ sơ mới

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE);
        if (b == null) startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/vnd.openxmlformats-officedocument.wordprocessingml.document"), 1);
    }
    private void dung(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); finish(); }

    private static String chu(String xml) {
        StringBuilder s = new StringBuilder();
        Matcher m = Pattern.compile("<w:t(?: [^>]*)?>([^<]*)</w:t>|<w:tab/>|<w:br/>|</w:p>").matcher(xml);
        while (m.find()) s.append(m.group(1) != null ? m.group(1) : m.group().equals("<w:tab/>") ? "  " : "\n");
        return s.toString().replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&amp;", "&");
    }
    private static List<String> dong(String xml) {
        List<String> r = new ArrayList<>();
        Matcher m = Pattern.compile("<w:tr[ >].*?</w:tr>|<w:p[ >].*?</w:p>", Pattern.DOTALL).matcher(xml);
        while (m.find()) {
            String x = m.group();
            if (x.startsWith("<w:tr")) {
                StringBuilder h = new StringBuilder();
                for (String o : x.split("</w:tc>")) if (o.contains("<w:tc"))
                    h.append(h.length() == 0 ? "" : " | ").append(chu(o).replace('\n', ' ').trim());
                r.add(h.toString());
            } else for (String s : chu(x).split("\n")) if (!s.trim().isEmpty()) r.add(s.trim());
        }
        return r;
    }
    @Override protected void onActivityResult(int ma, int kq, Intent i) {
        if (kq != RESULT_OK || i == null) { finish(); return; }
        try {
            String xml = null;
            try (ZipInputStream z = new ZipInputStream(getContentResolver().openInputStream(i.getData()))) {
                for (ZipEntry e; (e = z.getNextEntry()) != null; ) if (e.getName().equals("word/document.xml")) {
                    ByteArrayOutputStream b = new ByteArrayOutputStream();
                    byte[] dem = new byte[8192];
                    for (int n; (n = z.read(dem)) > 0; ) b.write(dem, 0, n);
                    xml = b.toString("UTF-8");
                }
            }
            if (xml == null) { dung("Tệp không phải Word .docx"); return; }
            Map<String, String> r = DocPhieu.doc(dong(xml));
            if (!r.containsKey("ho_ten")) { dung("Không đọc được họ tên, kiểm tra lại bản scan"); return; }
            xemLai(r);
        } catch (IOException | JSONException | android.database.SQLException e) { dung("Không đọc được: " + e.getMessage()); }
    }
    private void xemLai(Map<String, String> r) throws JSONException {
        JSONObject d = new JSONObject();
        String id = null;
        String so = r.containsKey("shspn") ? r.get("shspn") : "";
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(getDatabasePath("pt78_offline.db").getPath(), null, SQLiteDatabase.OPEN_READONLY);
             Cursor c = db.rawQuery("SELECT id, data_json FROM inmates", null)) {
            while (!so.isEmpty() && c.moveToNext()) {
                JSONObject x = new JSONObject(c.getString(1));
                if (so.equals(x.optString("shspn").trim())) { id = c.getString(0); d = x; break; }
            }
        }
        StringBuilder s = new StringBuilder(id == null ? "HỒ SƠ MỚI\n\n" : "ĐÃ CÓ SỐ HỒ SƠ NÀY, sẽ cập nhật. Các ô thay đổi:\n\n");
        for (Map.Entry<String, String> e : r.entrySet()) {
            String cu = d.optString(e.getKey());
            if (cu.equals(e.getValue())) continue;
            s.append(e.getKey()).append(": ");
            if (!cu.isEmpty()) s.append(cu).append("  →  ");
            s.append(e.getValue()).append("\n\n");
            d.put(e.getKey(), e.getValue());
        }
        final JSONObject du = d;
        final String ma = id;
        new AlertDialog.Builder(this).setTitle("Đối chiếu với phiếu giấy").setMessage(s).setCancelable(false)
            .setNegativeButton("Hủy", new DialogInterface.OnClickListener() { public void onClick(DialogInterface x, int w) { finish(); } })
            .setPositiveButton("Đưa vào hồ sơ", new DialogInterface.OnClickListener() { public void onClick(DialogInterface x, int w) {
                cho = du;
                capNhatId = ma;
                finish();
            } }).show();
    }
}
