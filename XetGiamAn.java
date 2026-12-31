package vn.pt78.offline.pro;

import java.lang.reflect.Method;
import java.util.*;
import org.json.*;

/** Thay hàm xét giảm án của MainActivity, dùng lại các hàm đọc hồ sơ sẵn có. */
public final class XetGiamAn {
    private static Object goi(Object m, String ten, Class<?>[] kieu, Object... ts) {
        try {
            Method f = m.getClass().getDeclaredMethod(ten, kieu);
            f.setAccessible(true);
            return f.invoke(m, ts);
        } catch (ReflectiveOperationException e) { throw new IllegalStateException(ten, e); }
    }
    /** Mốc tính giảm án thường trước ngày ra quyết định 2 tháng. */
    private static final int BAO_TRUOC_THANG = 2;
    private static Date cong(Date d, int thang, int ngay) {
        Calendar c = new GregorianCalendar();
        c.setTime(d);
        c.add(Calendar.MONTH, thang);
        c.add(Calendar.DATE, ngay);
        return c.getTime();
    }
    /** Số tháng theo lịch, cùng cách tính với sua_ngay.py. */
    private static double soThang(Date tu, Date den) {
        int n = 0;
        while (!cong(tu, n + 1, 0).after(den)) n++;
        Date a = cong(tu, n, 0), b = cong(tu, n + 1, 0);
        return n + (double) (den.getTime() - a.getTime()) / (b.getTime() - a.getTime());
    }
    private static int chiSoQuy(Date d) {
        Calendar c = new GregorianCalendar();
        c.setTime(d);
        return c.get(Calendar.YEAR) * 4 + (c.get(Calendar.MONTH) + 1) / 3;  // tháng 12 thuộc quý I năm sau
    }
    private static boolean kha(Object m, JSONObject d, int i) {
        Object s = goi(m, "quarterRatingSymbol", new Class<?>[]{JSONObject.class, String.class, int.class},
                d, String.valueOf(i / 4), i % 4 + 1);
        return "T".equals(s) || "Kh".equals(s);
    }
    private static boolean chuaXep(Object m, JSONObject d, int i) {
        return "".equals(goi(m, "quarterRatingSymbol", new Class<?>[]{JSONObject.class, String.class, int.class},
                d, String.valueOf(i / 4), i % 4 + 1));
    }

    /** Lý do của lần xét gần nhất. */
    static String lyDo = "";

    public static String xet(Object m, JSONObject d, Date moc, boolean dacBiet) {
        Class<?>[] j = {JSONObject.class}, s = {String.class};
        if (d == null || moc == null) return LuatGiamAn.KHONG;
        Date batDau = (Date) goi(m, "sentenceStartDate", j, d);
        if (batDau == null || moc.before(batDau)) return LuatGiamAn.KHONG;
        String an = d.optString("an_phat").trim();
        if (an.isEmpty()) an = d.optString("ly_lich_an_phat").trim();
        String anThuong = an.toLowerCase(new Locale("vi"));
        boolean chungThan = anThuong.contains("chung thân");
        double tong = (Double) goi(m, "parseSentenceMonths", s, an);
        if (!chungThan && tong <= 0) return LuatGiamAn.KHONG;
        double daChapHanh = soThang(batDau, moc);
        double daGiam = (Double) goi(m, "reducedMonthsFromRecord", j, d);
        JSONArray qd = (JSONArray) goi(m, "parseReductionDecisions", s, d.optString("quyet_dinh_giam_an_json"));
        boolean daGiamTruoc = daGiam > 0 || qd.length() > 0;

        Date lanCuoi = null;
        for (int i = 0; i < qd.length(); i++) {
            JSONObject o = qd.optJSONObject(i);
            Date t = o == null ? null : (Date) goi(m, "parseFlexibleDate", s, o.optString("ngay_ban_hanh"));
            if (t != null && (lanCuoi == null || t.after(lanCuoi))) lanCuoi = t;
        }
        int i = chiSoQuy(moc);
        if (chuaXep(m, d, i)) i--;  // quý hiện tại chưa xếp loại
        int lienTuc = 0;
        while (lienTuc < 40 && kha(m, d, i - lienTuc)) lienTuc++;
        int quySau = -1, khaSau = 0;
        if (lanCuoi != null) {
            // Đợt mới bắt đầu ngay sau mốc tính của đợt trước
            quySau = Math.max(0, i - chiSoQuy(cong(lanCuoi, -BAO_TRUOC_THANG, 1)) + 1);
            for (int k = 0; k < quySau; k++) if (kha(m, d, i - k)) khaSau++;
        }

        int truoc = (Integer) goi(m, "countPriorConvictions", s, d.optString("tien_an"));
        int quyLanDau = (Integer) goi(m, "requiredConsecutiveQuartersForReduction",
                new Class<?>[]{double.class, boolean.class, boolean.class, int.class, int.class, boolean.class, boolean.class},
                tong, false, chungThan, truoc, 0, false, dacBiet);

        // Đã có dữ liệu ở mục kỷ luật thì không đếm thêm ô chữ, tránh tính hai lần
        List<JSONObject> ds = NhacKyLuat.cuaNguoi(d);
        String kl = (ds.isEmpty() ? d.optString("ky_luat") + " " : "") + d.optString("giam_rieng");
        for (JSONObject o : ds)
            kl += " " + new String[]{"khiển trách", "cảnh cáo", "buồng kỷ luật"}[o.optInt("ht")];

        // Bồi thường đủ 1/2 thì không còn là lý do phải rà soát
        JSONObject ban = d;
        long phai = LuatGiamAn.tien(d.optString("boi_thuong")), da = LuatGiamAn.tien(d.optString("boi_thuong_da"));
        if (phai > 0 && da >= (phai + 1) / 2) {
            try { ban = new JSONObject(d.toString()); } catch (JSONException e) { throw new IllegalStateException(e); }
            ban.remove("boi_thuong_chua");
        }
        // Ngày ra quyết định dự kiến; bù trường hợp cuối tháng (30/4 trừ 2 tháng thành 28/2)
        Date duKien = cong(moc, BAO_TRUOC_THANG, 0);
        if (lanCuoi != null && !moc.before(cong(lanCuoi, 12 - BAO_TRUOC_THANG, 0))
                && duKien.before(cong(lanCuoi, 12, 0))) duKien = cong(lanCuoi, 12, 0);
        boolean thuThach = (Boolean) goi(m, "isInDisciplineProbation", j, d);
        boolean raSoat = (Boolean) goi(m, "needsManualReview", new Class<?>[]{JSONObject.class, Date.class}, ban, duKien);
        boolean vuong = thuThach || raSoat;
        int quyKl = LuatGiamAn.quyKyLuat(kl.toLowerCase(new Locale("vi")));
        lyDo = LuatGiamAn.lyDo(chungThan, thuThach, raSoat, daGiamTruoc, quyLanDau, lienTuc, quySau, khaSau, quyKl);

        String toi = d.optString("toi_danh");
        return LuatGiamAn.xet(tong, daChapHanh, daGiam, chungThan,
                anThuong.contains("ân giảm") || anThuong.contains("tử hình"), toi.contains(";") || anThuong.contains("nhiều tội") || anThuong.contains("tổng hợp")
                        || anThuong.contains(";") || anThuong.contains(","),
                dacBiet, daGiamTruoc, quyLanDau, lienTuc, quySau, khaSau,
                quyKl, vuong);
    }
}
