package vn.pt78.offline.pro;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.view.View;
import android.widget.*;
import java.lang.reflect.Method;
import java.util.*;
import org.json.*;

/** Xếp loại tháng cho cả tổ; ghi vào khóa rating_yyyy_MM như màn hình hồ sơ. */
public final class XepLoaiTo {
    private static final String[] LOAI = {"—", "T", "Kh", "TB", "K"};
    private static final class Nguoi { String id, cu = ""; JSONObject d; CheckBox chon; Spinner loai; boolean cd, thieu; }

    private static SQLiteDatabase mo(Context c, int che) {
        return SQLiteDatabase.openDatabase(c.getDatabasePath("pt78_offline.db").getPath(), null, che);
    }
    private static List<Nguoi> doc(Context c) {
        List<Nguoi> r = new ArrayList<>();
        try (SQLiteDatabase db = mo(c, SQLiteDatabase.OPEN_READONLY);
             Cursor q = db.rawQuery("SELECT id, data_json FROM inmates ORDER BY full_name", null)) {
            while (q.moveToNext()) {
                Nguoi n = new Nguoi();
                n.id = q.getString(0);
                n.d = new JSONObject(q.getString(1));
                r.add(n);
            }
        } catch (android.database.SQLException | JSONException e) {
            Toast.makeText(c, "Không đọc được hồ sơ", Toast.LENGTH_LONG).show();
        }
        return r;
    }
    private static Spinner oChon(Context c, String[] m) {
        Spinner s = new Spinner(c);
        s.setAdapter(new ArrayAdapter<>(c, android.R.layout.simple_spinner_dropdown_item, m));
        return s;
    }

    private static String goi(Activity a, String ten, Class<?> kieuNam, Object d, Object nam, int ky) {
        try {
            Method f = a.getClass().getDeclaredMethod(ten, JSONObject.class, kieuNam, int.class);
            f.setAccessible(true);
            return (String) f.invoke(a, d, nam, ky);
        } catch (ReflectiveOperationException e) { NhacKyLuat.ghiLoi(e); return ""; }
    }

