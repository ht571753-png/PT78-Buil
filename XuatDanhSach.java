package vn.pt78.offline.pro;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.os.Build;
import android.print.PrintManager;
import android.provider.MediaStore;
import android.view.View;
import android.webkit.*;
import android.widget.*;
import java.io.*;
import java.lang.reflect.Method;
import java.util.*;
import org.json.*;

/** Chọn cột, xem trước, in/PDF hoặc lưu Word, Excel (CSV). */
public final class XuatDanhSach {
    // khóa bắt đầu bằng "@" là cột xếp loại
    private static final String[][] COT = {
        {"shspn", "Số hồ sơ"}, {"ngay_sinh", "Ngày sinh"}, {"que_quan", "Quê quán"}, {"noi_thuong_tru", "Địa chỉ thường trú"},
        {"dan_toc", "Dân tộc"}, {"cccd", "Số CCCD"}, {"to_doi", "Tổ, đội"}, {"toi_danh", "Tội danh"}, {"an_phat", "Án phạt"},
        {"ban_an_so", "Số bản án"}, {"ban_an_ngay", "Ngày bản án"}, {"ban_an_tand", "Tòa án xét xử"},
        {"ngay_bat", "Ngày bắt"}, {"@o", "Án đã ở"}, {"@con", "Án còn lại"}, {"@giam", "Án đã giảm"}, {"ngay_den_trai", "Ngày đến trại"}, {"ky_luat", "Kỷ luật"},
        {"@thang", "Xếp loại tháng"}, {"@quy", "Xếp loại quý"}};
    private static WebView dangIn;  // giữ tham chiếu trong lúc in

