package vn.pt78.offline.pro;

import android.app.Activity;
import android.net.Uri;
import java.io.*;
import java.util.*;
import java.util.regex.*;
import java.util.zip.*;
import org.json.JSONArray;
import org.json.JSONObject;

/** Dien du lieu vao phieu mau assets/PT78_Phieu.docx, giu nguyen bo cuc. */
public final class XuatPhieu {
    public static void write(Activity a, Uri uri, String id) { run(a, uri, id); }
    public static void writeAll(Activity a, Uri uri) { run(a, uri, null); }

    static void run(Activity a, Uri uri, String id) {
        try {
            List<JSONObject> list = new ArrayList<>();
            JSONArray all = (JSONArray) XuatMau.call(a, "getRecords", new Class<?>[0]);
            for (int i = 0; i < all.length(); i++) {
                JSONObject r = all.optJSONObject(i);
                if (r != null && r.optJSONObject("data") != null && (id == null || id.equals(r.optString("id"))))
                    list.add(r.optJSONObject("data"));
            }
            if (list.isEmpty()) { XuatMau.toast(a, "Không có hồ sơ để xuất."); return; }
            Map<String, byte[]> parts = new LinkedHashMap<>();
            try (ZipInputStream in = new ZipInputStream(a.getAssets().open("PT78_Phieu.docx"))) {
                for (ZipEntry e; (e = in.getNextEntry()) != null; ) parts.put(e.getName(), bytes(in));
            }
            String doc = new String(parts.get("word/document.xml"), "UTF-8");
            int start = doc.indexOf("<w:body>") + 8, end = doc.lastIndexOf("<w:sectPr");
            String body = doc.substring(start, end);
            StringBuilder out = new StringBuilder(doc.substring(0, start));
            for (int i = 0; i < list.size(); i++) {
                if (i > 0) out.append("<w:p><w:r><w:br w:type=\"page\"/></w:r></w:p>");
                out.append(fill(a, body, list.get(i)));
            }
            out.append(doc.substring(end));
            parts.put("word/document.xml", out.toString().getBytes("UTF-8"));
            OutputStream os = a.getContentResolver().openOutputStream(uri, "w");
            if (os == null) throw new IllegalStateException("Không mở được tệp để ghi.");
            try (ZipOutputStream z = new ZipOutputStream(os)) {
                for (Map.Entry<String, byte[]> e : parts.entrySet()) {
                    z.putNextEntry(new ZipEntry(e.getKey())); z.write(e.getValue()); z.closeEntry();
                }
            }
            XuatMau.toast(a, "Đã xuất phiếu theo mẫu (" + list.size() + " hồ sơ).");
        } catch (Exception e) {
            XuatMau.toast(a, "Xuất Word lỗi: " + e);
        }
    }

    static byte[] bytes(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
        return b.toByteArray();
    }

    static String value(JSONObject d, String key) {
        String other = key.startsWith("ly_lich_") ? key.substring(8) : "ly_lich_" + key;
        return XuatMau.first(d, key, other);
    }

