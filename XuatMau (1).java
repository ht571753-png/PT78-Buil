package vn.pt78.offline.pro;

import android.app.Activity;
import android.net.Uri;
import android.widget.Toast;
import java.io.OutputStream;
import java.lang.reflect.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.zip.*;
import org.json.JSONArray;
import org.json.JSONObject;

/** Xuat Excel dung mau danh sach Doi (thay MainActivity.writeExcel). */
public final class XuatMau {
    static final String TRAI = "DANH SÁCH PHẠM NHÂN PHÂN TRẠI 2", DOI = "Đội 11";
    static final String[] COT = {"A","B","C","D","E","F","G","H","I","J","K","L","M","N","O","P","Q","R","S"};

    public static void write(Activity a, Uri uri, String id) {
        try {
            JSONArray all = (JSONArray) call(a, "getRecords", new Class<?>[0]);
            Field f = a.getClass().getDeclaredField("pendingExcelIds");
            f.setAccessible(true);
            Collection<?> ids = (Collection<?>) f.get(a);
            Calendar now = Calendar.getInstance();
            int y = now.get(Calendar.YEAR);
            StringBuilder rows = new StringBuilder(), merge = new StringBuilder();
            int r = 6, stt = 0, nu = 0;
            for (int i = 0; i < all.length(); i++) {
                JSONObject rec = all.optJSONObject(i);
                if (rec == null) continue;
                String rid = rec.optString("id");
                if (ids != null && !ids.isEmpty()) { if (!ids.contains(rid)) continue; }
                else if (id != null && !id.isEmpty() && !id.equals(rid)) continue;
                JSONObject d = rec.optJSONObject("data");
                if (d == null) continue;
                stt++;
                String gt = first(d, "gioi_tinh");
                if (gt.isEmpty()) gt = "Nam";
                if (gt.equalsIgnoreCase("Nữ")) nu++;
                Date start = (Date) call(a, "sentenceStartDate", new Class<?>[]{JSONObject.class}, d);
                Date end = (Date) call(a, "calculateEndDate", new Class<?>[]{JSONObject.class}, d);
                Date today = now.getTime();
                String served = start == null ? "" : diff(a, start, today);
                String left = end == null ? "" : end.before(today) ? "Đã mãn hạn" : diff(a, today, end);
                String birth = first(d, "ngay_sinh", "ly_lich_ngay_sinh");
                if (birth.length() > 4) birth = birth.substring(birth.length() - 4);
                String[] v = {
                    String.valueOf(stt),
                    first(d, "ho_ten", "ly_lich_ho_ten") + "\n" + gt + " - " + birth + " - SQ: " + first(d, "que_quan"),
                    first(d, "noi_thuong_tru"),
                    first(d, "toi_danh", "ly_lich_toi_danh"),
                    first(d, "ngay_bat", "ly_lich_ngay_bat") + "\n" + first(d, "an_phat", "ly_lich_an_phat"),
                    first(d, "ngay_den_trai"),
                    first(d, "tien_an"), first(d, "tien_su"), first(d, "tien_su_ma_tuy", "nt"),
                    served,
                    first(d, "an_giam_thang", "reduced_months", "giam_thoi_han"),
                    left, null, null, null, null, null,
                    first(d, "thong_tin_khac"),
                    first(d, "plqc") + "\n" + (end == null ? "" : new SimpleDateFormat("dd/MM/yyyy", Locale.US).format(end))
                };
                // Cac nam: tu nam nhap trai den nay (thang 12 tinh them quy 1 nam sau), toi thieu 2 dong
                int last = now.get(Calendar.MONTH) == Calendar.DECEMBER && !((String) call(a, "effectiveQuarterRatingSymbol",
                        new Class<?>[]{JSONObject.class, String.class, int.class}, d, String.valueOf(y + 1), 1)).isEmpty() ? y + 1 : y;
                int from = last - 1;
                java.util.regex.Matcher mt = java.util.regex.Pattern.compile("(19|20)\\d{2}$").matcher(first(d, "ngay_den_trai"));
                if (mt.find()) from = Math.max(last - 40, Math.min(from, Integer.parseInt(mt.group())));
                int n = last - from + 1;
                for (int k = 0; k < n; k++) {
                    rows.append("<row r=\"").append(r + k).append("\" ht=\"").append(Math.max(20, 60 / n)).append("\" customHeight=\"1\">");
                    for (int c = 0; c < 19; c++) {
                        String t = v[c];
                        if (c == 12) t = String.format(Locale.US, "'%02d", (from + k) % 100);
                        else if (c >= 13 && c <= 16)
                            t = (String) call(a, "effectiveQuarterRatingSymbol",
                                    new Class<?>[]{JSONObject.class, String.class, int.class},
                                    d, String.valueOf(from + k), c - 12);
                        else if (k > 0) t = "";
                        cell(rows, c, r + k, t, c == 1 || c == 2 || c == 3 ? 3 : 2);
                    }
                    rows.append("</row>");
                }
                for (int c = 0; c < 19; c++)
                    if (c < 12 || c > 16) mg(merge, COT[c] + r + ":" + COT[c] + (r + n - 1));
                r += n;
            }
            if (stt == 0) { toast(a, "Không có hồ sơ hợp lệ để xuất."); return; }

            StringBuilder h = new StringBuilder();
            line(h, 1, 0, TRAI, 1);
            line(h, 2, 0, DOI, 1);
            h.append("<row r=\"3\">");
            cell(h, 0, 3, "TỔNG SỐ : " + stt + " PN (Nam: " + (stt - nu) + " PN - Nữ: " + nu + " PN)", 4);
            cell(h, 15, 3, new SimpleDateFormat("dd/MM/yyyy", Locale.US).format(now.getTime()), 0);
            h.append("</row>");
            String[] head = {"STT","HỌ VÀ TÊN PHẠM NHÂN\nNĂM SINH - NƠI SINH","TRÚ QUÁN","CAN TỘI","NGÀY BẮT\nÁN PHẠT",
                    "NGÀY\nNHẬP","T\nA","T\nS","N\nT","ÁN Ở","ÁN\nGIẢM","ÁN\nCÒN","XẾP LOẠI","","","","","GHI CHÚ","PLQC\nHết án"};
            String[] quy = {"","Q1","Q2","Q3","Q4"};
            for (int k = 0; k < 2; k++) {
                h.append("<row r=\"").append(4 + k).append("\" ht=\"24\" customHeight=\"1\">");
                for (int c = 0; c < 19; c++)
                    cell(h, c, 4 + k, k == 0 ? head[c] : (c >= 12 && c <= 16 ? quy[c - 12] : ""), 1 + (k == 0 || c >= 12 ? 1 : 0) * 4);
                h.append("</row>");
            }
            for (String m : new String[]{"A1:S1","A2:S2","A3:O3","P3:S3","M4:Q4"}) mg(merge, m);
            for (int c = 0; c < 19; c++) if (c < 12 || c > 16) mg(merge, COT[c] + "4:" + COT[c] + "5");

            OutputStream out = a.getContentResolver().openOutputStream(uri, "w");
            if (out == null) throw new IllegalStateException("Không mở được tệp Excel.");
            try (ZipOutputStream z = new ZipOutputStream(out)) {
                pack(z, h.toString() + rows, merge.toString());
            }
            toast(a, "Đã xuất Excel theo mẫu (" + stt + " hồ sơ).");
        } catch (Exception e) {
            toast(a, "Xuất Excel lỗi: " + e);
        }
    }

