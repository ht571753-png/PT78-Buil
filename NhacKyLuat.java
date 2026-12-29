package vn.pt78.offline.pro;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.view.*;
import android.widget.*;
import java.text.*;
import java.util.*;
import org.json.*;

public final class NhacKyLuat {
    private static final String[] HT = {"Khiển trách", "Cảnh cáo", "Giam buồng kỷ luật"};

    public static void khoiDong(final Activity a) {
        a.getWindow().getDecorView().post(new Runnable() { public void run() {
            Button b = new Button(a);
            b.setText("Nhắc kỷ luật");
            b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { danhSach(a); } });
            android.widget.FrameLayout.LayoutParams p = new android.widget.FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
            p.setMargins(0, 0, 24, 160);
            a.addContentView(b, p);
            if (!dong(a, true).isEmpty()) danhSach(a);
        }});
    }
    private static SharedPreferences kho(Context c) { return c.getSharedPreferences("pt78_kyluat", 0); }
    private static JSONArray doc(Context c) {
        try { return new JSONArray(kho(c).getString("ds", "[]")); }
        catch (JSONException e) { throw new IllegalStateException("Dữ liệu kỷ luật hỏng", e); }
    }
    private static void luu(Context c, JSONArray a) { kho(c).edit().putString("ds", a.toString()).apply(); }
    private static Date ngay(String s) {
        SimpleDateFormat f = new SimpleDateFormat("dd/MM/yyyy", Locale.US);
        f.setLenient(false);
        try { return f.parse(s.trim()); } catch (ParseException e) { return null; }
    }
    private static String chu(Date d) { return new SimpleDateFormat("dd/MM/yyyy", Locale.US).format(d); }

    /** Mỗi người một dòng: {nội dung, vị trí bản ghi mới nhất}. */
    private static List<Object[]> dong(Context c, boolean chiDenHan) {
        JSONArray a = doc(c);
        Set<Date> le = new HashSet<>();
        for (String s : kho(c).getString("le", "").split("[,; ]+")) if (ngay(s) != null) le.add(ngay(s));
        Map<String, List<HanThuThach.KL>> nguoi = new LinkedHashMap<>();
        Map<String, Integer> cuoi = new HashMap<>();
        List<Integer> thuTu = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) thuTu.add(i);
        final JSONArray g = a;
        Collections.sort(thuTu, new Comparator<Integer>() { public int compare(Integer x, Integer y) {
            return ngay(g.optJSONObject(x).optString("hl")).compareTo(ngay(g.optJSONObject(y).optString("hl")));
        }});
        for (int i : thuTu) {
            JSONObject o = a.optJSONObject(i);
            HanThuThach.KL k = new HanThuThach.KL();
            k.hinhThuc = o.optInt("ht");
            k.hieuLuc = ngay(o.optString("hl"));
            k.raBuong = ngay(o.optString("ra"));
            k.daCongNhan = o.optBoolean("xong");
            String ten = o.optString("ten");
            if (!nguoi.containsKey(ten)) nguoi.put(ten, new ArrayList<HanThuThach.KL>());
            nguoi.get(ten).add(k);
            cuoi.put(ten, i);
        }
        Date nay = ngay(chu(new Date()));
        List<Object[]> kq = new ArrayList<>();
        for (String ten : nguoi.keySet()) {
            if (a.optJSONObject(cuoi.get(ten)).optBoolean("xong")) continue;
            Date het = HanThuThach.hetHan(nguoi.get(ten));
            String s;
            if (het == null) {
                if (chiDenHan) continue;
                s = "Chưa nhập ngày ra buồng kỷ luật";
            } else {
                if (chiDenHan && nay.before(HanThuThach.ngayLamHoSo(het, le))) continue;
                Date han = HanThuThach.hanQuyetDinh(het, le);
                s = nay.before(HanThuThach.ngayLamHoSo(het, le)) ? "Đang thử thách đến " + chu(het)
                        : nay.before(het) ? "LẬP HỒ SƠ, hết thử thách " + chu(het)
                        : (nay.after(han) ? "QUÁ HẠN" : "ĐẾN HẠN") + " quyết định (hạn " + chu(han) + ", hiệu lực " + chu(het) + ")";
            }
            kq.add(new Object[]{ten + "\n" + s, cuoi.get(ten)});
        }
        return kq;
    }

    private static void danhSach(final Activity a) {
        final List<Object[]> ds = dong(a, false);
        String[] m = new String[ds.size()];
        for (int i = 0; i < m.length; i++) m[i] = (String) ds.get(i)[0];
        new AlertDialog.Builder(a).setTitle("Theo dõi cải tạo tiến bộ (chạm để xử lý)")
            .setItems(m, new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) {
                sua(a, (Integer) ds.get(w)[1]); } })
            .setPositiveButton("Thêm", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) { nhap(a, -1); } })
            .setNeutralButton("Ngày lễ", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) { ngayLe(a); } })
            .setNegativeButton("Đóng", null).show();
    }
    private static void sua(final Activity a, final int i) {
        new AlertDialog.Builder(a).setItems(new String[]{"Đã có quyết định công nhận tiến bộ", "Sửa / nhập ngày ra buồng", "Xóa lần kỷ luật này"},
            new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) {
                if (w == 1) { nhap(a, i); return; }
                JSONArray x = doc(a);
                if (w == 2) x.remove(i);
                else try { x.getJSONObject(i).put("xong", true); } catch (JSONException e) { throw new IllegalStateException(e); }
                luu(a, x);
                danhSach(a);
            } }).show();
    }
    private static EditText o(Activity a, LinearLayout l, EditText e, String goiY, String giaTri) {
        e.setHint(goiY);
        e.setText(giaTri);
        l.addView(e);
        return e;
    }
    private static List<String> phamNhan(Context c) {
        List<String> r = new ArrayList<>();
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(c.getDatabasePath("pt78_offline.db").getPath(), null, SQLiteDatabase.OPEN_READONLY);
             Cursor q = db.rawQuery("SELECT full_name, shspn FROM inmates", null)) {
            while (q.moveToNext()) r.add(q.getString(0) + " - " + q.getString(1));
        } catch (android.database.SQLException e) {
            Toast.makeText(c, "Không đọc được danh sách, hãy gõ tên", Toast.LENGTH_SHORT).show();
        }
        return r;
    }
    private static void nhap(final Activity a, final int i) {
        JSONObject cu = i < 0 ? new JSONObject() : doc(a).optJSONObject(i);
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        AutoCompleteTextView t = new AutoCompleteTextView(a);
        t.setAdapter(new ArrayAdapter<>(a, android.R.layout.simple_dropdown_item_1line, phamNhan(a)));
        t.setThreshold(1);
        final EditText ten = o(a, l, t, "Họ tên - số hồ sơ", cu.optString("ten"));
        final Spinner ht = new Spinner(a);
        ht.setAdapter(new ArrayAdapter<>(a, android.R.layout.simple_spinner_dropdown_item, HT));
        ht.setSelection(cu.optInt("ht"));
        l.addView(ht);
        final EditText hl = o(a, l, new EditText(a), "Ngày quyết định có hiệu lực dd/MM/yyyy", cu.optString("hl"));
        final EditText ra = o(a, l, new EditText(a), "Ngày ra buồng kỷ luật (nếu có)", cu.optString("ra"));
        new AlertDialog.Builder(a).setTitle("Lần kỷ luật").setView(l).setNegativeButton("Hủy", null)
            .setPositiveButton("Lưu", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) {
                String n = ten.getText().toString().trim(), r = ra.getText().toString().trim();
                if (n.isEmpty() || ngay(hl.getText().toString()) == null || (!r.isEmpty() && ngay(r) == null)) {
                    Toast.makeText(a, "Chưa lưu: thiếu tên hoặc sai ngày", Toast.LENGTH_LONG).show();
                    return;
                }
                JSONArray x = doc(a);
                try {
                    JSONObject o = new JSONObject().put("ten", n).put("ht", ht.getSelectedItemPosition())
                        .put("hl", hl.getText().toString().trim()).put("ra", r);
                    if (i < 0) x.put(o); else x.put(i, o);
                } catch (JSONException e) { throw new IllegalStateException(e); }
                luu(a, x);
                danhSach(a);
            } }).show();
    }
    private static void ngayLe(final Activity a) {
        final EditText e = new EditText(a);
        e.setText(kho(a).getString("le", ""));
        e.setHint("01/01/2027, ...");
        new AlertDialog.Builder(a).setTitle("Ngày lễ, nghỉ bù").setView(e)
            .setPositiveButton("Lưu", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) {
                kho(a).edit().putString("le", e.getText().toString()).apply(); } }).show();
    }
}
