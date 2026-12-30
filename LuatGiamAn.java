package vn.pt78.offline.pro;

/** Điều 63, 64 BLHS; Điều 5, 6 NQ 03/2024 (sửa bởi NQ 02/2025). Đơn vị thời gian: tháng, quý. */
public final class LuatGiamAn {
    public static final String KHONG = "NOT_ELIGIBLE", THOI_GIAN = "TIME_ONLY_CHECK", DU = "ELIGIBLE_REDUCTION";

    /** quySauGiam: số quý đã xếp loại từ đợt giảm gần nhất, -1 nếu không rõ ngày.
     *  quyKyLuat: 0, 4 hoặc 5 (khoản 8 Điều 5). vuong: đang thử thách hoặc phải rà soát. */
    public static String xet(double tong, double daChapHanh, double daGiam, boolean chungThan,
            boolean anGiam, boolean nhieuToi, boolean dacBiet, boolean daGiamTruoc,
            int quyLanDau, int lienTuc, int quySauGiam, int khaSauGiam, int quyKyLuat, boolean vuong) {
        if (chungThan) {
            double moc = anGiam ? 300 : nhieuToi ? (dacBiet ? 144 : 180) : (dacBiet ? 120 : 144);
            return daChapHanh >= moc ? THOI_GIAN : KHONG;  // chung thân luôn rà soát tay
        }
        if (daChapHanh < tong * (dacBiet ? 0.25 : 1.0 / 3.0)) return KHONG;
        // Đã giảm hết mức: thời gian thực tế phải còn ít nhất 1/2 (đặc biệt 2/5)
        if (daGiam >= tong * (dacBiet ? 0.6 : 0.5)) return KHONG;
        if (vuong) return THOI_GIAN;
        if (!daGiamTruoc) return lienTuc >= quyLanDau ? DU : THOI_GIAN;
        boolean dungDot = quySauGiam >= 4 && lienTuc >= quySauGiam;  // đúng đợt: ít nhất 4 quý
        boolean loDot = khaSauGiam >= 4 && lienTuc >= 2;
        if (quySauGiam < 0) { dungDot = false; loDot = lienTuc >= 4; }
        return (dungDot || loDot) && lienTuc >= quyKyLuat ? DU : THOI_GIAN;
    }

    /** Số quý Khá cần thêm vì kỷ luật, theo nội dung đã ghi (chữ thường). */
    public static int quyKyLuat(String chu) {
        chu = chu.trim();
        if (chu.isEmpty() || chu.equals("không")) return 0;
        if (chu.contains("buồng kỷ luật") || chu.contains("giam riêng")) return 5;
        if (chu.contains("cảnh cáo")) return 4;
        if (chu.contains("khiển trách")) {
            boolean haiLan = chu.indexOf("khiển trách") != chu.lastIndexOf("khiển trách")
                    || chu.matches("(?s).*(0?[2-9] lần khiển trách|khiển trách 0?[2-9] lần).*");
            return haiLan ? 4 : 0;
        }
        return 4;  // ghi không rõ hình thức: tính mức thận trọng
    }

    /** Đọc số tiền dạng "10.000.000 đồng"; -1 nếu ghi kiểu khác. */
    public static long tien(String s) {
        s = s.trim().toLowerCase();
        if (!s.matches("\\d{1,3}([.,]\\d{3})*\\s*(đồng|đ|vnđ)?|\\d+\\s*(đồng|đ|vnđ)?")) return -1;
        return Long.parseLong(s.replaceAll("\\D", ""));
    }
}