    /** Xếp loại quý: quý I gồm tháng 12 năm trước, tháng 1 và 2. */
    static void moQuy(final Activity a) {
        Calendar c = new GregorianCalendar();
        int thang = c.get(Calendar.MONTH) + 1;
        int nam = c.get(Calendar.YEAR) + (thang == 12 ? 1 : 0);
        int quy = thang == 12 || thang <= 2 ? 1 : thang / 3 + 1;
        boolean cuoiQuy = thang % 3 == 2 && c.get(Calendar.DAY_OF_MONTH) == c.getActualMaximum(Calendar.DAY_OF_MONTH);
        if (!cuoiQuy && --quy == 0) { quy = 4; nam--; }
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        final EditText ky = new EditText(a);
        ky.setText(quy + "/" + nam);
        l.addView(ky);
        Set<String> to = new TreeSet<>();
        for (Nguoi n : doc(a)) if (!n.d.optString("to_doi").isEmpty()) to.add(n.d.optString("to_doi"));
        List<String> m = new ArrayList<>(to);
        m.add(0, "Tất cả");
        final Spinner chonTo = oChon(a, m.toArray(new String[0]));
        l.addView(chonTo);
        new AlertDialog.Builder(a).setTitle("Kỳ quý (quý/năm) và tổ, đội").setView(l).setNegativeButton("Hủy", null)
            .setPositiveButton("Tiếp", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) {
                String s = ky.getText().toString().trim();
                if (!s.matches("[1-4]/20\\d\\d")) {
                    Toast.makeText(a, "Sai kỳ quý, ví dụ 4/2026", Toast.LENGTH_LONG).show();
                    return;
                }
                nhap(a, s.charAt(0) - '0', Integer.parseInt(s.substring(2)),
                        chonTo.getSelectedItemPosition() == 0 ? null : (String) chonTo.getSelectedItem(), true);
            } }).show();
    }

    /** Nhập lại xếp loại tháng cũ cho một người, từ tháng đến trại. */
    static void moCu(final Activity a) {
        final List<Nguoi> ds = doc(a);
        final List<String> ten = new ArrayList<>();
        for (Nguoi n : ds) ten.add(n.d.optString("ho_ten") + " - " + n.d.optString("shspn"));
        final AutoCompleteTextView o = new AutoCompleteTextView(a);
        o.setAdapter(new ArrayAdapter<>(a, android.R.layout.simple_dropdown_item_1line, ten));
        o.setThreshold(1);
        o.setHint("Gõ tên rồi chọn trong gợi ý");
        new AlertDialog.Builder(a).setTitle("Nhập xếp loại cũ").setView(o).setNegativeButton("Hủy", null)
            .setPositiveButton("Tiếp", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) {
                int i = ten.indexOf(o.getText().toString());
                if (i < 0) Toast.makeText(a, "Hãy chọn đúng tên trong gợi ý", Toast.LENGTH_LONG).show();
                else chonTuThang(a, ds.get(i));
            } }).show();
    }

    private static void chonTuThang(final Activity a, final Nguoi n) {
        final EditText tu = new EditText(a);
        tu.setHint("MM/yyyy");
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\d{1,2}/(\\d{1,2}/20\\d\\d)")
                .matcher(n.d.optString("ngay_den_trai").trim());
        if (m.matches()) tu.setText(m.group(1));
        new AlertDialog.Builder(a).setTitle("Nhập từ tháng (theo ngày đến trại)").setView(tu).setNegativeButton("Hủy", null)
            .setPositiveButton("Tiếp", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) {
                String s = tu.getText().toString().trim();
                if (!s.matches("(0?[1-9]|1[0-2])/20\\d\\d")) {
                    Toast.makeText(a, "Sai tháng, ví dụ 03/2025", Toast.LENGTH_LONG).show();
                    return;
                }
                String[] p = s.split("/");
                cacThang(a, n, Integer.parseInt(p[0]), Integer.parseInt(p[1]));
            } }).show();
    }

    private static void cacThang(final Activity a, final Nguoi n, int thang, int nam) {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        final Spinner chung = oChon(a, LOAI);
        l.addView(chung);
        Button dat = new Button(a);
        dat.setText("Đặt loại này cho các tháng còn trống");
        l.addView(dat);
        final Map<String, Spinner> o = new LinkedHashMap<>();
        final Map<String, String> cu = new HashMap<>();
        Calendar nay = new GregorianCalendar();
        int cuoi = nay.get(Calendar.YEAR) * 12 + nay.get(Calendar.MONTH);
        for (int k = nam * 12 + thang - 1; k <= cuoi; k++) {
            int y = k / 12, t = k % 12 + 1;
            String khoa = String.format(Locale.US, "rating_%d_%02d", y, t);
            String x = goi(a, "monthRatingSymbol", int.class, n.d, y, t);
            TextView nhan = new TextView(a);
            nhan.setText("Tháng " + t + "/" + y + ("CĐ".equals(x) ? " (chưa đủ ngày)" : ""));
            Spinner sp = oChon(a, LOAI);
            sp.setSelection(Math.max(0, Arrays.asList(LOAI).indexOf(x)));
            sp.setEnabled(!"CĐ".equals(x));
            l.addView(nhan);
            l.addView(sp);
            o.put(khoa, sp);
            cu.put(khoa, x);
        }
        dat.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            for (Spinner sp : o.values())
                if (sp.isEnabled() && sp.getSelectedItemPosition() == 0) sp.setSelection(chung.getSelectedItemPosition());
        }});
        ScrollView cuon = new ScrollView(a);
        cuon.addView(l);
        new AlertDialog.Builder(a).setTitle(n.d.optString("ho_ten")).setView(cuon).setCancelable(false)
            .setNegativeButton("Hủy", null)
            .setPositiveButton("Lưu", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) {
                try (SQLiteDatabase db = mo(a, SQLiteDatabase.OPEN_READWRITE)) {
                    int so = 0;
                    for (Map.Entry<String, Spinner> e : o.entrySet()) {
                        int i = e.getValue().getSelectedItemPosition();
                        if (!e.getValue().isEnabled() || i == 0 || LOAI[i].equals(cu.get(e.getKey()))) continue;
                        n.d.put(e.getKey(), LOAI[i]);
                        so++;
                    }
                    if (so > 0) {
                        ContentValues v = new ContentValues();
                        v.put("data_json", n.d.toString());
                        if (db.update("inmates", v, "id=?", new String[]{n.id}) != 1) so = 0;
                    }
                    Toast.makeText(a, "Đã lưu " + so + " tháng", Toast.LENGTH_LONG).show();
                } catch (android.database.SQLException | JSONException e) {
                    Toast.makeText(a, "Chưa lưu được", Toast.LENGTH_LONG).show();
                }
            } }).show();
    }

    static void mo(final Activity a) {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        final EditText ky = new EditText(a);
        Calendar c = new GregorianCalendar();
        // Trước ngày cuối tháng thì mặc định kỳ tháng trước
        if (c.get(Calendar.DAY_OF_MONTH) < c.getActualMaximum(Calendar.DAY_OF_MONTH)) c.add(Calendar.MONTH, -1);
        ky.setText(String.format(Locale.US, "%02d/%d", c.get(Calendar.MONTH) + 1, c.get(Calendar.YEAR)));
        l.addView(ky);
        Set<String> to = new TreeSet<>();
        for (Nguoi n : doc(a)) if (!n.d.optString("to_doi").isEmpty()) to.add(n.d.optString("to_doi"));
        List<String> m = new ArrayList<>(to);
        m.add(0, "Tất cả");
        final Spinner chonTo = oChon(a, m.toArray(new String[0]));
        l.addView(chonTo);
        new AlertDialog.Builder(a).setTitle("Kỳ tháng (MM/yyyy) và tổ, đội").setView(l).setNegativeButton("Hủy", null)
            .setPositiveButton("Tiếp", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) {
                String s = ky.getText().toString().trim();
                if (!s.matches("(0?[1-9]|1[0-2])/20\\d\\d")) {
                    Toast.makeText(a, "Sai kỳ tháng", Toast.LENGTH_LONG).show();
                    return;
                }
                String[] p = s.split("/");
                nhap(a, Integer.parseInt(p[0]), Integer.parseInt(p[1]),
                        chonTo.getSelectedItemPosition() == 0 ? null : (String) chonTo.getSelectedItem(), false);
            } }).show();
    }

    private static void nhap(final Activity a, final int thang, final int nam, String to, boolean quy) {
        // Khi xếp loại quý, biến thang là số quý
        final String khoa = quy ? "rating_q_" + nam + "_Q" + thang : String.format(Locale.US, "rating_%d_%02d", nam, thang);
        final List<Nguoi> ds = new ArrayList<>();
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        final Spinner chung = oChon(a, LOAI);
        l.addView(chung);
        Button dat = new Button(a);
        dat.setText("Đặt loại này cho người được đánh dấu (không đánh dấu: tất cả)");
        l.addView(dat);
        final EditText tenTo = new EditText(a);
        tenTo.setHint("Tên tổ, đội để gán cho người được đánh dấu");
        l.addView(tenTo);
        for (Nguoi n : doc(a)) {
            if (to != null && !to.equals(n.d.optString("to_doi"))) continue;
            String goiY, thangTrongQuy = "";
            if (quy) {
                int co = 0;
                for (int k = 0; k < 3; k++) {
                    int t = thang == 1 && k == 0 ? 12 : (thang - 1) * 3 + k;
                    String x = goi(a, "monthRatingSymbol", int.class, n.d, t == 12 ? nam - 1 : nam, t);
                    if (Arrays.asList(LOAI).indexOf(x) > 0) co++;
                    thangTrongQuy += "  T" + t + ": " + (x.isEmpty() ? "—" : x);
                }
                n.cu = n.d.optString(khoa);
                n.thieu = co < 2 && n.cu.isEmpty();
                goiY = n.thieu ? "" : goi(a, "quarterRatingSymbol", String.class, n.d, String.valueOf(nam), thang);
                if (n.thieu) thangTrongQuy += " (dưới 2 tháng)";
            } else {
                n.cu = goiY = goi(a, "monthRatingSymbol", int.class, n.d, nam, thang);
                n.cd = "CĐ".equals(n.cu);
            }
            n.chon = new CheckBox(a);
            n.chon.setText(n.d.optString("ho_ten") + " - " + n.d.optString("shspn") + (n.cd ? " (chưa đủ ngày)" : "")
                    + (quy ? "\n" + thangTrongQuy : ""));
            n.loai = oChon(a, LOAI);
            n.loai.setSelection(Math.max(0, Arrays.asList(LOAI).indexOf(goiY)));
            n.loai.setEnabled(!n.cd);
            l.addView(n.chon);
            l.addView(n.loai);
            ds.add(n);
        }
        dat.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            boolean co = false;
            for (Nguoi n : ds) co |= n.chon.isChecked();
            for (Nguoi n : ds)
                if (!n.cd && (co ? n.chon.isChecked() : !n.thieu)) n.loai.setSelection(chung.getSelectedItemPosition());
        }});
        ScrollView cuon = new ScrollView(a);
        cuon.addView(l);
        new AlertDialog.Builder(a).setTitle((quy ? "Quý " : "Tháng ") + thang + "/" + nam + " (" + ds.size() + " người)").setView(cuon)
            .setCancelable(false).setNegativeButton("Hủy", null)
            .setPositiveButton("Lưu", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) {
                luu(a, ds, khoa, tenTo.getText().toString().trim());
            } }).show();
    }

    private static void luu(Context c, List<Nguoi> ds, String khoa, String tenTo) {
        int so = 0;
        try (SQLiteDatabase db = mo(c, SQLiteDatabase.OPEN_READWRITE)) {
            db.beginTransaction();
            try {
                for (Nguoi n : ds) {
                    boolean doi = false;
                    int i = n.loai.getSelectedItemPosition();
                    // "—" không xóa kết quả đã có
                    if (!n.cd && i > 0 && !LOAI[i].equals(n.cu)) { n.d.put(khoa, LOAI[i]); doi = true; }
                    if (!tenTo.isEmpty() && n.chon.isChecked()) { n.d.put("to_doi", tenTo); doi = true; }
                    if (!doi) continue;
                    ContentValues v = new ContentValues();
                    v.put("data_json", n.d.toString());
                    so += db.update("inmates", v, "id=?", new String[]{n.id});
                }
                db.setTransactionSuccessful();
            } finally { db.endTransaction(); }
            Toast.makeText(c, "Đã lưu " + so + " hồ sơ", Toast.LENGTH_LONG).show();
        } catch (android.database.SQLException | JSONException e) {
            Toast.makeText(c, "Chưa lưu được, không hồ sơ nào thay đổi", Toast.LENGTH_LONG).show();
        }
    }
}
