package vn.pt78.offline.pro;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.os.*;
import android.provider.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;
import org.json.*;

/** Tải mẫu Word vào ứng dụng và xuất theo mẫu. */
public final class MauBieu extends Activity {
    private LinearLayout l;
    private EditText nguoi, thang, quy;

    private File thuMuc() { File f = new File(getFilesDir(), "mau"); f.mkdirs(); return f; }
    private void bao(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE);
        veLai();
    }
    private EditText o(String goiY) { EditText e = new EditText(this); e.setHint(goiY); l.addView(e); return e; }
    private Button nut(String ten, View.OnClickListener n) {
        Button b = new Button(this);
        b.setText(ten);
        b.setOnClickListener(n);
        l.addView(b);
        return b;
    }
    private void veLai() {
        l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(32, 64, 32, 32);
        nguoi = o("Họ tên hoặc tổ, đội (để trống: tất cả)");
        thang = o("Tháng MM/yyyy (nếu mẫu có xếp loại tháng)");
        quy = o("Quý q/yyyy (nếu mẫu có xếp loại quý)");
        nut("Tải mẫu mới (.docx)", new View.OnClickListener() { public void onClick(View v) {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("application/vnd.openxmlformats-officedocument.wordprocessingml.document"), 1);
        }});
        for (final File f : thuMuc().listFiles()) {
            Button b = nut("Xuất: " + f.getName(), new View.OnClickListener() { public void onClick(View v) { xuat(f); } });
            b.setOnLongClickListener(new View.OnLongClickListener() { public boolean onLongClick(View v) {
                new AlertDialog.Builder(MauBieu.this).setMessage("Xóa mẫu " + f.getName() + "?").setNegativeButton("Không", null)
                    .setPositiveButton("Xóa", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) {
                        f.delete(); veLai(); } }).show();
                return true;
            }});
        }
        ScrollView s = new ScrollView(this);
        s.addView(l);
        setContentView(s);
    }
    @Override protected void onActivityResult(int ma, int kq, Intent i) {
        if (ma != 1 || kq != RESULT_OK || i == null) return;
        Uri u = i.getData();
        String ten = "mau.docx";
        try (Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) ten = c.getString(0).replaceAll("[/\\\\]", "_");
        }
        try (InputStream v = getContentResolver().openInputStream(u);
             OutputStream r = new FileOutputStream(new File(thuMuc(), ten))) {
            byte[] dem = new byte[8192];
            for (int n; (n = v.read(dem)) > 0; ) r.write(dem, 0, n);
        } catch (IOException e) { bao("Chưa tải được mẫu"); }
        veLai();
    }
    private List<Map<String, String>> duLieu() throws JSONException {
        String loc = nguoi.getText().toString().trim();
        String[] t = thang.getText().toString().trim().split("/"), q = quy.getText().toString().trim().split("/");
        List<Map<String, String>> ds = new ArrayList<>();
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(getDatabasePath("pt78_offline.db").getPath(), null, SQLiteDatabase.OPEN_READONLY);
             Cursor c = db.rawQuery("SELECT data_json FROM inmates ORDER BY full_name", null)) {
            while (c.moveToNext()) {
                JSONObject d = new JSONObject(c.getString(0));
                if (!loc.isEmpty() && !loc.equalsIgnoreCase(d.optString("ho_ten")) && !loc.equalsIgnoreCase(d.optString("to_doi"))) continue;
                Map<String, String> v = new HashMap<>();
                for (String k : ("ho_ten,shspn,ngay_sinh,que_quan,noi_thuong_tru,dan_toc,cccd,to_doi,toi_danh,an_phat,"
                        + "ban_an_so,ban_an_ngay,ban_an_tand,ngay_bat,ngay_den_trai,ky_luat,khen_thuong").split(",")) v.put(k, "");
                for (Iterator<String> k = d.keys(); k.hasNext(); ) { String x = k.next(); v.put(x, d.optString(x)); }
                v.put("stt", String.valueOf(ds.size() + 1));
                v.put("ngay_in", new SimpleDateFormat("dd/MM/yyyy", Locale.US).format(new Date()));
                v.put("thang", thang.getText().toString().trim());
                v.put("quy", quy.getText().toString().trim());
                // Chỉ lấy xếp loại đã lưu
                v.put("xep_loai_thang", t.length == 2 && t[0].matches("\\d{1,2}")
                        ? d.optString("rating_" + t[1] + "_" + (t[0].length() == 1 ? "0" : "") + t[0]) : "");
                v.put("xep_loai_quy", q.length == 2 ? d.optString("rating_q_" + q[1] + "_Q" + q[0]) : "");
                ds.add(v);
            }
        }
        return ds;
    }
    private void xuat(File mau) {
        try {
            List<Map<String, String>> ds = duLieu();
            if (ds.isEmpty()) { bao("Không có hồ sơ phù hợp"); return; }
            byte[] kq;
            try (InputStream v = new FileInputStream(mau)) { kq = MauWord.tao(v, ds); }
            final byte[] du = kq;
            final String ten = "PT78-" + mau.getName();
            new AlertDialog.Builder(this).setMessage(ds.size() + " người. Tệp xuất ra KHÔNG mã hóa, dùng xong hãy xóa.")
                .setNegativeButton("Hủy", null)
                .setPositiveButton("Lưu", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) { luu(ten, du); } })
                .show();
        } catch (IOException | JSONException | android.database.SQLException e) {
            bao("Chưa xuất được: " + e.getMessage());
        }
    }
    private void luu(String ten, byte[] du) {
        try {
            OutputStream ra;
            String noi = "thư mục Tải xuống";
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, ten);
                v.put(MediaStore.MediaColumns.MIME_TYPE, "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
                Uri u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (u == null) throw new IOException("Không tạo được tệp");
                ra = getContentResolver().openOutputStream(u);
            } else {
                File f = new File(getExternalFilesDir(null), ten);
                noi = f.getPath();
                ra = new FileOutputStream(f);
            }
            try (OutputStream o = ra) { o.write(du); }
            bao("Đã lưu vào " + noi);
        } catch (IOException e) { bao("Chưa lưu được: " + e.getMessage()); }
    }
}
