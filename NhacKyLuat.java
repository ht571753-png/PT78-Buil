package vn.pt78.offline.pro;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.view.*;
import android.widget.*;
import java.text.*;
import java.text.Normalizer;
import java.util.*;
import org.json.*;

public final class NhacKyLuat {
    private static final String[] HT = {"Khiển trách", "Cảnh cáo", "Giam buồng kỷ luật"};

    public static void khoiDong(final Activity a) {
        ungDung = a.getApplicationContext();
        BoCuc.gan(a);
        LichSu.cai(a);
        ThongBao.datLich(a.getApplicationContext());
        ThongBao.xinQuyen(a);
        a.getWindow().getDecorView().post(new Runnable() { public void run() {
            nhapLai(a);
            if (doc(a).length() > 0) ghiHoSo(a);
            nhacSaoLuu(a);
            if (!dong(a, true).isEmpty()) danhSach(a);
        }});
    }
    private static Runnable lamMoi;
    private static Activity manHinh;
    private static boolean daBaoLoi;

    /** Hiện lỗi đầu tiên khiến một hồ sơ "không tính được". */
    public static void ghiLoi(Throwable e) {
        if (daBaoLoi || manHinh == null) return;
        daBaoLoi = true;
        while (e.getCause() != null) e = e.getCause();
        final StringBuilder s = new StringBuilder(e.toString());
        StackTraceElement[] st = e.getStackTrace();
        for (int i = 0; i < st.length && i < 6; i++) s.append("\n").append(st[i]);
        new AlertDialog.Builder(manHinh).setTitle("Lỗi khi tính hồ sơ").setMessage(s).setNegativeButton("Đóng", null)
            .setPositiveButton("Sao chép", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) {
                ClipboardManager c = (ClipboardManager) manHinh.getSystemService(Context.CLIPBOARD_SERVICE);
                c.setPrimaryClip(ClipData.newPlainText("loi", s));
            } }).show();
    }
    static Context ungDung;

    /** Thay cho kết quả xét "đang thử thách" của ứng dụng gốc. */
    public static boolean dangThuThach(JSONObject d, boolean goc) {
        List<JSONObject> ds = cuaNguoi(d);
        if (!ds.isEmpty()) {
            for (JSONObject o : ds) if (!o.optBoolean("xong")) return true;
            return false;
        }
        String chu = Normalizer.normalize(d.optString("ky_luat"), Normalizer.Form.NFC).toLowerCase(new Locale("vi"));
        return goc || chu.matches("(?s).*(chưa|không)\\s+(được\\s+)?(công nhận\\s+)?(đã\\s+)?(cải tạo\\s+)?tiến bộ.*");
    }
    /** Các lần kỷ luật đã nhập của đúng người trong hồ sơ d. */
    static List<JSONObject> cuaNguoi(JSONObject d) {
        List<JSONObject> r = new ArrayList<>();
        if (ungDung == null) return r;
        String hoTen = d.optString("ho_ten").trim(), so = d.optString("shspn").trim();
        JSONArray a = doc(ungDung);
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (khop(o, hoTen, so)) r.add(o);
        }
        return r;
    }

    /** Mục kỷ luật trong màn hình "Nhắc việc & cảnh báo". */
    public static void muc(LinearLayout goc) {
        final Activity a = (Activity) goc.getContext();
        manHinh = a;
        daBaoLoi = false;
        nhapLai(a);
        final LinearLayout hop = new LinearLayout(a);
        hop.setOrientation(LinearLayout.VERTICAL);
        goc.addView(hop);
        lamMoi = new Runnable() { public void run() {
            hop.removeAllViews();
            final List<Object[]> ds = dong(a, false);
            TextView dau = new TextView(a);
            dau.setText("KỶ LUẬT - CÔNG NHẬN CẢI TẠO TIẾN BỘ (" + ds.size() + ")");
            dau.setTypeface(null, android.graphics.Typeface.BOLD);
            dau.setPadding(0, 24, 0, 8);
            hop.addView(dau);
            for (final Object[] d : ds) {
                TextView t = new TextView(a);
                t.setText((String) d[0]);
                t.setPadding(0, 16, 0, 16);
                t.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { sua(a, (Integer) d[1]); } });
                hop.addView(t);
            }
            Button them = new Button(a);
            them.setText("Thêm lần kỷ luật");
            them.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { nhap(a, -1); } });
            hop.addView(them);
            Button le = new Button(a);
            le.setText("Ngày lễ, nghỉ bù");
            le.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { ngayLe(a); } });
            hop.addView(le);
            Button vi = new Button(a);
            vi.setText("Vì sao chưa đủ điều kiện giảm án");
            vi.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { xemLyDo(a); } });
            hop.addView(vi);
        }};
        lamMoi.run();
    }
    private static boolean khop(JSONObject o, String hoTen, String so) {
        String ten = o.optString("ten").trim(), duoi = "";
        int c = ten.lastIndexOf(" - ");
        if (c >= 0) { duoi = ten.substring(c + 3).trim(); ten = ten.substring(0, c).trim(); }
        return ten.equalsIgnoreCase(hoTen)
                && (duoi.isEmpty() || duoi.equals("null") || so.isEmpty() || duoi.equals(so));
    }

    private static final String DAU = "[Theo dõi kỷ luật]", CUOI = "[Hết theo dõi]";

    /** Ghi các lần kỷ luật vào ô "Kỷ luật" của hồ sơ; chữ nhập tay được giữ nguyên. */
    private static void ghiHoSo(Context c) {
        JSONArray a = doc(c);
        Set<Integer> daKhop = new HashSet<>();
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(c.getDatabasePath("pt78_offline.db").getPath(), null, SQLiteDatabase.OPEN_READWRITE);
             Cursor q = db.rawQuery("SELECT id, data_json FROM inmates", null)) {
            while (q.moveToNext()) {
                JSONObject d = new JSONObject(q.getString(1));
                StringBuilder dong = new StringBuilder();
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.getJSONObject(i);
                    if (!khop(o, d.optString("ho_ten").trim(), d.optString("shspn").trim())) continue;
                    daKhop.add(i);
                    dong.append("\n- ").append(o.optString("hl")).append(": ").append(HT[o.optInt("ht")]);
                    if (!o.optString("ra").isEmpty()) dong.append(", ra buồng: ").append(o.optString("ra"));
                    if (!o.optString("hv").isEmpty()) dong.append(", hành vi: ").append(o.optString("hv").replace('\n', ' '));
                    dong.append(o.optBoolean("xong") ? ", đã công nhận cải tạo tiến bộ" : ", chưa công nhận cải tạo tiến bộ");
                }
                String cu = d.optString("ky_luat");
                int x = cu.indexOf(DAU), y = cu.indexOf(CUOI);
                String tay = x >= 0 && y > x ? (cu.substring(0, x) + cu.substring(y + CUOI.length())).trim() : cu.trim();
                String moi = dong.length() == 0 ? tay : (tay.isEmpty() ? "" : tay + "\n") + DAU + dong + "\n" + CUOI;
                if (moi.equals(cu.trim())) continue;
                d.put("ky_luat", moi);
                ContentValues v = new ContentValues();
                v.put("data_json", d.toString());
                db.update("inmates", v, "id=?", new String[]{q.getString(0)});
            }
            if (daKhop.size() < a.length())
                Toast.makeText(c, (a.length() - daKhop.size()) + " lần kỷ luật không khớp hồ sơ nào, kiểm tra lại họ tên", Toast.LENGTH_LONG).show();
        } catch (android.database.SQLException | JSONException e) {
            Toast.makeText(c, "Chưa ghi được vào ô Kỷ luật của hồ sơ", Toast.LENGTH_LONG).show();
        }
    }

    /** Sau khi khôi phục sao lưu: lấy lại danh sách kỷ luật từ ô "Kỷ luật" của hồ sơ. */
    private static void nhapLai(Context c) {
        if (!c.getDatabasePath("pt78_offline.db").exists()) return;
        JSONArray a = doc(c);
        int them = 0;
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(c.getDatabasePath("pt78_offline.db").getPath(), null, SQLiteDatabase.OPEN_READONLY);
             Cursor q = db.rawQuery("SELECT data_json FROM inmates", null)) {
            while (q.moveToNext()) {
                JSONObject d = new JSONObject(q.getString(0));
                String o = d.optString("ky_luat");
                int x = o.indexOf(DAU), y = o.indexOf(CUOI);
                if (x < 0 || y < x || !cuaNguoi(d).isEmpty()) continue;
                for (String dong : o.substring(x, y).split("\n")) {
                    String[] r = LuatGiamAn.docDong(dong);
                    if (r == null) continue;
                    a.put(new JSONObject().put("ten", d.optString("ho_ten").trim() + " - " + d.optString("shspn").trim())
                            .put("hl", r[0]).put("ht", Integer.parseInt(r[1])).put("ra", r[2]).put("hv", r[3]).put("xong", r[4].equals("1")));
                    them++;
                }
            }
        } catch (android.database.SQLException | JSONException e) {
            Toast.makeText(c, "Chưa đọc lại được dữ liệu kỷ luật từ hồ sơ", Toast.LENGTH_LONG).show();
            return;
        }
        if (them > 0) kho(c).edit().putString("ds", a.toString()).apply();
    }

    private static void nhacSaoLuu(final Activity a) {
        if (System.currentTimeMillis() - kho(a).getLong("sl", 0) < 7L * 86400000L) return;
        new AlertDialog.Builder(a).setTitle("Nhắc sao lưu")
            .setMessage("Đã hơn 7 ngày chưa xác nhận sao lưu. Vào Sao lưu / Khôi phục, sao lưu có mã hóa, rồi bấm \"Đã sao lưu\" ở lần nhắc sau.")
            .setNegativeButton("Để sau", null)
            .setPositiveButton("Đã sao lưu", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) {
                kho(a).edit().putLong("sl", System.currentTimeMillis()).apply(); } }).show();
    }

    private static void xemLyDo(Activity a) {
        StringBuilder s = new StringBuilder();
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(a.getDatabasePath("pt78_offline.db").getPath(), null, SQLiteDatabase.OPEN_READONLY);
             Cursor q = db.rawQuery("SELECT data_json FROM inmates", null)) {
            while (q.moveToNext()) {
                try {
                    JSONObject d = new JSONObject(q.getString(0));
                    if (LuatGiamAn.THOI_GIAN.equals(XetGiamAn.xet(a, d, new Date(), false)))
                        s.append(d.optString("ho_ten")).append(XetGiamAn.lyDo).append("\n\n");
                } catch (JSONException | RuntimeException e) {
                    ghiLoi(e);
                }
            }
        } catch (android.database.SQLException e) {
            s.append("Không đọc được hồ sơ");
        }
        new AlertDialog.Builder(a).setTitle("Đạt mốc thời gian, chưa đủ điều kiện")
            .setMessage(s.length() == 0 ? "Không có hồ sơ nào" : s).setPositiveButton("Đóng", null).show();
    }

    private static SharedPreferences kho(Context c) { return c.getSharedPreferences("pt78_kyluat", 0); }
    private static JSONArray doc(Context c) {
        try { return new JSONArray(kho(c).getString("ds", "[]")); }
        catch (JSONException e) { throw new IllegalStateException("Dữ liệu kỷ luật hỏng", e); }
    }
    private static void luu(Context c, JSONArray a) { kho(c).edit().putString("ds", a.toString()).apply(); ghiHoSo(c); if (lamMoi != null) lamMoi.run(); }
    private static Date ngay(String s) {
        SimpleDateFormat f = new SimpleDateFormat("dd/MM/yyyy", Locale.US);
        f.setLenient(false);
        try { return f.parse(s.trim()); } catch (ParseException e) { return null; }
    }
    private static String chu(Date d) { return new SimpleDateFormat("dd/MM/yyyy", Locale.US).format(d); }

    /** Mỗi người một dòng: {nội dung, vị trí bản ghi mới nhất}. */
    static List<Object[]> dong(Context c, boolean chiDenHan) {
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

    static void danhSach(final Activity a) {
        nhapLai(a);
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
        final EditText hv = o(a, l, new EditText(a), "Hành vi vi phạm", cu.optString("hv"));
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
                        .put("hl", hl.getText().toString().trim()).put("ra", r).put("hv", hv.getText().toString().trim())
                        .put("xong", i >= 0 && x.getJSONObject(i).optBoolean("xong"));
                    if (i < 0) x.put(o); else x.put(i, o);
                } catch (JSONException e) { throw new IllegalStateException(e); }
                luu(a, x);
            } }).show();
    }
    private static void ngayLe(final Activity a) {
        final EditText e = new EditText(a);
        e.setText(kho(a).getString("le", ""));
        e.setHint("01/01/2027, ...");
        new AlertDialog.Builder(a).setTitle("Ngày lễ, nghỉ bù").setView(e)
            .setPositiveButton("Lưu", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) {
                kho(a).edit().putString("le", e.getText().toString()).apply(); if (lamMoi != null) lamMoi.run(); } }).show();
    }
}
