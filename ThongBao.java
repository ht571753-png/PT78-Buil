package vn.pt78.offline.pro;

import android.app.*;
import android.content.*;
import android.os.Build;
import java.util.*;

/** Mỗi sáng kiểm tra việc đến hạn; thông báo chỉ ghi số lượng, không ghi tên. */
public final class ThongBao extends BroadcastReceiver {
    private static final String KIEM = "vn.pt78.offline.KIEM_TRA_HAN";

    @Override public void onReceive(Context c, Intent i) {
        if (KIEM.equals(i.getAction())) bao(c, false);
        else datLich(c);  // khởi động lại máy hoặc cài bản mới
    }

    static void datLich(Context c) {
        Calendar gio = new GregorianCalendar();
        gio.set(Calendar.HOUR_OF_DAY, 7);
        gio.set(Calendar.MINUTE, 30);
        gio.set(Calendar.SECOND, 0);
        if (gio.getTimeInMillis() <= System.currentTimeMillis()) gio.add(Calendar.DATE, 1);
        PendingIntent p = PendingIntent.getBroadcast(c, 78, new Intent(c, ThongBao.class).setAction(KIEM),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        ((AlarmManager) c.getSystemService(Context.ALARM_SERVICE))
                .setInexactRepeating(AlarmManager.RTC_WAKEUP, gio.getTimeInMillis(), AlarmManager.INTERVAL_DAY, p);
    }

    static void xinQuyen(Activity a) {
        if (Build.VERSION.SDK_INT >= 33
                && a.checkSelfPermission("android.permission.POST_NOTIFICATIONS") != 0)
            a.requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 78);
    }

    static void bao(Context c, boolean thu) {
        List<String> viec = new ArrayList<>();
        int kyLuat = NhacKyLuat.dong(c, true).size();
        if (kyLuat > 0) viec.add(kyLuat + " trường hợp kỷ luật đến hạn xử lý");

        SharedPreferences kho = c.getSharedPreferences("pt78_kyluat", 0);
        Set<String> le = new HashSet<>(Arrays.asList(kho.getString("le", "").split("[,; ]+")));
        Calendar n = new GregorianCalendar();
        Calendar nay = new GregorianCalendar(n.get(Calendar.YEAR), n.get(Calendar.MONTH), n.get(Calendar.DAY_OF_MONTH));
        Calendar mai = (Calendar) nay.clone();
        mai.add(Calendar.DATE, 1);
        // Xét cả kỳ tháng trước vì ngày họp có thể lùi sang đầu tháng này
        for (int lui = 1; lui >= 0; lui--) {
            Calendar k = new GregorianCalendar(nay.get(Calendar.YEAR), nay.get(Calendar.MONTH), 1);
            k.add(Calendar.MONTH, -lui);
            int thang = k.get(Calendar.MONTH) + 1;
            Calendar hop = LichCongViec.ngayHop(k.get(Calendar.YEAR), thang, le);
            String ten = "họp xếp loại tháng " + thang + (thang % 3 == 2 ? " và quý" : "");
            if (hop.equals(nay)) viec.add("Hôm nay " + ten);
            else if (hop.equals(mai)) viec.add("Ngày mai " + ten);
        }
        if (nay.get(Calendar.DAY_OF_WEEK) == Calendar.FRIDAY) viec.add("Họp nhận xét tuần");
        if (System.currentTimeMillis() - kho.getLong("sl", 0) >= 7L * 86400000L) viec.add("Cần sao lưu dữ liệu");
        if (viec.isEmpty()) {
            if (!thu) return;
            viec.add("Thông báo thử: chưa có việc đến hạn");
        }

        NotificationManager q = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            q.createNotificationChannel(new NotificationChannel("pt78", "Nhắc hạn", NotificationManager.IMPORTANCE_DEFAULT));
            b = new Notification.Builder(c, "pt78");
        } else b = new Notification.Builder(c);
        StringBuilder s = new StringBuilder();
        for (String v : viec) s.append(s.length() == 0 ? "" : "\n").append(v);
        PendingIntent mo = PendingIntent.getActivity(c, 0, c.getPackageManager().getLaunchIntentForPackage(c.getPackageName()),
                PendingIntent.FLAG_IMMUTABLE);
        q.notify(78, b.setSmallIcon(android.R.drawable.ic_popup_reminder).setContentTitle("PT78: " + viec.size() + " việc cần xem")
                .setContentText(viec.get(0)).setStyle(new Notification.BigTextStyle().bigText(s))
                .setContentIntent(mo).setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE).build());
    }
}