    static void mo(final Activity a) {
        final String[] ten = new String[COT.length];
        for (int i = 0; i < ten.length; i++) ten[i] = COT[i][1];
        final boolean[] chon = new boolean[COT.length];
        chon[0] = true;
        new AlertDialog.Builder(a).setTitle("Chọn nội dung (luôn có họ tên)")
            .setMultiChoiceItems(ten, chon, new DialogInterface.OnMultiChoiceClickListener() {
                public void onClick(DialogInterface d, int w, boolean c) { chon[w] = c; } })
            .setNegativeButton("Hủy", null)
            .setPositiveButton("Tiếp", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) { ky(a, chon); } })
            .show();
    }
    private static EditText o(Activity a, LinearLayout l, String goiY, String giaTri) {
        EditText e = new EditText(a);
        e.setHint(goiY);
        e.setText(giaTri);
        l.addView(e);
        return e;
    }
    private static void ky(final Activity a, final boolean[] chon) {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        Calendar c = new GregorianCalendar();
        int t = c.get(Calendar.MONTH) + 1, y = c.get(Calendar.YEAR);
        final EditText td = o(a, l, "Tiêu đề", "DANH SÁCH PHẠM NHÂN");
        final EditText thang = o(a, l, "Tháng MM/yyyy", t + "/" + y);
        final EditText quy = o(a, l, "Quý q/yyyy", (t == 12 ? 1 : t <= 2 ? 1 : t / 3 + 1) + "/" + (t == 12 ? y + 1 : y));
        final EditText to = o(a, l, "Tổ, đội (để trống: tất cả)", "");
        new AlertDialog.Builder(a).setTitle("Kỳ và phạm vi").setView(l).setNegativeButton("Hủy", null)
            .setPositiveButton("Xem", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) {
                String m = thang.getText().toString().trim(), q = quy.getText().toString().trim();
                if (!m.matches("(0?[1-9]|1[0-2])/20\\d\\d") || !q.matches("[1-4]/20\\d\\d")) {
                    Toast.makeText(a, "Sai tháng hoặc quý", Toast.LENGTH_LONG).show();
                    return;
                }
                xem(a, td.getText().toString(), bang(a, chon, m, q, to.getText().toString().trim()), chon, m, q);
            } }).show();
    }
    private static String xepLoai(Activity a, String ten, Class<?> kieu, JSONObject d, Object nam, int ky) {
        try {
            Method f = a.getClass().getDeclaredMethod(ten, JSONObject.class, kieu, int.class);
            f.setAccessible(true);
            return (String) f.invoke(a, d, nam, ky);
        } catch (ReflectiveOperationException e) { return "Lỗi"; }
    }
    private static Object goiHoSo(Activity a, String ten, JSONObject d) throws ReflectiveOperationException {
        Method f = a.getClass().getDeclaredMethod(ten, JSONObject.class);
        f.setAccessible(true);
        return f.invoke(a, d);
    }
    private static Calendar cong(Date d, int thang) {
        Calendar c = new GregorianCalendar();
        c.setTime(d);
        c.add(Calendar.MONTH, thang);
        return c;
    }
    /** Khoảng cách theo lịch, dạng "2 năm 3 tháng 5 ngày". */
    static String khoang(Date tu, Date den) {
        int t = 0;
        while (!cong(tu, t + 1).getTime().after(den)) t++;
        long ngay = Math.round((den.getTime() - cong(tu, t).getTimeInMillis()) / 86400000d);
        return chu(t / 12, t % 12, (int) ngay);
    }
    private static String chu(int nam, int thang, int ngay) {
        String s = (nam > 0 ? nam + " năm " : "") + (thang > 0 ? thang + " tháng " : "") + (ngay > 0 ? ngay + " ngày" : "");
        return s.isEmpty() ? "0" : s.trim();
    }
    /** Án đã ở, còn lại (đã trừ giảm), đã giảm; tính đến hôm nay. */
    private static String thoiHan(Activity a, String cot, JSONObject d) {
        try {
            if (cot.equals("@giam")) {
                int[] g = (int[]) goiHoSo(a, "reducedYMDFromRecord", d);
                return chu(g[0], g[1], g[2]);
            }
            Calendar c = new GregorianCalendar();
            Date nay = new GregorianCalendar(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).getTime();
            Date dau = (Date) goiHoSo(a, "sentenceStartDate", d);
            if (dau == null) return "Thiếu ngày bắt";
            if (cot.equals("@o")) {
                Date het = (Date) goiHoSo(a, "calculateEndDate", d);
                Date den = het != null && het.before(nay) ? het : nay;
                return den.before(dau) ? "Kiểm tra ngày bắt" : khoang(dau, den);
            }
            if (d.optString("an_phat").toLowerCase(new Locale("vi")).contains("chung thân")) return "Chung thân";
            Date het = (Date) goiHoSo(a, "calculateEndDate", d);
            if (het == null) return "Không tính được";
            return het.after(nay) ? khoang(nay, het) : "Đã hết hạn";
        } catch (ReflectiveOperationException e) { return "Lỗi"; }
    }
    private static List<String[]> bang(Activity a, boolean[] chon, String m, String q, String to) {
        String[] tm = m.split("/"), tq = q.split("/");
        List<String[]> r = new ArrayList<>();
        List<String> dau = new ArrayList<>(Arrays.asList("STT", "Họ tên"));
        for (int i = 0; i < COT.length; i++)
            if (chon[i]) dau.add(COT[i][1] + (COT[i][0].equals("@thang") ? " " + m : COT[i][0].equals("@quy") ? " " + q : ""));
        r.add(dau.toArray(new String[0]));
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(a.getDatabasePath("pt78_offline.db").getPath(), null, SQLiteDatabase.OPEN_READONLY);
             Cursor cs = db.rawQuery("SELECT data_json FROM inmates ORDER BY full_name", null)) {
            while (cs.moveToNext()) {
                JSONObject d = new JSONObject(cs.getString(0));
                if (!to.isEmpty() && !to.equalsIgnoreCase(d.optString("to_doi"))) continue;
                List<String> h = new ArrayList<>(Arrays.asList(String.valueOf(r.size()), d.optString("ho_ten")));
                for (int i = 0; i < COT.length; i++) {
                    if (!chon[i]) continue;
                    String k = COT[i][0];
                    h.add(k.equals("@thang") ? xepLoai(a, "monthRatingSymbol", int.class, d, Integer.parseInt(tm[1]), Integer.parseInt(tm[0]))
                            : k.equals("@quy") ? xepLoai(a, "quarterRatingSymbol", String.class, d, tq[1], Integer.parseInt(tq[0]))
                            : k.startsWith("@") ? thoiHan(a, k, d)
                            : d.optString(k));
                }
                r.add(h.toArray(new String[0]));
            }
        } catch (android.database.SQLException | JSONException e) {
            Toast.makeText(a, "Không đọc đủ hồ sơ, đừng dùng danh sách này", Toast.LENGTH_LONG).show();
        }
        return r;
    }
    private static String html(String td, List<String[]> r) {
        StringBuilder s = new StringBuilder("<html><head><meta charset='utf-8'><style>@page{size:A4 landscape}"
                + "table{border-collapse:collapse;width:100%}td,th{border:1px solid #000;padding:3px;font-size:11pt}</style></head><body>");
        s.append("<h3 style='text-align:center'>").append(an(td)).append("</h3><table>");
        for (int i = 0; i < r.size(); i++) {
            String the = i == 0 ? "th" : "td";
            s.append("<tr>");
            for (String v : r.get(i)) s.append('<').append(the).append('>').append(an(v).replace("\n", "<br>")).append("</").append(the).append('>');
            s.append("</tr>");
        }
        return s.append("</table></body></html>").toString();
    }
    private static String an(String v) { return v.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); }
    private static String csv(List<String[]> r) {
        StringBuilder s = new StringBuilder("\uFEFF");
        for (String[] h : r) {
            for (int i = 0; i < h.length; i++) {
                String v = h[i];
                if (v.matches("(?s)^[=+\\-@].*")) v = "'" + v;  // không cho Excel hiểu thành công thức
                s.append(i == 0 ? "" : ",").append('"').append(v.replace("\"", "\"\"")).append('"');
            }
            s.append("\r\n");
        }
        return s.toString();
    }
    private static void xem(final Activity a, final String td, final List<String[]> r, boolean[] chon, String m, String q) {
        final String noiDung = html(td, r);
        final WebView w = new WebView(a);
        w.getSettings().setBuiltInZoomControls(true);
        w.loadDataWithBaseURL(null, noiDung, "text/html", "utf-8", null);
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        String[] nut = {"In / Lưu PDF", "Lưu Word", "Lưu Excel (CSV)"};
        for (int i = 0; i < nut.length; i++) {
            final int k = i;
            Button b = new Button(a);
            b.setText(nut[i]);
            b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                if (k == 0) {
                    dangIn = w;
                    ((PrintManager) a.getSystemService(Context.PRINT_SERVICE)).print("PT78", w.createPrintDocumentAdapter("PT78"), null);
                } else try {
                    if (k == 1) luu(a, "PT78-danhsach.docx",
                            "application/vnd.openxmlformats-officedocument.wordprocessingml.document", MauWord.bang(td, r));
                    else luu(a, "PT78-danhsach.csv", "text/csv", csv(r).getBytes("UTF-8"));
                } catch (IOException e) { Toast.makeText(a, "Chưa tạo được tệp", Toast.LENGTH_LONG).show(); }
            }});
            l.addView(b);
        }
        l.addView(w, new LinearLayout.LayoutParams(-1, 900));
        new AlertDialog.Builder(a).setTitle((r.size() - 1) + " người").setView(l).setPositiveButton("Đóng", null).show();
    }
    private static void luu(final Activity a, final String ten, final String loai, final byte[] noiDung) {
        new AlertDialog.Builder(a).setMessage("Tệp xuất ra KHÔNG mã hóa. Chỉ lưu khi được phép, dùng xong hãy xóa.")
            .setNegativeButton("Hủy", null)
            .setPositiveButton("Lưu", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) {
                try {
                    OutputStream ra;
                    String noi = "thư mục Tải xuống";
                    if (Build.VERSION.SDK_INT >= 29) {
                        ContentValues v = new ContentValues();
                        v.put(MediaStore.MediaColumns.DISPLAY_NAME, ten);
                        v.put(MediaStore.MediaColumns.MIME_TYPE, loai);
                        Uri u = a.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                        if (u == null) throw new IOException("Không tạo được tệp");
                        ra = a.getContentResolver().openOutputStream(u);
                    } else {
                        File f = new File(a.getExternalFilesDir(null), ten);
                        noi = f.getPath();
                        ra = new FileOutputStream(f);
                    }
                    try (OutputStream o = ra) { o.write(noiDung); }
                    Toast.makeText(a, "Đã lưu vào " + noi, Toast.LENGTH_LONG).show();
                } catch (IOException e) {
                    Toast.makeText(a, "Chưa lưu được: " + e.getMessage(), Toast.LENGTH_LONG).show();
                }
            } }).show();
    }
}
