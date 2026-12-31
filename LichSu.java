package vn.pt78.offline.pro;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.widget.Toast;
import java.util.*;
import org.json.*;

/** Lịch sử sửa hồ sơ, ghi bằng trigger nên bắt được mọi nơi trong ứng dụng ghi vào bảng inmates. */
public final class LichSu {
    private static SQLiteDatabase mo(Context c) {
        return SQLiteDatabase.openDatabase(c.getDatabasePath("pt78_offline.db").getPath(), null, SQLiteDatabase.OPEN_READWRITE);
    }
    private static final String GHI = " BEGIN INSERT INTO pt78_lichsu(luc,ten,loai,cu,moi) VALUES(datetime('now','localtime'),";

    static void cai(Context c) {
        if (!c.getDatabasePath("pt78_offline.db").exists()) return;
        try (SQLiteDatabase db = mo(c)) {
            db.execSQL("CREATE TABLE IF NOT EXISTS pt78_lichsu(id INTEGER PRIMARY KEY AUTOINCREMENT,luc TEXT,ten TEXT,loai TEXT,cu TEXT,moi TEXT)");
            db.execSQL("CREATE TRIGGER IF NOT EXISTS pt78_sua AFTER UPDATE OF data_json ON inmates WHEN OLD.data_json IS NOT NEW.data_json"
                    + GHI + "NEW.full_name,'Sửa',OLD.data_json,NEW.data_json); END");
            // Lệnh ghi kiểu REPLACE không gọi trigger sửa, nên so với bản cũ trước khi chèn
            db.execSQL("CREATE TRIGGER IF NOT EXISTS pt78_them BEFORE INSERT ON inmates "
                    + "WHEN (SELECT data_json FROM inmates WHERE id=NEW.id) IS NOT NEW.data_json"
                    + GHI + "NEW.full_name, CASE WHEN EXISTS(SELECT 1 FROM inmates WHERE id=NEW.id) THEN 'Sửa' ELSE 'Thêm' END,"
                    + "(SELECT data_json FROM inmates WHERE id=NEW.id),NEW.data_json); END");
            db.execSQL("CREATE TRIGGER IF NOT EXISTS pt78_xoa AFTER DELETE ON inmates"
                    + GHI + "OLD.full_name,'Xóa',OLD.data_json,NULL); END");
            db.execSQL("DELETE FROM pt78_lichsu WHERE id <= (SELECT MAX(id) FROM pt78_lichsu) - 2000");
        } catch (android.database.SQLException e) {
            Toast.makeText(c, "Chưa bật được lịch sử chỉnh sửa", Toast.LENGTH_LONG).show();
        }
    }

    static void mo(final Activity a) {
        cai(a);
        final List<Long> ma = new ArrayList<>();
        List<String> dong = new ArrayList<>();
        try (SQLiteDatabase db = mo((Context) a);
             Cursor q = db.rawQuery("SELECT id,luc,ten,loai FROM pt78_lichsu ORDER BY id DESC LIMIT 200", null)) {
            while (q.moveToNext()) {
                ma.add(q.getLong(0));
                dong.add(q.getString(1) + " · " + q.getString(3) + "\n" + q.getString(2));
            }
        } catch (android.database.SQLException e) {
            Toast.makeText(a, "Không đọc được lịch sử", Toast.LENGTH_LONG).show();
            return;
        }
        AlertDialog.Builder b = new AlertDialog.Builder(a).setTitle("Lịch sử chỉnh sửa").setNegativeButton("Đóng", null);
        if (dong.isEmpty()) b.setMessage("Chưa có thay đổi nào");
        else b.setItems(dong.toArray(new String[0]), new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int w) { chiTiet(a, ma.get(w)); }
        });
        b.show();
    }

    private static void chiTiet(Activity a, long id) {
        StringBuilder s = new StringBuilder();
        try (SQLiteDatabase db = mo((Context) a);
             Cursor q = db.rawQuery("SELECT cu,moi FROM pt78_lichsu WHERE id=?", new String[]{String.valueOf(id)})) {
            if (q.moveToFirst()) {
                JSONObject cu = new JSONObject(q.isNull(0) ? "{}" : q.getString(0));
                JSONObject moi = new JSONObject(q.isNull(1) ? "{}" : q.getString(1));
                Set<String> khoa = new TreeSet<>();
                for (Iterator<String> i = cu.keys(); i.hasNext(); ) khoa.add(i.next());
                for (Iterator<String> i = moi.keys(); i.hasNext(); ) khoa.add(i.next());
                for (String k : khoa) {
                    String x = cu.optString(k), y = moi.optString(k);
                    if (!x.equals(y)) s.append(k).append("\n  trước: ").append(gon(x)).append("\n  sau: ").append(gon(y)).append("\n\n");
                }
            }
        } catch (android.database.SQLException | JSONException e) {
            s.append("Không đọc được chi tiết");
        }
        new AlertDialog.Builder(a).setTitle("Nội dung thay đổi").setMessage(s).setPositiveButton("Đóng", null).show();
    }
    private static String gon(String s) {
        return s.isEmpty() ? "(trống)" : s.length() > 300 ? s.substring(0, 300) + "…" : s;
    }
}
