package vn.pt78.offline.pro;

import java.util.*;
import java.util.regex.*;

/** Đọc chữ của "Phiếu thông tin phạm nhân" (bản scan ra Word). Dòng bảng nối bằng " | ". */
public final class DocPhieu {
    // {nhãn, khóa}; khóa rỗng chỉ dùng để cắt giá trị của nhãn đứng trước
    private static final String[][] NHAN = {
        {"số hslđ", "shspn"}, {"họ và tên khác", "ho_ten_khac"}, {"họ và tên", "ho_ten"}, {"năm sinh", "ngay_sinh"},
        {"nguyên quán", "que_quan"}, {"đăng ký thường trú", "noi_thuong_tru"}, {"dân tộc", "dan_toc"}, {"quốc tịch", "quoc_tich"},
        {"tôn giáo", "ton_giao"}, {"trình độ học vấn", "trinh_do_hoc_van"}, {"số tiền án", "tien_an"}, {"số tiền sự", "tien_su"},
        {"tội danh", "toi_danh"}, {"án phạt", "an_phat"}, {"ngày bắt", "ngay_bat"}, {"ngày vào trại", "ngay_den_trai"},
        {"phân đội", "to_doi"}, {"các con", "cac_con"},
        {"giới tính", ""}, {"tình trạng", ""}, {"nghề nghiệp", ""}, {"ghi chú riêng", ""}, {"nhân thân", ""},
        {"theo bản án số", ""}, {"qđ thi hành án số", ""}, {"qđ điều chuyển số", ""}, {"chuyển đến từ", ""},
        {"thời gian", ""}, {"miễn hình phạt", ""}, {"ngày tha", ""}, {"hành vi phạm tội", ""}};

    private static void dat(Map<String, String> r, String k, String v) {
        v = v.replaceAll("[|…]+|\\.{3,}", " ").replaceAll("\\s+", " ").trim();
        if (!v.isEmpty() && !r.containsKey(k)) r.put(k, v);
    }
    private static Matcher tim(String mau, String s) {
        Matcher m = Pattern.compile(mau, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.DOTALL).matcher(s);
        return m.find() ? m : null;
    }
    public static Map<String, String> doc(List<String> dong) {
        Map<String, String> r = new LinkedHashMap<>();
        for (String d : dong) {
            List<int[]> cho = new ArrayList<>();  // {đầu, cuối, chỉ số nhãn}
            boolean[] daDung = new boolean[d.length()];
            for (int i = 0; i < NHAN.length; i++) {
                Matcher m = Pattern.compile(Pattern.quote(NHAN[i][0]) + "\\s*" + (NHAN[i][1].isEmpty() ? "" : "[:;]"),
                        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher(d);
                while (m.find()) if (!daDung[m.start()]) {
                    cho.add(new int[]{m.start(), m.end(), i});
                    for (int j = m.start(); j < m.end(); j++) daDung[j] = true;
                }
            }
            Collections.sort(cho, new Comparator<int[]>() { public int compare(int[] a, int[] b) { return a[0] - b[0]; } });
            for (int i = 0; i < cho.size(); i++) {
                String k = NHAN[cho.get(i)[2]][1];
                int het = i + 1 < cho.size() ? cho.get(i + 1)[0] : d.length();
                if (!k.isEmpty()) dat(r, k, d.substring(cho.get(i)[1], het));
            }
        }
        StringBuilder g = new StringBuilder();
        for (String d : dong) g.append(d).append('\n');
        String tat = g.toString(), ngay = "(\\d{1,2}/\\d{1,2}/\\d{4})";
        Matcher m = tim("bản án số\\s*[:;]?\\s*(\\S+)\\s+ngày\\s*[:;]?\\s*" + ngay + "\\s*của\\s+(.{0,90}?)(?=QĐ thi hành|\\||$)", tat);
        if (m != null) { dat(r, "ban_an_so", m.group(1)); dat(r, "ban_an_ngay", m.group(2)); dat(r, "ban_an_tand", m.group(3)); }
        m = tim("thi hành án số\\s*[:;]?\\s*(\\S+)\\s+ngày\\s*[:;]?\\s*" + ngay + "\\s*của\\s+(.{0,90}?)(?=QĐ điều chuyển|Chuyển đến|Ngày vào trại|Thời gian|\\||$)", tat);
        if (m != null) { dat(r, "tha_phat_tu_so", m.group(1)); dat(r, "tha_phat_tu_ngay", m.group(2)); dat(r, "tha_phat_tu_tand", m.group(3)); }
        m = tim("hành vi phạm tội\\s*[:;]?(.*?)(?=QUAN HỆ GIA ĐÌNH|TRÁCH NHIỆM DÂN SỰ|$)", tat);
        if (m != null) dat(r, "tom_tat_hanh_vi", m.group(1));

        String[][] tien = {{"án phí hình sự", "an_phi_hinh_su"}, {"án phí dân sự", "an_phi_dan_su"}, {"bồi thường dân sự", "boi_thuong"}};
        boolean phanLoai = false;
        for (String d : dong) {
            String t = d.toLowerCase(new Locale("vi"));
            for (String[] x : tien) if (t.startsWith(x[0])) {
                // Thứ tự cột: tổng tiền, đã hoàn, chưa hoàn
                Matcher so = Pattern.compile("(\\d[\\d.,]*)?\\s*VN[ĐD]", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher(d);
                for (String duoi : new String[]{"", "_da", "_chua"})
                    if (so.find() && so.group(1) != null) dat(r, x[1] + duoi, so.group(1).replace(',', '.') + " đồng");
            }
            for (String[] x : new String[][]{{"bố đẻ", "bo"}, {"mẹ đẻ", "me"}}) {
                String[] c = d.split("\\|");
                if (c.length >= 2 && c[1].trim().equalsIgnoreCase(x[0])) {
                    dat(r, x[1] + "_ho_ten", c[0]);
                    if (c.length >= 5) dat(r, x[1] + "_cho_o", c[c.length - 1]);
                }
            }
            if (t.contains("phân loại giam giữ")) phanLoai = true;
            if (phanLoai) {
                Matcher b = Pattern.compile("\\b([ABC][1-3]?)\\s*\\|?\\s*$").matcher(d);
                if (b.find()) dat(r, "plqc", b.group(1));
            }
        }
        return r;
    }
}
