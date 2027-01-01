package vn.pt78.offline.pro;

import java.io.*;
import java.util.*;
import java.util.regex.*;
import java.util.zip.*;

/** Điền dữ liệu vào tệp .docx có ký hiệu {ten_o}. Bảng có {stt}: lặp dòng; không có: mỗi người một trang. */
public final class MauWord {
    private static final Pattern DOAN = Pattern.compile("<w:p[ >].*?</w:p>", Pattern.DOTALL);
    private static final Pattern CHU = Pattern.compile("(<w:t(?: [^>]*)?>)([^<]*)(</w:t>)");
    private static final Pattern DONG = Pattern.compile("<w:tr[ >].*?</w:tr>", Pattern.DOTALL);
    private static final Pattern KY_HIEU = Pattern.compile("\\{([a-z0-9_]+)\\}");

    private static String an(String s) { return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); }
    private static String chuCua(String xml) {
        StringBuilder s = new StringBuilder();
        Matcher m = CHU.matcher(xml);
        while (m.find()) s.append(m.group(2));
        return s.toString();
    }
    /** Thay ký hiệu, kể cả khi Word cắt ký hiệu thành nhiều đoạn chữ; giữ định dạng phần còn lại. */
    static String dienDoan(String p, Map<String, String> v) {
        List<int[]> o = new ArrayList<>();
        List<StringBuilder> moi = new ArrayList<>();
        Matcher m = CHU.matcher(p);
        while (m.find()) { o.add(new int[]{m.start(), m.end()}); moi.add(new StringBuilder()); }
        String tat = chuCua(p);
        if (tat.indexOf('{') < 0) return p;
        Map<Integer, int[]> thay = new HashMap<>();
        Map<Integer, String> gt = new HashMap<>();
        Matcher k = KY_HIEU.matcher(tat);
        while (k.find()) if (v.containsKey(k.group(1))) {
            thay.put(k.start(), new int[]{k.end()});
            gt.put(k.start(), an(v.get(k.group(1))));
        }
        m.reset();
        int vt = 0, boDen = 0;
        for (int i = 0; m.find(); i++)
            for (int c = 0; c < m.group(2).length(); c++, vt++) {
                if (thay.containsKey(vt)) { moi.get(i).append(gt.get(vt)); boDen = thay.get(vt)[0]; }
                if (vt >= boDen) moi.get(i).append(m.group(2).charAt(c));
            }
        StringBuilder r = new StringBuilder(p);
        for (int i = o.size() - 1; i >= 0; i--)
            r.replace(o.get(i)[0], o.get(i)[1], "<w:t xml:space=\"preserve\">" + moi.get(i) + "</w:t>");
        return r.toString();
    }
    private static String dien(String xml, Map<String, String> v) {
        Matcher m = DOAN.matcher(xml);
        StringBuffer r = new StringBuffer();
        while (m.find()) m.appendReplacement(r, Matcher.quoteReplacement(dienDoan(m.group(), v)));
        m.appendTail(r);
        return r.toString();
    }
    static String thanBai(String xml, List<Map<String, String>> ds) {
        Matcher d = DONG.matcher(xml);
        while (d.find()) if (chuCua(d.group()).contains("{stt}")) {
            StringBuilder dong = new StringBuilder();
            for (Map<String, String> v : ds) dong.append(dien(d.group(), v));
            Map<String, String> chung = new HashMap<>();
            if (!ds.isEmpty()) for (String k : new String[]{"ngay_in", "thang", "quy"}) chung.put(k, ds.get(0).get(k));
            return dien(xml.substring(0, d.start()), chung) + dong + dien(xml.substring(d.end()), chung);
        }
        int a = xml.indexOf("<w:body>") + 8, b = xml.lastIndexOf("<w:sectPr");
        if (b < a) b = xml.lastIndexOf("</w:body>");
        StringBuilder s = new StringBuilder(xml.substring(0, a));
        for (int i = 0; i < ds.size(); i++) {
            if (i > 0) s.append("<w:p><w:r><w:br w:type=\"page\"/></w:r></w:p>");
            s.append(dien(xml.substring(a, b), ds.get(i)));
        }
        return s.append(xml.substring(b)).toString();
    }
    public static byte[] tao(InputStream mau, List<Map<String, String>> ds) throws IOException {
        ByteArrayOutputStream ra = new ByteArrayOutputStream();
        boolean co = false;
        try (ZipInputStream vao = new ZipInputStream(mau); ZipOutputStream z = new ZipOutputStream(ra)) {
            byte[] dem = new byte[8192];
            for (ZipEntry e; (e = vao.getNextEntry()) != null; ) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                for (int n; (n = vao.read(dem)) > 0; ) b.write(dem, 0, n);
                byte[] du = b.toByteArray();
                if (e.getName().equals("word/document.xml")) {
                    co = true;
                    du = thanBai(new String(du, "UTF-8"), ds).getBytes("UTF-8");
                } else if (e.getName().matches("word/(header|footer)\\d*\\.xml") && !ds.isEmpty())
                    du = dien(new String(du, "UTF-8"), ds.get(0)).getBytes("UTF-8");
                z.putNextEntry(new ZipEntry(e.getName()));
                z.write(du);
            }
        }
        if (!co) throw new IOException("Tệp không phải Word .docx");
        return ra.toByteArray();
    }
}
