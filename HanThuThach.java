package vn.pt78.offline.pro;

import java.util.*;

/** Tính hạn thử thách: Điều 33 NĐ 170/2026, Điều 11 TT 85/2026. Dùng Calendar để chạy từ Android 7. */
public final class HanThuThach {
    public static final class KL {
        int hinhThuc;          // 0 khiển trách, 1 cảnh cáo, 2 buồng kỷ luật
        Date hieuLuc, raBuong; // raBuong chỉ dùng cho buồng kỷ luật
        boolean daCongNhan;
    }
    static Date cong(Date d, int truong, int n) {
        Calendar c = new GregorianCalendar();
        c.setTime(d);
        c.add(truong, n);
        return c.getTime();
    }
    /** ds: các lần kỷ luật của một người, đã xếp theo ngày hiệu lực. */
    public static Date hetHan(List<KL> ds) {
        Date het = null;
        KL truoc = null;
        for (KL k : ds) {
            Date batDau = k.hinhThuc == 2 ? k.raBuong : k.hieuLuc;
            boolean taiPham = truoc != null && truoc.hieuLuc.after(cong(k.hieuLuc, Calendar.MONTH, -12));
            int conLai = 0;
            if (het != null && !truoc.daCongNhan && het.after(k.hieuLuc))
                conLai = (int) Math.round((het.getTime() - k.hieuLuc.getTime()) / 86400000d);
            truoc = k;
            if (batDau == null) { het = null; continue; }
            int thang = (k.hinhThuc + 1) * (taiPham ? 2 : 1);
            het = cong(cong(batDau, Calendar.MONTH, thang), Calendar.DATE, conLai);
        }
        return het;
    }
    static boolean nghi(Date d, Set<Date> le) {
        Calendar c = new GregorianCalendar();
        c.setTime(d);
        int t = c.get(Calendar.DAY_OF_WEEK);
        return t == Calendar.SATURDAY || t == Calendar.SUNDAY || le.contains(d);
    }
    public static Date ngayLamHoSo(Date het, Set<Date> le) {
        Date d = het;
        for (int n = 0; n < 5; ) {
            d = cong(d, Calendar.DATE, -1);
            if (!nghi(d, le)) n++;
        }
        return d;
    }
    public static Date hanQuyetDinh(Date het, Set<Date> le) {
        if (!nghi(het, le)) return cong(het, Calendar.DATE, 3);
        Date d = het;
        while (nghi(d, le)) d = cong(d, Calendar.DATE, 1);
        return d;
    }
}