    static String xml(String s) {
        return s.replaceAll("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]", "").replace("\r", "")
                .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\n", "</w:t><w:br/><w:t xml:space=\"preserve\">");
    }

    static final Pattern PARA = Pattern.compile("<w:p(?: [^>]*)?(?<!/)>.*?</w:p>", Pattern.DOTALL);
    static final Pattern TOKEN = Pattern.compile("\u27E6(\\w+)\\|([^\u27E7]*)\u27E7");

    static String fill(Activity a, String body, JSONObject d) throws Exception {
        StringBuffer s = new StringBuffer();
        Matcher p = PARA.matcher(body);
        int drop = 0;
        while (p.find()) {
            String para = p.group(), text = para.replaceAll("<[^>]+>", "").trim();
            // Noi dung dai chiem cho cac dong cham phia sau, de so trang khong doi
            if (drop > 0 && !para.contains("<w:tbl") && !para.contains("<w:sectPr") && text.matches("[.\u2026 ]{20,}")
                    && p.start() > 0) {
                drop--; p.appendReplacement(s, ""); continue;
            }
            Matcher t = TOKEN.matcher(para);
            StringBuffer q = new StringBuffer();
            while (t.find()) {
                String v = value(d, t.group(1));
                if (!v.isEmpty() && text.equals(t.group())) {
                    int lines = 0;
                    for (String l : v.split("\n")) lines += 1 + l.length() / 95;
                    drop = lines - 1;
                }
                String put = t.group(2);
                if (!v.isEmpty()) {
                    // Chu dien vao dat thanh doan rieng co 11, khong theo co chu cua dau cham
                    String head = para.substring(0, t.start());
                    String run = head.substring(Math.max(head.lastIndexOf("<w:r>"), head.lastIndexOf("<w:r ")));
                    int x = run.indexOf("<w:rPr>"), z = run.indexOf("</w:rPr>");
                    String old = x >= 0 && z > x ? run.substring(x, z + 8) : "";
                    // Lay co chu cua nhan (doan chu dau tien trong dong)
                    Matcher lab = Pattern.compile("<w:r[ >](?:(?!</w:r>).)*?<w:t[ >]", Pattern.DOTALL).matcher(para);
                    String first = "";
                    if (lab.find()) {
                        int f = lab.group().indexOf("<w:rPr>"), g = lab.group().indexOf("</w:rPr>");
                        if (f >= 0 && g > f) first = lab.group().substring(f, g + 8);
                    }
                    // Bo co chu nho cua dau cham de chu dien vao cung co voi nhan
                    String plain = first.replaceAll("<w:(b|bCs|i|iCs|color|vertAlign)(?: [^>]*)?/>", "");
                    put = "</w:t></w:r><w:r>" + plain + "<w:t xml:space=\"preserve\"> "
                            + xml(v) + " </w:t></w:r><w:r>" + old + "<w:t xml:space=\"preserve\">";
                }
                t.appendReplacement(q, Matcher.quoteReplacement(put));
            }
            t.appendTail(q);
            p.appendReplacement(s, Matcher.quoteReplacement(q.toString()));
        }
        p.appendTail(s);
        return tables(a, s.toString(), d);
    }

    /** Chen chu vao o (hang, cot) cua bang. */
    static String put(String tbl, int row, int col, String v) {
        if (v == null || v.isEmpty()) return tbl;
        Matcher r = Pattern.compile("<w:tr[ >].*?</w:tr>", Pattern.DOTALL).matcher(tbl);
        for (int i = 0; r.find(); i++) {
            if (i != row) continue;
            Matcher c = Pattern.compile("<w:tc>.*?</w:tc>", Pattern.DOTALL).matcher(r.group());
            for (int k = 0; c.find(); k++) {
                if (k != col) continue;
                String cell = c.group();
                String run = "<w:r><w:rPr><w:sz w:val=\"18\"/></w:rPr><w:t xml:space=\"preserve\">" + xml(v) + "</w:t></w:r>";
                int at = cell.indexOf("</w:p>");
                if (at >= 0) cell = cell.substring(0, at) + run + cell.substring(at);
                else cell = cell.replaceFirst("<w:p(?: [^>]*)?/>", Matcher.quoteReplacement("<w:p>" + run + "</w:p>"));
                String line = r.group().substring(0, c.start()) + cell + r.group().substring(c.end());
                return tbl.substring(0, r.start()) + line + tbl.substring(r.end());
            }
        }
        return tbl;
    }

    static String tables(Activity a, String body, JSONObject d) throws Exception {
        Matcher m = Pattern.compile("<w:tbl>.*?</w:tbl>", Pattern.DOTALL).matcher(body);
        StringBuffer out = new StringBuffer();
        for (int n = 0; m.find(); n++) {
            String t = m.group();
            if (n == 0) t = ratings(a, t, d);
            else if (n == 1) {
                String raw = d.optString("quyet_dinh_giam_an_json");
                if (raw.isEmpty()) t = put(t, 2 - 1, 1, d.optString("giam_thoi_han"));
                else {
                    JSONArray q = new JSONArray(raw);
                    for (int i = 0; i < q.length(); i++) {
                        JSONObject o = q.optJSONObject(i);
                        if (o == null) continue;
                        String day = o.optString("ngay_ban_hanh");
                        t = put(t, i + 1, 0, day.length() >= 4 ? day.substring(day.length() - 4) : "");
                        t = put(t, i + 1, 1, o.optString("thoi_gian_giam"));
                        t = put(t, i + 1, 2, (o.optString("so_quyet_dinh") + " " + day).trim());
                        // App khong co o rieng cho toa: ghi ten toa vao "Can cu / ghi chu"
                        String cc = o.optString("can_cu").trim(), low = cc.toLowerCase(new Locale("vi"));
                        boolean toa = low.startsWith("tand") || low.startsWith("tòa") || low.startsWith("toà");
                        t = put(t, i + 1, toa ? 3 : 4, cc);
                    }
                }
            } else if (n >= 2 && n <= 4) {
                String[] lines = d.optString(new String[]{"khen_thuong", "ky_luat", "giam_rieng"}[n - 2]).trim().split("\n");
                for (int i = 0; i < lines.length; i++) t = put(t, i + 1, 1, lines[i].trim());
            }
            else if (n == 5) t = officers(t, d);
            m.appendReplacement(out, Matcher.quoteReplacement(t));
        }
        m.appendTail(out);
        return out.toString();
    }

    /** 9 o can bo quan giao: cb1..cb9 theo thu tu trai sang phai, tren xuong duoi. */
    static String officers(String tbl, JSONObject d) {
        Matcher c = Pattern.compile("<w:tc>.*?</w:tc>", Pattern.DOTALL).matcher(tbl);
        StringBuffer out = new StringBuffer();
        for (int n = 1; c.find(); n++) {
            String cell = c.group();
            String name = d.optString("cb" + n + "_ho_ten").trim();
            cell = date(cell, "(Từ ngày", "(Từ ", d.optString("cb" + n + "_tu_ngay").trim(), "");
            cell = date(cell, "đến ngày", "đến ", d.optString("cb" + n + "_den_ngay").trim(), ")");
            if (!name.isEmpty()) {
                Matcher p = PARA.matcher(cell);
                boolean signed = false, done = false;
                while (p.find()) {
                    String text = p.group().replaceAll("<[^>]+>", "").trim();
                    if (signed && !text.isEmpty()) { // thay ten in san trong mau
                        cell = cell.substring(0, p.start()) + line(p.group(), name) + cell.substring(p.end());
                        done = true;
                        break;
                    }
                    if (text.startsWith("(Ký")) signed = true;
                }
                if (!done) {
                    int at = cell.lastIndexOf("</w:tc>");
                    cell = cell.substring(0, at) + "<w:p/><w:p/><w:p/><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:sz w:val=\"18\"/></w:rPr><w:t>"
                            + xml(name) + "</w:t></w:r></w:p>" + cell.substring(at);
                }
            }
            c.appendReplacement(out, Matcher.quoteReplacement(cell));
        }
        c.appendTail(out);
        return out.toString();
    }

    static String date(String cell, String starts, String prefix, String v, String suffix) {
        if (v.isEmpty()) return cell;
        String[] x = v.split("/");
        String shown = x.length == 3 ? "ngày " + x[0] + " tháng " + x[1] + " năm " + x[2] : "ngày " + v;
        Matcher p = PARA.matcher(cell);
        while (p.find())
            if (p.group().replaceAll("<[^>]+>", "").trim().startsWith(starts))
                return cell.substring(0, p.start()) + line(p.group(), prefix + shown + suffix) + cell.substring(p.end());
        return cell;
    }

    /** Giu dinh dang dong va chu, chi thay noi dung. */
    static String line(String para, String text) {
        Matcher p = Pattern.compile("<w:pPr>.*?</w:pPr>", Pattern.DOTALL).matcher(para);
        String ppr = p.find() ? p.group() : "";
        Matcher r = Pattern.compile("<w:r[ >](?:(?!</w:r>).)*?<w:t[ >]", Pattern.DOTALL).matcher(para);
        String rpr = "";
        if (r.find()) {
            int a = r.group().indexOf("<w:rPr>"), b = r.group().indexOf("</w:rPr>");
            if (a >= 0 && b > a) rpr = r.group().substring(a, b + 8);
        }
        return "<w:p>" + ppr + "<w:r>" + rpr + "<w:t xml:space=\"preserve\">" + xml(text) + "</w:t></w:r></w:p>";
    }

    /** Bang xep loai: moi nam 1 hang; cot: nam, 12, 1, 2, QI, 3, 4, 5, QII ... */
    static String ratings(Activity a, String t, JSONObject d) throws Exception {
        Calendar now = Calendar.getInstance();
        int last = now.get(Calendar.YEAR) + (now.get(Calendar.MONTH) == Calendar.DECEMBER ? 1 : 0);
        int from = last - 1;
        Matcher y = Pattern.compile("(19|20)\\d{2}$").matcher(XuatMau.first(d, "ngay_den_trai"));
        if (y.find()) from = Math.min(from, Integer.parseInt(y.group()));
        int rows = 0;
        for (Matcher r = Pattern.compile("<w:tr[ >]").matcher(t); r.find(); ) rows++;
        from = Math.max(from, last - rows + 3); // 2 hang tieu de
        for (int year = from, row = 2; year <= last; year++, row++) {
            t = put(t, row, 0, String.valueOf(year));
            for (int q = 0; q < 4; q++) {
                for (int k = 0; k < 3; k++) {
                    int month = q == 0 ? new int[]{12, 1, 2}[k] : q * 3 + k;
                    t = put(t, row, 1 + q * 4 + k, (String) XuatMau.call(a, "monthRatingSymbol",
                            new Class<?>[]{JSONObject.class, int.class, int.class}, d, month == 12 ? year - 1 : year, month));
                }
                t = put(t, row, 4 + q * 4, (String) XuatMau.call(a, "effectiveQuarterRatingSymbol",
                        new Class<?>[]{JSONObject.class, String.class, int.class}, d, String.valueOf(year), q + 1));
            }
        }
        return t;
    }
}
