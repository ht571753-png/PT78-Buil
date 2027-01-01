package vn.pt78.offline.pro;

import android.app.*;
import android.content.DialogInterface;
import android.view.*;
import android.widget.*;
import java.util.*;

/** Xếp lại các nút ở trang chủ theo 4 nhóm. Thiếu nút chính thì giữ nguyên bố cục cũ. */
public final class BoCuc {
    private static final Locale VI = new Locale("vi");

    static void gan(final Activity a) {
        final View goc = a.getWindow().getDecorView();
        // Quay lại từ màn hình đọc phiếu: chỉ mở biểu mẫu khi đang ở trang chủ (đã mở khóa)
        goc.getViewTreeObserver().addOnWindowFocusChangeListener(new ViewTreeObserver.OnWindowFocusChangeListener() {
            public void onWindowFocusChanged(boolean co) {
                if (co) goc.post(new Runnable() { public void run() { dienPhieu(a, goc); } });
            }
        });
        goc.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
            public void onGlobalLayout() {
                goc.post(new Runnable() { public void run() { xep(a, goc); } });
            }
        });
    }
    private static Date doc(String s) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("dd/MM/yyyy", Locale.US);
        f.setLenient(false);
        try { return s.trim().length() == 10 ? f.parse(s.trim()) : null; }
        catch (java.text.ParseException e) { return null; }
    }
    private static String daLuu() {
        return NhacKyLuat.ungDung == null ? "" : NhacKyLuat.ungDung.getSharedPreferences("pt78_kyluat", 0).getString("moc", "");
    }
    private static void luuMoc(String s) {
        NhacKyLuat.ungDung.getSharedPreferences("pt78_kyluat", 0).edit().putString("moc", s).apply();
    }
    /** Màn hình Sàng lọc: gộp hai nút ngày mẫu thành một nút "Mốc tính". */
    private static void mocTinh(final Activity a, List<TextView> ds) {
        Button nut = null, bo = null;
        for (TextView t : ds) {
            if (!(t instanceof Button)) continue;
            if (t.getText().toString().equals("10/12/2026")) nut = (Button) t;
            if (t.getText().toString().equals("02/09/2027")) bo = (Button) t;
        }
        if (nut == null || bo == null || !(nut.getParent() instanceof ViewGroup)) return;
        EditText o = null;
        ViewGroup hang = (ViewGroup) nut.getParent();
        for (int i = 0; i < hang.getChildCount(); i++)
            if (hang.getChildAt(i) instanceof EditText) o = (EditText) hang.getChildAt(i);
        if (o == null) return;
        final EditText oNgay = o;
        bo.setVisibility(View.GONE);
        nut.setText("Mốc tính");
        if (doc(daLuu()) != null) oNgay.setText(daLuu());
        oNgay.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int x, int y, int z) {}
            public void onTextChanged(CharSequence s, int x, int y, int z) {}
            public void afterTextChanged(android.text.Editable e) {
                if (e.length() == 0 || doc(e.toString()) != null) luuMoc(e.toString().trim());
            }
        });
        nut.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            final EditText nhap = new EditText(a);
            nhap.setText(oNgay.getText());
            nhap.setHint("dd/MM/yyyy (để trống: hôm nay)");
            new AlertDialog.Builder(a).setTitle("Mốc tính của đợt xét").setView(nhap).setNegativeButton("Hủy", null)
                .setPositiveButton("Lưu", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) {
                    String s = nhap.getText().toString().trim();
                    if (!s.isEmpty() && doc(s) == null) Toast.makeText(a, "Sai ngày, chưa lưu", Toast.LENGTH_LONG).show();
                    else oNgay.setText(s);
                } }).show();
        }});
    }
    private static void dienPhieu(Activity a, View goc) {
        if (NhapPhieu.cho == null || goc.findViewWithTag("pt78bc") == null) return;
        org.json.JSONObject d = NhapPhieu.cho;
        String id = NhapPhieu.capNhatId;
        NhapPhieu.cho = null;
        try {
            java.lang.reflect.Method f = a.getClass().getDeclaredMethod("showFormWithPrefilledData", org.json.JSONObject.class, String.class);
            f.setAccessible(true);
            f.invoke(a, d, "ĐỌC TỪ PHIẾU");
            if (id != null) {
                java.lang.reflect.Field i = a.getClass().getDeclaredField("currentRecordId");
                i.setAccessible(true);
                i.set(a, id);
            }
        } catch (ReflectiveOperationException e) {
            Toast.makeText(a, "Không mở được biểu mẫu hồ sơ", Toast.LENGTH_LONG).show();
        }
    }
    private static void chu(View v, List<TextView> ra) {
        if (v instanceof TextView) ra.add((TextView) v);
        if (v instanceof ViewGroup)
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) chu(((ViewGroup) v).getChildAt(i), ra);
    }
    private static TextView tim(List<TextView> ds, String ten) {
        for (TextView t : ds) {
            String s = t.getText().toString().split("\n", 2)[0].replaceFirst("^[^\\p{L}\\d]+", "").trim();
            if (s.toUpperCase(VI).equals(ten.toUpperCase(VI))) return t;
        }
        return null;
    }
    /** Nút chứa dòng chữ: chính nó hoặc khung cha gần nhất bấm được. */
    private static View nut(List<TextView> ds, String ten, ViewGroup cot) {
        View v = tim(ds, ten);
        while (v != null && v != cot && !v.hasOnClickListeners())
            v = v.getParent() instanceof View ? (View) v.getParent() : null;
        return v == cot ? null : v;
    }

    private static void xep(final Activity a, View goc) {
        List<TextView> ds = new ArrayList<>();
        chu(goc, ds);
        mocTinh(a, ds);
        TextView dau = tim(ds, "QUẢN LÝ HỒ SƠ & NGHIỆP VỤ");
        if (dau == null || !(dau.getParent() instanceof LinearLayout)) return;
        LinearLayout cot = (LinearLayout) dau.getParent();
        if ("pt78bc".equals(cot.getTag())) return;
        if (nut(ds, "THÊM HỒ SƠ MỚI", cot) == null || nut(ds, "Nhắc việc & cảnh báo", cot) == null) return;
        cot.setTag("pt78bc");
        LichSu.cai(a);

        TextView phienBan = null;
        for (TextView t : ds) if (t.getText().toString().contains("Phiên bản 1.0")) phienBan = t;
        if (phienBan != null) phienBan.setText(phienBan.getText().toString().replace("1.0", "2.4"));
        TextView loi = tim(ds, "Chất lượng dữ liệu");
        if (loi != null) loi.setText(loi.getText().toString().replace("Chất lượng dữ liệu", "Kiểm tra lỗi hồ sơ"));

        final View sl = nut(ds, "SAO LƯU DỮ LIỆU", cot), kp = nut(ds, "KHÔI PHỤC DỮ LIỆU", cot),
                ma = nut(ds, "Sao lưu mã hóa", cot), tra = nut(ds, "TÍNH THỬ THÁCH KỶ LUẬT (TT85)", cot),
                khoa = nut(ds, "KHÓA ỨNG DỤNG", cot);
        int cho = cot.indexOfChild(dau);

        if (khoa != null) {
            khoa.setVisibility(View.GONE);
            Button b = new Button(a);
            b.setText("Khóa");
            b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { khoa.performClick(); } });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
            p.gravity = Gravity.END;
            cot.addView(b, 0, p);
            cho++;
        }
        cho = nhom(cot, cho, dau, "HỒ SƠ", ds, "THÊM HỒ SƠ MỚI", "NHẬP TỪ FILE WORD / EXCEL", "QUẢN LÝ DANH SÁCH");
        Button dp = new Button(a);
        dp.setText("Đọc phiếu thông tin (scan Word)");
        dp.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            a.startActivity(new android.content.Intent(a, NhapPhieu.class));
        }});
        cot.addView(dp, cho++, new LinearLayout.LayoutParams(-1, -2));

        cho = nhom(cot, cho, dau, "THEO DÕI HẰNG NGÀY", ds, "Nhắc việc & cảnh báo", "SÀNG LỌC GIẢM ÁN & TTCTH");
        Button lich = new Button(a);
        lich.setText("Lịch công việc");
        lich.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { LichCongViec.mo(a); } });
        cot.addView(lich, cho++, new LinearLayout.LayoutParams(-1, -2));
        Button xl = new Button(a);
        xl.setText("Xếp loại tháng theo tổ");
        xl.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { XepLoaiTo.mo(a); } });
        cot.addView(xl, cho++, new LinearLayout.LayoutParams(-1, -2));
        Button xq = new Button(a);
        xq.setText("Xếp loại quý theo tổ");
        xq.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { XepLoaiTo.moQuy(a); } });
        cot.addView(xq, cho++, new LinearLayout.LayoutParams(-1, -2));
        Button xc = new Button(a);
        xc.setText("Nhập xếp loại cũ");
        xc.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { XepLoaiTo.moCu(a); } });
        cot.addView(xc, cho++, new LinearLayout.LayoutParams(-1, -2));
        Button kl = new Button(a);
        kl.setText("Kỷ luật & tiến bộ");
        kl.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            chon(a, new String[]{"Theo dõi, thêm lần kỷ luật", "Tra cứu thời hạn thử thách"}, new Runnable[]{
                new Runnable() { public void run() { NhacKyLuat.danhSach(a); } }, bam(tra)});
        }});
        cot.addView(kl, cho++, new LinearLayout.LayoutParams(-1, -2));
        if (tra != null) tra.setVisibility(View.GONE);

        cho = nhom(cot, cho, dau, "TRA CỨU, BÁO CÁO", ds, "Thư viện pháp luật", "Thống kê & xuất CSV",
                "Kiểm tra lỗi hồ sơ", "Tính mốc thời gian án");

        Button xd = new Button(a);
        xd.setText("Xem & xuất danh sách");
        xd.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { XuatDanhSach.mo(a); } });
        cot.addView(xd, cho++, new LinearLayout.LayoutParams(-1, -2));
        Button mb = new Button(a);
        mb.setText("In theo biểu mẫu");
        mb.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            a.startActivity(new android.content.Intent(a, MauBieu.class));
        }});
        cot.addView(mb, cho++, new LinearLayout.LayoutParams(-1, -2));

        cho = nhom(cot, cho, dau, "HỆ THỐNG", ds, "ĐỔI MÃ PIN");
        Button ls = new Button(a);
        ls.setText("Lịch sử chỉnh sửa");
        ls.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { LichSu.mo(a); } });
        cot.addView(ls, cho++, new LinearLayout.LayoutParams(-1, -2));
        Button tb = new Button(a);
        tb.setText("Thử thông báo");
        tb.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            ThongBao.xinQuyen(a);
            ThongBao.bao(a, true);
        }});
        cot.addView(tb, cho++, new LinearLayout.LayoutParams(-1, -2));
        if (ma != null && kp != null) {
            Button b = new Button(a);
            b.setText("Sao lưu / Khôi phục");
            b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                chon(a, new String[]{"Sao lưu, khôi phục có mã hóa (nên dùng)", "Khôi phục tệp cũ không mã hóa"},
                        new Runnable[]{bam(ma), bam(kp)});
            }});
            cot.addView(b, cho++, new LinearLayout.LayoutParams(-1, -2));
            ma.setVisibility(View.GONE);
            kp.setVisibility(View.GONE);
            if (sl != null) sl.setVisibility(View.GONE);
        }
        dau.setVisibility(View.GONE);
        for (String cu : new String[]{"TRUNG TÂM NGHIỆP VỤ", "DỮ LIỆU & BẢO MẬT"}) {
            TextView t = tim(ds, cu);
            if (t != null) t.setVisibility(View.GONE);
        }
    }
    /** Chuyển các nút tìm thấy xuống dưới tiêu đề nhóm; trả về vị trí chèn tiếp theo. */
    private static int nhom(LinearLayout cot, int cho, TextView mau, String ten, List<TextView> ds, String... nuts) {
        TextView h = new TextView(cot.getContext());
        h.setText(ten);
        h.setTextColor(mau.getTextColors());
        h.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, mau.getTextSize());
        h.setTypeface(mau.getTypeface());
        h.setPadding(mau.getPaddingLeft(), 32, mau.getPaddingRight(), 12);
        cot.addView(h, cho++);
        for (String n : nuts) {
            View v = nut(ds, n, cot);
            if (v == null) continue;
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
            p.setMargins(0, 6, 0, 6);
            if (cot.indexOfChild(v) >= 0 && cot.indexOfChild(v) < cho) cho--;
            ((ViewGroup) v.getParent()).removeView(v);
            cot.addView(v, cho++, p);
        }
        return cho;
    }
    private static Runnable bam(final View v) {
        return new Runnable() { public void run() { if (v != null) v.performClick(); } };
    }
    private static void chon(Activity a, String[] ten, final Runnable[] viec) {
        new AlertDialog.Builder(a).setItems(ten, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int w) { viec[w].run(); }
        }).show();
    }
}
