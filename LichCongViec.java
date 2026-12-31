package vn.pt78.offline.pro;

import android.app.*;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.lang.reflect.Method;
import java.text.SimpleDateFormat;
import java.util.*;
import org.json.*;

/** Lịch xếp loại theo Điều 21 NĐ 170/2026/NĐ-CP. */
public final class LichCongViec {
    private static String chu(Calendar c) { return new SimpleDateFormat("dd/MM/yyyy", Locale.US).format(c.getTime()); }

    /** Ngày họp: ngày cuối kỳ; trùng ngày nghỉ thì ngày làm việc kế tiếp. thang: 1-12. */
    static Calendar ngayHop(int nam, int thang, Set<String> le) {
        Calendar c = new GregorianCalendar(nam, thang - 1, 1);
        c.set(Calendar.DAY_OF_MONTH, c.getActualMaximum(Calendar.DAY_OF_MONTH));
        return lamViec(c, le);
    }
    private static Calendar lamViec(Calendar c, Set<String> le) {
        while (c.get(Calendar.DAY_OF_WEEK) == Calendar.SATURDAY || c.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY
                || le.contains(chu(c))) c.add(Calendar.DATE, 1);
        return c;
    }

    static void mo(Activity a) {
        Set<String> le = new HashSet<>(Arrays.asList(
                a.getSharedPreferences("pt78_kyluat", 0).getString("le", "").split("[,; ]+")));
        Calendar nay = new GregorianCalendar();
        nay = new GregorianCalendar(nay.get(Calendar.YEAR), nay.get(Calendar.MONTH), nay.get(Calendar.DAY_OF_MONTH));
        StringBuilder s = new StringBuilder();
        Calendar tuan = (Calendar) nay.clone();
        while (tuan.get(Calendar.DAY_OF_WEEK) != Calendar.FRIDAY) tuan.add(Calendar.DATE, 1);
        s.append("HỌP NHẬN XÉT TUẦN: thứ Sáu ").append(chu(tuan)).append("\n\n");

        List<JSONObject> ds = new ArrayList<>();
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(a.getDatabasePath("pt78_offline.db").getPath(), null, SQLiteDatabase.OPEN_READONLY);
             Cursor q = db.rawQuery("SELECT data_json FROM inmates", null)) {
            while (q.moveToNext()) ds.add(new JSONObject(q.getString(0)));
        } catch (android.database.SQLException | JSONException e) {
            s.append("Không đọc được hồ sơ\n");
        }
        // Tháng: kỳ trước và kỳ này
        for (int lui = 1; lui >= 0; lui--) {
            Calendar k = new GregorianCalendar(nay.get(Calendar.YEAR), nay.get(Calendar.MONTH), 1);
            k.add(Calendar.MONTH, -lui);
            int nam = k.get(Calendar.YEAR), thang = k.get(Calendar.MONTH) + 1;
            muc(a, s, "XẾP LOẠI THÁNG " + thang + "/" + nam, ngayHop(nam, thang, le), nay, ds, nam, thang, 0);
        }
        // Quý: quý I kết thúc tháng 2, II tháng 5, III tháng 8, IV tháng 11
        int thang = nay.get(Calendar.MONTH) + 1;
        int nam = nay.get(Calendar.YEAR) + (thang == 12 ? 1 : 0);
        int quy = thang == 12 || thang <= 2 ? 1 : thang / 3 + 1;
        for (int lui = 1; lui >= 0; lui--) {
            int q = quy - lui, n = nam;
            if (q == 0) { q = 4; n--; }
            muc(a, s, "XẾP LOẠI QUÝ " + q + "/" + n, ngayHop(n, q * 3 - 1, le), nay, ds, n, 0, q);
        }
        new AlertDialog.Builder(a).setTitle("Lịch công việc").setMessage(s).setPositiveButton("Đóng", null).show();
    }

    private static void muc(Activity a, StringBuilder s, String ten, Calendar hop, Calendar nay,
            List<JSONObject> ds, int nam, int thang, int quy) {
        List<String> thieu = new ArrayList<>();
        int loi = 0;
        for (JSONObject d : ds) {
            try {
                Method m = a.getClass().getDeclaredMethod(quy == 0 ? "monthRatingSymbol" : "quarterRatingSymbol",
                        JSONObject.class, quy == 0 ? int.class : String.class, int.class);
                m.setAccessible(true);
                Object kq = quy == 0 ? m.invoke(a, d, nam, thang) : m.invoke(a, d, String.valueOf(nam), quy);
                if ("".equals(kq)) thieu.add(d.optString("ho_ten"));
            } catch (ReflectiveOperationException e) { loi++; }
        }
        s.append(ten).append("\nHọp ngày ").append(chu(hop))
                .append(nay.after(hop) ? " (đã qua)" : nay.equals(hop) ? " (HÔM NAY)" : "")
                .append("\nChưa có kết quả: ").append(thieu.size()).append('/').append(ds.size());
        if (loi > 0) s.append("\nKhông đọc được: ").append(loi);
        // Kỳ chưa tới ngày họp thì chỉ đếm, không liệt kê tên
        if (!nay.before(hop)) for (String t : thieu) s.append("\n  - ").append(t);
        s.append("\n\n");
    }
}