    static void pack(ZipOutputStream z, String data, String merge) throws Exception {
        String p = "http://schemas.openxmlformats.org/", x = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>";
        String ss = p + "spreadsheetml/2006/main", rel = p + "officeDocument/2006/relationships";
        String ct = "application/vnd.openxmlformats-officedocument.spreadsheetml.";
        add(z, "[Content_Types].xml", x + "<Types xmlns=\"" + p + "package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/xl/workbook.xml\" ContentType=\"" + ct + "sheet.main+xml\"/><Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"" + ct + "worksheet+xml\"/><Override PartName=\"/xl/styles.xml\" ContentType=\"" + ct + "styles+xml\"/></Types>");
        add(z, "_rels/.rels", x + "<Relationships xmlns=\"" + p + "package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"" + rel + "/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>");
        add(z, "xl/_rels/workbook.xml.rels", x + "<Relationships xmlns=\"" + p + "package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"" + rel + "/worksheet\" Target=\"worksheets/sheet1.xml\"/><Relationship Id=\"rId2\" Type=\"" + rel + "/styles\" Target=\"styles.xml\"/></Relationships>");
        add(z, "xl/workbook.xml", x + "<workbook xmlns=\"" + ss + "\" xmlns:r=\"" + rel + "\"><sheets><sheet name=\"Danh sách\" sheetId=\"1\" r:id=\"rId1\"/></sheets><definedNames><definedName name=\"_xlnm.Print_Titles\" localSheetId=\"0\">'Danh sách'!$4:$5</definedName></definedNames></workbook>");
        String b = "<border><left style=\"thin\"/><right style=\"thin\"/><top style=\"thin\"/><bottom style=\"thin\"/><diagonal/></border>";
        add(z, "xl/styles.xml", x + "<styleSheet xmlns=\"" + ss + "\"><fonts count=\"2\"><font><sz val=\"10\"/><name val=\"Times New Roman\"/></font><font><b/><sz val=\"11\"/><name val=\"Times New Roman\"/></font></fonts><fills count=\"2\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill></fills><borders count=\"2\"><border><left/><right/><top/><bottom/><diagonal/></border>" + b + "</borders><cellStyleXfs count=\"1\"><xf/></cellStyleXfs><cellXfs count=\"6\">"
                + xf(0,0,"center") + xf(1,0,"center") + xf(0,1,"center") + xf(0,1,"left") + xf(1,0,"left") + xf(1,1,"center") + "</cellXfs></styleSheet>");
        double[] w = {5.5,24,26,25,12,10,3.5,3.5,3.5,11,8,11,4,4,4,4,4,10,11};
        StringBuilder cols = new StringBuilder("<cols>");
        for (int i = 0; i < w.length; i++)
            cols.append("<col min=\"").append(i + 1).append("\" max=\"").append(i + 1).append("\" width=\"").append(w[i]).append("\" customWidth=\"1\"/>");
        int n = merge.split("<mergeCell ", -1).length - 1;
        add(z, "xl/worksheets/sheet1.xml", x + "<worksheet xmlns=\"" + ss + "\"><sheetPr><pageSetUpPr fitToPage=\"1\"/></sheetPr>" + cols + "</cols><sheetData>" + data
                + "</sheetData><mergeCells count=\"" + n + "\">" + merge + "</mergeCells><pageMargins left=\"0.2\" right=\"0.2\" top=\"0.4\" bottom=\"0.4\" header=\"0.2\" footer=\"0.2\"/><pageSetup paperSize=\"9\" orientation=\"landscape\" fitToWidth=\"1\" fitToHeight=\"0\"/></worksheet>");
    }

    static String xf(int font, int border, String align) {
        return "<xf fontId=\"" + font + "\" borderId=\"" + border + "\" applyFont=\"1\" applyBorder=\"1\" applyAlignment=\"1\"><alignment horizontal=\"" + align + "\" vertical=\"center\" wrapText=\"1\"/></xf>";
    }
    static void add(ZipOutputStream z, String name, String s) throws Exception {
        z.putNextEntry(new ZipEntry(name)); z.write(s.getBytes("UTF-8")); z.closeEntry();
    }
    static void line(StringBuilder s, int row, int col, String t, int style) {
        s.append("<row r=\"").append(row).append("\" ht=\"18\" customHeight=\"1\">"); cell(s, col, row, t, style); s.append("</row>");
    }
    static void cell(StringBuilder s, int c, int r, String t, int style) {
        if (t == null) t = "";
        t = t.replaceAll("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]", "").replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        s.append("<c r=\"").append(COT[c]).append(r).append("\" s=\"").append(style)
         .append("\" t=\"inlineStr\"><is><t xml:space=\"preserve\">").append(t).append("</t></is></c>");
    }
    static void mg(StringBuilder s, String ref) { s.append("<mergeCell ref=\"").append(ref).append("\"/>"); }
    static String first(JSONObject d, String... keys) {
        for (String k : keys) { String s = d.optString(k, "").trim(); if (!s.isEmpty()) return s; }
        return "";
    }
    static String diff(Activity a, Date from, Date to) throws Exception {
        return (String) call(a, "dateDiffText", new Class<?>[]{Date.class, Date.class}, from, to);
    }
    static Object call(Activity a, String name, Class<?>[] types, Object... args) throws Exception {
        Method m = a.getClass().getDeclaredMethod(name, types);
        m.setAccessible(true);
        return m.invoke(a, args);
    }
    static void toast(Activity a, String s) { Toast.makeText(a, s, Toast.LENGTH_LONG).show(); }
}
