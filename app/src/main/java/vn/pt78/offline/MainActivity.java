package vn.pt78.offline;

import android.app.Activity;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import android.database.sqlite.SQLiteOpenHelper;
import android.content.ContentValues;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.pdf.PdfDocument;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.HorizontalScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.webkit.WebView;
import android.webkit.WebSettings;
import android.print.PrintAttributes;
import android.print.PrintManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.GeneralSecurityException;
import java.security.spec.KeySpec;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;

public class MainActivity extends Activity {

    private static final String PREFS = "PT78_DATA";
    private static final String RECORDS = "records";
    private static final String PIN_HASH = "pin_hash";
    private static final String PIN_SALT = "pin_salt";
    private static final String PIN_ALGORITHM = "pin_algorithm";
    private static final String PIN_ROUNDS = "pin_rounds";
    private static final String PIN_FORMAT_VERSION = "pin_format_version";
    private static final int PIN_KDF_ROUNDS = 120000;
    private static final int PIN_KEY_BITS = 256;
    private boolean sessionUnlocked = false;
    private boolean suppressAutoLock = false;
    private boolean databaseHealthChecked = false;

    private static final int REQ_BACKUP = 1001;
    private static final int REQ_RESTORE = 1002;
    private static final int REQ_PDF = 1003;
    private static final int REQ_DOCX = 1004;
    private static final int REQ_EXCEL = 1005;
    private static final int REQ_IMPORT_FILE = 1006;

    private SharedPreferences prefs;
    private LinearLayout formContainer;
    private final List<EditText> fields = new ArrayList<>();
    private final List<String> fieldKeys = new ArrayList<>();

    private String currentRecordId = "";
    private View lockedView, lockView, homeView, formView;
    private JSONObject pendingImportData = null;
    private String pendingPdfRecordId = "";
    private String pendingDocxRecordId = "";
    private String pendingExcelRecordId = "";
    private final List<String> pendingExcelIds = new ArrayList<>();
    private final List<String> pendingDocxIds = new ArrayList<>();
    private final List<String> selectedRecordIds = new ArrayList<>();

    private AppDatabase appDatabase;
    // Bộ lọc nhanh từ các thẻ thống kê màn hình chính:
    // "" = Tất cả | "RATED" = Đã xếp loại | "EXPIRING" = Sắp mãn hạn (60 ngày) | "UNRATED_MONTH" = Chưa xếp loại tháng hiện tại
    private String activeListFilter = "";
    private String filterBatchMilestoneDate = "10/12/2026";
    private String filterBatchStatus = "ALL"; // ALL | ELIGIBLE_REDUCTION | TIME_ONLY_CHECK | NOT_ELIGIBLE
    private String filterRatingLevel = ""; // "" | T | Kh | TB | K | CĐ | UNRATED
    private String filterRatingQuarter = "ALL"; // ALL | Q1 | Q2 | Q3 | Q4
    private String filterRatingYear = "2026";
    private String filterRewardMode = "ALL"; // ALL | HAS_REWARD | NO_REWARD | REWARD_6M | REWARD_YEAR
    private String filterDisciplineMode = "ALL"; // ALL | HAS_DISCIPLINE | IN_PROBATION | PROGRESS_APPROVED | NO_DISCIPLINE
    private boolean filterSpecialCase = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Không cho phép chụp màn hình, quay màn hình hoặc hiển thị nội dung app
        // trong ảnh xem trước của trình đa nhiệm.
        getWindow().setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE
        );

        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        appDatabase = new AppDatabase(this);
        migrateLegacyRecordsToSqlite();

        if (!hasPin()) {
            showCreatePin();
        } else {
            sessionUnlocked = false;
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (hasPin() && !sessionUnlocked) {
            showUnlock();
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (hasPin() && !suppressAutoLock) {
            sessionUnlocked = false;
        }
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private TextView titleText(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(21);
        tv.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        tv.setTextColor(Color.rgb(25, 45, 70));
        tv.setGravity(Gravity.CENTER_VERTICAL);
        tv.setPadding(dp(8), dp(10), dp(8), dp(10));
        return tv;
    }

    private Button button(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(14);
        b.setAllCaps(false);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setTextColor(Color.rgb(35, 45, 58));
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(50));
        b.setMinWidth(0);
        b.setPadding(dp(10), dp(4), dp(10), dp(4));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(dp(10));
        bg.setStroke(dp(1), Color.rgb(215, 222, 231));
        b.setBackground(bg);
        return b;
    }

    private void addSpace(LinearLayout parent, int heightDp) {
        SpaceView space = new SpaceView(this);
        parent.addView(space, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(heightDp)
        ));
    }

    private static class SpaceView extends View {
        public SpaceView(Context context) {
            super(context);
        }
    }

    private void showMessage(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    // =========================================================
    // PIN & AUTH
    // =========================================================

    private boolean hasPin() {
        return prefs.contains(PIN_HASH) && prefs.contains(PIN_SALT);
    }

    private String randomSalt() {
        byte[] bytes = new byte[16];
        new SecureRandom().nextBytes(bytes);
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) sb.append(String.format(Locale.US, "%02x", b & 0xff));
        return sb.toString();
    }

    private String sha256(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] result = md.digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : result) sb.append(String.format(Locale.US, "%02x", b & 0xff));
            return sb.toString();
        } catch (Exception e) { return ""; }
    }

    private String pbkdf2Pin(String pin, String saltHex, int rounds) {
        try {
            KeySpec spec = new PBEKeySpec(pin.toCharArray(), hexToBytes(saltHex), rounds, PIN_KEY_BITS);
            SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            return bytesToHex(factory.generateSecret(spec).getEncoded());
        } catch (GeneralSecurityException e) { return ""; }
    }

    private byte[] hexToBytes(String hex) {
        if (hex == null || (hex.length() & 1) != 0) return new byte[0];
        byte[] out = new byte[hex.length() / 2];
        for (int i = 0; i < out.length; i++) {
            int hi = Character.digit(hex.charAt(i * 2), 16);
            int lo = Character.digit(hex.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) return new byte[0];
            out[i] = (byte)((hi << 4) | lo);
        }
        return out;
    }

    private String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(String.format(Locale.US, "%02x", b & 0xff));
        return sb.toString();
    }

    private boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) return false;
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    private String hashPin(String pin, String salt) {
        return pbkdf2Pin(pin, salt, PIN_KDF_ROUNDS);
    }

    private boolean verifyAndUpgradePin(String entered) {
        String salt = prefs.getString(PIN_SALT, "");
        String stored = prefs.getString(PIN_HASH, "");
        if (salt.isEmpty() || stored.isEmpty()) return false;

        String algorithm = prefs.getString(PIN_ALGORITHM, "");
        int rounds = prefs.getInt(PIN_ROUNDS, 0);
        if ("PBKDF2WithHmacSHA256".equals(algorithm) && rounds > 0) {
            return constantTimeEquals(pbkdf2Pin(entered, salt, rounds), stored);
        }

        // Tương thích PIN cũ SHA-256: nếu đúng, nâng cấp ngay sang PBKDF2.
        if (constantTimeEquals(sha256(salt + ":" + entered), stored)) {
            String newSalt = randomSalt();
            boolean ok = prefs.edit()
                    .putString(PIN_SALT, newSalt)
                    .putString(PIN_HASH, hashPin(entered, newSalt))
                    .putString(PIN_ALGORITHM, "PBKDF2WithHmacSHA256")
                    .putInt(PIN_ROUNDS, PIN_KDF_ROUNDS)
                    .putInt(PIN_FORMAT_VERSION, 2)
                    .commit();
            return ok;
        }
        return false;
    }

    private boolean validPin(String pin) {
        if (pin == null) return false;
        if (pin.length() < 6 || pin.length() > 12) return false;
        for (int i = 0; i < pin.length(); i++) if (!Character.isDigit(pin.charAt(i))) return false;
        return true;
    }

    private void showCreatePin() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24), dp(24), dp(24), dp(24));

        TextView title = titleText("PT78 Offline");
        box.addView(title);

        TextView info = new TextView(this);
        info.setText("Thiết lập mã PIN lần đầu\n\nMã PIN từ 6 đến 12 chữ số.\nDữ liệu được lưu trên thiết bị.");
        info.setTextSize(16);
        info.setPadding(0, dp(12), 0, dp(16));
        box.addView(info);

        EditText pin = new EditText(this);
        pin.setHint("Nhập mã PIN");
        pin.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        box.addView(pin, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(58)));

        EditText confirm = new EditText(this);
        confirm.setHint("Nhập lại mã PIN");
        confirm.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        box.addView(confirm, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(58)));

        Button save = button("TẠO MÃ PIN");
        box.addView(save);

        save.setOnClickListener(v -> {
            String p1 = pin.getText().toString();
            String p2 = confirm.getText().toString();

            if (!validPin(p1)) {
                showMessage("Mã PIN phải có từ 6 đến 12 chữ số.");
                return;
            }
            if (!p1.equals(p2)) {
                showMessage("Hai mã PIN không giống nhau.");
                return;
            }

            String salt = randomSalt();
            String hash = hashPin(p1, salt);

            boolean saved = prefs.edit().putString(PIN_SALT, salt).putString(PIN_HASH, hash).putString(PIN_ALGORITHM, "PBKDF2WithHmacSHA256").putInt(PIN_ROUNDS, PIN_KDF_ROUNDS).putInt(PIN_FORMAT_VERSION, 2).commit();
            if (!saved) {
                showMessage("Không thể lưu mã PIN. Vui lòng thử lại.");
                return;
            }
            sessionUnlocked = true;
            showMessage("Đã tạo mã PIN.");
            showHome();
        });

        setContentView(box);
    }

    private void showUnlock() {
        ViewGroup holder = findViewById(android.R.id.content);
        View current = holder.getChildAt(0);
        if (current != null && current != lockView) lockedView = current;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24), dp(40), dp(24), dp(24));

        TextView title = titleText("PT78 Offline");
        box.addView(title);

        TextView info = new TextView(this);
        info.setText("Nhập mã PIN để mở ứng dụng");
        info.setGravity(Gravity.CENTER);
        info.setTextSize(16);
        info.setPadding(0, dp(8), 0, dp(20));
        box.addView(info);

        EditText pin = new EditText(this);
        pin.setHint("Mã PIN");
        pin.setGravity(Gravity.CENTER);
        pin.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        box.addView(pin, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(60)));

        Button unlock = button("MỞ KHÓA");
        box.addView(unlock);

        unlock.setOnClickListener(v -> {
            String entered = pin.getText().toString();
            long wait = prefs.getLong("pin_lock_until", 0) - System.currentTimeMillis();
            if (wait > 0) {
                showMessage("Nhập sai nhiều lần. Thử lại sau " + (wait / 1000 + 1) + " giây.");
                return;
            }
            if (verifyAndUpgradePin(entered)) {
                prefs.edit().remove("pin_fails").remove("pin_lock_until").apply();
                sessionUnlocked = true;
                if (lockedView != null) setContentView(lockedView);
                else showHome();
                lockedView = null;
            } else {
                int fails = prefs.getInt("pin_fails", 0) + 1;
                SharedPreferences.Editor e = prefs.edit().putInt("pin_fails", fails);
                if (fails >= 5) e.putLong("pin_lock_until",
                        System.currentTimeMillis() + 30000L * Math.min(fails - 4, 20));
                e.commit();
                showMessage("Mã PIN không đúng.");
                pin.setText("");
            }
        });

        lockView = box;
        setContentView(box);
        pin.requestFocus();
    }

    private void changePin() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(20), dp(20), dp(20));

        EditText oldPin = new EditText(this);
        oldPin.setHint("Mã PIN hiện tại");
        oldPin.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        box.addView(oldPin);

        EditText newPin = new EditText(this);
        newPin.setHint("Mã PIN mới");
        newPin.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        box.addView(newPin);

        EditText confirm = new EditText(this);
        confirm.setHint("Nhập lại mã PIN mới");
        confirm.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        box.addView(confirm);

        new AlertDialog.Builder(this)
                .setTitle("Đổi mã PIN")
                .setView(box)
                .setNegativeButton("Hủy", null)
                .setPositiveButton("Đổi", (dialog, which) -> {
                    String old = oldPin.getText().toString();
                    String np = newPin.getText().toString();
                    String cp = confirm.getText().toString();

                    if (!verifyAndUpgradePin(old)) {
                        showMessage("Mã PIN hiện tại không đúng.");
                        return;
                    }
                    if (!validPin(np)) {
                        showMessage("Mã PIN mới phải có 6-12 chữ số.");
                        return;
                    }
                    if (!np.equals(cp)) {
                        showMessage("Hai mã PIN mới không giống nhau.");
                        return;
                    }

                    String newSalt = randomSalt();
                    prefs.edit().putString(PIN_SALT, newSalt).putString(PIN_HASH, hashPin(np, newSalt)).putString(PIN_ALGORITHM, "PBKDF2WithHmacSHA256").putInt(PIN_ROUNDS, PIN_KDF_ROUNDS).putInt(PIN_FORMAT_VERSION, 2).commit();
                    showMessage("Đã đổi mã PIN.");
                })
                .show();
    }

    // =========================================================
    // HOME
    // =========================================================

    private void showHome() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(245, 247, 250));

        ScrollView scroll = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(14), dp(16), dp(24));
        scroll.addView(content);

        TextView header = titleText("PT78 OFFLINE");
        header.setTextSize(24);
        header.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        header.setPadding(dp(4), dp(8), dp(4), dp(2));
        content.addView(header);

        TextView subtitle = new TextView(this);
        subtitle.setText("HỒ SƠ ĐIỆN TỬ • THEO DÕI CHẤP HÀNH ÁN PHẠT TÙ");
        subtitle.setTextSize(12);
        subtitle.setTypeface(Typeface.DEFAULT_BOLD);
        subtitle.setTextColor(Color.rgb(90, 96, 105));
        subtitle.setPadding(dp(4), 0, dp(4), dp(14));
        content.addView(subtitle);

        int total = 0;
        int withRating = 0;
        try {
            JSONArray rs = getRecords();
            total = rs.length();
            for (int i = 0; i < rs.length(); i++) {
                JSONObject r = rs.optJSONObject(i);
                JSONObject d = r == null ? null : r.optJSONObject("data");
                if (d != null && hasAnyManualRating(d)) withRating++;
            }
        } catch (Exception ignored) {
            // Giao diện vẫn mở được nếu dữ liệu đang cần phục hồi/kiểm tra.
        }

        int expiringSoon = 0;
        int missingCurrentMonthRating = 0;
        try {
            JSONArray rs = getRecords();
            java.util.Calendar nowCal = java.util.Calendar.getInstance();
            int curY = nowCal.get(java.util.Calendar.YEAR);
            int curM = nowCal.get(java.util.Calendar.MONTH) + 1;
            Date today = new Date();
            Date in60Days = addDays(today, 60);
            for (int i = 0; i < rs.length(); i++) {
                JSONObject r = rs.optJSONObject(i);
                JSONObject d = r == null ? null : r.optJSONObject("data");
                if (d == null) continue;
                Date end = calculateEndDate(d);
                if (end != null && !end.before(today) && !end.after(in60Days)) expiringSoon++;
                if (eligibleDaysInMonth(d, curY, curM) >= 21 && monthRatingSymbol(d, curY, curM).isEmpty()) {
                    missingCurrentMonthRating++;
                }
            }
        } catch (Exception ignored) {}

        TextView cardAll = homeStatCard("TỔNG HỒ SƠ", String.valueOf(total), Color.rgb(31, 58, 88), Color.WHITE);
        TextView cardRated = homeStatCard("ĐÃ XẾP LOẠI", String.valueOf(withRating), Color.rgb(24, 106, 59), Color.rgb(244, 251, 247));
        TextView cardExpiring = homeStatCard("SẮP MÃN HẠN (60N)", String.valueOf(expiringSoon), Color.rgb(180, 83, 9), Color.rgb(255, 249, 240));
        TextView cardUnrated = homeStatCard("CHƯA XẾP LOẠI THÁNG", String.valueOf(missingCurrentMonthRating), Color.rgb(185, 28, 28), Color.rgb(254, 245, 245));

        cardAll.setOnClickListener(v -> showRecordList(""));
        cardRated.setOnClickListener(v -> showRecordList("RATED"));
        cardExpiring.setOnClickListener(v -> showRecordList("EXPIRING"));
        cardUnrated.setOnClickListener(v -> showRecordList("UNRATED_MONTH"));

        LinearLayout stats = new LinearLayout(this);
        stats.setOrientation(LinearLayout.HORIZONTAL);
        stats.setPadding(0, 0, 0, dp(8));
        stats.addView(cardAll, new LinearLayout.LayoutParams(0, dp(84), 1));
        stats.addView(new SpaceView(this), new LinearLayout.LayoutParams(dp(8), 1));
        stats.addView(cardRated, new LinearLayout.LayoutParams(0, dp(84), 1));
        content.addView(stats);

        LinearLayout alertStats = new LinearLayout(this);
        alertStats.setOrientation(LinearLayout.HORIZONTAL);
        alertStats.setPadding(0, 0, 0, dp(12));
        alertStats.addView(cardExpiring, new LinearLayout.LayoutParams(0, dp(84), 1));
        alertStats.addView(new SpaceView(this), new LinearLayout.LayoutParams(dp(8), 1));
        alertStats.addView(cardUnrated, new LinearLayout.LayoutParams(0, dp(84), 1));
        content.addView(alertStats);

        int totalRewarded = 0;
        int totalDisciplined = 0;
        try {
            JSONArray rs = getRecords();
            for (int i = 0; i < rs.length(); i++) {
                JSONObject r = rs.optJSONObject(i);
                JSONObject d = r == null ? null : r.optJSONObject("data");
                if (d == null) continue;
                if (hasRewardRecord(d)) totalRewarded++;
                if (hasDisciplineRecord(d)) totalDisciplined++;
            }
        } catch (Exception ignored) {}

        TextView cardReward = homeStatCard("KHEN THƯỞNG", String.valueOf(totalRewarded), Color.rgb(15, 118, 110), Color.rgb(240, 253, 250));
        TextView cardDiscipline = homeStatCard("BỊ KỶ LUẬT", String.valueOf(totalDisciplined), Color.rgb(146, 64, 14), Color.rgb(255, 251, 235));
        cardReward.setOnClickListener(v -> showRecordList("REWARDED"));
        cardDiscipline.setOnClickListener(v -> showRecordList("DISCIPLINED"));

        LinearLayout extraStats = new LinearLayout(this);
        extraStats.setOrientation(LinearLayout.HORIZONTAL);
        extraStats.setPadding(0, 0, 0, dp(12));
        extraStats.addView(cardReward, new LinearLayout.LayoutParams(0, dp(84), 1));
        extraStats.addView(new SpaceView(this), new LinearLayout.LayoutParams(dp(8), 1));
        extraStats.addView(cardDiscipline, new LinearLayout.LayoutParams(0, dp(84), 1));
        content.addView(extraStats);

        TextView mainTitle = sectionTitle("QUẢN LÝ HỒ SƠ & NGHIỆP VỤ");
        content.addView(mainTitle);

        Button add = professionalHomeButton("➕", "THÊM HỒ SƠ MỚI", "Tạo hồ sơ phạm nhân mới (nhập tay)");
        Button importFileBtn = professionalHomeButton("📥", "NHẬP TỪ FILE WORD / EXCEL", "Tự động đọc hồ sơ từ .docx hoặc danh sách .xlsx");
        Button list = professionalHomeButton("☰", "QUẢN LÝ DANH SÁCH", "Xem, tìm kiếm, chọn, xuất Excel/Word và in");
        Button screenBtn = professionalHomeButton("⚖", "SÀNG LỌC GIẢM ÁN & TTCTH", "Tự động rà soát mốc 1/3, 1/2 án, án phí & tiền án");
        Button discBtn = professionalHomeButton("📋", "TÍNH THỬ THÁCH KỶ LUẬT (TT85)", "Tính thời hạn xếp loại Kém, Trung bình & mốc tiến bộ");
        content.addView(add);
        content.addView(importFileBtn);
        content.addView(list);
        content.addView(screenBtn);
        content.addView(discBtn);

        TextView dataTitle = sectionTitle("DỮ LIỆU & BẢO MẬT");
        content.addView(dataTitle);

        Button backup = professionalHomeButton("💾", "SAO LƯU DỮ LIỆU", "Tạo bản sao dữ liệu để bảo quản an toàn");
        Button restore = professionalHomeButton("↩", "KHÔI PHỤC DỮ LIỆU", "Khôi phục từ tệp sao lưu đã tạo trước đó");
        Button changePin = professionalHomeButton("🔐", "ĐỔI MÃ PIN", "Thay đổi mã PIN bảo vệ ứng dụng");
        Button lock = professionalHomeButton("🔒", "KHÓA ỨNG DỤNG", "Khóa ngay màn hình và yêu cầu nhập PIN");
        content.addView(backup);
        content.addView(restore);
        content.addView(changePin);
        content.addView(lock);

        LinearLayout note = new LinearLayout(this);
        note.setOrientation(LinearLayout.VERTICAL);
        note.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable noteBg = new GradientDrawable();
        noteBg.setColor(Color.WHITE);
        noteBg.setCornerRadius(dp(12));
        noteBg.setStroke(dp(1), Color.rgb(225, 228, 233));
        note.setBackground(noteBg);

        TextView noteTitle = new TextView(this);
        noteTitle.setText("TRẠNG THÁI HỆ THỐNG");
        noteTitle.setTypeface(Typeface.DEFAULT_BOLD);
        noteTitle.setTextSize(13);
        noteTitle.setTextColor(Color.rgb(45, 50, 55));
        note.addView(noteTitle);

        TextView noteText = new TextView(this);
        noteText.setText("✓ Hoạt động Offline\n✓ Dữ liệu lưu trong SQLite trên thiết bị\n✓ Xếp loại tháng/quý: cán bộ nhập trực tiếp\n✓ Có kiểm tra dữ liệu trước khi sao lưu/khôi phục");
        noteText.setTextSize(13);
        noteText.setTextColor(Color.rgb(80, 85, 92));
        noteText.setPadding(0, dp(5), 0, 0);
        note.addView(noteText);
        content.addView(note, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView version = new TextView(this);
        version.setText("PT78 Offline • Phiên bản 1.0");
        version.setTextSize(11);
        version.setTextColor(Color.GRAY);
        version.setGravity(Gravity.CENTER);
        version.setPadding(0, dp(14), 0, 0);
        content.addView(version);

        add.setOnClickListener(v -> showForm(null));
        importFileBtn.setOnClickListener(v -> startImportFromFile());
        list.setOnClickListener(v -> showRecordList(""));
        screenBtn.setOnClickListener(v -> showBatchReductionScreeningScreen());
        discBtn.setOnClickListener(v -> showDisciplineCalculatorDialog());
        backup.setOnClickListener(v -> startBackup());
        restore.setOnClickListener(v -> startRestore());
        changePin.setOnClickListener(v -> changePin());
        lock.setOnClickListener(v -> { sessionUnlocked = false; showUnlock(); });

        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        homeView = root;
        setContentView(root);
    }

    private boolean hasAnyManualRating(JSONObject d) {
        if (d == null) return false;
        Iterator<String> it = d.keys();
        while (it.hasNext()) {
            String key = it.next();
            if (key != null && key.startsWith("rating_") && !d.optString(key, "").trim().isEmpty()) return true;
        }
        return false;
    }

    private TextView homeStatCard(String label, String value, int accentColor, int fillColor) {
        TextView tv = new TextView(this);
        tv.setText(value + "\n" + label + "\nChạm để xem ›");
        tv.setTextSize(13);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setTextColor(accentColor);
        tv.setPadding(dp(6), dp(6), dp(6), dp(6));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(fillColor);
        bg.setCornerRadius(dp(12));
        bg.setStroke(dp(1), Color.rgb(210, 218, 228));
        tv.setBackground(bg);
        return tv;
    }

    private Button professionalHomeButton(String icon, String title, String subtitle) {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
        b.setText(icon + "   " + title + "\n       " + subtitle);
        b.setTextSize(14);
        b.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        b.setTextColor(Color.rgb(32, 45, 60));
        b.setPadding(dp(14), dp(4), dp(10), dp(4));
        b.setMinHeight(0);
        b.setMinWidth(0);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(dp(14));
        bg.setStroke(dp(1), Color.rgb(215, 222, 231));
        b.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(70));
        lp.setMargins(0, 0, 0, dp(10));
        b.setLayoutParams(lp);
        return b;
    }

    // =========================================================
    // FORM NHẬP LIỆU
    // =========================================================

    private void clearFormLists() {
        fields.clear();
        fieldKeys.clear();
    }

    private TextView sectionTitle(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(15);
        tv.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        tv.setTextColor(Color.rgb(31, 58, 88));
        tv.setPadding(dp(14), dp(10), dp(14), dp(10));
        tv.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.rgb(232, 238, 246));
        bg.setCornerRadius(dp(10));
        bg.setStroke(dp(1), Color.rgb(211, 220, 231));
        tv.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        lp.setMargins(0, dp(8), 0, dp(8));
        tv.setLayoutParams(lp);
        return tv;
    }

    private void addField(String key, String label, String value) {
        TextView labelView = new TextView(this);
        labelView.setText(label);
        labelView.setTextSize(14);
        labelView.setTypeface(Typeface.DEFAULT_BOLD);
        labelView.setPadding(0, dp(8), 0, dp(2));
        formContainer.addView(labelView);

        EditText edit = new EditText(this);
        edit.setText(value == null ? "" : value);
        edit.setTextSize(15);
        edit.setGravity(Gravity.TOP | Gravity.LEFT);
        edit.setPadding(dp(10), dp(8), dp(10), dp(8));
        edit.setBackgroundColor(Color.rgb(248, 248, 248));
        edit.setMinHeight(dp(52));
        edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE);

        // Các ô xếp loại tháng không cho nhập tự do. Chạm vào ô để chọn đúng
        // một trong 4 mức chính thức: T, Kh, TB, K. CĐ do hệ thống tự xác định.
        if (key != null && key.startsWith("rating_")) {
            edit.setFocusable(false);
            edit.setFocusableInTouchMode(false);
            edit.setCursorVisible(false);
            edit.setClickable(true);
            edit.setHint("Chạm để chọn: T / Kh / TB / K");
            edit.setTextColor(Color.rgb(35, 35, 35));
            edit.setOnClickListener(v -> showMonthlyRatingPicker(edit, label));
        }

        formContainer.addView(edit, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        fields.add(edit);
        fieldKeys.add(key);
    }

    private void showMonthlyRatingPicker(EditText target, String label) {
        final String[] values = {"", "T", "Kh", "TB", "K"};
        final String[] labels = {
                "Chưa chọn",
                "T — Tốt",
                "Kh — Khá",
                "TB — Trung bình",
                "K — Kém"
        };

        String current = ratingSymbol(target.getText().toString());
        int checked = 0;
        for (int i = 0; i < values.length; i++) {
            if (values[i].equals(current)) {
                checked = i;
                break;
            }
        }

        new AlertDialog.Builder(this)
                .setTitle(label + " — Chọn xếp loại")
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    target.setText(values[which]);
                    dialog.dismiss();
                })
                .setNegativeButton("HỦY", null)
                .show();
    }

    private void addLargeField(String key, String label, String value) {
        TextView labelView = new TextView(this);
        labelView.setText(label);
        labelView.setTextSize(14);
        labelView.setTypeface(Typeface.DEFAULT_BOLD);
        labelView.setPadding(0, dp(10), 0, dp(3));
        formContainer.addView(labelView);

        EditText edit = new EditText(this);
        edit.setText(value == null ? "" : value);
        edit.setTextSize(15);
        edit.setGravity(Gravity.TOP | Gravity.LEFT);
        edit.setPadding(dp(10), dp(8), dp(10), dp(8));
        edit.setMinHeight(dp(140));
        edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE);

        formContainer.addView(edit, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(160)));
        fields.add(edit);
        fieldKeys.add(key);
    }

    private String valueOf(JSONObject data, String key) {
        if (data == null) return "";
        return data.optString(key, "");
    }

    /**
     * Ô chọn xếp loại tháng bằng nút lựa chọn, không bắt cán bộ phải gõ ký hiệu.
     * Chỉ cho phép T / Kh / TB / K; CĐ do hệ thống tự xác định.
     */
    private void addRatingChoiceField(String key, String label, String value) {
        TextView labelView = new TextView(this);
        labelView.setText(label);
        labelView.setTextSize(14);
        labelView.setTypeface(Typeface.DEFAULT_BOLD);
        labelView.setPadding(0, dp(8), 0, dp(2));
        formContainer.addView(labelView);

        final EditText choice = new EditText(this);
        String normalized = ratingSymbol(value);
        choice.setText(normalized);
        choice.setHint("Chạm để chọn: T / Kh / TB / K");
        choice.setTextSize(15);
        choice.setGravity(Gravity.CENTER_VERTICAL);
        choice.setPadding(dp(12), dp(8), dp(12), dp(8));
        choice.setBackgroundColor(Color.rgb(248, 248, 248));
        choice.setMinHeight(dp(52));
        choice.setFocusable(false);
        choice.setClickable(true);
        choice.setCursorVisible(false);

        View.OnClickListener picker = v -> showRatingChoiceDialog(choice, label);
        choice.setOnClickListener(picker);
        choice.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) showRatingChoiceDialog(choice, label);
        });

        formContainer.addView(choice, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        fields.add(choice);
        fieldKeys.add(key);
    }

    private void showRatingChoiceDialog(EditText target, String monthLabel) {
        final String[] options = {"Chưa chọn", "T — Tốt", "Kh — Khá", "TB — Trung bình", "K — Kém"};
        String current = ratingSymbol(target.getText().toString());
        int checked = 0;
        if (current.equals("T")) checked = 1;
        else if (current.equals("Kh")) checked = 2;
        else if (current.equals("TB")) checked = 3;
        else if (current.equals("K")) checked = 4;

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(monthLabel)
                .setSingleChoiceItems(options, checked, null)
                .setNegativeButton("HỦY", null)
                .create();

        dialog.setOnShowListener(v -> {
            android.widget.ListView list = dialog.getListView();
            if (list != null) {
                list.setOnItemClickListener((parent, view, position, id) -> {
                    switch (position) {
                        case 1: target.setText("T"); break;
                        case 2: target.setText("Kh"); break;
                        case 3: target.setText("TB"); break;
                        case 4: target.setText("K"); break;
                        default: target.setText(""); break;
                    }
                    dialog.dismiss();
                });
            }
        });
        dialog.show();
    }

    private void showForm(String recordId) {
        currentRecordId = recordId == null ? "" : recordId;
        clearFormLists();
        pendingImportData = null;

        JSONObject existing = null;
        if (!currentRecordId.isEmpty()) {
            existing = findRecordById(currentRecordId);
        }

        JSONObject data = existing == null ? new JSONObject() : existing.optJSONObject("data");

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(8), dp(4), dp(8), dp(4));

        Button back = button("←");
        back.setMinWidth(dp(55));

        TextView title = titleText(currentRecordId.isEmpty() ? "HỒ SƠ PHẠM NHÂN" : "SỬA HỒ SƠ");
        title.setTextSize(18);

        top.addView(back, new LinearLayout.LayoutParams(dp(60), dp(58)));
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button quickImport = compactActionButton("📥 NẠP FILE");
        quickImport.setOnClickListener(v -> startImportFromFile());
        top.addView(quickImport, new LinearLayout.LayoutParams(dp(92), dp(46)));
        root.addView(top);

        ScrollView scroll = new ScrollView(this);
        formContainer = new LinearLayout(this);
        formContainer.setOrientation(LinearLayout.VERTICAL);
        formContainer.setPadding(dp(14), 0, dp(14), dp(30));
        scroll.addView(formContainer);

        // TRANG 1
        formContainer.addView(sectionTitle("TRANG 1 — BÌA HỒ SƠ"));
        addField("shspn", "SHSPN (Số hồ sơ)", valueOf(data, "shspn"));
        addField("ho_ten", "Họ tên phạm nhân", valueOf(data, "ho_ten"));
        addDateField("ngay_sinh", "Ngày sinh", valueOf(data, "ngay_sinh"));
        addField("noi_thuong_tru", "Nơi thường trú", valueOf(data, "noi_thuong_tru"));
        addField("toi_danh", "Tội danh", valueOf(data, "toi_danh"));
        addDateField("ngay_bat", "Ngày bắt", valueOf(data, "ngay_bat"));
        addField("an_phat", "Án phạt", valueOf(data, "an_phat"));
        formContainer.addView(sectionTitle("MỐC TÍNH THỜI GIAN CHẤP HÀNH ÁN"));
        addDateField("moc_tinh_an", "Ngày mốc tính riêng (để trống nếu dùng ngày bắt)", valueOf(data, "moc_tinh_an"));
        addLargeField("can_cu_moc_tinh_an", "Căn cứ nghiệp vụ của mốc tính riêng", valueOf(data, "can_cu_moc_tinh_an"));
        addDateField("su_dung_tu_ngay", "Sử dụng từ ngày", valueOf(data, "su_dung_tu_ngay"));
        addDateField("den_ngay", "Đến ngày", valueOf(data, "den_ngay"));

        // TRANG 2
        formContainer.addView(sectionTitle("TRANG 2 — I. SƠ LƯỢC LÝ LỊCH"));
        addField("ly_lich_ho_ten", "Họ tên (Lý lịch)", valueOf(data, "ly_lich_ho_ten"));
        addField("ly_lich_ngay_sinh", "Ngày sinh (Lý lịch)", valueOf(data, "ly_lich_ngay_sinh"));
        addField("ho_ten_khac", "Họ tên khác", valueOf(data, "ho_ten_khac"));
        addField("que_quan", "Quê quán", valueOf(data, "que_quan"));
        addField("cccd", "Số CCCD/CC/Hộ chiếu", valueOf(data, "cccd"));
        addField("cccd_ngay_cap", "Ngày cấp CCCD", valueOf(data, "cccd_ngay_cap"));
        addField("cccd_noi_cap", "Nơi cấp CCCD", valueOf(data, "cccd_noi_cap"));
        addField("dan_toc", "Dân tộc", valueOf(data, "dan_toc"));
        addField("quoc_tich", "Quốc tịch", valueOf(data, "quoc_tich"));
        addField("ton_giao", "Tôn giáo", valueOf(data, "ton_giao"));
        addField("trinh_do_hoc_van", "Trình độ học vấn", valueOf(data, "trinh_do_hoc_van"));
        addField("ly_lich_toi_danh", "Tội danh (Lý lịch)", valueOf(data, "ly_lich_toi_danh"));
        addField("ly_lich_ngay_bat", "Ngày bắt (Lý lịch)", valueOf(data, "ly_lich_ngay_bat"));
        addField("ly_lich_an_phat", "Án phạt (Lý lịch)", valueOf(data, "ly_lich_an_phat"));
        addDateField("ngay_den_trai", "Ngày đến trại", valueOf(data, "ngay_den_trai"));
        addField("ban_an_so", "Bản án/Quyết định số", valueOf(data, "ban_an_so"));
        addDateField("ban_an_ngay", "Ngày bản án", valueOf(data, "ban_an_ngay"));
        addField("ban_an_tand", "TAND tuyên án", valueOf(data, "ban_an_tand"));
        addField("tha_phat_tu_so", "Quyết định T.H.A số", valueOf(data, "tha_phat_tu_so"));
        addField("tha_phat_tu_ngay", "Ngày quyết định T.H.A", valueOf(data, "tha_phat_tu_ngay"));
        addField("tha_phat_tu_tand", "TAND ra QĐ T.H.A", valueOf(data, "tha_phat_tu_tand"));
        addField("tam_giu_tam_giam", "Thời gian tạm giữ, tạm giam", valueOf(data, "tam_giu_tam_giam"));
        addField("hanh_vi_trong_tam_giam", "Thực hiện hành vi phạm tội trong thời gian tạm giữ/giam", valueOf(data, "hanh_vi_trong_tam_giam"));
        addField("bat_buoc_chua_benh", "Thời gian bắt buộc chữa bệnh", valueOf(data, "bat_buoc_chua_benh"));
        addField("bo_tron_chua_benh", "Bỏ trốn hoặc vi phạm nội quy bắt buộc chữa bệnh", valueOf(data, "bo_tron_chua_benh"));
        addLargeField("tien_an", "Tiền án (ghi rõ từng lần, về tội gì, chấp hành ở đâu)", valueOf(data, "tien_an"));
        addField("tien_su", "Tiền sự (bao nhiêu lần, hành vi mỗi lần)", valueOf(data, "tien_su"));
        addField("tien_su_ma_tuy", "Tiền sử sử dụng ma tuý", valueOf(data, "tien_su_ma_tuy"));
        addField("tien_su_benh_tat", "Tiền sử bệnh tật", valueOf(data, "tien_su_benh_tat"));
        addField("tron_trai", "Trốn trại giam, trại tạm giam", valueOf(data, "tron_trai"));
        addField("bat_lai_dau_thu", "Bắt lại (đầu thú)", valueOf(data, "bat_lai_dau_thu"));

        // TRANG 3 ĐẾN TRANG 8
        formContainer.addView(sectionTitle("TRANG 3 — HÌNH PHẠT BỔ SUNG & TÓM TẮT HÀNH VI"));
        addField("phat_tien", "Phạt tiền", valueOf(data, "phat_tien"));
        addField("phat_tien_da_thuc_hien", "Phạt tiền — đã thực hiện", valueOf(data, "phat_tien_da_thuc_hien"));
        addField("phat_tien_chua_thuc_hien", "Phạt tiền — chưa thực hiện", valueOf(data, "phat_tien_chua_thuc_hien"));
        addField("boi_thuong", "Bồi thường thiệt hại", valueOf(data, "boi_thuong"));
        addField("boi_thuong_da", "Bồi thường — đã thực hiện", valueOf(data, "boi_thuong_da"));
        addField("boi_thuong_chua", "Bồi thường — chưa thực hiện", valueOf(data, "boi_thuong_chua"));
        addField("tra_lai_tai_san", "Nghĩa vụ trả lại tài sản", valueOf(data, "tra_lai_tai_san"));
        addField("tra_lai_tai_san_da", "Trả lại tài sản — đã thực hiện", valueOf(data, "tra_lai_tai_san_da"));
        addField("tra_lai_tai_san_chua", "Trả lại tài sản — chưa thực hiện", valueOf(data, "tra_lai_tai_san_chua"));
        addField("tra_lai_tai_san_khac", "Nghĩa vụ trả lại tài sản khác", valueOf(data, "tra_lai_tai_san_khac"));
        addField("tai_san_khac_da", "Tài sản khác — đã thực hiện", valueOf(data, "tai_san_khac_da"));
        addField("tai_san_khac_chua", "Tài sản khác — chưa thực hiện", valueOf(data, "tai_san_khac_chua"));
        addField("an_phi_hinh_su", "Án phí hình sự", valueOf(data, "an_phi_hinh_su"));
        addField("an_phi_hinh_su_da", "Án phí hình sự — đã thực hiện", valueOf(data, "an_phi_hinh_su_da"));
        addField("an_phi_hinh_su_chua", "Án phí hình sự — chưa thực hiện", valueOf(data, "an_phi_hinh_su_chua"));
        addField("an_phi_dan_su", "Án phí dân sự", valueOf(data, "an_phi_dan_su"));
        addField("an_phi_dan_su_da", "Án phí dân sự — đã thực hiện", valueOf(data, "an_phi_dan_su_da"));
        addField("an_phi_dan_su_chua", "Án phí dân sự — chưa thực hiện", valueOf(data, "an_phi_dan_su_chua"));
        addLargeField("hinh_phat_bo_sung_khac", "Hình phạt bổ sung khác", valueOf(data, "hinh_phat_bo_sung_khac"));
        addLargeField("tom_tat_hanh_vi", "II. TÓM TẮT HÀNH VI PHẠM TỘI", valueOf(data, "tom_tat_hanh_vi"));

        formContainer.addView(sectionTitle("TRANG 4 — III. QUAN HỆ GIA ĐÌNH"));
        addField("bo_ho_ten", "Bố — Họ tên", valueOf(data, "bo_ho_ten"));
        addField("bo_nam_sinh", "Bố — Năm sinh", valueOf(data, "bo_nam_sinh"));
        addField("bo_nguyen_quan", "Bố — Nguyên quán", valueOf(data, "bo_nguyen_quan"));
        addField("bo_noi_dktt", "Bố — Nơi ĐKTT", valueOf(data, "bo_noi_dktt"));
        addField("bo_cho_o", "Bố — Chỗ ở hiện tại", valueOf(data, "bo_cho_o"));
        addField("bo_nghe_nghiep", "Bố — Nghề nghiệp", valueOf(data, "bo_nghe_nghiep"));
        addField("me_ho_ten", "Mẹ — Họ tên", valueOf(data, "me_ho_ten"));
        addField("me_nam_sinh", "Mẹ — Năm sinh", valueOf(data, "me_nam_sinh"));
        addField("me_nguyen_quan", "Mẹ — Nguyên quán", valueOf(data, "me_nguyen_quan"));
        addField("me_noi_dktt", "Mẹ — Nơi ĐKTT", valueOf(data, "me_noi_dktt"));
        addField("me_cho_o", "Mẹ — Chỗ ở hiện tại", valueOf(data, "me_cho_o"));
        addField("me_nghe_nghiep", "Mẹ — Nghề nghiệp", valueOf(data, "me_nghe_nghiep"));
        addField("vo_chong_ho_ten", "Vợ/chồng — Họ tên", valueOf(data, "vo_chong_ho_ten"));
        addField("vo_chong_nam_sinh", "Vợ/chồng — Năm sinh", valueOf(data, "vo_chong_nam_sinh"));
        addField("vo_chong_nguyen_quan", "Vợ/chồng — Nguyên quán", valueOf(data, "vo_chong_nguyen_quan"));
        addField("vo_chong_cho_o", "Vợ/chồng — Chỗ ở hiện tại", valueOf(data, "vo_chong_cho_o"));
        addField("vo_chong_nghe_nghiep", "Vợ/chồng — Nghề nghiệp", valueOf(data, "vo_chong_nghe_nghiep"));
        addLargeField("cac_con", "Các con", valueOf(data, "cac_con"));
        addLargeField("anh_chi_em", "Anh, chị, em", valueOf(data, "anh_chi_em"));
        addLargeField("bo_me_con_nuoi", "Bố, mẹ, con nuôi", valueOf(data, "bo_me_con_nuoi"));

        formContainer.addView(sectionTitle("TRANG 5 ĐẾN 8 — QUÁ TRÌNH CHẤP HÀNH ÁN"));
        addLargeField("quan_he_xa_hoi", "IV. Quan hệ xã hội", valueOf(data, "quan_he_xa_hoi"));
        addLargeField("xep_loai_chap_hanh", "1. Xếp loại chấp hành án phạt tù (ghi chú)", valueOf(data, "xep_loai_chap_hanh"));
        addMonthlyRatingFields(data, "2025");
        addMonthlyRatingFields(data, "2026");
        addMonthlyRatingFields(data, "2027");
        addLargeField("giam_thoi_han", "2. Giảm thời hạn chấp hành án phạt tù (ghi chú / dữ liệu cũ)", valueOf(data, "giam_thoi_han"));
        addReductionDecisionManager(data);
        addLargeField("tam_dinh_chi", "3. Tạm đình chỉ chấp hành án phạt tù", valueOf(data, "tam_dinh_chi"));
        addLargeField("tha_tu_truoc_thoi_han", "4. Tha tù trước thời hạn có điều kiện", valueOf(data, "tha_tu_truoc_thoi_han"));
        addLargeField("khen_thuong", "5. Khen thưởng", valueOf(data, "khen_thuong"));
        addLargeField("ky_luat", "6. Kỷ luật", valueOf(data, "ky_luat"));
        addLargeField("giam_rieng", "7. Giam riêng", valueOf(data, "giam_rieng"));
        addLargeField("pham_toi_moi", "8. Phạm tội mới trong thời gian chấp hành án", valueOf(data, "pham_toi_moi"));
        addPlqcChoiceField("plqc", "9a. Mức Phân loại quản chế hiện hành (PLQC)", valueOf(data, "plqc"));
        addLargeField("phan_loai_quan_che", "9b. Chi tiết diễn biến phân loại quản chế", valueOf(data, "phan_loai_quan_che"));
        addLargeField("trich_xuat", "10. Trích xuất", valueOf(data, "trich_xuat"));
        addLargeField("chuyen_doi_phan_trai", "11. Chuyển đội, Phân trại hoặc trại khác", valueOf(data, "chuyen_doi_phan_trai"));
        addLargeField("nhan_xet_can_bo", "12. Nhận xét đánh giá của cán bộ", valueOf(data, "nhan_xet_can_bo"));
        addLargeField("thong_tin_khac", "13. Thông tin khác", valueOf(data, "thong_tin_khac"));

        // TRANG 9-10
        formContainer.addView(sectionTitle("TRANG 9-10 — VI. CÁN BỘ QUẢN GIÁO"));
        for (int i = 1; i <= 8; i++) {
            addField("cb" + i + "_tu_ngay", "Cán bộ " + i + " — Từ ngày", valueOf(data, "cb" + i + "_tu_ngay"));
            addField("cb" + i + "_den_ngay", "Cán bộ " + i + " — Đến ngày", valueOf(data, "cb" + i + "_den_ngay"));
            addField("cb" + i + "_ho_ten", "Cán bộ " + i + " — Họ tên", valueOf(data, "cb" + i + "_ho_ten"));
        }

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setPadding(dp(8), dp(8), dp(8), dp(8));

        Button save = button("LƯU HỒ SƠ");
        Button cancel = button("HỦY");

        bottom.addView(cancel, new LinearLayout.LayoutParams(0, dp(56), 1));
        bottom.addView(save, new LinearLayout.LayoutParams(0, dp(56), 1));

        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        root.addView(bottom);

        back.setOnClickListener(v -> showHome());
        cancel.setOnClickListener(v -> showHome());
        save.setOnClickListener(v -> saveRecord());

        formView = root;
        setContentView(root);
    }

    /**
     * Quản lý các quyết định giảm án theo từng bản ghi có cấu trúc.
     * Dữ liệu lưu trong JSON của hồ sơ để không cần thay đổi schema SQLite.
     */
    private void addReductionDecisionManager(JSONObject data) {
        formContainer.addView(sectionTitle("QUẢN LÝ QUYẾT ĐỊNH GIẢM ÁN"));
        TextView help = new TextView(this);
        help.setText("Mỗi quyết định nhập riêng: số quyết định, ngày ban hành, thời gian được giảm và căn cứ. Dữ liệu giảm án cũ vẫn được giữ để đối chiếu.");
        help.setTextSize(12);
        help.setTextColor(Color.DKGRAY);
        help.setPadding(dp(4), dp(4), dp(4), dp(8));
        formContainer.addView(help);

        EditText jsonStore = new EditText(this);
        jsonStore.setText(valueOf(data, "quyet_dinh_giam_an_json"));
        jsonStore.setVisibility(View.GONE);
        fields.add(jsonStore);
        fieldKeys.add("quyet_dinh_giam_an_json");

        TextView summary = new TextView(this);
        summary.setText(reductionDecisionsSummary(jsonStore.getText().toString()));
        summary.setTextSize(14);
        summary.setPadding(dp(8), dp(8), dp(8), dp(8));
        formContainer.addView(summary);

        Button manage = button("QUẢN LÝ / THÊM QUYẾT ĐỊNH GIẢM ÁN");
        formContainer.addView(manage, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));
        manage.setOnClickListener(v -> showReductionDecisionsDialog(jsonStore, summary));
    }

    private String reductionDecisionsSummary(String raw) {
        JSONArray arr = parseReductionDecisions(raw);
        if (arr.length() == 0) return "Chưa có quyết định giảm án được nhập theo cấu trúc.";
        StringBuilder out = new StringBuilder("Số quyết định: ").append(arr.length()).append("\n");
        double total = 0;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject d = arr.optJSONObject(i);
            if (d == null) continue;
            double months = parseSentenceMonths(d.optString("thoi_gian_giam", ""));
            total += Math.max(0, months);
            out.append(i + 1).append(". ")
               .append(d.optString("so_quyet_dinh", "Chưa nhập số"))
               .append(" — ngày ").append(d.optString("ngay_ban_hanh", "chưa nhập"))
               .append(" — giảm ").append(d.optString("thoi_gian_giam", "chưa nhập"))
               .append("\n");
        }
        out.append("Tổng thời gian giảm quy đổi để tham khảo: ").append(String.format(Locale.getDefault(), "%.2f tháng", total));
        return out.toString();
    }

    private JSONArray parseReductionDecisions(String raw) {
        if (raw == null || raw.trim().isEmpty()) return new JSONArray();
        try { return new JSONArray(raw); } catch (Exception ignored) { return new JSONArray(); }
    }

    private void showReductionDecisionsDialog(EditText jsonStore, TextView summary) {
        JSONArray source = parseReductionDecisions(jsonStore.getText().toString());
        ArrayList<String> labels = new ArrayList<>();
        for (int i = 0; i < source.length(); i++) {
            JSONObject d = source.optJSONObject(i);
            if (d == null) continue;
            labels.add(d.optString("so_quyet_dinh", "Chưa nhập số") + " | " +
                    d.optString("ngay_ban_hanh", "Chưa nhập ngày") + " | giảm " +
                    d.optString("thoi_gian_giam", "Chưa nhập thời gian"));
        }
        String[] choices = new String[labels.size() + 1];
        for (int i = 0; i < labels.size(); i++) choices[i] = labels.get(i);
        choices[labels.size()] = "+ Thêm quyết định giảm án mới";
        new AlertDialog.Builder(this)
                .setTitle("Các quyết định giảm án")
                .setItems(choices, (dialog, which) -> {
                    if (which == labels.size()) showReductionDecisionEditor(jsonStore, summary, -1);
                    else showReductionDecisionActions(jsonStore, summary, which);
                })
                .setNegativeButton("ĐÓNG", null)
                .show();
    }

    private void showReductionDecisionActions(EditText jsonStore, TextView summary, int index) {
        new AlertDialog.Builder(this)
                .setTitle("Quyết định giảm án")
                .setItems(new String[]{"Xem / sửa", "Xóa quyết định"}, (dialog, which) -> {
                    if (which == 0) showReductionDecisionEditor(jsonStore, summary, index);
                    else new AlertDialog.Builder(this).setTitle("Xác nhận xóa")
                            .setMessage("Chỉ xóa bản ghi quyết định giảm án đã chọn. Thao tác này không xóa hồ sơ phạm nhân.")
                            .setNegativeButton("HỦY", null)
                            .setPositiveButton("XÓA", (d, w) -> {
                                JSONArray old = parseReductionDecisions(jsonStore.getText().toString());
                                JSONArray updated = new JSONArray();
                                for (int i = 0; i < old.length(); i++) if (i != index) updated.put(old.optJSONObject(i));
                                jsonStore.setText(updated.toString());
                                summary.setText(reductionDecisionsSummary(updated.toString()));
                            }).show();
                }).show();
    }

    private void showReductionDecisionEditor(EditText jsonStore, TextView summary, int index) {
        JSONArray old = parseReductionDecisions(jsonStore.getText().toString());
        JSONObject existing = index >= 0 ? old.optJSONObject(index) : null;
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(20), dp(8), dp(20), dp(4));
        EditText number = reductionInput("Số quyết định", existing == null ? "" : existing.optString("so_quyet_dinh", ""));
        EditText date = reductionInput("Ngày ban hành (dd/MM/yyyy)", existing == null ? "" : existing.optString("ngay_ban_hanh", ""));
        EditText duration = reductionInput("Thời gian được giảm (ví dụ: 3 tháng 15 ngày)", existing == null ? "" : existing.optString("thoi_gian_giam", ""));
        EditText basis = reductionInput("Căn cứ / ghi chú", existing == null ? "" : existing.optString("can_cu", ""));
        layout.addView(number); layout.addView(date); layout.addView(duration); layout.addView(basis);
        new AlertDialog.Builder(this)
                .setTitle(existing == null ? "Thêm quyết định giảm án" : "Sửa quyết định giảm án")
                .setView(layout)
                .setNegativeButton("HỦY", null)
                .setPositiveButton("LƯU", (dialog, which) -> {
                    String n = number.getText().toString().trim();
                    String dt = date.getText().toString().trim();
                    String tm = duration.getText().toString().trim();
                    if (n.isEmpty() || dt.isEmpty() || tm.isEmpty()) {
                        showMessage("Cần nhập số quyết định, ngày ban hành và thời gian được giảm.");
                        return;
                    }
                    if (parseSentenceMonths(tm) <= 0) {
                        showMessage("Thời gian giảm chưa hợp lệ. Hãy nhập rõ số năm, tháng hoặc ngày.");
                        return;
                    }
                    JSONObject decision = new JSONObject();
                    try {
                        decision.put("id", existing == null ? new SimpleDateFormat("yyyyMMddHHmmssSSS", Locale.US).format(new Date()) : existing.optString("id", ""));
                        decision.put("so_quyet_dinh", n);
                        decision.put("ngay_ban_hanh", dt);
                        decision.put("thoi_gian_giam", tm);
                        decision.put("can_cu", basis.getText().toString().trim());
                        JSONArray updated = new JSONArray();
                        for (int i = 0; i < old.length(); i++) {
                            if (i == index) updated.put(decision);
                            else updated.put(old.optJSONObject(i));
                        }
                        if (index < 0) updated.put(decision);
                        jsonStore.setText(updated.toString());
                        summary.setText(reductionDecisionsSummary(updated.toString()));
                    } catch (Exception e) { showMessage("Không lưu được quyết định giảm án: " + e.getMessage()); }
                }).show();
    }

    private EditText reductionInput(String hint, String value) {
        EditText edit = new EditText(this);
        edit.setSingleLine(false);
        edit.setHint(hint);
        edit.setText(value == null ? "" : value);
        edit.setTextSize(14);
        edit.setPadding(dp(8), dp(6), dp(8), dp(6));
        return edit;
    }

    private void addMonthlyRatingFields(JSONObject data, String year) {
        formContainer.addView(sectionTitle("XẾP LOẠI THEO THÁNG — NĂM " + year));
        String[] labels = {
                "Tháng 01/" + year, "Tháng 02/" + year, "Tháng 03/" + year,
                "Tháng 04/" + year, "Tháng 05/" + year, "Tháng 06/" + year,
                "Tháng 07/" + year, "Tháng 08/" + year, "Tháng 09/" + year,
                "Tháng 10/" + year, "Tháng 11/" + year, "Tháng 12/" + year
        };
        for (int m = 1; m <= 12; m++) {
            String key = "rating_" + year + "_" + String.format(Locale.US, "%02d", m);
            addRatingChoiceField(key, labels[m - 1], valueOf(data, key));
        }
        addQuarterRatingFields(data, year);
        TextView note = new TextView(this);
        note.setText("Quý 1: tháng 12 năm trước + tháng 1 + tháng 2  |  Quý 2: tháng 3-5  |  Quý 3: tháng 6-8  |  Quý 4: tháng 9-11");
        note.setTextSize(12);
        note.setTextColor(Color.DKGRAY);
        note.setPadding(dp(4), dp(4), dp(4), dp(10));
        formContainer.addView(note);
    }


    private void addQuarterRatingFields(JSONObject data, String year) {
        formContainer.addView(sectionTitle("XẾP LOẠI THEO QUÝ — NĂM " + year));
        String[] labels = {
                "Quý I/" + year + " — 12/" + (Integer.parseInt(year) - 1) + " + 01 + 02",
                "Quý II/" + year + " — 03 + 04 + 05",
                "Quý III/" + year + " — 06 + 07 + 08",
                "Quý IV/" + year + " — 09 + 10 + 11"
        };
        for (int q = 1; q <= 4; q++) {
            String key = "rating_q_" + year + "_Q" + q;
            addRatingChoiceField(key, labels[q - 1], valueOf(data, key));
        }
    }

    // =========================================================
    // LƯU HỒ SƠ
    // =========================================================

    private void saveRecord() {
        try {
            JSONArray records = getRecords();
            JSONObject record;

            if (currentRecordId.isEmpty()) {
                record = new JSONObject();
                record.put("id", new SimpleDateFormat("yyyyMMddHHmmssSSS", Locale.US).format(new Date()));
            } else {
                record = findRecordById(currentRecordId);
                if (record == null) {
                    record = new JSONObject();
                    record.put("id", currentRecordId);
                }
            }

            JSONObject base = currentRecordId.isEmpty() ? pendingImportData : record.optJSONObject("data");
            JSONObject data = base == null ? new JSONObject() : new JSONObject(base.toString());
            for (int i = 0; i < fields.size(); i++) {
                String key = fieldKeys.get(i);
                String value = fields.get(i).getText().toString().trim();
                // Chuẩn hóa riêng các ô xếp loại tháng để tránh nhầm Kh (Khá) với K (Kém).
                if (key.startsWith("rating_") && value.length() > 0) {
                    String normalized = ratingSymbol(value);
                    if (normalized.isEmpty()) {
                        showMessage("Xếp loại tháng không hợp lệ tại " + key + ". Chỉ dùng T, Kh, TB hoặc K.");
                        fields.get(i).requestFocus();
                        return;
                    }
                    // CĐ là trạng thái tự động, không phải mức xếp loại cán bộ nhập.
                    if (normalized.equals("CĐ")) {
                        showMessage("Không nhập CĐ vào ô xếp loại tháng. CĐ sẽ được hệ thống tự xác định khi chưa đủ 21 ngày.");
                        fields.get(i).requestFocus();
                        return;
                    }
                    value = normalized;
                }
                data.put(key, value);
            }

            if (data.optString("ho_ten").isEmpty() && !data.optString("ly_lich_ho_ten").isEmpty()) {
                data.put("ho_ten", data.optString("ly_lich_ho_ten"));
            }
            if (data.optString("ngay_sinh").isEmpty() && !data.optString("ly_lich_ngay_sinh").isEmpty()) {
                data.put("ngay_sinh", data.optString("ly_lich_ngay_sinh"));
            }

            record.put("data", data);
            record.put("name", data.optString("ho_ten", ""));
            record.put("updated", new SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(new Date()));

            boolean replaced = false;
            for (int i = 0; i < records.length(); i++) {
                JSONObject old = records.getJSONObject(i);
                if (old.optString("id").equals(record.optString("id"))) {
                    records.put(i, record);
                    replaced = true;
                    break;
                }
            }

            if (!replaced) {
                records.put(record);
            }

            int expectedCount = records.length();
            saveRecordsToSqlite(records);

            // Đọc lại từ SQLite sau khi commit để chắc chắn hồ sơ vừa lưu thực sự tồn tại.
            JSONArray verified = getRecordsFromSqliteStrict();
            verifyRecordsContainIdAndMatch(verified, record.optString("id"), record);

            // SQLite là nguồn chính. SharedPreferences chỉ là bản sao phụ.
            boolean mirrored = prefs.edit().putString(RECORDS, verified.toString()).commit();
            if (!mirrored) {
                showMessage("Đã lưu hồ sơ vào SQLite. Bản sao phụ chưa cập nhật.");
            } else {
                showMessage("Đã lưu hồ sơ.");
            }
            currentRecordId = record.optString("id");
            showHome();

        } catch (Exception e) {
            showMessage("Không thể lưu hồ sơ: " + e.getMessage());
        }
    }

    /**
     * Kiểm tra và đồng bộ kho dữ liệu theo nguyên tắc:
     * 1) SQLite có dữ liệu -> SQLite là nguồn chính, không lấy SharedPreferences đè lên.
     * 2) SQLite rỗng + SharedPreferences có dữ liệu hợp lệ -> chỉ di chuyển một lần.
     * 3) Cả hai rỗng -> giữ nguyên trạng thái rỗng.
     */
    private void migrateLegacyRecordsToSqlite() {
        try {
            SQLiteDatabase db = appDatabase.getWritableDatabase();
            Cursor c = db.rawQuery("SELECT COUNT(*) FROM inmates", null);
            int count = 0;
            if (c.moveToFirst()) count = c.getInt(0);
            c.close();

            // SQLite đã có dữ liệu: tuyệt đối không lấy bản sao cũ trong SharedPreferences đè lên.
            if (count > 0) return;

            String json = prefs.getString(RECORDS, "[]");
            if (json == null || json.trim().isEmpty()) return;

            JSONArray arr = new JSONArray(json);
            if (arr.length() == 0) return;

            validateRecordsForStorage(arr);
            saveRecordsToSqlite(arr);
        } catch (Exception e) {
            // Không được xóa dữ liệu chỉ vì bước kiểm tra/migration gặp lỗi.
            // SQLite vẫn là nguồn dữ liệu chính.
        }
    }

    /**
     * Đọc hồ sơ từ SQLite. SharedPreferences chỉ là đường lui khẩn cấp
     * khi SQLite thực sự không thể đọc được, không dùng khi SQLite chỉ có 0 bản ghi.
     */
    private JSONArray getRecords() {
        JSONArray out = new JSONArray();
        try {
            SQLiteDatabase db = appDatabase.getReadableDatabase();
            Cursor c = db.query("inmates", new String[]{"id","full_name","updated","data_json"},
                    null, null, null, null, "rowid ASC");
            while (c.moveToNext()) {
                JSONObject r = new JSONObject();
                r.put("id", c.getString(0));
                r.put("name", c.getString(1) == null ? "" : c.getString(1));
                r.put("updated", c.getString(2) == null ? "" : c.getString(2));
                String dj = c.getString(3);
                JSONObject d = new JSONObject(dj == null || dj.isEmpty() ? "{}" : dj);
                r.put("data", d);
                out.put(r);
            }
            c.close();
            return out;
        } catch (SQLiteException e) {
            // Chỉ dùng bản sao cũ khi SQLite thực sự không thể mở/đọc được.
            // Nếu SQLite đọc được nhưng dữ liệu hỏng, tuyệt đối không dùng bản sao cũ.
            try {
                String json = prefs.getString(RECORDS, "[]");
                return new JSONArray(json == null || json.trim().isEmpty() ? "[]" : json);
            } catch (Exception ignored) {
                throw new IllegalStateException("Không thể đọc SQLite và bản sao dự phòng cũng không hợp lệ.", e);
            }
        } catch (Exception e) {
            throw new IllegalStateException(e.getMessage() == null ? "Dữ liệu SQLite không hợp lệ." : e.getMessage(), e);
        }
    }

    /**
     * Đọc STRICT từ SQLite để tạo bản sao.
     * Sao lưu không được phép âm thầm lấy SharedPreferences, vì khi SQLite lỗi
     * thì bản sao có thể đã cũ và tạo cảm giác an toàn giả.
     */
    private JSONArray getRecordsFromSqliteStrict() {
        JSONArray out = new JSONArray();
        Cursor c = null;
        try {
            SQLiteDatabase db = appDatabase.getReadableDatabase();
            c = db.query("inmates", new String[]{"id","full_name","updated","data_json"},
                    null, null, null, null, "rowid ASC");
            while (c.moveToNext()) {
                String id = c.getString(0);
                if (id == null || id.trim().isEmpty()) {
                    throw new IllegalStateException("SQLite có hồ sơ thiếu ID. Không thể sao lưu an toàn.");
                }
                String dataJson = c.getString(3);
                if (dataJson == null || dataJson.trim().isEmpty()) {
                    throw new IllegalStateException("SQLite có hồ sơ " + id + " thiếu data_json. Không thể sao lưu an toàn.");
                }
                JSONObject data;
                try {
                    data = new JSONObject(dataJson);
                } catch (Exception badJson) {
                    throw new IllegalStateException("SQLite có data_json hỏng tại hồ sơ " + id + ". Không thể sao lưu an toàn.", badJson);
                }
                JSONObject record = new JSONObject();
                record.put("id", id);
                record.put("name", c.getString(1) == null ? "" : c.getString(1));
                record.put("updated", c.getString(2) == null ? "" : c.getString(2));
                record.put("data", data);
                out.put(record);
            }
            return out;
        } catch (IllegalStateException e) {
            throw e;
        } catch (SQLiteException e) {
            throw new IllegalStateException("Không thể đọc SQLite để tạo bản sao an toàn.", e);
        } catch (Exception e) {
            throw new IllegalStateException("Không thể đọc dữ liệu SQLite: " +
                    (e.getMessage() == null ? "lỗi không xác định" : e.getMessage()), e);
        } finally {
            if (c != null) c.close();
        }
    }

    /**
     * Kiểm tra toàn vẹn vật lý của SQLite.
     * Nếu Android/thiết bị báo database hỏng, không được tiếp tục ghi đè dữ liệu.
     */
    private void ensureDatabaseHealthy() {
        SQLiteDatabase db = appDatabase.getReadableDatabase();
        Cursor c = null;
        try {
            c = db.rawQuery("PRAGMA integrity_check(1)", null);
            if (!c.moveToFirst() || !"ok".equalsIgnoreCase(c.getString(0))) {
                String detail = c != null && !c.isAfterLast() ? c.getString(0) : "không rõ nguyên nhân";
                throw new IllegalStateException("SQLite integrity_check thất bại: " + detail);
            }
            databaseHealthChecked = true;
        } finally {
            if (c != null) c.close();
        }
    }

    private void verifyRecordsContainIdAndMatch(JSONArray records, String id, JSONObject expected) throws Exception {
        if (records == null || id == null || id.trim().isEmpty()) {
            throw new Exception("Không xác định được hồ sơ vừa lưu.");
        }
        for (int i = 0; i < records.length(); i++) {
            JSONObject r = records.optJSONObject(i);
            if (r != null && id.equals(r.optString("id"))) {
                JSONObject actual = r.optJSONObject("data");
                JSONObject expectedData = expected.optJSONObject("data");
                if (actual == null || expectedData == null || !actual.toString().equals(expectedData.toString())) {
                    throw new Exception("Dữ liệu hồ sơ vừa lưu không khớp dữ liệu đọc lại từ SQLite.");
                }
                return;
            }
        }
        throw new Exception("Không tìm thấy hồ sơ vừa lưu khi đọc lại SQLite.");
    }

    /** Kiểm tra cấu trúc dữ liệu trước khi ghi/khôi phục. */
    private void validateRecordsForStorage(JSONArray records) throws Exception {
        if (records == null) throw new Exception("Danh sách hồ sơ không hợp lệ.");

        java.util.HashSet<String> ids = new java.util.HashSet<>();
        for (int i = 0; i < records.length(); i++) {
            JSONObject r = records.optJSONObject(i);
            if (r == null) throw new Exception("Hồ sơ thứ " + (i + 1) + " không hợp lệ.");

            String id = r.optString("id", "").trim();
            if (id.isEmpty()) throw new Exception("Hồ sơ thứ " + (i + 1) + " thiếu mã ID.");
            if (!ids.add(id)) throw new Exception("Tệp dữ liệu có ID hồ sơ bị trùng: " + id);

            JSONObject d = r.optJSONObject("data");
            if (d == null) throw new Exception("Hồ sơ " + id + " thiếu dữ liệu chi tiết.");
        }
    }

    private void saveRecordsToSqlite(JSONArray records) {
        try {
            validateRecordsForStorage(records);
        } catch (Exception e) {
            throw new IllegalArgumentException(e.getMessage(), e);
        }

        SQLiteDatabase db = appDatabase.getWritableDatabase();
        ensureDatabaseHealthy();
        db.beginTransaction();
        try {
            for (int i = 0; i < records.length(); i++) {
                JSONObject r = records.optJSONObject(i);
                if (r == null) continue;
                JSONObject d = r.optJSONObject("data");
                if (d == null) d = new JSONObject();

                ContentValues cv = new ContentValues();
                cv.put("id", r.optString("id", ""));
                cv.put("full_name", r.optString("name", d.optString("ho_ten", "")));
                cv.put("shspn", d.optString("shspn", ""));
                cv.put("birth_origin", d.optString("ngay_sinh", "") +
                        (d.optString("que_quan", "").isEmpty() ? "" : " - " + d.optString("que_quan", "")));
                cv.put("residence", d.optString("noi_thuong_tru", ""));
                cv.put("crime", d.optString("toi_danh", ""));
                cv.put("arrest_date", d.optString("ngay_bat", ""));
                cv.put("sentence_text", d.optString("an_phat", ""));
                cv.put("sentence_months", parseSentenceMonths(d.optString("an_phat", "")));
                cv.put("admission_date", d.optString("ngay_den_trai", ""));
                cv.put("ta", d.optString("tien_an", ""));
                cv.put("ts", d.optString("tien_su", ""));
                cv.put("nt", d.optString("nt", ""));
                cv.put("reduced_months", reducedMonthsFromRecord(d));
                cv.put("ratings_json", d.optString("ratings_json", ""));
                cv.put("notes", d.optString("thong_tin_khac", ""));
                cv.put("plqc", d.optString("plqc", "B1"));
                cv.put("data_json", d.toString());
                cv.put("updated", r.optString("updated", ""));

                long row = db.insertWithOnConflict("inmates", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
                if (row == -1) throw new IllegalStateException("Không thể ghi hồ sơ ID " + r.optString("id"));
            }
            verifySqliteIntegrity(db, records.length());
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /** Thay toàn bộ dữ liệu trong một transaction; lỗi giữa chừng sẽ rollback. */
    private void replaceAllRecordsInSqlite(JSONArray records) {
        try {
            validateRecordsForStorage(records);
        } catch (Exception e) {
            throw new IllegalArgumentException(e.getMessage(), e);
        }

        SQLiteDatabase db = appDatabase.getWritableDatabase();
        ensureDatabaseHealthy();
        db.beginTransaction();
        try {
            db.delete("inmates", null, null);
            for (int i = 0; i < records.length(); i++) {
                saveOneRecordDirect(db, records.optJSONObject(i));
            }
            // Kiểm tra ngay bên trong transaction. Nếu kiểm tra thất bại,
            // transaction chưa được đánh dấu thành công nên SQLite sẽ rollback.
            verifySqliteIntegrity(db, records.length());
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /**
     * Kiểm tra nhanh sau mỗi lần ghi thay toàn bộ dữ liệu.
     * Mục tiêu: phát hiện mất dòng, ID trùng hoặc data_json hỏng ngay tại thời điểm ghi.
     */
    private void verifySqliteIntegrity(int expectedCount) {
        verifySqliteIntegrity(appDatabase.getReadableDatabase(), expectedCount);
    }

    private void verifySqliteIntegrity(SQLiteDatabase db, int expectedCount) {
        Cursor c = db.rawQuery("SELECT id, data_json FROM inmates ORDER BY rowid ASC", null);
        java.util.HashSet<String> ids = new java.util.HashSet<>();
        int actualCount = 0;
        try {
            while (c.moveToNext()) {
                actualCount++;
                String id = c.getString(0);
                if (id == null || id.trim().isEmpty()) {
                    throw new IllegalStateException("SQLite có hồ sơ thiếu ID.");
                }
                if (!ids.add(id)) {
                    throw new IllegalStateException("SQLite có ID hồ sơ bị trùng: " + id);
                }
                String json = c.getString(1);
                if (json == null || json.trim().isEmpty()) {
                    throw new IllegalStateException("SQLite có hồ sơ " + id + " thiếu data_json.");
                }
                try {
                    new JSONObject(json);
                } catch (Exception e) {
                    throw new IllegalStateException("SQLite có data_json hỏng tại hồ sơ " + id + ".", e);
                }
            }
        } finally {
            c.close();
        }

        if (actualCount != expectedCount) {
            throw new IllegalStateException(
                    "Kiểm tra toàn vẹn thất bại: dự kiến " + expectedCount + " hồ sơ nhưng SQLite có " + actualCount + ".");
        }
    }

    private void saveOneRecordDirect(SQLiteDatabase db, JSONObject r) {
        if (r == null) throw new IllegalArgumentException("Hồ sơ không hợp lệ.");
        try {
            JSONObject d = r.optJSONObject("data");
            if (d == null) d = new JSONObject();

            ContentValues cv = new ContentValues();
            cv.put("id", r.optString("id", ""));
            cv.put("full_name", r.optString("name", d.optString("ho_ten", "")));
            cv.put("shspn", d.optString("shspn", ""));
            cv.put("birth_origin", d.optString("ngay_sinh", "") +
                    (d.optString("que_quan", "").isEmpty() ? "" : " - " + d.optString("que_quan", "")));
            cv.put("residence", d.optString("noi_thuong_tru", ""));
            cv.put("crime", d.optString("toi_danh", ""));
            cv.put("arrest_date", d.optString("ngay_bat", ""));
            cv.put("sentence_text", d.optString("an_phat", ""));
            cv.put("sentence_months", parseSentenceMonths(d.optString("an_phat", "")));
            cv.put("admission_date", d.optString("ngay_den_trai", ""));
            cv.put("ta", d.optString("tien_an", ""));
            cv.put("ts", d.optString("tien_su", ""));
            cv.put("nt", d.optString("nt", ""));
            cv.put("reduced_months", reducedMonthsFromRecord(d));
            cv.put("ratings_json", d.optString("ratings_json", ""));
            cv.put("notes", d.optString("thong_tin_khac", ""));
            cv.put("plqc", d.optString("plqc", "B1"));
            cv.put("data_json", d.toString());
            cv.put("updated", r.optString("updated", ""));

            long row = db.insertWithOnConflict("inmates", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
            if (row == -1) throw new IllegalStateException("Không thể ghi hồ sơ ID " + r.optString("id"));
        } catch (Exception e) {
            throw new IllegalStateException("Lỗi ghi hồ sơ: " + e.getMessage(), e);
        }
    }

    private static class AppDatabase extends SQLiteOpenHelper {
        AppDatabase(Context context) {
            super(context, "pt78_offline.db", null, 1);
            setWriteAheadLoggingEnabled(true);
        }
        @Override public void onConfigure(SQLiteDatabase db) {
            super.onConfigure(db);
            db.setForeignKeyConstraintsEnabled(true);
            // Ưu tiên độ bền dữ liệu khi thiết bị mất điện/bị kill đột ngột.
            db.execSQL("PRAGMA synchronous=FULL");
        }
        @Override public void onCreate(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE IF NOT EXISTS inmates (id TEXT PRIMARY KEY, full_name TEXT, shspn TEXT, birth_origin TEXT, residence TEXT, crime TEXT, arrest_date TEXT, sentence_months REAL, sentence_text TEXT, admission_date TEXT, ta TEXT, ts TEXT, nt TEXT, reduced_months REAL, ratings_json TEXT, notes TEXT, plqc TEXT, data_json TEXT, updated TEXT)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_inmates_name ON inmates(full_name)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_inmates_shspn ON inmates(shspn)");
        }
        @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {}
    }

    private JSONObject findRecordById(String id) {
        if (id == null || id.isEmpty()) return null;
        JSONArray arr = getRecords();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && id.equals(o.optString("id"))) return o;
        }
        return null;
    }


    // =========================================================
    // DANH SÁCH PHẠM NHÂN + TỰ TÍNH THỜI HẠN ÁN
    // =========================================================

    private double parseSentenceMonths(String text) {
        if (text == null) return 0.0;
        String t = text.trim().toLowerCase(Locale.getDefault());
        double years = 0, months = 0, days = 0;
        try {
            java.util.regex.Matcher y = java.util.regex.Pattern.compile("(\\d+)\\s*năm").matcher(t);
            if (y.find()) years = Double.parseDouble(y.group(1));
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)\\s*tháng").matcher(t);
            if (m.find()) months = Double.parseDouble(m.group(1));
            java.util.regex.Matcher d = java.util.regex.Pattern.compile("(\\d+)\\s*ngày").matcher(t);
            if (d.find()) days = Double.parseDouble(d.group(1));
            if (years == 0 && months == 0 && days == 0) {
                String digits = t.replaceAll("[^0-9.]", "");
                if (!digits.isEmpty()) return Double.parseDouble(digits);
            }
            return years * 12.0 + months + days / 30.0;
        } catch (Exception e) { return 0.0; }
    }

    private boolean hasContent(String v) {
        if (v == null) return false;
        String t = java.text.Normalizer.normalize(v, java.text.Normalizer.Form.NFC)
                .trim().toLowerCase(Locale.ROOT).replaceAll("[.\\s]+$", "");
        return !(t.isEmpty() || t.equals("-") || t.equals("0") || t.equals("không")
                || t.equals("không có") || t.equals("chưa") || t.equals("chưa có"));
    }

    private Date parseFlexibleDate(String text) {
        if (text == null || text.trim().isEmpty()) return null;
        String t = text.trim();
        String pattern;
        if (t.matches("\\d{1,2}/\\d{1,2}/\\d{4}")) pattern = "d/M/yyyy";
        else if (t.matches("\\d{1,2}-\\d{1,2}-\\d{4}")) pattern = "d-M-yyyy";
        else if (t.matches("\\d{4}-\\d{1,2}-\\d{1,2}")) pattern = "yyyy-M-d";
        else return null;
        SimpleDateFormat f = new SimpleDateFormat(pattern, Locale.US);
        f.setLenient(false);
        try { return f.parse(t); } catch (java.text.ParseException e) { return null; }
    }

    private int[] parseSentenceYMD(String text) {
        int[] ymd = new int[]{0, 0, 0};
        if (text == null) return ymd;
        String t = text.trim().toLowerCase(Locale.getDefault());
        try {
            java.util.regex.Matcher y = java.util.regex.Pattern.compile("(\\d+)\\s*(?:năm|n\\b)").matcher(t);
            if (y.find()) ymd[0] = Integer.parseInt(y.group(1));
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)\\s*(?:tháng|th\\b)").matcher(t);
            if (m.find()) ymd[1] = Integer.parseInt(m.group(1));
            java.util.regex.Matcher d = java.util.regex.Pattern.compile("(\\d+)\\s*(?:ngày|ng\\b)").matcher(t);
            if (d.find()) ymd[2] = Integer.parseInt(d.group(1));
            if (ymd[0] == 0 && ymd[1] == 0 && ymd[2] == 0) {
                String digits = t.replaceAll("[^0-9]", "");
                if (!digits.isEmpty()) ymd[1] = Integer.parseInt(digits);
            }
        } catch (Exception ignored) {}
        return ymd;
    }

    private Date addYMD(Date date, int years, int months, int days) {
        if (date == null) return null;
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTime(date);
        if (years != 0) c.add(java.util.Calendar.YEAR, years);
        if (months != 0) c.add(java.util.Calendar.MONTH, months);
        if (days != 0) c.add(java.util.Calendar.DAY_OF_MONTH, days);
        return c.getTime();
    }

    private Date addDays(Date date, int days) {
        return addYMD(date, 0, 0, days);
    }

    private Date addMonths(Date date, int months) {
        return addYMD(date, 0, months, 0);
    }

    private Date calculateCondition13Date(Date start, String sentenceText) {
        if (start == null || sentenceText == null || sentenceText.trim().isEmpty()) return null;
        int[] ymd = parseSentenceYMD(sentenceText);
        int totalMonths = ymd[0] * 12 + ymd[1];
        if (totalMonths <= 0 && ymd[2] <= 0) return null;
        // Làm tròn lên theo tháng/ngày để bảo đảm đủ ít nhất 1/3 mức hình phạt đã tuyên (Khoản 1 Điều 63 BLHS)
        int wholeThirdMonths = totalMonths / 3;
        int remMonths = totalMonths % 3;
        int extraDays = (int) Math.ceil((remMonths * 30.0 + ymd[2]) / 3.0);
        return addYMD(start, 0, wholeThirdMonths, extraDays);
    }

    private String formatDate(Date d) {
        return d == null ? "" : new SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(d);
    }

    private String dateDiffText(Date start, Date end) {
        if (start == null || end == null || end.before(start)) return "0 ngày";
        java.util.Calendar a = java.util.Calendar.getInstance();
        java.util.Calendar b = java.util.Calendar.getInstance();
        a.setTime(start); b.setTime(end);
        int years = b.get(java.util.Calendar.YEAR) - a.get(java.util.Calendar.YEAR);
        int months = b.get(java.util.Calendar.MONTH) - a.get(java.util.Calendar.MONTH);
        int days = b.get(java.util.Calendar.DAY_OF_MONTH) - a.get(java.util.Calendar.DAY_OF_MONTH);
        if (days < 0) { b.add(java.util.Calendar.MONTH, -1); days += b.getActualMaximum(java.util.Calendar.DAY_OF_MONTH); months--; }
        if (months < 0) { years--; months += 12; }
        StringBuilder out = new StringBuilder();
        if (years > 0) out.append(years).append(" năm ");
        if (months > 0) out.append(months).append(" tháng ");
        if (days > 0 || out.length() == 0) out.append(days).append(" ngày");
        return out.toString().trim();
    }

    private int[] reducedYMDFromRecord(JSONObject data) {
        int[] sum = new int[]{0, 0, 0};
        if (data == null) return sum;
        JSONArray decisions = parseReductionDecisions(data.optString("quyet_dinh_giam_an_json", ""));
        if (decisions.length() > 0) {
            for (int i = 0; i < decisions.length(); i++) {
                JSONObject decision = decisions.optJSONObject(i);
                if (decision != null) {
                    int[] ymd = parseSentenceYMD(decision.optString("thoi_gian_giam", ""));
                    sum[0] += ymd[0];
                    sum[1] += ymd[1];
                    sum[2] += ymd[2];
                }
            }
            return sum;
        }
        String[] keys = {"an_giam_thang", "reduced_months", "giam_thoi_han"};
        for (String key : keys) {
            String value = data.optString(key, "");
            int[] ymd = parseSentenceYMD(value);
            if (ymd[0] > 0 || ymd[1] > 0 || ymd[2] > 0) return ymd;
        }
        return sum;
    }

    private double reducedMonthsFromRecord(JSONObject data) {
        int[] ymd = reducedYMDFromRecord(data);
        return ymd[0] * 12.0 + ymd[1] + ymd[2] / 30.0;
    }

    /**
     * Mốc tính mặc định là ngày bắt. Nếu hồ sơ có mốc tính riêng thì dùng ngày đó.
     * Việc nhập mốc riêng phải kèm căn cứ nghiệp vụ; hàm này chỉ thực hiện tính toán
     * theo dữ liệu đã nhập, không tự xác nhận tính hợp pháp của mốc.
     */
    private Date sentenceStartDate(JSONObject data) {
        if (data == null) return null;
        String overrideDate = data.optString("moc_tinh_an", "").trim();
        if (!overrideDate.isEmpty()) return parseFlexibleDate(overrideDate);
        return parseFlexibleDate(data.optString("ngay_bat", ""));
    }

    private Date calculateEndDate(JSONObject data) {
        if (data == null) return null;
        Date start = sentenceStartDate(data);
        if (start == null) return null;
        String anText = data.optString("an_phat", "").trim();
        if (anText.isEmpty()) anText = data.optString("ly_lich_an_phat", "").trim();
        int[] totalYMD = parseSentenceYMD(anText);
        if (totalYMD[0] == 0 && totalYMD[1] == 0 && totalYMD[2] == 0) return null;
        int[] redYMD = reducedYMDFromRecord(data);
        Date rawEnd = addYMD(start, totalYMD[0], totalYMD[1], totalYMD[2]);
        Date netEnd = addYMD(rawEnd, -redYMD[0], -redYMD[1], -redYMD[2]);
        return netEnd.before(start) ? start : netEnd;
    }

    // Đã tinh gọn: phần tóm tắt hiển thị trực tiếp trên thẻ danh sách và màn hình hồ sơ

    private String xmlEscape(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }

    private void chooseExcelFile() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        intent.putExtra(Intent.EXTRA_TITLE, "Danh-sach-pham-nhan.xlsx");
        pendingExcelRecordId = "";
        pendingExcelIds.clear();
        launchExternalActivity(intent, REQ_EXCEL);
    }

    // Đã hợp nhất chức năng xuất Excel qua showExcelPreview()

    private void chooseSingleExcelFile(String recordId) {
        pendingExcelRecordId = recordId == null ? "" : recordId;
        pendingExcelIds.clear();
        JSONObject r = findRecordById(pendingExcelRecordId);
        String name = "Ho-so-pham-nhan";
        if (r != null) {
            JSONObject d = r.optJSONObject("data");
            if (d != null && !d.optString("ho_ten", "").trim().isEmpty()) {
                name = d.optString("ho_ten").trim();
            }
        }
        name = name.replaceAll("[\\\\/:*?\"<>|]", "_");

        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        intent.putExtra(Intent.EXTRA_TITLE, name + ".xlsx");
        launchExternalActivity(intent, REQ_EXCEL);
    }

    private String xlsxXmlEscape(String value) {
        if (value == null) return "";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            // XML 1.0 không cho phép các ký tự điều khiển này.
            if (ch == 0x9 || ch == 0xA || ch == 0xD ||
                    (ch >= 0x20 && ch <= 0xD7FF) ||
                    (ch >= 0xE000 && ch <= 0xFFFD)) {
                switch (ch) {
                    case '&': out.append("&amp;"); break;
                    case '<': out.append("&lt;"); break;
                    case '>': out.append("&gt;"); break;
                    case '"': out.append("&quot;"); break;
                    case '\'': out.append("&apos;"); break;
                    default: out.append(ch);
                }
            }
        }
        return out.toString();
    }

    private String xlsxColumnName(int columnNumber) {
        StringBuilder name = new StringBuilder();
        int n = columnNumber;
        while (n > 0) {
            int rem = (n - 1) % 26;
            name.insert(0, (char) ('A' + rem));
            n = (n - 1) / 26;
        }
        return name.toString();
    }

    private void xlsxAddEntry(ZipOutputStream zip, String name, String content) throws Exception {
        ZipEntry entry = new ZipEntry(name);
        zip.putNextEntry(entry);
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private String xlsxInlineStringCell(String ref, String value, int style) {
        return "<c r=\"" + ref + "\" t=\"inlineStr\"" +
                (style > 0 ? " s=\"" + style + "\"" : "") +
                "><is><t xml:space=\"preserve\">" +
                xlsxXmlEscape(value) +
                "</t></is></c>";
    }

    private void writeExcel(Uri uri, String recordId) {
        try {
            OutputStream out = getContentResolver().openOutputStream(uri);
            if (out == null) throw new Exception("Không mở được tệp Excel.");

            /*
             * Tạo XLSX thật theo chuẩn Office Open XML.
             * Không còn ghi XML Spreadsheet 2003 vào đuôi .xls.
             */
            ZipOutputStream zip = new ZipOutputStream(out);

            String contentTypes =
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" +
                    "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
                    "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
                    "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
                    "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>" +
                    "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>" +
                    "<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>" +
                    "</Types>";

            String rootRels =
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" +
                    "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                    "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>" +
                    "</Relationships>";

            String workbook =
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" +
                    "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" " +
                    "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">" +
                    "<sheets><sheet name=\"Danh sách phạm nhân\" sheetId=\"1\" r:id=\"rId1\"/></sheets>" +
                    "</workbook>";

            String workbookRels =
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" +
                    "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                    "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/>" +
                    "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>" +
                    "</Relationships>";

            String styles =
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" +
                    "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">" +
                    "<numFmts count=\"0\"/>" +
                    "<fonts count=\"2\">" +
                    "<font><sz val=\"11\"/><name val=\"Arial\"/></font>" +
                    "<font><b/><sz val=\"11\"/><name val=\"Arial\"/></font>" +
                    "</fonts>" +
                    "<fills count=\"2\">" +
                    "<fill><patternFill patternType=\"none\"/></fill>" +
                    "<fill><patternFill patternType=\"gray125\"/></fill>" +
                    "</fills>" +
                    "<borders count=\"2\">" +
                    "<border><left/><right/><top/><bottom/><diagonal/></border>" +
                    "<border><left style=\"thin\"><color rgb=\"FF808080\"/></left><right style=\"thin\"><color rgb=\"FF808080\"/></right><top style=\"thin\"><color rgb=\"FF808080\"/></top><bottom style=\"thin\"><color rgb=\"FF808080\"/></bottom><diagonal/></border>" +
                    "</borders>" +
                    "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>" +
                    "<cellXfs count=\"4\">" +
                    "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"><alignment vertical=\"center\" wrapText=\"1\"/></xf>" +
                    "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"0\" borderId=\"1\" xfId=\"0\" applyFont=\"1\"><alignment horizontal=\"center\" vertical=\"center\" wrapText=\"1\"/></xf>" +
                    "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"1\" xfId=\"0\"><alignment vertical=\"center\" wrapText=\"1\"/></xf>" +
                    "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"0\" borderId=\"1\" xfId=\"0\" applyFont=\"1\"><alignment horizontal=\"center\" vertical=\"center\" wrapText=\"1\"/></xf>" +
                    "</cellXfs>" +
                    "<cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles>" +
                    "</styleSheet>";

            // Cụm xếp loại được trình bày theo 2 hàng: hàng trên là QUÝ, hàng dưới là THÁNG.
            // Mỗi tháng chỉ ghi ký hiệu ngắn (T, K, TB, KÉM) để không tràn sang ô kế bên.
            String[] baseHeaders = {
                    "STT", "Họ và Tên / Năm Sinh - Quê Quán", "Trú Quán", "Can Tội", "Ngày Bắt",
                    "Mức Án Phạt", "Ngày Nhập", "T.A", "T.S", "N.T", "Thời Gian Đã Thụ Án",
                    "Đủ ĐK Xét Giảm 1/3", "Án Giảm", "Ngày Kết Thúc", "Thời Gian Còn Lại"
            };
            String[] subLabels2025 = {"12/2024", "01/2025", "02/2025", "QI", "03/2025", "04/2025", "05/2025", "QII", "06/2025", "07/2025", "08/2025", "QIII", "09/2025", "10/2025", "11/2025", "QIV"};
            String[] subLabels2026 = {"12/2025", "01/2026", "02/2026", "QI", "03/2026", "04/2026", "05/2026", "QII", "06/2026", "07/2026", "08/2026", "QIII", "09/2026", "10/2026", "11/2026", "QIV"};
            String[] subLabels2027 = {"12/2026", "01/2027", "02/2027", "QI", "03/2027", "04/2027", "05/2027", "QII", "06/2027", "07/2027", "08/2027", "QIII", "09/2027", "10/2027", "11/2027", "QIV"};
            int totalCols = 15 + 16 + 16 + 16 + 1;

            StringBuilder sheet = new StringBuilder();
            sheet.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
                    .append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">")
                    .append("<sheetViews><sheetView workbookViewId=\"0\"><pane ySplit=\"2\" topLeftCell=\"A3\" activePane=\"bottomLeft\" state=\"frozen\"/></sheetView></sheetViews>")
                    .append("<sheetFormatPr defaultRowHeight=\"18\"/>")
                    .append("<cols>");

            int[] widths = new int[totalCols];
            int[] baseWidths = {7, 30, 28, 28, 14, 18, 14, 22, 22, 18, 22, 24, 18, 16, 22};
            System.arraycopy(baseWidths, 0, widths, 0, baseWidths.length);
            for (int i = 15; i < totalCols - 1; i++) widths[i] = 10;
            widths[totalCols - 1] = 14;
            for (int i = 0; i < widths.length; i++) {
                sheet.append("<col min=\"").append(i + 1).append("\" max=\"").append(i + 1)
                        .append("\" width=\"").append(widths[i]).append("\" customWidth=\"1\"/>");
            }
            sheet.append("</cols><sheetData>");

            // Hàng 1: các cột thông tin chung + nhóm QUÝ (gồm 3 tháng + ô kết quả Quý).
            sheet.append("<row r=\"1\" ht=\"30\" customHeight=\"1\">");
            for (int i = 0; i < baseHeaders.length; i++) {
                sheet.append(xlsxInlineStringCell(xlsxColumnName(i + 1) + "1", baseHeaders[i], 3));
            }
            int col = 16;
            for (int year : new int[]{2025, 2026, 2027}) {
                for (int q = 1; q <= 4; q++) {
                    String ref = xlsxColumnName(col) + "1";
                    sheet.append(xlsxInlineStringCell(ref, year + " Q" + q, 3));
                    col += 4;
                }
            }
            sheet.append(xlsxInlineStringCell(xlsxColumnName(totalCols) + "1", "PLQC", 3));
            sheet.append("</row>");

            // Hàng 2: 3 tháng và cột kết quả Quý nằm dưới từng nhóm QUÝ.
            sheet.append("<row r=\"2\" ht=\"24\" customHeight=\"1\">");
            for (int i = 0; i < baseHeaders.length; i++) {
                sheet.append(xlsxInlineStringCell(xlsxColumnName(i + 1) + "2", "", 3));
            }
            col = 16;
            for (String label : subLabels2025) {
                sheet.append(xlsxInlineStringCell(xlsxColumnName(col++) + "2", label, 3));
            }
            for (String label : subLabels2026) {
                sheet.append(xlsxInlineStringCell(xlsxColumnName(col++) + "2", label, 3));
            }
            for (String label : subLabels2027) {
                sheet.append(xlsxInlineStringCell(xlsxColumnName(col++) + "2", label, 3));
            }
            sheet.append(xlsxInlineStringCell(xlsxColumnName(totalCols) + "2", "", 3));
            sheet.append("</row>");

            JSONArray records = getRecords();
            int stt = 1;
            int rowNumber = 3;

            for (int i = 0; i < records.length(); i++) {
                JSONObject r = records.optJSONObject(i);
                if (r == null) continue;
                String exportId = r.optString("id");
                if (!pendingExcelIds.isEmpty()) {
                    if (!pendingExcelIds.contains(exportId)) continue;
                } else if (recordId != null && !recordId.isEmpty() &&
                        !recordId.equals(exportId)) continue;

                JSONObject d = r.optJSONObject("data");
                if (d == null) d = new JSONObject();

                Date end = calculateEndDate(d);
                Date today = new Date();
                String remaining = end == null ? "" :
                        (end.before(today) ? "Đã mãn hạn" : dateDiffText(today, end));

                Date arrest = parseFlexibleDate(d.optString("ngay_bat", ""));
                Date sentenceStart = sentenceStartDate(d);
                double totalMonths = parseSentenceMonths(d.optString("an_phat", ""));
                if (totalMonths <= 0) {
                    totalMonths = parseSentenceMonths(d.optString("ly_lich_an_phat", ""));
                }

                String sentenceRaw = d.optString("an_phat", "").trim();
                if (sentenceRaw.isEmpty()) sentenceRaw = d.optString("ly_lich_an_phat", "").trim();
                Date condition13 = calculateCondition13Date(sentenceStart, sentenceRaw);

                String served = sentenceStart == null ? "" : dateDiffText(sentenceStart, today);

                String reduced = d.optString("an_giam_thang", "");
                if (reduced.isEmpty()) reduced = d.optString("reduced_months", "");
                if (reduced.isEmpty()) reduced = d.optString("giam_thoi_han", "");

                String birthOrigin = d.optString("ngay_sinh", "");
                if (!d.optString("que_quan", "").isEmpty()) {
                    birthOrigin += (birthOrigin.isEmpty() ? "" : " — ") +
                            d.optString("que_quan", "");
                }

                String[] vals = new String[totalCols];
                int vc = 0;
                vals[vc++] = String.valueOf(stt++);
                vals[vc++] = d.optString("ho_ten", "") + " / " + birthOrigin;
                vals[vc++] = d.optString("noi_thuong_tru", "");
                vals[vc++] = d.optString("toi_danh", "");
                vals[vc++] = d.optString("ngay_bat", "");
                vals[vc++] = d.optString("an_phat", "");
                vals[vc++] = d.optString("ngay_den_trai", "");
                vals[vc++] = d.optString("tien_an", "");
                vals[vc++] = d.optString("tien_su", "");
                vals[vc++] = d.optString("tien_su_ma_tuy", d.optString("nt", ""));
                vals[vc++] = served;
                vals[vc++] = formatDate(condition13);
                vals[vc++] = reduced;
                vals[vc++] = formatDate(end);
                vals[vc++] = remaining;

                for (int yr : new int[]{2025, 2026, 2027}) {
                    int[][] qMonths = {{12, 1, 2}, {3, 4, 5}, {6, 7, 8}, {9, 10, 11}};
                    for (int q = 1; q <= 4; q++) {
                        for (int m : qMonths[q - 1]) {
                            int actualYear = (q == 1 && m == 12) ? yr - 1 : yr;
                            vals[vc++] = monthRatingSymbol(d, actualYear, m);
                        }
                        vals[vc++] = effectiveQuarterRatingSymbol(d, String.valueOf(yr), q);
                    }
                }
                vals[vc++] = d.optString("plqc", "");

                sheet.append("<row r=\"").append(rowNumber).append("\">");
                for (int c = 0; c < vals.length; c++) {
                    String ref = xlsxColumnName(c + 1) + rowNumber;
                    sheet.append(xlsxInlineStringCell(ref, vals[c], 2));
                }
                sheet.append("</row>");
                rowNumber++;
            }

            sheet.append("</sheetData>");
            // Gộp ô để QUÝ nằm trên 3 tháng + ô kết quả Quý tương ứng.
            int mergeCount = 15 + 12 + 1;
            sheet.append("<mergeCells count=\"").append(mergeCount).append("\">");
            for (int c = 1; c <= 15; c++) {
                String ref = xlsxColumnName(c) + "1:" + xlsxColumnName(c) + "2";
                sheet.append("<mergeCell ref=\"").append(ref).append("\"/>");
            }
            int mergeCol = 16;
            for (int yIndex = 0; yIndex < 3; yIndex++) {
                for (int q = 1; q <= 4; q++) {
                    String startCol = xlsxColumnName(mergeCol);
                    String endCol = xlsxColumnName(mergeCol + 3);
                    sheet.append("<mergeCell ref=\"").append(startCol).append("1:").append(endCol).append("1\"/>");
                    mergeCol += 4;
                }
            }
            String plqcCol = xlsxColumnName(totalCols);
            sheet.append("<mergeCell ref=\"").append(plqcCol).append("1:").append(plqcCol).append("2\"/>");
            sheet.append("</mergeCells></worksheet>");

            xlsxAddEntry(zip, "[Content_Types].xml", contentTypes);
            xlsxAddEntry(zip, "_rels/.rels", rootRels);
            xlsxAddEntry(zip, "xl/workbook.xml", workbook);
            xlsxAddEntry(zip, "xl/_rels/workbook.xml.rels", workbookRels);
            xlsxAddEntry(zip, "xl/styles.xml", styles);
            xlsxAddEntry(zip, "xl/worksheets/sheet1.xml", sheet.toString());

            zip.finish();
            zip.close();

            showMessage("Đã xuất Excel .xlsx thành công.");
        } catch (Exception e) {
            showMessage("Xuất Excel lỗi: " + e.getMessage());
        }
    }

    private String htmlEscape(String value) { return xmlEscape(value).replace("\n", "<br>"); }

    private void printProfile(String recordId) {
        try {
            JSONObject record = findRecordById(recordId);
            if (record == null) { showMessage("Không tìm thấy hồ sơ."); return; }
            JSONObject d = record.optJSONObject("data");
            if (d == null) d = new JSONObject();
            WebView web = new WebView(this);
            web.getSettings().setJavaScriptEnabled(false);
            StringBuilder html = new StringBuilder();
            html.append("<html><head><meta charset='utf-8'><style>")
                .append("@page{size:A4;margin:12mm}body{font-family:sans-serif;font-size:11px}h1{text-align:center;font-size:18px}h2{font-size:14px;border-bottom:1px solid #555;padding-bottom:3px;margin-top:14px}.row{margin:4px 0}.label{font-weight:bold}")
                .append("</style></head><body><h1>HỒ SƠ PHẠM NHÂN</h1>");
            String name=d.optString("ho_ten",record.optString("name",""));
            html.append("<div class='row'><span class='label'>Họ và tên:</span> ").append(htmlEscape(name)).append("</div>");
            String[][] groups = {
                {"I. THÔNG TIN CƠ BẢN","shspn|SHSPN","ngay_sinh|Ngày sinh","que_quan|Quê quán","noi_thuong_tru|Nơi thường trú","cccd|CCCD/CC/Hộ chiếu","toi_danh|Tội danh","ngay_bat|Ngày bắt","an_phat|Án phạt","ngay_den_trai|Ngày đến trại"},
                {"II. CHẤP HÀNH ÁN","tien_an|Tiền án","tien_su|Tiền sự","tien_su_ma_tuy|Tiền sử ma túy","giam_thoi_han|Giảm thời hạn","tam_dinh_chi|Tạm đình chỉ","tha_tu_truoc_thoi_han|Tha tù trước thời hạn","khen_thuong|Khen thưởng","ky_luat|Kỷ luật"},
                {"III. QUAN HỆ","quan_he_xa_hoi|Quan hệ xã hội","cac_con|Các con","anh_chi_em|Anh, chị, em","plqc|PLQC"}
            };
            for(String[] g:groups){
                boolean any=false; StringBuilder part=new StringBuilder();
                for(int i=1;i<g.length;i++){String[] a=g[i].split("\\|",2);String v=d.optString(a[0],"");if(!v.isEmpty()){any=true;part.append("<div class='row'><span class='label'>").append(htmlEscape(a[1])).append(":</span> ").append(htmlEscape(v)).append("</div>");}}
                if(any) html.append("<h2>").append(htmlEscape(g[0])).append("</h2>").append(part);
            }
            for(String y:new String[]{"2025","2026","2027"}){
                boolean any=false; StringBuilder part=new StringBuilder();
                for(int m=1;m<=12;m++){String v=monthRatingSymbol(d,Integer.parseInt(y),m);if(!v.isEmpty()){any=true;part.append("<div class='row'><span class='label'>Tháng ").append(String.format(Locale.US,"%02d/%s",m,y)).append(":</span> ").append(htmlEscape(v)); int days=eligibleDaysInMonth(d,Integer.parseInt(y),m); if(v.equals("CĐ") && days>=0) part.append(" (" ).append(days).append(" ngày)"); part.append("</div>");}}
                String dec=monthRatingSymbol(d,Integer.parseInt(y)-1,12);
                if(!dec.isEmpty()){any=true;part.append("<div class='row'><span class='label'>Tháng 12/").append(Integer.parseInt(y)-1).append(" (Q1/").append(y).append("):</span> ").append(htmlEscape(dec)).append("</div>");}
                if(any) html.append("<h2>XẾP LOẠI THEO THÁNG — ").append(y).append("</h2>").append(part);
            }
            html.append("</body></html>");
            web.loadDataWithBaseURL(null,html.toString(),"text/html","UTF-8",null);
            web.setWebViewClient(new android.webkit.WebViewClient(){@Override public void onPageFinished(WebView view,String url){PrintManager pm=(PrintManager)getSystemService(PRINT_SERVICE);pm.print("Hồ sơ phạm nhân",view.createPrintDocumentAdapter("HoSoPhamNhan"),new PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build());}});
        } catch(Exception e){showMessage("Không mở được chức năng in: "+e.getMessage());}
    }

    private void printInmateList() {
        printInmateList(new ArrayList<String>());
    }

    private void printInmateList(List<String> selectedIds) {
        try {
            WebView web = new WebView(this);
            web.getSettings().setJavaScriptEnabled(false);
            StringBuilder html = new StringBuilder();
            html.append("<html><head><meta charset='utf-8'><style>")
                .append("@page{size:A4 landscape;margin:8mm}")
                .append("body{font-family:sans-serif;font-size:7px}")
                .append("h2{text-align:center;font-size:14px}")
                .append("table{width:100%;border-collapse:collapse;table-layout:fixed}")
                .append("th,td{border:1px solid #555;padding:2px;word-wrap:break-word;vertical-align:middle;text-align:center}")
                .append("th{background:#eee;font-weight:bold}")
                .append("</style></head><body><h2>DANH SÁCH PHẠM NHÂN</h2>")
                .append("<table><tr>")
                .append("<th>STT</th><th>Họ và Tên / Năm Sinh - Quê Quán</th><th>Trú Quán</th><th>Can Tội</th>")
                .append("<th>Ngày Bắt</th><th>Mức Án Phạt</th><th>Ngày Nhập</th><th>T.A</th><th>T.S</th><th>N.T</th>")
                .append("<th>Đã Thụ Án</th><th>ĐK Giảm 1/3</th><th>Án Giảm</th><th>Ngày Kết Thúc</th><th>Thời Gian Còn Lại</th>")
                .append("<th>Xếp loại 2025</th><th>Xếp loại 2026</th><th>PLQC</th></tr>");

            JSONArray records = getRecords();
            int stt = 1;
            for (int i = 0; i < records.length(); i++) {
                JSONObject r = records.optJSONObject(i);
                if (r == null) continue;
                String rid = r.optString("id");
                if (selectedIds != null && !selectedIds.isEmpty() && !selectedIds.contains(rid)) continue;
                JSONObject d = r.optJSONObject("data");
                if (d == null) d = new JSONObject();
                Date end = calculateEndDate(d);
                Date today = new Date();
                Date arrest = parseFlexibleDate(d.optString("ngay_bat", ""));
                Date sentenceStart = sentenceStartDate(d);
                double totalMonths = parseSentenceMonths(d.optString("an_phat", ""));
                if (totalMonths <= 0) totalMonths = parseSentenceMonths(d.optString("ly_lich_an_phat", ""));
                String sentenceRaw = d.optString("an_phat", "").trim();
                if (sentenceRaw.isEmpty()) sentenceRaw = d.optString("ly_lich_an_phat", "").trim();
                Date condition13 = calculateCondition13Date(sentenceStart, sentenceRaw);
                String rem = end == null ? "" : (end.before(today) ? "Đã mãn hạn" : dateDiffText(today, end));
                String served = sentenceStart == null ? "" : dateDiffText(sentenceStart, today);
                String reduced = d.optString("an_giam_thang", "");
                if (reduced.isEmpty()) reduced = d.optString("reduced_months", "");
                if (reduced.isEmpty()) reduced = d.optString("giam_thoi_han", "");
                String birthOrigin = d.optString("ngay_sinh", "");
                if (!d.optString("que_quan", "").isEmpty()) birthOrigin += (birthOrigin.isEmpty() ? "" : " — ") + d.optString("que_quan", "");

                html.append("<tr>");
                String[] vals = {
                    String.valueOf(stt++), d.optString("ho_ten", "") + "<br>" + birthOrigin,
                    d.optString("noi_thuong_tru", ""), d.optString("toi_danh", ""), d.optString("ngay_bat", ""),
                    d.optString("an_phat", ""), d.optString("ngay_den_trai", ""), d.optString("tien_an", ""),
                    d.optString("tien_su", ""), d.optString("tien_su_ma_tuy", d.optString("nt", "")), served, formatDate(condition13), reduced,
                    formatDate(end), rem, ratingText(d, "2025"), ratingText(d, "2026"), d.optString("plqc", "")
                };
                for (String v : vals) html.append("<td>").append(htmlEscape(v)).append("</td>");
                html.append("</tr>");
            }
            html.append("</table></body></html>");

            web.loadDataWithBaseURL(null, html.toString(), "text/html", "UTF-8", null);
            web.setWebViewClient(new android.webkit.WebViewClient() {
                @Override public void onPageFinished(WebView view, String url) {
                    PrintManager pm = (PrintManager) getSystemService(PRINT_SERVICE);
                    pm.print("Danh sách phạm nhân", view.createPrintDocumentAdapter("DanhSachPhamNhan"),
                            new PrintAttributes.Builder()
                                    .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
                                    .setColorMode(PrintAttributes.COLOR_MODE_MONOCHROME)
                                    .build());
                }
            });
        } catch (Exception e) {
            showMessage("Không mở được chức năng in: " + e.getMessage());
        }
    }

    private void showRecordList() {
        showRecordList(activeListFilter);
    }

    private void showRecordList(String filterMode) {
        activeListFilter = filterMode == null ? "" : filterMode;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(247, 248, 250));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(6), dp(4), dp(6), dp(4));

        Button back = button("←");
        back.setMinWidth(dp(54));

        String headerLabel = "DANH SÁCH PHẠM NHÂN";
        if ("RATED".equals(activeListFilter)) headerLabel = "HỒ SƠ ĐÃ XẾP LOẠI";
        else if ("EXPIRING".equals(activeListFilter)) headerLabel = "SẮP MÃN HẠN (60 NGÀY)";
        else if ("UNRATED_MONTH".equals(activeListFilter)) headerLabel = "CHƯA XẾP LOẠI THÁNG NÀY";

        TextView title = titleText(headerLabel);
        title.setTextSize(17);
        top.addView(back, new LinearLayout.LayoutParams(dp(58), dp(54)));
        top.addView(title, new LinearLayout.LayoutParams(0, dp(54), 1));
        Button menu = compactActionButton("⋮ XUẤT / IN");
        top.addView(menu, new LinearLayout.LayoutParams(dp(96), dp(46)));
        root.addView(top);

        // Thanh chuyển nhanh 4 nhóm lọc ngay đầu danh sách
        HorizontalScrollView filterScroll = new HorizontalScrollView(this);
        filterScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout filterTabs = new LinearLayout(this);
        filterTabs.setOrientation(LinearLayout.HORIZONTAL);
        filterTabs.setPadding(dp(8), dp(2), dp(8), dp(6));

        String[][] tabs = {
                {"", "Tất cả"},
                {"RATED", "Đã xếp loại"},
                {"EXPIRING", "Sắp mãn hạn (60N)"},
                {"UNRATED_MONTH", "Chưa xếp loại tháng"},
                {"REWARDED", "Khen thưởng"},
                {"DISCIPLINED", "Bị kỷ luật"}
        };
        for (String[] t : tabs) {
            boolean active = activeListFilter.equals(t[0]);
            Button tabBtn = compactActionButton((active ? "● " : "") + t[1]);
            if (active) {
                tabBtn.setTextColor(Color.WHITE);
                GradientDrawable activeBg = new GradientDrawable();
                activeBg.setColor(Color.rgb(31, 58, 88));
                activeBg.setCornerRadius(dp(9));
                tabBtn.setBackground(activeBg);
            }
            tabBtn.setPadding(dp(12), dp(4), dp(12), dp(4));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38));
            tlp.setMargins(0, 0, dp(6), 0);
            tabBtn.setOnClickListener(v -> showRecordList(t[0]));
            filterTabs.addView(tabBtn, tlp);
        }
        filterScroll.addView(filterTabs);
        root.addView(filterScroll);

        EditText search = new EditText(this);
        search.setHint("Tìm theo họ tên, SHSPN hoặc can tội");
        search.setSingleLine(true);
        search.setPadding(dp(12), dp(8), dp(12), dp(8));
        root.addView(search, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50)));

        menu.setOnClickListener(v -> showListFunctionsDialog(search));

        ScrollView scroll = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(10), dp(6), dp(10), dp(20));
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        back.setOnClickListener(v -> {
            activeListFilter = "";
            showHome();
        });
        Runnable render = () -> renderCompactRecordList(list, search.getText().toString());
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { render.run(); }
            @Override public void afterTextChanged(android.text.Editable s) {}
        });

        setContentView(root);
        render.run();
    }

    /** Hộp chức năng danh sách: thiết kế theo quy trình XEM TRƯỚC -> XUẤT/IN. */
    private void showListFunctionsDialog(EditText searchField) {
        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("CHỨC NĂNG DANH SÁCH")
                .setNegativeButton("ĐÓNG", null)
                .create();

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(8), dp(18), dp(10));
        box.setBackgroundColor(Color.WHITE);

        TextView hint = new TextView(this);
        hint.setText("Chọn chức năng. Mỗi mục xuất/in đều có bước xem trước để kiểm tra trước khi thực hiện.");
        hint.setTextSize(13);
        hint.setTextColor(Color.rgb(95, 95, 95));
        hint.setPadding(dp(2), dp(2), dp(2), dp(12));
        box.addView(hint);

        Button excelAll = professionalFunctionButton("📊", "EXCEL TOÀN BỘ", "Xem trước toàn bộ danh sách trước khi xuất");
        excelAll.setOnClickListener(v -> { dialog.dismiss(); showExcelPreview(false); });
        box.addView(excelAll);

        Button excelSelected = professionalFunctionButton("📊", "EXCEL ĐÃ CHỌN", "Xem trước 1, 2, 3... hoặc nhiều hồ sơ đã chọn");
        excelSelected.setOnClickListener(v -> {
            if (selectedRecordIds.isEmpty()) {
                showMessage("Chưa chọn phạm nhân. Hãy tích chọn 1 hoặc nhiều hồ sơ trong danh sách.");
            } else {
                dialog.dismiss();
                showExcelPreview(true);
            }
        });
        box.addView(excelSelected);

        Button wordSelected = professionalFunctionButton("📄", "WORD ĐÃ CHỌN", "Xem trước nội dung trước khi tạo tệp Word PT78");
        wordSelected.setOnClickListener(v -> {
            if (selectedRecordIds.isEmpty()) {
                showMessage("Chưa chọn phạm nhân. Hãy tích chọn 1 hoặc nhiều hồ sơ trong danh sách.");
            } else {
                dialog.dismiss();
                showWordPreview();
            }
        });
        box.addView(wordSelected);

        Button printSelected = professionalFunctionButton("🖨", "IN ĐÃ CHỌN", "Xem trước danh sách trước khi gửi sang máy in");
        printSelected.setOnClickListener(v -> {
            if (selectedRecordIds.isEmpty()) {
                showMessage("Chưa chọn phạm nhân. Hãy tích chọn 1 hoặc nhiều hồ sơ trong danh sách.");
            } else {
                dialog.dismiss();
                showPrintPreview();
            }
        });
        box.addView(printSelected);

        TextView selectedCount = new TextView(this);
        selectedCount.setText("Đã chọn: " + selectedRecordIds.size() + " hồ sơ");
        selectedCount.setTextSize(14);
        selectedCount.setTypeface(Typeface.DEFAULT_BOLD);
        selectedCount.setTextColor(Color.rgb(45, 50, 58));
        selectedCount.setPadding(0, dp(6), 0, dp(4));
        box.addView(selectedCount);

        LinearLayout selectRow = new LinearLayout(this);
        selectRow.setOrientation(LinearLayout.HORIZONTAL);
        selectRow.setGravity(Gravity.CENTER_VERTICAL);
        selectRow.setPadding(0, dp(8), 0, 0);

        Button selectAll = compactActionButton("☑ CHỌN TẤT CẢ");
        Button clearAll = compactActionButton("☐ BỎ CHỌN TẤT CẢ");
        selectAll.setOnClickListener(v -> {
            selectedRecordIds.clear();
            JSONArray records = getRecords();
            for (int i = 0; i < records.length(); i++) {
                JSONObject r = records.optJSONObject(i);
                if (r != null && !r.optString("id").isEmpty()) selectedRecordIds.add(r.optString("id"));
            }
            selectedCount.setText("Đã chọn: " + selectedRecordIds.size() + " hồ sơ");
            showMessage("Đã chọn " + selectedRecordIds.size() + " phạm nhân.");
        });
        clearAll.setOnClickListener(v -> {
            selectedRecordIds.clear();
            selectedCount.setText("Đã chọn: 0 hồ sơ");
            showMessage("Đã bỏ chọn tất cả.");
        });
        selectRow.addView(selectAll, new LinearLayout.LayoutParams(0, dp(44), 1));
        selectRow.addView(clearAll, new LinearLayout.LayoutParams(0, dp(44), 1));
        box.addView(selectRow);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        dialog.setView(scroll);
        dialog.show();
    }

    /** Nút chức năng lớn, có biểu tượng + tiêu đề + mô tả, nhìn rõ trên màn hình điện thoại. */
    private Button professionalFunctionButton(String icon, String title, String subtitle) {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        b.setText(icon + "   " + title + "\n      " + subtitle);
        b.setTextSize(14);
        b.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        b.setTextColor(Color.rgb(32, 45, 60));
        b.setPadding(dp(12), dp(4), dp(8), dp(4));
        b.setMinHeight(0);
        b.setMinWidth(0);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(dp(13));
        bg.setStroke(dp(1), Color.rgb(215, 222, 231));
        b.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64));
        lp.setMargins(0, 0, 0, dp(9));
        b.setLayoutParams(lp);
        return b;
    }

    /** Lấy danh sách hồ sơ theo tập ID; rỗng = toàn bộ. */
    private List<JSONObject> previewRecords(List<String> ids) {
        List<JSONObject> out = new ArrayList<>();
        JSONArray records = getRecords();
        boolean filter = ids != null && !ids.isEmpty();
        for (int i = 0; i < records.length(); i++) {
            JSONObject r = records.optJSONObject(i);
            if (r == null) continue;
            if (filter && !ids.contains(r.optString("id"))) continue;
            out.add(r);
        }
        return out;
    }

    /** Xem trước Excel trước khi mở hộp lưu tệp. */
    private void showExcelPreview(boolean selectedOnly) {
        final List<String> ids = selectedOnly ? new ArrayList<>(selectedRecordIds) : new ArrayList<>();
        List<JSONObject> rows = previewRecords(ids);
        if (rows.isEmpty()) {
            showMessage("Không có hồ sơ để xem trước.");
            return;
        }

        WebView web = new WebView(this);
        web.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(520)));
        web.getSettings().setJavaScriptEnabled(false);
        web.getSettings().setSupportZoom(true);
        web.getSettings().setBuiltInZoomControls(true);
        web.getSettings().setDisplayZoomControls(false);
        web.setBackgroundColor(Color.WHITE);

        StringBuilder h = new StringBuilder();
        h.append("<html><head><meta charset='utf-8'><style>")
                .append("body{font-family:sans-serif;background:#f7f8fa;padding:10px;color:#222}")
                .append("h2{font-size:18px;text-align:center;margin:4px 0 8px}")
                .append(".info{text-align:center;color:#666;margin-bottom:10px}")
                .append(".note{text-align:center;color:#777;font-size:11px;margin-bottom:8px}")
                .append(".wrap{overflow-x:auto;overflow-y:auto;width:100%;height:100%}")
                .append("table{border-collapse:collapse;min-width:1450px;background:#fff}")
                .append("th,td{border:1px solid #8f98a3;padding:5px;font-size:11px;text-align:center;white-space:nowrap}")
                .append("th{background:#e9edf2;font-weight:bold}")
                .append("th.fixed{background:#dfe6ee}")
                .append("th.q{background:#cfdbea;font-size:12px}")
                .append("th.m{background:#eef2f6;font-size:10px}")
                .append("td.name{text-align:left;white-space:normal;min-width:180px}")
                .append("td.rate{font-weight:bold;min-width:42px}")
                .append("td.hasrate{background:#f5f8fc}")
                .append("</style></head><body>")
                .append("<h2>XEM TRƯỚC DANH SÁCH EXCEL</h2>")
                .append("<div class='info'>").append(rows.size()).append(" phạm nhân — ")
                .append(selectedOnly ? "theo người đã chọn" : "toàn bộ danh sách").append("</div>")
                .append("<div class='note'>Có thể kéo ngang và dùng 2 ngón tay để thu phóng. Ký hiệu: <b>T</b> = Tốt &nbsp; <b>Kh</b> = Khá &nbsp; <b>TB</b> = Trung bình &nbsp; <b>K</b> = Kém &nbsp; <b>CĐ</b> = Chưa đủ.</div>")
                .append("<div class='wrap'><table>")
                .append("<tr>")
                .append("<th class='fixed' rowspan='2'>STT</th>")
                .append("<th class='fixed' rowspan='2'>Họ và tên / Năm sinh - Quê quán</th>")
                .append("<th class='fixed' rowspan='2'>Trú quán</th>")
                .append("<th class='fixed' rowspan='2'>Tội danh</th>")
                .append("<th class='fixed' rowspan='2'>Ngày bắt</th>")
                .append("<th class='fixed' rowspan='2'>Mức án</th>")
                .append("<th class='fixed' rowspan='2'>Ngày nhập</th>")
                .append("<th class='fixed' rowspan='2'>Ngày kết thúc</th>")
                .append("<th class='fixed' rowspan='2'>Còn lại</th>");

        for (int y : new int[]{2025, 2026, 2027}) {
            for (int q = 1; q <= 4; q++) {
                h.append("<th class='q' colspan='3'>").append(y).append(" Q").append(q).append("</th>");
            }
        }
        h.append("<th class='fixed' rowspan='2'>PLQC</th></tr><tr>");

        for (int y : new int[]{2025, 2026, 2027}) {
            int[][] qMonths = {
                    {12, 1, 2},
                    {3, 4, 5},
                    {6, 7, 8},
                    {9, 10, 11}
            };
            for (int q = 0; q < 4; q++) {
                for (int m : qMonths[q]) {
                    int actualYear = (q == 0 && m == 12) ? y - 1 : y;
                    String label = String.format(Locale.US, "%02d/%02d", m, actualYear % 100);
                    h.append("<th class='m'>").append(label).append("</th>");
                }
            }
        }
        h.append("</tr>");

        int stt = 1;
        for (JSONObject r : rows) {
            JSONObject d = r.optJSONObject("data");
            if (d == null) d = new JSONObject();
            Date end = calculateEndDate(d);
            Date today = new Date();
            String remain = end == null ? "" : (end.before(today) ? "Đã mãn hạn" : dateDiffText(today, end));
            String birth = d.optString("ngay_sinh", "");
            String que = d.optString("que_quan", "");
            if (!que.isEmpty()) birth += (birth.isEmpty() ? "" : " — ") + que;

            h.append("<tr>")
                    .append("<td>").append(stt++).append("</td>")
                    .append("<td class='name'>").append(htmlEscape(d.optString("ho_ten", r.optString("name", "")))).append("<br>")
                    .append(htmlEscape(birth)).append("</td>")
                    .append("<td>").append(htmlEscape(d.optString("noi_thuong_tru", ""))).append("</td>")
                    .append("<td>").append(htmlEscape(d.optString("toi_danh", ""))).append("</td>")
                    .append("<td>").append(htmlEscape(d.optString("ngay_bat", ""))).append("</td>")
                    .append("<td>").append(htmlEscape(d.optString("an_phat", ""))).append("</td>")
                    .append("<td>").append(htmlEscape(d.optString("ngay_den_trai", ""))).append("</td>")
                    .append("<td>").append(htmlEscape(formatDate(end))).append("</td>")
                    .append("<td>").append(htmlEscape(remain)).append("</td>");

            for (int y : new int[]{2025, 2026, 2027}) {
                int[][] qMonths = {
                        {12, 1, 2},
                        {3, 4, 5},
                        {6, 7, 8},
                        {9, 10, 11}
                };
                for (int q = 0; q < 4; q++) {
                    for (int m : qMonths[q]) {
                        int actualYear = (q == 0 && m == 12) ? y - 1 : y;
                        String value = monthRatingSymbol(d, actualYear, m);
                        h.append("<td class='rate");
                        if (!value.isEmpty()) h.append(" hasrate");
                        h.append("'>").append(htmlEscape(value)).append("</td>");
                    }
                }
            }
            h.append("<td>").append(htmlEscape(d.optString("plqc", ""))).append("</td></tr>");
        }
        h.append("</table></div></body></html>");

        new AlertDialog.Builder(this)
                .setTitle("XEM TRƯỚC EXCEL")
                .setView(web)
                .setNegativeButton("QUAY LẠI", null)
                .setPositiveButton("XUẤT EXCEL", (dialog, which) -> {
                    if (selectedOnly) {
                        selectedRecordIds.clear();
                        selectedRecordIds.addAll(ids);
                        chooseExcelSelectedFile();
                    } else {
                        chooseExcelFile();
                    }
                })
                .show();
        web.loadDataWithBaseURL(null, h.toString(), "text/html", "UTF-8", null);
    }

    private void showWordPreview() {
        final List<String> ids = new ArrayList<>(selectedRecordIds);
        List<JSONObject> rows = previewRecords(ids);
        if (rows.isEmpty()) {
            showMessage("Không có hồ sơ để xem trước Word.");
            return;
        }
        WebView web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(false);
        StringBuilder h = new StringBuilder();
        h.append("<html><head><meta charset='utf-8'><style>")
                .append("body{font-family:sans-serif;padding:14px;color:#222}h2{text-align:center;font-size:18px}")
                .append(".card{border:1px solid #ccd2d9;border-radius:8px;padding:10px;margin:8px 0}")
                .append(".name{font-size:16px;font-weight:bold}.row{padding:3px 0}.label{font-weight:bold}")
                .append("</style></head><body><h2>XEM TRƯỚC WORD PT78</h2>")
                .append("<p style='text-align:center;color:#666'>").append(rows.size()).append(" hồ sơ đã chọn</p>");
        int n = 1;
        for (JSONObject r : rows) {
            JSONObject d = r.optJSONObject("data");
            if (d == null) d = new JSONObject();
            h.append("<div class='card'><div class='name'>").append(n++).append(". ")
                    .append(htmlEscape(d.optString("ho_ten", r.optString("name", "(Chưa nhập họ tên)")))).append("</div>")
                    .append("<div class='row'><span class='label'>SHSPN:</span> ").append(htmlEscape(d.optString("shspn", ""))).append("</div>")
                    .append("<div class='row'><span class='label'>Ngày sinh:</span> ").append(htmlEscape(d.optString("ngay_sinh", ""))).append("</div>")
                    .append("<div class='row'><span class='label'>Quê quán:</span> ").append(htmlEscape(d.optString("que_quan", ""))).append("</div>")
                    .append("<div class='row'><span class='label'>Nơi thường trú:</span> ").append(htmlEscape(d.optString("noi_thuong_tru", ""))).append("</div>")
                    .append("<div class='row'><span class='label'>Tội danh:</span> ").append(htmlEscape(d.optString("toi_danh", ""))).append("</div>")
                    .append("<div class='row'><span class='label'>Ngày bắt:</span> ").append(htmlEscape(d.optString("ngay_bat", ""))).append("</div>")
                    .append("<div class='row'><span class='label'>Án phạt:</span> ").append(htmlEscape(d.optString("an_phat", ""))).append("</div>")
                    .append("</div>");
        }
        h.append("</body></html>");
        new AlertDialog.Builder(this)
                .setTitle("XEM TRƯỚC WORD PT78")
                .setView(web)
                .setNegativeButton("QUAY LẠI", null)
                .setPositiveButton("XUẤT WORD", (dialog, which) -> {
                    selectedRecordIds.clear();
                    selectedRecordIds.addAll(ids);
                    chooseDocxSelectedFile();
                })
                .show();
        web.loadDataWithBaseURL(null, h.toString(), "text/html", "UTF-8", null);
    }

    /** Xem trước bản in rồi mới gọi PrintManager. */
    private void showPrintPreview() {
        final List<String> ids = new ArrayList<>(selectedRecordIds);
        List<JSONObject> rows = previewRecords(ids);
        if (rows.isEmpty()) {
            showMessage("Không có hồ sơ để xem trước bản in.");
            return;
        }
        WebView web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(false);
        StringBuilder h = new StringBuilder();
        h.append("<html><head><meta charset='utf-8'><style>")
                .append("body{font-family:sans-serif;padding:10px}h2{text-align:center;font-size:18px}")
                .append("table{width:100%;border-collapse:collapse;table-layout:fixed}th,td{border:1px solid #555;padding:4px;font-size:10px;word-wrap:break-word}")
                .append("th{background:#eee}td:first-child{text-align:center;width:7%}")
                .append("</style></head><body><h2>DANH SÁCH PHẠM NHÂN</h2><table><tr>")
                .append("<th>STT</th><th>Họ và tên / Năm sinh</th><th>Trú quán</th><th>Tội danh</th><th>Ngày bắt</th><th>Mức án</th></tr>");
        int n = 1;
        for (JSONObject r : rows) {
            JSONObject d = r.optJSONObject("data");
            if (d == null) d = new JSONObject();
            h.append("<tr><td>").append(n++).append("</td><td>")
                    .append(htmlEscape(d.optString("ho_ten", r.optString("name", "")))).append("<br>")
                    .append(htmlEscape(d.optString("ngay_sinh", ""))).append("</td><td>")
                    .append(htmlEscape(d.optString("noi_thuong_tru", ""))).append("</td><td>")
                    .append(htmlEscape(d.optString("toi_danh", ""))).append("</td><td>")
                    .append(htmlEscape(d.optString("ngay_bat", ""))).append("</td><td>")
                    .append(htmlEscape(d.optString("an_phat", ""))).append("</td></tr>");
        }
        h.append("</table></body></html>");
        new AlertDialog.Builder(this)
                .setTitle("XEM TRƯỚC BẢN IN")
                .setView(web)
                .setNegativeButton("QUAY LẠI", null)
                .setPositiveButton("IN", (dialog, which) -> {
                    selectedRecordIds.clear();
                    selectedRecordIds.addAll(ids);
                    printInmateList(ids);
                })
                .show();
        web.loadDataWithBaseURL(null, h.toString(), "text/html", "UTF-8", null);
    }

    private void chooseExcelSelectedFile() {
        pendingExcelRecordId = "";
        pendingExcelIds.clear();
        pendingExcelIds.addAll(selectedRecordIds);
        if (pendingExcelIds.isEmpty()) {
            showMessage("Chưa chọn hồ sơ để xuất Excel.");
            return;
        }
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        intent.putExtra(Intent.EXTRA_TITLE, "Danh-sach-pham-nhan-da-chon.xlsx");
        launchExternalActivity(intent, REQ_EXCEL);
    }

    private void renderCompactRecordList(LinearLayout list, String query) {
        list.removeAllViews();
        JSONArray records = getRecords();
        String q = query == null ? "" : query.trim().toLowerCase(Locale.getDefault());

        java.util.Calendar nowCal = java.util.Calendar.getInstance();
        int curY = nowCal.get(java.util.Calendar.YEAR);
        int curM = nowCal.get(java.util.Calendar.MONTH) + 1;
        Date todayNow = new Date();
        Date in60Days = addDays(todayNow, 60);

        List<JSONObject> filtered = new ArrayList<>();
        for (int i = 0; i < records.length(); i++) {
            JSONObject record = records.optJSONObject(i);
            if (record == null) continue;
            JSONObject data = record.optJSONObject("data");
            if (data == null) data = new JSONObject();

            if ("RATED".equals(activeListFilter)) {
                if (!hasAnyManualRating(data)) continue;
            } else if ("EXPIRING".equals(activeListFilter)) {
                Date end = calculateEndDate(data);
                if (end == null || end.before(todayNow) || end.after(in60Days)) continue;
            } else if ("UNRATED_MONTH".equals(activeListFilter)) {
                if (!(eligibleDaysInMonth(data, curY, curM) >= 21 && monthRatingSymbol(data, curY, curM).isEmpty())) continue;
            } else if ("REWARDED".equals(activeListFilter)) {
                if (!hasRewardRecord(data)) continue;
            } else if ("DISCIPLINED".equals(activeListFilter)) {
                if (!hasDisciplineRecord(data)) continue;
            }

            String name = data.optString("ho_ten", record.optString("name", ""));
            String shspn = data.optString("shspn", "");
            String crime = data.optString("toi_danh", "");
            String searchText = (name + " " + shspn + " " + crime).toLowerCase(Locale.getDefault());
            if (!q.isEmpty() && !searchText.contains(q)) continue;
            filtered.add(record);
        }

        TextView count = new TextView(this);
        String filterTag = "";
        if ("RATED".equals(activeListFilter)) filterTag = " • Đã xếp loại";
        else if ("EXPIRING".equals(activeListFilter)) filterTag = " • Sắp mãn hạn trong 60 ngày";
        else if ("UNRATED_MONTH".equals(activeListFilter)) filterTag = " • Chưa xếp loại tháng " + String.format(Locale.US, "%02d/%d", curM, curY);
        count.setText("Kết quả: " + filtered.size() + " phạm nhân" + filterTag + (q.isEmpty() ? "" : " (từ khóa: \"" + q + "\")"));
        count.setTextSize(16);
        count.setTypeface(Typeface.DEFAULT_BOLD);
        count.setTextColor(Color.rgb(45, 45, 45));
        count.setPadding(dp(6), dp(8), dp(6), dp(4));
        list.addView(count);

        LinearLayout selectBar = new LinearLayout(this);
        selectBar.setOrientation(LinearLayout.HORIZONTAL);
        selectBar.setGravity(Gravity.CENTER_VERTICAL);
        selectBar.setPadding(dp(4), dp(2), dp(4), dp(8));

        Button selectAllVisible = compactActionButton("☑ CHỌN HIỆN THỊ");
        Button clearSelection = compactActionButton("☐ BỎ CHỌN");
        TextView selectedText = cardValue("Đã chọn: " + selectedRecordIds.size());
        selectedText.setTypeface(Typeface.DEFAULT_BOLD);

        selectBar.addView(selectAllVisible, new LinearLayout.LayoutParams(0, dp(42), 1));
        selectBar.addView(clearSelection, new LinearLayout.LayoutParams(0, dp(42), 1));
        selectBar.addView(selectedText, new LinearLayout.LayoutParams(0, dp(42), 0.9f));
        list.addView(selectBar);

        selectAllVisible.setOnClickListener(v -> {
            for (JSONObject r : filtered) {
                if (r != null) {
                    String rid = r.optString("id");
                    if (!rid.isEmpty() && !selectedRecordIds.contains(rid)) selectedRecordIds.add(rid);
                }
            }
            renderCompactRecordList(list, query);
        });
        clearSelection.setOnClickListener(v -> {
            selectedRecordIds.clear();
            renderCompactRecordList(list, query);
        });

        if (filtered.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(q.isEmpty() ? "Chưa có hồ sơ phạm nhân." : "Không tìm thấy phạm nhân phù hợp.");
            empty.setTextSize(16);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(30), 0, dp(30));
            list.addView(empty);
            return;
        }

        int stt = 1;
        for (JSONObject record : filtered) {
            JSONObject data = record.optJSONObject("data");
            if (data == null) data = new JSONObject();
            final String id = record.optString("id");

            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(14), dp(12), dp(14), dp(12));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.WHITE);
            bg.setCornerRadius(dp(12));
            bg.setStroke(dp(1), Color.rgb(220, 222, 225));
            card.setBackground(bg);
            card.setElevation(dp(1));

            CheckBox check = new CheckBox(this);
            check.setText("");
            check.setChecked(selectedRecordIds.contains(id));
            check.setOnClickListener(v -> {
                if (check.isChecked()) {
                    if (!selectedRecordIds.contains(id)) selectedRecordIds.add(id);
                } else {
                    selectedRecordIds.remove(id);
                }
            });

            LinearLayout nameRow = new LinearLayout(this);
            nameRow.setOrientation(LinearLayout.HORIZONTAL);
            nameRow.setGravity(Gravity.CENTER_VERTICAL);
            nameRow.addView(check, new LinearLayout.LayoutParams(dp(42), dp(48)));

            TextView name = new TextView(this);
            String hoTen = data.optString("ho_ten", record.optString("name", "Chưa nhập họ tên"));
            name.setText(stt + ".  " + hoTen);
            name.setTextSize(19);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            name.setTextColor(Color.rgb(30, 30, 30));
            name.setPadding(0, 0, 0, dp(6));
            nameRow.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            card.addView(nameRow);

            String birth = data.optString("ngay_sinh", "");
            String que = data.optString("que_quan", "");
            addCardLine(card, "Năm sinh / Quê quán", birth + (que.isEmpty() ? "" : " — " + que));
            addCardLine(card, "Trú quán", data.optString("noi_thuong_tru", ""));
            addCardLine(card, "Can tội", data.optString("toi_danh", ""));

            Date sentenceStart = sentenceStartDate(data);
            Date today = new Date();
            Date end = calculateEndDate(data);
            String remaining = end == null ? "" : (end.before(today) ? "Đã mãn hạn" : dateDiffText(today, end));
            String served = sentenceStart == null ? "" : dateDiffText(sentenceStart, today);

            LinearLayout dates = new LinearLayout(this);
            dates.setOrientation(LinearLayout.HORIZONTAL);
            dates.setWeightSum(2);
            TextView left = cardValue("Ngày bắt: " + data.optString("ngay_bat", ""));
            TextView right = cardValue("Mức án: " + data.optString("an_phat", ""));
            dates.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            dates.addView(right, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            card.addView(dates);

            addCardLine(card, "Đã thụ án", served);
            addCardLine(card, "Ngày kết thúc", formatDate(end));
            addCardLine(card, "Thời gian còn lại", remaining);

            String rating = data.optString("xep_loai_chap_hanh", "");
            String plqc = data.optString("plqc", "");
            if (!rating.isEmpty() || !plqc.isEmpty()) {
                addCardLine(card, "Xếp loại / PLQC", rating + (rating.isEmpty() || plqc.isEmpty() ? "" : "  |  ") + plqc);
            }

            TextView hint = new TextView(this);
            hint.setText("Chạm vào hồ sơ để xem chức năng");
            hint.setTextSize(12);
            hint.setTextColor(Color.GRAY);
            hint.setPadding(0, dp(8), 0, 0);
            card.addView(hint);

            card.setOnClickListener(v -> showRecordActions(id));
            list.addView(card, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            addSpace(list, 8);
            stt++;
        }
    }

    private void addCardLine(LinearLayout card, String label, String value) {
        if (value == null || value.trim().isEmpty()) return;
        card.addView(cardValue(label + ": " + value));
    }

    private TextView cardValue(String text) {
        TextView tv = new TextView(this);
        tv.setText(text == null ? "" : text);
        tv.setTextSize(15);
        tv.setTextColor(Color.rgb(65, 65, 65));
        tv.setPadding(0, dp(2), 0, dp(2));
        return tv;
    }

    private void showRecordActions(String recordId) {
        JSONObject record = findRecordById(recordId);
        if (record == null) { showMessage("Không tìm thấy hồ sơ."); return; }
        JSONObject data = record.optJSONObject("data");
        String name = data == null ? record.optString("name", "") : data.optString("ho_ten", record.optString("name", ""));
        final String[] actions = {"👁  XEM HỒ SƠ", "✏  SỬA HỒ SƠ", "📋  NHÂN BẢN HỒ SƠ (CÙNG VỤ ÁN)", "🖨  IN HỒ SƠ", "🗑  XÓA HỒ SƠ"};
        new AlertDialog.Builder(this)
                .setTitle(name.isEmpty() ? "Hồ sơ" : name)
                .setItems(actions, (dialog, which) -> {
                    if (which == 0) showProfileViewer(recordId);
                    else if (which == 1) showForm(recordId);
                    else if (which == 2) duplicateRecord(recordId);
                    else if (which == 3) printProfile(recordId);
                    else confirmDelete(recordId);
                })
                .setNegativeButton("Đóng", null)
                .show();
    }

    // =========================================================
    // XEM HỒ SƠ PT78 - TỪNG TRANG, BÁM SÁT MẪU GỐC 10 TRANG
    // =========================================================

    private static final String VIEWER_TEMPLATE_ASSET = "PT78_Mau_Goc.pdf";

    private void showProfileViewer(String recordId) {
        JSONObject record = findRecordById(recordId);
        if (record == null) { showMessage("Không tìm thấy hồ sơ."); return; }
        JSONObject d = record.optJSONObject("data");
        if (d == null) d = new JSONObject();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        Button back = button("←");
        TextView title = titleText("HỒ SƠ PHẠM NHÂN");
        title.setTextSize(18);
        top.addView(back, new LinearLayout.LayoutParams(dp(58), dp(56)));
        top.addView(title, new LinearLayout.LayoutParams(0, dp(56), 1));
        root.addView(top);

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(10), dp(8), dp(10), dp(20));

        addProfileSection(body, d, "I. THÔNG TIN CƠ BẢN", new String[][]{
                {"shspn","SHSPN"},{"ho_ten","Họ và tên"},{"ngay_sinh","Ngày sinh"},{"ho_ten_khac","Họ tên khác"},
                {"que_quan","Quê quán"},{"noi_thuong_tru","Nơi thường trú"},{"cccd","CCCD/CC/Hộ chiếu"},{"cccd_ngay_cap","Ngày cấp"},{"cccd_noi_cap","Nơi cấp"},
                {"dan_toc","Dân tộc"},{"quoc_tich","Quốc tịch"},{"ton_giao","Tôn giáo"},{"trinh_do_hoc_van","Trình độ học vấn"},
                {"toi_danh","Tội danh"},{"ngay_bat","Ngày bắt"},{"an_phat","Án phạt"},{"ngay_den_trai","Ngày đến trại"}
        });
        addProfileSection(body, d, "II. BẢN ÁN VÀ CHẤP HÀNH ÁN", new String[][]{
                {"ban_an_so","Bản án/Quyết định số"},{"ban_an_ngay","Ngày bản án"},{"ban_an_tand","TAND"},{"tha_phat_tu_so","Quyết định thi hành án"},
                {"tam_giu_tam_giam","Thời gian tạm giữ/tạm giam"},{"tien_an","Tiền án"},{"tien_su","Tiền sự"},{"tien_su_ma_tuy","Tiền sử ma túy"},
                {"tien_su_benh_tat","Tiền sử bệnh tật"},{"hanh_vi_trong_tam_giam","Hành vi phạm tội trong thời gian tạm giữ/tạm giam"}
        });

        addProfileSection(body, d, "III. QUAN HỆ GIA ĐÌNH", new String[][]{
                {"bo_ho_ten","Bố"},{"me_ho_ten","Mẹ"},{"vo_chong_ho_ten","Vợ/chồng"},{"cac_con","Các con"},{"anh_chi_em","Anh, chị, em"},{"bo_me_con_nuoi","Bố, mẹ, con nuôi"}
        });
        addProfileSection(body, d, "IV. QUAN HỆ XÃ HỘI", new String[][]{{"quan_he_xa_hoi","Quan hệ xã hội"}});

        addProfileSection(body, d, "V. QUÁ TRÌNH CHẤP HÀNH ÁN", new String[][]{
                {"giam_thoi_han","Giảm thời hạn chấp hành án phạt tù"},{"tam_dinh_chi","Tạm đình chỉ"},{"tha_tu_truoc_thoi_han","Tha tù trước thời hạn có điều kiện"},
                {"khen_thuong","Khen thưởng"},{"ky_luat","Kỷ luật"},{"giam_rieng","Giam riêng"},{"pham_toi_moi","Phạm tội mới"},
                {"phan_loai_quan_che","Phân loại quản chế"},{"trich_xuat","Trích xuất"},{"chuyen_doi_phan_trai","Chuyển đội/Phân trại/trại khác"},
                {"nhan_xet_can_bo","Nhận xét đánh giá của cán bộ"},{"thong_tin_khac","Thông tin khác"},{"xep_loai_chap_hanh","Ghi chú xếp loại"}
        });
        addMonthlyRatingsToProfile(body, d, "2025");
        addMonthlyRatingsToProfile(body, d, "2026");
        addMonthlyRatingsToProfile(body, d, "2027");
        addProfileSection(body, d, "VI. CÁN BỘ QUẢN GIÁO", new String[][]{
                {"cb1_ho_ten","Cán bộ 1"},{"cb2_ho_ten","Cán bộ 2"},{"cb3_ho_ten","Cán bộ 3"},{"cb4_ho_ten","Cán bộ 4"},
                {"cb5_ho_ten","Cán bộ 5"},{"cb6_ho_ten","Cán bộ 6"},{"cb7_ho_ten","Cán bộ 7"},{"cb8_ho_ten","Cán bộ 8"}
        });
        addProfileSection(body, d, "VII. PLQC", new String[][]{{"plqc","PLQC"}});

        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        // Bảng thao tác gọn: đưa các chức năng xử lý hồ sơ vào chính màn hình hồ sơ,
        // tránh lặp lại các nút lớn ở màn hình chính.
        TextView actionTitle = sectionTitle("THAO TÁC HỒ SƠ");
        actionTitle.setPadding(dp(10), dp(6), dp(10), dp(4));
        root.addView(actionTitle);

        LinearLayout actionsRow = new LinearLayout(this);
        actionsRow.setOrientation(LinearLayout.HORIZONTAL);
        actionsRow.setGravity(Gravity.CENTER);
        actionsRow.setPadding(dp(6), dp(2), dp(6), dp(6));

        Button edit = compactActionButton("✏ SỬA");
        Button print = compactActionButton("🖨 IN");
        Button word = compactActionButton("📄 WORD");
        Button excel = compactActionButton("📊 EXCEL");

        actionsRow.addView(edit, new LinearLayout.LayoutParams(0, dp(48), 1));
        actionsRow.addView(print, new LinearLayout.LayoutParams(0, dp(48), 1));
        actionsRow.addView(word, new LinearLayout.LayoutParams(0, dp(48), 1));
        actionsRow.addView(excel, new LinearLayout.LayoutParams(0, dp(48), 1));
        root.addView(actionsRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(54)));

        back.setOnClickListener(v -> showRecordList());
        edit.setOnClickListener(v -> showForm(recordId));
        print.setOnClickListener(v -> printProfile(recordId));
        word.setOnClickListener(v -> {
            pendingDocxRecordId = recordId;
            chooseDocxFile();
        });
        excel.setOnClickListener(v -> chooseSingleExcelFile(recordId));
        setContentView(root);
    }

    private void addProfileSection(LinearLayout body, JSONObject d, String title, String[][] fieldsMap) {
        LinearLayout nonEmpty = new LinearLayout(this);
        nonEmpty.setOrientation(LinearLayout.VERTICAL);
        for (String[] f : fieldsMap) {
            String v = d.optString(f[0], "");
            if (v == null || v.trim().isEmpty()) continue;
            nonEmpty.addView(profileLine(f[1], v));
        }
        if (nonEmpty.getChildCount() == 0) return;
        body.addView(sectionTitle(title));
        body.addView(nonEmpty);
    }

    private void addMonthlyRatingsToProfile(LinearLayout body, JSONObject d, String year) {
        int baseYear = Integer.parseInt(year);
        boolean yearHasData = false;
        LinearLayout yearBox = new LinearLayout(this);
        yearBox.setOrientation(LinearLayout.VERTICAL);
        yearBox.setPadding(dp(4), dp(2), dp(4), dp(8));

        for (int q = 1; q <= 4; q++) {
            int[] months = q == 1 ? new int[]{12, 1, 2} :
                    q == 2 ? new int[]{3, 4, 5} :
                    q == 3 ? new int[]{6, 7, 8} :
                    new int[]{9, 10, 11};

            LinearLayout qBox = new LinearLayout(this);
            qBox.setOrientation(LinearLayout.VERTICAL);
            qBox.setPadding(dp(6), dp(4), dp(6), dp(4));
            GradientDrawable border = new GradientDrawable();
            border.setColor(Color.WHITE);
            border.setStroke(dp(1), Color.LTGRAY);
            qBox.setBackground(border);

            TextView qTitle = new TextView(this);
            String periodText = q == 1
                    ? "12/" + (baseYear - 1) + " • 01/" + baseYear + " • 02/" + baseYear
                    : q == 2
                    ? "03/" + baseYear + " • 04/" + baseYear + " • 05/" + baseYear
                    : q == 3
                    ? "06/" + baseYear + " • 07/" + baseYear + " • 08/" + baseYear
                    : "09/" + baseYear + " • 10/" + baseYear + " • 11/" + baseYear;
            qTitle.setText("QUÝ " + q + " / " + year + "\n" + periodText);
            qTitle.setTypeface(Typeface.DEFAULT_BOLD);
            qTitle.setTextSize(14);
            qTitle.setTextColor(Color.rgb(40, 40, 40));
            qTitle.setPadding(dp(6), dp(5), dp(6), dp(5));
            qBox.addView(qTitle);

            boolean qHasData = false;
            for (int m : months) {
                int actualYear = (q == 1 && m == 12) ? baseYear - 1 : baseYear;
                String value = monthRatingSymbol(d, actualYear, m);
                if (!value.isEmpty()) qHasData = true;
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);

                TextView month = new TextView(this);
                month.setText("Tháng " + String.format(Locale.US, "%02d/%d", m, actualYear));
                month.setTextSize(13);
                month.setTypeface(Typeface.DEFAULT_BOLD);
                month.setPadding(dp(6), dp(4), dp(4), dp(4));

                TextView valueView = new TextView(this);
                String displayValue = value;
                int eligibleDays = eligibleDaysInMonth(d, actualYear, m);
                if ("CĐ".equals(value) && eligibleDays >= 0) {
                    displayValue = "CĐ (" + eligibleDays + " ngày)";
                }
                valueView.setText(displayValue.isEmpty() ? "" : displayValue);
                valueView.setTextSize(14);
                valueView.setPadding(dp(6), dp(4), dp(6), dp(4));
                valueView.setBackgroundColor(Color.rgb(250, 250, 250));

                row.addView(month, new LinearLayout.LayoutParams(dp(120), ViewGroup.LayoutParams.WRAP_CONTENT));
                row.addView(valueView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                qBox.addView(row);
            }

            // Khi quý đã kết thúc và có dữ liệu tháng, dùng kết quả tính quý.
            // Nếu chưa đủ dữ liệu tháng thì giữ dữ liệu quý cũ (nếu có), không dựng lại tháng.
            String quarterDisplay = quarterRatingSymbol(d, year, q);
            if (quarterDisplay.equals("CĐ")) {
                int eligible = 0;
                for (int m : months) {
                    int actualYear = (q == 1 && m == 12) ? baseYear - 1 : baseYear;
                    String v = monthRatingSymbol(d, actualYear, m);
                    if (!v.isEmpty() && !v.equals("CĐ")) eligible++;
                }
                quarterDisplay = "CĐ — Chưa đủ dữ liệu xếp loại quý (" + eligible + "/3 tháng đủ dữ liệu)";
            } else if (quarterDisplay.isEmpty() && qHasData) {
                StringBuilder monthSummary = new StringBuilder();
                for (int m : months) {
                    int actualYear = (q == 1 && m == 12) ? baseYear - 1 : baseYear;
                    String value = monthRatingSymbol(d, actualYear, m);
                    if (!value.isEmpty()) {
                        if (monthSummary.length() > 0) monthSummary.append(" | ");
                        monthSummary.append(String.format(Locale.US, "%02d/%d: ", m, actualYear)).append(value);
                    }
                }
                quarterDisplay = monthSummary.toString();
            }
            if (!quarterDisplay.isEmpty()) qHasData = true;

            LinearLayout qResult = new LinearLayout(this);
            qResult.setOrientation(LinearLayout.HORIZONTAL);
            qResult.setGravity(Gravity.CENTER_VERTICAL);
            TextView qLabel = new TextView(this);
            qLabel.setText("Xếp loại quý");
            qLabel.setTypeface(Typeface.DEFAULT_BOLD);
            qLabel.setTextSize(13);
            qLabel.setPadding(dp(6), dp(6), dp(4), dp(6));
            TextView qValue = new TextView(this);
            qValue.setText(quarterDisplay);
            qValue.setTextSize(14);
            qValue.setTypeface(Typeface.DEFAULT_BOLD);
            qValue.setPadding(dp(6), dp(6), dp(6), dp(6));
            qValue.setBackgroundColor(Color.rgb(245, 245, 245));
            qResult.addView(qLabel, new LinearLayout.LayoutParams(dp(120), ViewGroup.LayoutParams.WRAP_CONTENT));
            qResult.addView(qValue, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            qBox.addView(qResult);

            if (qHasData) yearHasData = true;
            yearBox.addView(qBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        if (yearHasData) {
            body.addView(sectionTitle("XẾP LOẠI THÁNG / QUÝ — NĂM " + year));
            body.addView(yearBox);
        }
    }

    private String legacyQuarterRating(JSONObject d, String year, int quarter) {
        if (d == null) return "";
        String ratingsJson = d.optString("ratings_json", "").trim();
        if (ratingsJson.isEmpty()) return "";
        try {
            JSONObject all = new JSONObject(ratingsJson);
            JSONObject yearObj = all.optJSONObject(year);
            if (yearObj == null) return "";
            return yearObj.optString("q" + quarter, "").trim();
        } catch (Exception ignored) {
            return "";
        }
    }

    // =========================================================
    // CÁC HÀM HỖ TRỢ XẾP LOẠI / GIAO DIỆN DANH SÁCH
    // =========================================================

    /**
     * Lấy xếp loại của đúng một tháng.
     * Dữ liệu tháng mới dùng key rating_YYYY_MM.
     * Không tự lấy xếp loại quý cũ để điền vào cả 3 tháng, tránh làm sai dữ liệu.
     */
    /**
     * Ký hiệu chuẩn dùng trong bảng xếp loại.
     * T = Tốt; Kh = Khá; TB = Trung bình; K = Kém; CĐ = Chưa đủ.
     * Luôn chuẩn hóa cả trường hợp người dùng nhập đầy đủ hoặc đã nhập ký hiệu.
     */
    private String ratingSymbol(String value) {
        if (value == null) return "";
        String v = value.trim();
        if (v.isEmpty()) return "";

        String lower = v.toLowerCase(Locale.ROOT)
                .replace('đ', 'd')
                .replace('é', 'e')
                .replace('è', 'e')
                .replace('ẻ', 'e')
                .replace('ẽ', 'e')
                .replace('ẹ', 'e');

        // Đã nhập ký hiệu ngắn.
        if (lower.equals("t")) return "T";
        if (lower.equals("kh")) return "Kh";
        if (lower.equals("tb")) return "TB";
        if (lower.equals("k")) return "K";
        if (lower.equals("cd")) return "CĐ";

        // Đã nhập tên đầy đủ.
        if (lower.equals("tot") || lower.startsWith("tot ")) return "T";
        if (lower.equals("kha") || lower.startsWith("kha ")) return "Kh";
        if (lower.equals("trung binh") || lower.startsWith("trung binh ")) return "TB";
        if (lower.equals("kem") || lower.startsWith("kem ")) return "K";
        if (lower.equals("chua du") || lower.startsWith("chua du ")
                || lower.contains("chua du dieu kien")) return "CĐ";

        // Một số cách ghi thường gặp có thêm mô tả.
        if (lower.contains("trung binh")) return "TB";
        if (lower.contains("chua du")) return "CĐ";
        if (lower.contains("tot")) return "T";
        if (lower.contains("kha")) return "Kh";
        if (lower.contains("kem")) return "K";

        // Giá trị khác 4 mức chính thức/CĐ được xem là không hợp lệ,
        // không hiển thị và không được đưa vào phép tính xếp loại quý.
        return "";
    }

    private String monthRatingSymbol(JSONObject d, int year, int month) {
        if (d == null) return "";
        String stored = ratingSymbol(monthlyRating(d, String.valueOf(year), month));
        if (!stored.isEmpty()) return stored;
        return monthEligibilitySymbol(d, year, month);
    }

    /**
     * Trạng thái tự động duy nhất của tháng là CĐ (Chưa đủ), không phải xếp loại.
     * - Tháng đầu: từ ngày nhập trại đến ngày cuối tháng.
     * - Các tháng sau: từ ngày 01 đến ngày cuối tháng.
     * - Chỉ xác định CĐ khi kỳ tháng đã kết thúc và số ngày < 21.
     * - Nếu đủ 21 ngày nhưng cán bộ chưa nhập T/Kh/TB/K thì để trống, không tự chấm.
     */
    private String monthEligibilitySymbol(JSONObject d, int year, int month) {
        int days = eligibleDaysInMonth(d, year, month);
        if (days < 0) return "";
        if (!isCompletedRatingMonth(year, month)) return "";
        return days < 21 ? "CĐ" : "";
    }

    /** Số ngày thực tế thuộc kỳ xếp loại tháng, tính bao gồm cả ngày đầu và ngày cuối. */
    private int eligibleDaysInMonth(JSONObject d, int year, int month) {
        if (d == null || month < 1 || month > 12) return -1;
        Date admission = parseFlexibleDate(d.optString("ngay_den_trai", ""));
        if (admission == null) admission = parseFlexibleDate(d.optString("admission_date", ""));
        if (admission == null) return -1;

        java.util.Calendar first = java.util.Calendar.getInstance();
        first.clear();
        first.set(year, month - 1, 1, 0, 0, 0);
        java.util.Calendar last = (java.util.Calendar) first.clone();
        last.set(java.util.Calendar.DAY_OF_MONTH, last.getActualMaximum(java.util.Calendar.DAY_OF_MONTH));

        java.util.Calendar adm = java.util.Calendar.getInstance();
        adm.clear();
        adm.setTime(admission);
        adm.set(java.util.Calendar.HOUR_OF_DAY, 0);
        adm.set(java.util.Calendar.MINUTE, 0);
        adm.set(java.util.Calendar.SECOND, 0);
        adm.set(java.util.Calendar.MILLISECOND, 0);

        // Hoàn toàn trước ngày nhập trại: không thuộc kỳ xếp loại.
        if (adm.after(last)) return -1;

        java.util.Calendar start = (java.util.Calendar) first.clone();
        // Tháng đầu tiên tính từ ngày nhập trại; các tháng tiếp theo tính từ ngày 01.
        if (adm.get(java.util.Calendar.YEAR) == year
                && adm.get(java.util.Calendar.MONTH) == month - 1) {
            start.set(java.util.Calendar.DAY_OF_MONTH, adm.get(java.util.Calendar.DAY_OF_MONTH));
        }

        long diff = last.getTimeInMillis() - start.getTimeInMillis();
        return diff < 0 ? -1 : (int)(diff / (24L * 60L * 60L * 1000L)) + 1;
    }

    private boolean isCompletedRatingMonth(int year, int month) {
        java.util.Calendar end = java.util.Calendar.getInstance();
        end.clear();
        end.set(year, month - 1, 1, 23, 59, 59);
        end.set(java.util.Calendar.DAY_OF_MONTH, end.getActualMaximum(java.util.Calendar.DAY_OF_MONTH));
        return new Date().after(end.getTime());
    }

    private String quarterRatingSymbol(JSONObject d, String year, int quarter) {
        // Ưu tiên kết quả quý cán bộ nhập trực tiếp; nếu chưa nhập thì tự tổng hợp từ các tháng theo Điều 21, 23-26 NĐ 170/2026/NĐ-CP
        if (d == null || year == null || year.trim().isEmpty() || quarter < 1 || quarter > 4) return "";
        String direct = ratingSymbol(d.optString("rating_q_" + year + "_Q" + quarter, ""));
        if (!direct.isEmpty()) return direct;
        String legacy = ratingSymbol(legacyQuarterRating(d, year, quarter));
        if (!legacy.isEmpty()) return legacy;
        return computeQuarterFromMonths(d, Integer.parseInt(year.trim()), quarter);
    }

    private String effectiveQuarterRatingSymbol(JSONObject d, String year, int quarter) {
        return quarterRatingSymbol(d, year, quarter);
    }

    /**
     * Tự động tính xếp loại Quý từ các tháng thành phần theo Điều 21 Khoản 1 Điểm c
     * và các Điều 23, 24, 25, 26 Nghị định số 170/2026/NĐ-CP.
     */
    private String computeQuarterFromMonths(JSONObject d, int baseYear, int quarter) {
        if (d == null || quarter < 1 || quarter > 4) return "";
        int[] months = quarter == 1 ? new int[]{12, 1, 2}
                : quarter == 2 ? new int[]{3, 4, 5}
                : quarter == 3 ? new int[]{6, 7, 8}
                : new int[]{9, 10, 11};
        List<String> valid = new ArrayList<>();
        for (int m : months) {
            int actualYear = (quarter == 1 && m == 12) ? baseYear - 1 : baseYear;
            String sym = monthRatingSymbol(d, actualYear, m);
            if ("T".equals(sym) || "Kh".equals(sym) || "TB".equals(sym) || "K".equals(sym)) {
                valid.add(sym);
            }
        }
        if (valid.size() < 2) return "";
        int cT = 0, cKh = 0, cTB = 0, cK = 0;
        for (String s : valid) {
            if ("T".equals(s)) cT++;
            else if ("Kh".equals(s)) cKh++;
            else if ("TB".equals(s)) cTB++;
            else if ("K".equals(s)) cK++;
        }
        String last = valid.get(valid.size() - 1);
        if (valid.size() == 3) {
            // Điều 23.2.b: 3 tháng Tốt; hoặc 2 Tốt + 1 Khá (tháng cuối Tốt) -> Tốt
            if (cT == 3 || (cT == 2 && cKh == 1 && "T".equals(last))) return "T";
            // Điều 24.2.b: Cả 3 từ Khá trở lên; hoặc 2 từ Khá trở lên (tháng cuối từ Khá) + 1 TB -> Khá
            if ((cT + cKh == 3) || ((cT + cKh == 2) && cTB == 1 && ("T".equals(last) || "Kh".equals(last)))) return "Kh";
            // Điều 25.2.b: Cả 3 TB; hoặc tháng đầu Kém và 2 tháng cuối từ TB trở lên -> TB
            if ((cT + cKh + cTB == 3) || ("K".equals(valid.get(0)) && cK == 1)) return "TB";
            return "K";
        } else {
            // Trường hợp có 02 tháng được xếp loại trong quý (Điểm c Khoản 1 Điều 21 & Điều 23-26 NĐ 170/2026)
            if (cT == 2) return "T";
            if (cT + cKh == 2) return "Kh";
            if (cT + cKh + cTB == 2) return "TB";
            return "K";
        }
    }

    private String monthlyRating(JSONObject d, String year, int month) {
        if (d == null) return "";
        String mm = String.format(Locale.US, "%02d", month);
        String directKey = "rating_" + year + "_" + mm;
        return d.optString(directKey, "").trim();
    }

    /** Lấy xếp loại chính thức theo quý (ưu tiên ký hiệu Quý, kèm chi tiết tháng nếu chưa chốt Quý). */
    private String ratingQuarter(JSONObject d, String year, int quarterIndex) {
        int q = quarterIndex + 1;
        String qSym = quarterRatingSymbol(d, year, q);
        if (!qSym.isEmpty()) return qSym;

        int[] months = q == 1 ? new int[]{12, 1, 2}
                : q == 2 ? new int[]{3, 4, 5}
                : q == 3 ? new int[]{6, 7, 8}
                : new int[]{9, 10, 11};

        StringBuilder out = new StringBuilder();
        for (int m : months) {
            int actualYear = (q == 1 && m == 12) ? Integer.parseInt(year) - 1 : Integer.parseInt(year);
            String value = monthRatingSymbol(d, actualYear, m);
            if (!value.isEmpty()) {
                if (out.length() > 0) out.append(" | ");
                out.append(String.format(Locale.US, "%02d/%d: ", m, actualYear)).append(value);
            }
        }
        return out.toString();
    }

    /** Hiển thị gọn xếp loại của cả năm trên danh sách/in danh sách. */
    private String ratingText(JSONObject d, String year) {
        if (d == null) return "";
        StringBuilder out = new StringBuilder();
        for (int q = 1; q <= 4; q++) {
            String value = ratingQuarter(d, year, q - 1);
            if (!value.isEmpty()) {
                if (out.length() > 0) out.append("\n");
                out.append("Q").append(q).append(": ").append(value);
            }
        }
        return out.toString();
    }

    /** Nút thao tác nhỏ, dùng chung cho màn hình danh sách/hồ sơ. */
    private Button compactActionButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(12);
        b.setAllCaps(false);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setTextColor(Color.rgb(35, 55, 78));
        b.setMinHeight(0);
        b.setMinWidth(0);
        b.setPadding(dp(5), dp(2), dp(5), dp(2));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(dp(9));
        bg.setStroke(dp(1), Color.rgb(210, 219, 229));
        b.setBackground(bg);
        return b;
    }

    /** Một dòng thông tin trong hồ sơ điện tử. */
    private TextView profileLine(String label, String value) {
        TextView tv = new TextView(this);
        tv.setText(label + ": " + (value == null ? "" : value));
        tv.setTextSize(14);
        tv.setTextColor(Color.rgb(55, 65, 76));
        tv.setPadding(dp(12), dp(8), dp(12), dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(dp(8));
        bg.setStroke(dp(1), Color.rgb(232, 235, 239));
        tv.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(4));
        tv.setLayoutParams(lp);
        return tv;
    }

    private void confirmDelete(String recordId) {
        JSONObject record = findRecordById(recordId);
        String name = "";
        if (record != null) {
            JSONObject data = record.optJSONObject("data");
            if (data != null) name = data.optString("ho_ten", "");
        }

        new AlertDialog.Builder(this)
                .setTitle("Xóa hồ sơ?")
                .setMessage("Bạn có chắc muốn xóa hồ sơ " + (name.isEmpty() ? "này" : name) + "?")
                .setNegativeButton("Hủy", null)
                .setPositiveButton("Xóa", (dialog, which) -> deleteRecord(recordId))
                .show();
    }

    private void deleteRecord(String recordId) {
        JSONArray records = getRecords();
        JSONArray newArray = new JSONArray();
        boolean found = false;

        for (int i = 0; i < records.length(); i++) {
            JSONObject record = records.optJSONObject(i);
            if (record == null) continue;
            if (!recordId.equals(record.optString("id"))) {
                newArray.put(record);
            } else {
                found = true;
            }
        }

        if (!found) {
            showMessage("Không tìm thấy hồ sơ cần xóa.");
            return;
        }

        if (newArray.length() != records.length() - 1) {
            showMessage("Không thể xóa: số lượng hồ sơ không hợp lệ.");
            return;
        }

        // SQLite là nguồn dữ liệu chính: xóa theo transaction, sau đó đọc lại để xác nhận.
        replaceAllRecordsInSqlite(newArray);

        JSONArray verified = getRecordsFromSqliteStrict();
        if (verified.length() != newArray.length()) {
            throw new IllegalStateException("Xóa hồ sơ không hoàn tất: số lượng dữ liệu đọc lại không khớp.");
        }
        for (int i = 0; i < verified.length(); i++) {
            JSONObject r = verified.optJSONObject(i);
            if (r != null && recordId.equals(r.optString("id"))) {
                throw new IllegalStateException("Xóa hồ sơ không hoàn tất: ID vẫn còn trong SQLite.");
            }
        }

        // Chỉ cập nhật bản sao phụ sau khi SQLite đã được xác nhận.
        boolean mirrored = prefs.edit().putString(RECORDS, newArray.toString()).commit();
        if (!mirrored) {
            showMessage("Đã xóa hồ sơ khỏi SQLite. Bản sao phụ chưa cập nhật.");
        } else {
            showMessage("Đã xóa hồ sơ.");
        }
        showRecordList();
    }

    // =========================================================
    // SAO LƯU & KHÔI PHỤC (JSON)
    // =========================================================

    private void startBackup() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.setType("application/json");
        intent.putExtra(Intent.EXTRA_TITLE, "PT78-Offline-backup.json");
        launchExternalActivity(intent, REQ_BACKUP);
    }

    private void writeBackup(Uri uri) {
        try {
            ensureDatabaseHealthy();
            JSONArray records = getRecordsFromSqliteStrict();
            validateRecordsForStorage(records);
            verifySqliteIntegrity(records.length());

            OutputStream out = getContentResolver().openOutputStream(uri);
            if (out == null) {
                showMessage("Không mở được tệp sao lưu.");
                return;
            }

            JSONObject backup = new JSONObject();
            backup.put("app", "PT78 Offline");
            backup.put("version", 2);
            backup.put("created", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(new Date()));
            backup.put("record_count", records.length());
            backup.put("records_sha256", sha256Hex(records.toString()));
            backup.put("records", records);

            out.write(backup.toString(2).getBytes(StandardCharsets.UTF_8));
            out.flush();
            out.close();
            showMessage("Đã sao lưu " + records.length() + " hồ sơ.");
        } catch (Exception e) {
            showMessage("Sao lưu lỗi: " + e.getMessage());
        }
    }

    private String sha256Hex(String text) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] digest = md.digest((text == null ? "" : text).getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(digest.length * 2);
        for (byte b : digest) {
            sb.append(String.format(Locale.US, "%02x", b & 0xff));
        }
        return sb.toString();
    }

    private void startRestore() {
        new AlertDialog.Builder(this)
                .setTitle("Khôi phục dữ liệu")
                .setMessage("Dữ liệu hiện tại sẽ được thay bằng dữ liệu trong tệp sao lưu.\n\nBạn có chắc muốn tiếp tục?")
                .setNegativeButton("Hủy", null)
                .setPositiveButton("Tiếp tục", (dialog, which) -> {
                    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    intent.setType("application/json");
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    launchExternalActivity(intent, REQ_RESTORE);
                })
                .show();
    }

    private String readText(Uri uri) throws Exception {
        InputStream in = getContentResolver().openInputStream(uri);
        if (in == null) throw new Exception("Không đọc được tệp.");
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) {
            sb.append(line).append("\n");
        }
        reader.close();
        in.close();
        return sb.toString();
    }

    private void restoreFromUri(Uri uri) {
        try {
            String text = readText(uri);
            JSONObject backup = new JSONObject(text);

            String appName = backup.optString("app", "").trim();
            if (!"PT78 Offline".equals(appName)) {
                throw new Exception("Không đúng tệp sao lưu của PT78 Offline.");
            }

            int backupVersion = backup.optInt("version", 1);
            if (backupVersion < 1 || backupVersion > 2) {
                throw new Exception("Phiên bản tệp sao lưu không được hỗ trợ: " + backupVersion + ".");
            }

            JSONArray records = backup.optJSONArray("records");
            if (records == null) throw new Exception("Tệp sao lưu không hợp lệ: thiếu danh sách hồ sơ.");
            validateRecordsForStorage(records);

            int declaredCount = backup.optInt("record_count", records.length());
            if (declaredCount != records.length()) {
                throw new Exception("Số lượng hồ sơ trong tệp sao lưu không khớp.");
            }

            String declaredHash = backup.optString("records_sha256", "").trim();
            if (backupVersion >= 2 && declaredHash.isEmpty()) {
                throw new Exception("Tệp sao lưu phiên bản 2 thiếu mã kiểm tra SHA-256.");
            }
            if (!declaredHash.isEmpty()) {
                String actualHash = sha256Hex(records.toString());
                if (!MessageDigest.isEqual(
                        declaredHash.getBytes(StandardCharsets.UTF_8),
                        actualHash.getBytes(StandardCharsets.UTF_8))) {
                    throw new Exception("Tệp sao lưu có dấu hiệu hỏng hoặc bị thay đổi.");
                }
            }

            // Ghi vào SQLite trước. Nếu lỗi, transaction rollback và dữ liệu cũ vẫn còn.
            replaceAllRecordsInSqlite(records);

            // Chỉ cập nhật bản sao tạm sau khi SQLite đã thành công.
            boolean committed = prefs.edit().putString(RECORDS, records.toString()).commit();
            if (!committed) {
                // Không coi đây là lỗi khôi phục: SQLite đã là nguồn chính.
                showMessage("Đã khôi phục " + records.length() + " hồ sơ. SQLite đã lưu thành công; bản sao phụ chưa cập nhật.");
            } else {
                showMessage("Đã khôi phục " + records.length() + " hồ sơ.");
            }
        } catch (Exception e) {
            showMessage("Khôi phục lỗi: " + e.getMessage());
        }
    }

    // =========================================================
    // XUẤT WORD (.DOCX) - TAB STOP CHỐNG LỆCH HÀNG & DÍNH TRANG
    // =========================================================

    private void chooseDocxSelectedFile() {
        if (selectedRecordIds.isEmpty()) {
            showMessage("Chưa chọn hồ sơ để xuất Word.");
            return;
        }
        pendingDocxRecordId = "__SELECTED__";
        pendingDocxIds.clear();
        pendingDocxIds.addAll(selectedRecordIds);
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/vnd.openxmlformats-officedocument.wordprocessingml.document");
        intent.putExtra(Intent.EXTRA_TITLE, "PT78-Danh-sach-da-chon.docx");
        launchExternalActivity(intent, REQ_DOCX);
    }

    private void chooseDocxFile() {
        pendingDocxIds.clear();
        JSONObject record = findRecordById(pendingDocxRecordId);
        String name = "PT78";

        if (record != null) {
            JSONObject data = record.optJSONObject("data");
            if (data != null) {
                String n = data.optString("ho_ten", "");
                if (!n.trim().isEmpty()) name = n.trim();
            }
        }

        name = name.replaceAll("[\\\\/:*?\"<>|]", "_");

        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.setType("application/vnd.openxmlformats-officedocument.wordprocessingml.document");
        intent.putExtra(Intent.EXTRA_TITLE, "PT78-" + name + ".docx");
        launchExternalActivity(intent, REQ_DOCX);
    }

    private void writeDocxAll(Uri uri) {
        try {
            JSONArray records = getRecords();
            if (records.length() == 0) throw new Exception("Chưa có hồ sơ.");

            StringBuilder body = new StringBuilder();
            String sectPr = "<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/><w:pgMar w:top=\"1000\" w:right=\"1000\" w:bottom=\"1000\" w:left=\"1200\" w:header=\"708\" w:footer=\"708\" w:gutter=\"0\"/></w:sectPr>";
            int count = 0;

            for (int i = 0; i < records.length(); i++) {
                JSONObject record = records.optJSONObject(i);
                if (record == null) continue;
                String rid = record.optString("id");
                if (!pendingDocxIds.isEmpty() && !pendingDocxIds.contains(rid)) continue;
                JSONObject d = record.optJSONObject("data");
                if (d == null) d = new JSONObject();

                Map<String, String> values = new HashMap<>();
                Iterator<String> keys = d.keys();
                while (keys.hasNext()) {
                    String k = keys.next();
                    values.put(k, d.optString(k, ""));
                }
                for (int j = 1; j <= 8; j++) {
                    if (!values.containsKey("cb" + j + "_tu_ngay")) values.put("cb" + j + "_tu_ngay", d.optString("cb" + j + "_tu_ngay", ""));
                    if (!values.containsKey("cb" + j + "_den_ngay")) values.put("cb" + j + "_den_ngay", d.optString("cb" + j + "_den_ngay", ""));
                    if (!values.containsKey("cb" + j + "_ho_ten")) values.put("cb" + j + "_ho_ten", d.optString("cb" + j + "_ho_ten", ""));
                }

                String one = generateFullDocumentXml(values);
                int bodyStart = one.indexOf("<w:body>");
                int sectStart = one.lastIndexOf("<w:sectPr>");
                if (bodyStart < 0 || sectStart < 0 || sectStart <= bodyStart) continue;
                String inner = one.substring(bodyStart + "<w:body>".length(), sectStart);
                if (count > 0) body.append(pageBreak());
                body.append(inner);
                count++;
            }

            if (count == 0) throw new Exception("Không có hồ sơ hợp lệ để xuất.");

            String documentXml = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
                    "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>" +
                    body + sectPr + "</w:body></w:document>";

            OutputStream out = getContentResolver().openOutputStream(uri);
            if (out == null) throw new Exception("Không mở được tệp để ghi.");
            ZipOutputStream zos = new ZipOutputStream(out);
            zos.putNextEntry(new ZipEntry("[Content_Types].xml"));
            zos.write(("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
                    "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/></Types>").getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.putNextEntry(new ZipEntry("_rels/.rels"));
            zos.write(("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/></Relationships>").getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.putNextEntry(new ZipEntry("word/document.xml"));
            zos.write(documentXml.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.finish();
            zos.close();
            showMessage("Đã xuất Word toàn bộ " + count + " hồ sơ thành công.");
        } catch (Exception e) {
            showMessage("Xuất Word toàn bộ lỗi: " + e.getMessage());
        }
    }

    private void writeDocx(Uri uri, String recordId) {
        try {
            JSONObject record = findRecordById(recordId);
            if (record == null) throw new Exception("Không tìm thấy hồ sơ.");

            JSONObject d = record.optJSONObject("data");
            if (d == null) d = new JSONObject();

            Map<String, String> values = new HashMap<>();
            Iterator<String> keys = d.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                values.put(k, d.optString(k, ""));
            }

            for (int i = 1; i <= 8; i++) {
                if (!values.containsKey("cb" + i + "_tu_ngay")) values.put("cb" + i + "_tu_ngay", d.optString("cb" + i + "_tu_ngay", ""));
                if (!values.containsKey("cb" + i + "_den_ngay")) values.put("cb" + i + "_den_ngay", d.optString("cb" + i + "_den_ngay", ""));
                if (!values.containsKey("cb" + i + "_ho_ten")) values.put("cb" + i + "_ho_ten", d.optString("cb" + i + "_ho_ten", ""));
            }

            OutputStream out = getContentResolver().openOutputStream(uri);
            if (out == null) throw new Exception("Không mở được tệp để ghi.");

            buildDocxDirectly(out, values);

            out.flush();
            out.close();
            showMessage("Đã xuất Word PT78 chuẩn phôi thực tế thành công.");

        } catch (Exception e) {
            showMessage("Xuất Word lỗi: " + e.getMessage());
        }
    }

    private void buildDocxDirectly(OutputStream out, Map<String, String> v) throws Exception {
        // Dữ liệu rating cần JSONObject, còn toàn bộ nội dung DOCX dùng Map.
        // Tạo JSONObject từ Map để các hàm xếp loại tháng/quý dùng chung dữ liệu.
        JSONObject d = new JSONObject(v);

        ZipOutputStream zos = new ZipOutputStream(out);

        // 1. [Content_Types].xml
        zos.putNextEntry(new ZipEntry("[Content_Types].xml"));
        zos.write(("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n" +
                "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">\n" +
                "  <Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>\n" +
                "  <Default Extension=\"xml\" ContentType=\"application/xml\"/>\n" +
                "  <Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>\n" +
                "</Types>").getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();

        // 2. _rels/.rels
        zos.putNextEntry(new ZipEntry("_rels/.rels"));
        zos.write(("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n" +
                "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">\n" +
                "  <Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/>\n" +
                "</Relationships>").getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();

        // 3. word/document.xml
        zos.putNextEntry(new ZipEntry("word/document.xml"));
        String docXml = generateFullDocumentXml(v);
        zos.write(docXml.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();

        zos.finish();
    }

    private String safe(Map<String, String> v, String key) {
        String s = v.get(key);
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\n", " ");
    }

    // Thẻ ngắt trang chuẩn quốc tế - độc lập không dính trang
    private String pageBreak() {
        return "<w:p><w:pPr><w:spacing w:before=\"0\" w:after=\"0\"/></w:pPr><w:r><w:br w:type=\"page\"/></w:r></w:p>";
    }

    private String pRow(String label, String value, int spaceAfter) {
        String val = value == null ? "" : value.trim();
        StringBuilder sb = new StringBuilder();
        sb.append("<w:p><w:pPr><w:spacing w:before=\"0\" w:after=\"").append(spaceAfter).append("\"/><w:line w:line=\"250\" w:lineRule=\"exact\"/></w:pPr>");
        sb.append("<w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"24\"/></w:rPr><w:t xml:space=\"preserve\">").append(label).append(" </w:t></w:r>");
        sb.append("<w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:u w:val=\"dotted\"/><w:sz w:val=\"24\"/></w:rPr><w:t>").append(val).append("</w:t></w:r>");
        sb.append("</w:p>");
        return sb.toString();
    }

    // Dùng Tab Stop để cố định vị trí vế 2 (không bị co đẩy rớt dòng)
    private String pRow2(String l1, String v1, String l2, String v2, int tabPosDxa, int spaceAfter) {
        String val1 = v1 == null ? "" : v1.trim();
        String val2 = v2 == null ? "" : v2.trim();
        StringBuilder sb = new StringBuilder();
        sb.append("<w:p><w:pPr><w:tabs><w:tab w:val=\"left\" w:pos=\"").append(tabPosDxa).append("\"/></w:tabs><w:spacing w:before=\"0\" w:after=\"").append(spaceAfter).append("\"/><w:line w:line=\"250\" w:lineRule=\"exact\"/></w:pPr>");
        sb.append("<w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"24\"/></w:rPr><w:t xml:space=\"preserve\">").append(l1).append(" </w:t></w:r>");
        sb.append("<w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:u w:val=\"dotted\"/><w:sz w:val=\"24\"/></w:rPr><w:t>").append(val1).append("</w:t></w:r>");
        sb.append("<w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"24\"/></w:rPr><w:tab/><w:t xml:space=\"preserve\">").append(l2).append(" </w:t></w:r>");
        sb.append("<w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:u w:val=\"dotted\"/><w:sz w:val=\"24\"/></w:rPr><w:t>").append(val2).append("</w:t></w:r>");
        sb.append("</w:p>");
        return sb.toString();
    }

    // Dùng 2 Tab Stop cho dòng 3 trường (CCCD, Ngày cấp, Nơi cấp)
    private String pRow3(String l1, String v1, String l2, String v2, String l3, String v3, int t1, int t2, int spaceAfter) {
        String val1 = v1 == null ? "" : v1.trim();
        String val2 = v2 == null ? "" : v2.trim();
        String val3 = v3 == null ? "" : v3.trim();
        StringBuilder sb = new StringBuilder();
        sb.append("<w:p><w:pPr><w:tabs><w:tab w:val=\"left\" w:pos=\"").append(t1).append("\"/><w:tab w:val=\"left\" w:pos=\"").append(t2).append("\"/></w:tabs><w:spacing w:before=\"0\" w:after=\"").append(spaceAfter).append("\"/><w:line w:line=\"250\" w:lineRule=\"exact\"/></w:pPr>");
        sb.append("<w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"24\"/></w:rPr><w:t xml:space=\"preserve\">").append(l1).append(" </w:t></w:r>");
        sb.append("<w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:u w:val=\"dotted\"/><w:sz w:val=\"24\"/></w:rPr><w:t>").append(val1).append("</w:t></w:r>");
        sb.append("<w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"24\"/></w:rPr><w:tab/><w:t xml:space=\"preserve\">; ").append(l2).append(" </w:t></w:r>");
        sb.append("<w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:u w:val=\"dotted\"/><w:sz w:val=\"24\"/></w:rPr><w:t>").append(val2).append("</w:t></w:r>");
        sb.append("<w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"24\"/></w:rPr><w:tab/><w:t xml:space=\"preserve\">; ").append(l3).append(" </w:t></w:r>");
        sb.append("<w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:u w:val=\"dotted\"/><w:sz w:val=\"24\"/></w:rPr><w:t>").append(val3).append("</w:t></w:r>");
        sb.append("</w:p>");
        return sb.toString();
    }

    private String docxBox(String title, String valueXml, int minHeight) {
        return "<w:p><w:pPr><w:spacing w:before=\"80\" w:after=\"40\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"24\"/></w:rPr><w:t>" + title + "</w:t></w:r></w:p>"
                + "<w:tbl><w:tblPr><w:tblW w:w=\"9700\" w:type=\"dxa\"/><w:tblBorders><w:top w:val=\"single\" w:sz=\"4\"/><w:left w:val=\"single\" w:sz=\"4\"/><w:bottom w:val=\"single\" w:sz=\"4\"/><w:right w:val=\"single\" w:sz=\"4\"/></w:tblBorders></w:tblPr>"
                + "<w:tr><w:trPr><w:trHeight w:val=\"" + minHeight + "\"/><w:cantSplit/></w:trPr><w:tc><w:tcPr><w:tcW w:w=\"9700\" w:type=\"dxa\"/><w:tcMar><w:top w:w=\"80\" w:type=\"dxa\"/><w:left w:w=\"120\" w:type=\"dxa\"/><w:bottom w:w=\"80\" w:type=\"dxa\"/><w:right w:w=\"120\" w:type=\"dxa\"/></w:tcMar></w:tcPr><w:p><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"24\"/></w:rPr><w:t>" + valueXml + "</w:t></w:r></w:p></w:tc></w:tr></w:tbl>";
    }

    private String generateFullDocumentXml(Map<String, String> v) {
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n");
        sb.append("<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">\n<w:body>\n");

        String secPr = "<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/><w:pgMar w:top=\"1000\" w:right=\"1000\" w:bottom=\"1000\" w:left=\"1200\" w:header=\"708\" w:footer=\"708\" w:gutter=\"0\"/></w:sectPr>";

        // =========================================================================
        // TRANG 1: BÌA HỒ SƠ
        // =========================================================================
        sb.append("<w:tbl><w:tblPr><w:tblW w:w=\"9700\" w:type=\"dxa\"/></w:tblPr><w:tr><w:trPr><w:trHeight w:val=\"500\"/><w:cantSplit/></w:trPr>");
        sb.append("<w:tc><w:tcPr><w:tcW w:w=\"4850\" w:type=\"dxa\"/><w:vAlign w:val=\"top\"/></w:tcPr><w:p><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:u w:val=\"dotted\"/><w:sz w:val=\"24\"/></w:rPr><w:t>  ").append(safe(v, "shspn")).append("  </w:t></w:r></w:p></w:tc>");
        sb.append("<w:tc><w:tcPr><w:tcW w:w=\"4850\" w:type=\"dxa\"/><w:vAlign w:val=\"top\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"right\"/><w:line w:line=\"220\" w:lineRule=\"exact\"/></w:pPr>");
        sb.append("<w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:i/><w:sz w:val=\"20\"/></w:rPr><w:t>Mẫu PT78</w:t></w:r><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:br/><w:sz w:val=\"18\"/></w:rPr><w:t>BH theo TT số 74/2026/TT-BCA</w:t></w:r><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:br/><w:sz w:val=\"18\"/></w:rPr><w:t>Ngày 01/6/2026.</w:t></w:r>");
        sb.append("</w:p></w:tc></w:tr></w:tbl>");

        sb.append("<w:p><w:pPr><w:spacing w:before=\"2800\"/></w:pPr></w:p>");
        sb.append("<w:p><w:pPr><w:jc w:val=\"center\"/><w:spacing w:after=\"120\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"48\"/></w:rPr><w:t>PHIẾU</w:t></w:r></w:p>");
        sb.append("<w:p><w:pPr><w:jc w:val=\"center\"/><w:spacing w:after=\"60\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"34\"/></w:rPr><w:t>THEO DÕI QUÁ TRÌNH CHẤP HÀNH</w:t></w:r></w:p>");
        sb.append("<w:p><w:pPr><w:jc w:val=\"center\"/><w:spacing w:after=\"2600\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"34\"/></w:rPr><w:t>ÁN PHẠT TÙ CỦA PHẠM NHÂN</w:t></w:r></w:p>");

        String thuongTru = safe(v, "noi_thuong_tru");
        if (thuongTru.isEmpty()) thuongTru = safe(v, "noi_dktt");

        sb.append(pRow2("Họ tên phạm nhân:", safe(v, "ho_ten"), "Ngày sinh:", safe(v, "ngay_sinh"), 5200, 180));
        sb.append(pRow("Nơi thường trú:", thuongTru, 180));
        sb.append(pRow("Tội danh:", safe(v, "toi_danh"), 180));
        sb.append(pRow2("Ngày bắt:", safe(v, "ngay_bat"), "; Án phạt:", safe(v, "an_phat"), 5200, 180));

        sb.append("<w:p><w:pPr><w:spacing w:before=\"3200\"/></w:pPr></w:p>");
        sb.append("<w:p><w:pPr><w:jc w:val=\"center\"/><w:spacing w:after=\"100\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"24\"/></w:rPr><w:t>Sử dụng từ ngày </w:t></w:r><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"24\"/></w:rPr><w:t>").append(safe(v, "su_dung_tu_ngay")).append("</w:t></w:r></w:p>");
        sb.append("<w:p><w:pPr><w:jc w:val=\"center\"/><w:spacing w:after=\"0\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"24\"/></w:rPr><w:t>Đến ngày </w:t></w:r><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"24\"/></w:rPr><w:t>").append(safe(v, "den_ngay")).append("</w:t></w:r></w:p>");

        // NGẮT TRANG TUYỆT ĐỐI GIỮA BÌA VÀ TRANG 2
        sb.append(pageBreak());

        // =========================================================================
        // TRANG 2: I. SƠ LƯỢC LÝ LỊCH (GỌN GÀNG TRONG ĐÚNG 1 TRANG DUY NHẤT)
        // =========================================================================
        sb.append("<w:tbl><w:tblPr><w:tblW w:w=\"9700\" w:type=\"dxa\"/></w:tblPr><w:tr><w:trPr><w:trHeight w:val=\"450\"/><w:cantSplit/></w:trPr>");
        sb.append("<w:tc><w:tcPr><w:tcW w:w=\"3000\" w:type=\"dxa\"/><w:vAlign w:val=\"top\"/></w:tcPr><w:p><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"26\"/></w:rPr><w:t>").append(safe(v, "shspn")).append("</w:t></w:r></w:p></w:tc>");
        sb.append("<w:tc><w:tcPr><w:tcW w:w=\"6700\" w:type=\"dxa\"/><w:vAlign w:val=\"top\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/><w:line w:line=\"220\" w:lineRule=\"exact\"/></w:pPr>");
        sb.append("<w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"24\"/></w:rPr><w:t>PHIẾU THEO DÕI</w:t></w:r><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:br/><w:b/><w:sz w:val=\"24\"/></w:rPr><w:t>QUÁ TRÌNH CHẤP HÀNH ÁN PHẠT TÙ CỦA PHẠM NHÂN</w:t></w:r>");
        sb.append("</w:p></w:tc></w:tr></w:tbl>");

        String tenLich = safe(v, "ly_lich_ho_ten");
        if (tenLich.isEmpty()) tenLich = safe(v, "ho_ten");
        String nsLich = safe(v, "ly_lich_ngay_sinh");
        if (nsLich.isEmpty()) nsLich = safe(v, "ngay_sinh");

        // Tiêu đề mục lý lịch nằm riêng một dòng.
        sb.append("<w:p><w:pPr><w:spacing w:before=\"40\" w:after=\"20\"/><w:line w:line=\"240\" w:lineRule=\"exact\"/></w:pPr>");
        sb.append("<w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"24\"/></w:rPr><w:t>I. SƠ LƯỢC LÝ LỊCH</w:t></w:r>");
        sb.append("</w:p>");

        // Dòng kế tiếp dành riêng cho Họ và tên + Ngày sinh, tránh bị xuống dòng sai.
        sb.append("<w:p><w:pPr><w:tabs><w:tab w:val=\"left\" w:pos=\"5800\"/></w:tabs><w:spacing w:before=\"20\" w:after=\"40\"/><w:line w:line=\"240\" w:lineRule=\"exact\"/></w:pPr>");
        sb.append("<w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"24\"/></w:rPr><w:t xml:space=\"preserve\">Họ và tên: </w:t></w:r>");
        sb.append("<w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:u w:val=\"dotted\"/><w:sz w:val=\"24\"/></w:rPr><w:t>").append(tenLich).append("</w:t></w:r>");
        sb.append("<w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"24\"/></w:rPr><w:tab/><w:t xml:space=\"preserve\">Ngày sinh: </w:t></w:r>");
        sb.append("<w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:u w:val=\"dotted\"/><w:sz w:val=\"24\"/></w:rPr><w:t>").append(nsLich).append("</w:t></w:r>");
        sb.append("</w:p>");

        sb.append(pRow("Họ tên khác:", safe(v, "ho_ten_khac"), 40));
        sb.append(pRow("Quê quán:", safe(v, "que_quan"), 40));
        sb.append(pRow("Nơi thường trú:", thuongTru, 40));
        sb.append(pRow3("Số CCCD/CC/Hộ chiếu:", safe(v, "cccd"), "Ngày cấp:", safe(v, "cccd_ngay_cap"), "Nơi cấp:", safe(v, "cccd_noi_cap"), 4600, 7200, 40));
        sb.append(pRow2("Dân tộc:", safe(v, "dan_toc"), "; Quốc tịch:", safe(v, "quoc_tich"), 5000, 40));
        sb.append(pRow2("Tôn giáo:", safe(v, "ton_giao"), "; Trình độ học vấn:", safe(v, "trinh_do_hoc_van"), 4600, 40));

        String toiDanhLich = safe(v, "ly_lich_toi_danh");
        if (toiDanhLich.isEmpty()) toiDanhLich = safe(v, "toi_danh");
        sb.append(pRow("Tội danh:", toiDanhLich, 40));

        String ngayBatLich = safe(v, "ly_lich_ngay_bat");
        if (ngayBatLich.isEmpty()) ngayBatLich = safe(v, "ngay_bat");
        String anPhatLich = safe(v, "ly_lich_an_phat");
        if (anPhatLich.isEmpty()) anPhatLich = safe(v, "an_phat");
        sb.append(pRow2("Ngày bắt:", ngayBatLich, "; Án phạt:", anPhatLich, 5000, 40));

        sb.append(pRow("Ngày đến trại:", safe(v, "ngay_den_trai"), 40));
        sb.append(pRow("Bản án/Quyết định số", safe(v, "ban_an_so") + " ngày " + safe(v, "ban_an_ngay") + " của TAND " + safe(v, "ban_an_tand"), 40));
        sb.append(pRow("Quyết định T.H.A phạt tù số", safe(v, "tha_phat_tu_so") + " ngày " + safe(v, "tha_phat_tu_ngay") + " của TAND " + safe(v, "tha_phat_tu_tand"), 40));

        sb.append(pRow("Thời gian tạm giữ, tạm giam:", safe(v, "tam_giu_tam_giam"), 20));
        sb.append(pRow("; thực hiện hành vi phạm tội trong thời gian bị tạm giữ, tạm giam:", safe(v, "hanh_vi_trong_tam_giam"), 40));

        sb.append(pRow("Thời gian bắt buộc chữa bệnh:", safe(v, "bat_buoc_chua_benh"), 20));
        sb.append(pRow("; bỏ trốn hoặc vi phạm Nội quy cơ sở bắt buộc chữa bệnh trong thời gian bắt buộc chữa bệnh:", safe(v, "bo_tron_chua_benh"), 40));

        sb.append(pRow("Tiền án (ghi rõ từng lần, về tội gì, chấp hành án ở đâu?):", safe(v, "tien_an"), 20));
        sb.append(pRow("", "...................................................................................................................................................................", 40));

        sb.append(pRow("Tiền sự (bao nhiêu lần, hành vi mỗi lần):", safe(v, "tien_su"), 40));
        sb.append(pRow("Tiền sử sử dụng ma tuý:", safe(v, "tien_su_ma_tuy"), 40));
        sb.append(pRow("Tiền sử bệnh tật:", safe(v, "tien_su_benh_tat"), 40));
        sb.append(pRow("Trốn trại giam, trại tạm giam:", safe(v, "tron_trai"), 40));
        sb.append(pRow("Bắt lại (đầu thú):", safe(v, "bat_lai_dau_thu"), 40));

        sb.append("<w:p><w:pPr><w:jc w:val=\"center\"/><w:spacing w:before=\"40\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"20\"/></w:rPr><w:t>- 2 -</w:t></w:r></w:p>");

        // NGẮT TRANG TUYỆT ĐỐI SANG TRANG 3
        sb.append(pageBreak());

        // =========================================================================
        // TRANG 3: HÌNH PHẠT BỔ SUNG & II. TÓM TẮT HÀNH VI
        // =========================================================================
        sb.append("<w:p><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"26\"/></w:rPr><w:t>HÌNH PHẠT BỔ SUNG</w:t></w:r></w:p>");

        sb.append("<w:tbl><w:tblPr><w:tblW w:w=\"9700\" w:type=\"dxa\"/><w:tblBorders><w:top w:val=\"single\" w:sz=\"4\"/><w:left w:val=\"single\" w:sz=\"4\"/><w:bottom w:val=\"single\" w:sz=\"4\"/><w:right w:val=\"single\" w:sz=\"4\"/><w:insideH w:val=\"single\" w:sz=\"4\"/><w:insideV w:val=\"single\" w:sz=\"4\"/></w:tblBorders></w:tblPr>");
        sb.append("<w:tr><w:tc><w:tcPr><w:tcW w:w=\"3300\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"22\"/></w:rPr><w:t>Nội dung</w:t></w:r></w:p></w:tc>");
        sb.append("<w:tc><w:tcPr><w:tcW w:w=\"2600\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"22\"/></w:rPr><w:t>Số tiền / Nghĩa vụ</w:t></w:r></w:p></w:tc>");
        sb.append("<w:tc><w:tcPr><w:tcW w:w=\"1900\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"22\"/></w:rPr><w:t>Đã thực hiện</w:t></w:r></w:p></w:tc>");
        sb.append("<w:tc><w:tcPr><w:tcW w:w=\"1900\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"22\"/></w:rPr><w:t>Chưa thực hiện</w:t></w:r></w:p></w:tc></w:tr>");

        String[][] hphats = {
                {"Phạt tiền", safe(v, "phat_tien"), safe(v, "phat_tien_da_thuc_hien"), safe(v, "phat_tien_chua_thuc_hien")},
                {"Bồi thường thiệt hại", safe(v, "boi_thuong"), safe(v, "boi_thuong_da"), safe(v, "boi_thuong_chua")},
                {"Nghĩa vụ trả lại tài sản", safe(v, "tra_lai_tai_san"), safe(v, "tra_lai_tai_san_da"), safe(v, "tra_lai_tai_san_chua")},
                {"Nghĩa vụ trả tài sản khác", safe(v, "tra_lai_tai_san_khac"), safe(v, "tai_san_khac_da"), safe(v, "tai_san_khac_chua")},
                {"Án phí hình sự", safe(v, "an_phi_hinh_su"), safe(v, "an_phi_hinh_su_da"), safe(v, "an_phi_hinh_su_chua")},
                {"Án phí dân sự", safe(v, "an_phi_dan_su"), safe(v, "an_phi_dan_su_da"), safe(v, "an_phi_dan_su_chua")}
        };

        for (String[] r : hphats) {
            sb.append("<w:tr><w:tc><w:tcPr><w:tcW w:w=\"3300\" w:type=\"dxa\"/></w:tcPr><w:p><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"22\"/></w:rPr><w:t>").append(r[0]).append("</w:t></w:r></w:p></w:tc>");
            sb.append("<w:tc><w:tcPr><w:tcW w:w=\"2600\" w:type=\"dxa\"/></w:tcPr><w:p><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"22\"/></w:rPr><w:t>").append(r[1]).append("</w:t></w:r></w:p></w:tc>");
            sb.append("<w:tc><w:tcPr><w:tcW w:w=\"1900\" w:type=\"dxa\"/></w:tcPr><w:p><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"22\"/></w:rPr><w:t>").append(r[2]).append("</w:t></w:r></w:p></w:tc>");
            sb.append("<w:tc><w:tcPr><w:tcW w:w=\"1900\" w:type=\"dxa\"/></w:tcPr><w:p><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"22\"/></w:rPr><w:t>").append(r[3]).append("</w:t></w:r></w:p></w:tc></w:tr>");
        }
        sb.append("</w:tbl>");

        sb.append(docxBox("Hình phạt bổ sung khác:", safe(v, "hinh_phat_bo_sung_khac"), 900));
        sb.append(docxBox("II. TÓM TẮT HÀNH VI PHẠM TỘI:", safe(v, "tom_tat_hanh_vi"), 3200));
        sb.append("<w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"20\"/></w:rPr><w:t>- 3 -</w:t></w:r></w:p>");
        sb.append(pageBreak());

        // =========================================================================
        // TRANG 4: III. QUAN HỆ GIA ĐÌNH
        // =========================================================================
        sb.append("<w:p><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"26\"/></w:rPr><w:t>III. QUAN HỆ GIA ĐÌNH</w:t></w:r></w:p>");

        sb.append("<w:tbl><w:tblPr><w:tblW w:w=\"9700\" w:type=\"dxa\"/><w:tblBorders><w:top w:val=\"single\" w:sz=\"4\"/><w:left w:val=\"single\" w:sz=\"4\"/><w:bottom w:val=\"single\" w:sz=\"4\"/><w:right w:val=\"single\" w:sz=\"4\"/><w:insideH w:val=\"single\" w:sz=\"4\"/><w:insideV w:val=\"single\" w:sz=\"4\"/></w:tblBorders></w:tblPr>");
        sb.append("<w:tr><w:tc><w:tcPr><w:tcW w:w=\"1300\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"20\"/></w:rPr><w:t>Quan hệ</w:t></w:r></w:p></w:tc>");
        sb.append("<w:tc><w:tcPr><w:tcW w:w=\"2300\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"20\"/></w:rPr><w:t>Họ tên</w:t></w:r></w:p></w:tc>");
        sb.append("<w:tc><w:tcPr><w:tcW w:w=\"1100\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"20\"/></w:rPr><w:t>Năm sinh</w:t></w:r></w:p></w:tc>");
        sb.append("<w:tc><w:tcPr><w:tcW w:w=\"1800\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"20\"/></w:rPr><w:t>Nơi ĐKTT</w:t></w:r></w:p></w:tc>");
        sb.append("<w:tc><w:tcPr><w:tcW w:w=\"1800\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"20\"/></w:rPr><w:t>Chỗ ở hiện tại</w:t></w:r></w:p></w:tc>");
        sb.append("<w:tc><w:tcPr><w:tcW w:w=\"1400\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"20\"/></w:rPr><w:t>Nghề nghiệp</w:t></w:r></w:p></w:tc></w:tr>");

        String[][] gd = {
                {"Bố", safe(v, "bo_ho_ten"), safe(v, "bo_nam_sinh"), safe(v, "bo_noi_dktt"), safe(v, "bo_cho_o"), safe(v, "bo_nghe_nghiep")},
                {"Mẹ", safe(v, "me_ho_ten"), safe(v, "me_nam_sinh"), safe(v, "me_noi_dktt"), safe(v, "me_cho_o"), safe(v, "me_nghe_nghiep")},
                {"Vợ/chồng", safe(v, "vo_chong_ho_ten"), safe(v, "vo_chong_nam_sinh"), safe(v, "vo_chong_nguyen_quan"), safe(v, "vo_chong_cho_o"), safe(v, "vo_chong_nghe_nghiep")}
        };

        for (String[] r : gd) {
            sb.append("<w:tr><w:tc><w:tcPr><w:tcW w:w=\"1300\" w:type=\"dxa\"/></w:tcPr><w:p><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"20\"/></w:rPr><w:t>").append(r[0]).append("</w:t></w:r></w:p></w:tc>");
            sb.append("<w:tc><w:tcPr><w:tcW w:w=\"2300\" w:type=\"dxa\"/></w:tcPr><w:p><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"20\"/></w:rPr><w:t>").append(r[1]).append("</w:t></w:r></w:p></w:tc>");
            sb.append("<w:tc><w:tcPr><w:tcW w:w=\"1100\" w:type=\"dxa\"/></w:tcPr><w:p><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"20\"/></w:rPr><w:t>").append(r[2]).append("</w:t></w:r></w:p></w:tc>");
            sb.append("<w:tc><w:tcPr><w:tcW w:w=\"1800\" w:type=\"dxa\"/></w:tcPr><w:p><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"20\"/></w:rPr><w:t>").append(r[3]).append("</w:t></w:r></w:p></w:tc>");
            sb.append("<w:tc><w:tcPr><w:tcW w:w=\"1800\" w:type=\"dxa\"/></w:tcPr><w:p><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"20\"/></w:rPr><w:t>").append(r[4]).append("</w:t></w:r></w:p></w:tc>");
            sb.append("<w:tc><w:tcPr><w:tcW w:w=\"1400\" w:type=\"dxa\"/></w:tcPr><w:p><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"20\"/></w:rPr><w:t>").append(r[5]).append("</w:t></w:r></w:p></w:tc></w:tr>");
        }
        sb.append("</w:tbl>");

        sb.append(docxBox("Các con:", safe(v, "cac_con"), 1200));
        sb.append(docxBox("Anh, chị, em:", safe(v, "anh_chi_em"), 1200));
        sb.append(docxBox("Bố, mẹ, con nuôi:", safe(v, "bo_me_con_nuoi"), 1200));
        sb.append("<w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"20\"/></w:rPr><w:t>- 4 -</w:t></w:r></w:p>");
        sb.append(pageBreak());

        // =========================================================================
        // TRANG 5 ĐẾN 8 (QUÁ TRÌNH CHẤP HÀNH ÁN)
        // =========================================================================
        sb.append("<w:p><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"26\"/></w:rPr><w:t>IV. QUAN HỆ XÃ HỘI</w:t></w:r></w:p>");
        sb.append(docxBox("Ghi rõ họ tên, năm sinh, quê quán, nơi cư trú, nghề nghiệp:", safe(v, "quan_he_xa_hoi"), 2200));

        sb.append("<w:p><w:pPr><w:spacing w:before=\"200\" w:after=\"60\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"26\"/></w:rPr><w:t>V. QUÁ TRÌNH CHẤP HÀNH ÁN PHẠT TÙ</w:t></w:r></w:p>");
        sb.append("<w:p><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"22\"/></w:rPr><w:t>1. Xếp loại chấp hành án phạt tù:</w:t></w:r></w:p>");
        sb.append("<w:p><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"16\"/></w:rPr><w:t>Ký hiệu: T = Tốt; Kh = Khá; TB = Trung bình; K = Kém; CĐ = Chưa đủ.</w:t></w:r></w:p>");

        String[] mCols = {"Năm", "12", "1", "2", "QI", "3", "4", "5", "QII", "6", "7", "8", "QIII", "9", "10", "11", "QIV"};
        int[] mWidths = {1100, 530, 530, 530, 530, 530, 530, 530, 530, 530, 530, 530, 530, 530, 530, 530, 530};

        sb.append("<w:tbl><w:tblPr><w:tblW w:w=\"9700\" w:type=\"dxa\"/><w:tblBorders><w:top w:val=\"single\" w:sz=\"4\"/><w:left w:val=\"single\" w:sz=\"4\"/><w:bottom w:val=\"single\" w:sz=\"4\"/><w:right w:val=\"single\" w:sz=\"4\"/><w:insideH w:val=\"single\" w:sz=\"4\"/><w:insideV w:val=\"single\" w:sz=\"4\"/></w:tblBorders></w:tblPr>");
        sb.append("<w:tr>");
        for (int i = 0; i < mCols.length; i++) {
            sb.append("<w:tc><w:tcPr><w:tcW w:w=\"").append(mWidths[i]).append("\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"16\"/></w:rPr><w:t>").append(mCols[i]).append("</w:t></w:r></w:p></w:tc>");
        }
        sb.append("</w:tr>");

        // Hiển thị dữ liệu xếp loại theo từng tháng bằng ký hiệu ngắn.
        // Q1 = tháng 12 năm trước + tháng 1 + tháng 2; Q2 = 3-5; Q3 = 6-8; Q4 = 9-11.
        // generateFullDocumentXml() nhận dữ liệu dưới dạng Map<String,String>,
        // còn các hàm xếp loại dùng JSONObject, vì vậy tạo một JSONObject cục bộ.
        JSONObject d = new JSONObject(v);
        for (int row = 0; row < 5; row++) {
            int displayYear = 2025 + row;
            boolean hasYearData = false;
            for (int m = 1; m <= 12; m++) {
                if (!monthRatingSymbol(d, displayYear, m).isEmpty()) { hasYearData = true; break; }
            }
            for (int q = 1; q <= 4 && !hasYearData; q++) {
                if (!legacyQuarterRating(d, String.valueOf(displayYear), q).isEmpty()) hasYearData = true;
            }

            sb.append("<w:tr><w:trPr><w:trHeight w:val=\"400\"/></w:trPr>");
            for (int i = 0; i < mCols.length; i++) {
                String cellValue = "";
                if (hasYearData) {
                    if (i == 0) {
                        cellValue = String.valueOf(displayYear);
                    } else if (i == 1) {
                        cellValue = monthRatingSymbol(d, displayYear - 1, 12);
                    } else if (i == 2) {
                        cellValue = monthRatingSymbol(d, displayYear, 1);
                    } else if (i == 3) {
                        cellValue = monthRatingSymbol(d, displayYear, 2);
                    } else if (i == 4) {
                        cellValue = quarterRatingSymbol(d, String.valueOf(displayYear), 1);
                    } else if (i == 5) {
                        cellValue = monthRatingSymbol(d, displayYear, 3);
                    } else if (i == 6) {
                        cellValue = monthRatingSymbol(d, displayYear, 4);
                    } else if (i == 7) {
                        cellValue = monthRatingSymbol(d, displayYear, 5);
                    } else if (i == 8) {
                        cellValue = quarterRatingSymbol(d, String.valueOf(displayYear), 2);
                    } else if (i == 9) {
                        cellValue = monthRatingSymbol(d, displayYear, 6);
                    } else if (i == 10) {
                        cellValue = monthRatingSymbol(d, displayYear, 7);
                    } else if (i == 11) {
                        cellValue = monthRatingSymbol(d, displayYear, 8);
                    } else if (i == 12) {
                        cellValue = quarterRatingSymbol(d, String.valueOf(displayYear), 3);
                    } else if (i == 13) {
                        cellValue = monthRatingSymbol(d, displayYear, 9);
                    } else if (i == 14) {
                        cellValue = monthRatingSymbol(d, displayYear, 10);
                    } else if (i == 15) {
                        cellValue = monthRatingSymbol(d, displayYear, 11);
                    } else if (i == 16) {
                        cellValue = quarterRatingSymbol(d, String.valueOf(displayYear), 4);
                    }
                }
                sb.append("<w:tc><w:tcPr><w:tcW w:w=\"").append(mWidths[i]).append("\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:sz w:val=\"16\"/><w:b/></w:rPr><w:t>").append(cellValue).append("</w:t></w:r></w:p></w:tc>");
            }
            sb.append("</w:tr>");
        }
        sb.append("</w:tbl>");

        sb.append(docxBox("Ghi chú xếp loại bổ sung:", safe(v, "xep_loai_chap_hanh"), 1100));
        sb.append("<w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"20\"/></w:rPr><w:t>- 5 -</w:t></w:r></w:p>");
        sb.append(pageBreak());

        // Trang 6
        sb.append("<w:p><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"26\"/></w:rPr><w:t>V. QUÁ TRÌNH CHẤP HÀNH ÁN PHẠT TÙ (TIẾP)</w:t></w:r></w:p>");
        sb.append("<w:p><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"22\"/></w:rPr><w:t>2. Giảm thời hạn chấp hành án phạt tù:</w:t></w:r></w:p>");
        sb.append("<w:tbl><w:tblPr><w:tblW w:w=\"9700\" w:type=\"dxa\"/><w:tblBorders><w:top w:val=\"single\" w:sz=\"4\"/><w:left w:val=\"single\" w:sz=\"4\"/><w:bottom w:val=\"single\" w:sz=\"4\"/><w:right w:val=\"single\" w:sz=\"4\"/><w:insideH w:val=\"single\" w:sz=\"4\"/><w:insideV w:val=\"single\" w:sz=\"4\"/></w:tblBorders></w:tblPr>");
        sb.append("<w:tr><w:tc><w:tcPr><w:tcW w:w=\"1000\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"20\"/></w:rPr><w:t>Năm</w:t></w:r></w:p></w:tc>");
        sb.append("<w:tc><w:tcPr><w:tcW w:w=\"1700\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"20\"/></w:rPr><w:t>Mức giảm</w:t></w:r></w:p></w:tc>");
        sb.append("<w:tc><w:tcPr><w:tcW w:w=\"2900\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"20\"/></w:rPr><w:t>Quyết định số/ngày</w:t></w:r></w:p></w:tc>");
        sb.append("<w:tc><w:tcPr><w:tcW w:w=\"2500\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"20\"/></w:rPr><w:t>Tòa ra quyết định</w:t></w:r></w:p></w:tc>");
        sb.append("<w:tc><w:tcPr><w:tcW w:w=\"1600\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"20\"/></w:rPr><w:t>Ghi chú</w:t></w:r></w:p></w:tc></w:tr>");
        JSONArray redDecisions = parseReductionDecisions(v.get("quyet_dinh_giam_an_json"));
        if (redDecisions.length() > 0) {
            for (int idx = 0; idx < redDecisions.length(); idx++) {
                JSONObject dec = redDecisions.optJSONObject(idx);
                if (dec == null) continue;
                String ngayBh = dec.optString("ngay_ban_hanh", "");
                String namQd = ngayBh.length() >= 4 ? ngayBh.substring(ngayBh.length() - 4) : "";
                String soVaNgay = dec.optString("so_quyet_dinh", "") + (ngayBh.isEmpty() ? "" : " ngày " + ngayBh);
                sb.append("<w:tr><w:trPr><w:trHeight w:val=\"450\"/></w:trPr>")
                  .append("<w:tc><w:tcPr><w:tcW w:w=\"1000\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"20\"/></w:rPr><w:t>").append(xmlEscape(namQd)).append("</w:t></w:r></w:p></w:tc>")
                  .append("<w:tc><w:tcPr><w:tcW w:w=\"1700\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"20\"/></w:rPr><w:t>").append(xmlEscape(dec.optString("thoi_gian_giam", ""))).append("</w:t></w:r></w:p></w:tc>")
                  .append("<w:tc><w:tcPr><w:tcW w:w=\"2900\" w:type=\"dxa\"/></w:tcPr><w:p><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"20\"/></w:rPr><w:t>").append(xmlEscape(soVaNgay)).append("</w:t></w:r></w:p></w:tc>")
                  .append("<w:tc><w:tcPr><w:tcW w:w=\"2500\" w:type=\"dxa\"/></w:tcPr><w:p><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"20\"/></w:rPr><w:t>TAND</w:t></w:r></w:p></w:tc>")
                  .append("<w:tc><w:tcPr><w:tcW w:w=\"1600\" w:type=\"dxa\"/></w:tcPr><w:p><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"20\"/></w:rPr><w:t>").append(xmlEscape(dec.optString("can_cu", ""))).append("</w:t></w:r></w:p></w:tc>")
                  .append("</w:tr>");
            }
        } else {
            sb.append("<w:tr><w:trPr><w:trHeight w:val=\"600\"/></w:trPr><w:tc><w:tcPr><w:tcW w:w=\"1000\" w:type=\"dxa\"/></w:tcPr><w:p><w:r><w:t></w:t></w:r></w:p></w:tc><w:tc><w:tcPr><w:tcW w:w=\"1700\" w:type=\"dxa\"/></w:tcPr><w:p><w:r><w:t></w:t></w:r></w:p></w:tc><w:tc><w:tcPr><w:tcW w:w=\"2900\" w:type=\"dxa\"/></w:tcPr><w:p><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"20\"/></w:rPr><w:t>").append(safe(v, "giam_thoi_han")).append("</w:t></w:r></w:p></w:tc><w:tc><w:tcPr><w:tcW w:w=\"2500\" w:type=\"dxa\"/></w:tcPr><w:p><w:r><w:t></w:t></w:r></w:p></w:tc><w:tc><w:tcPr><w:tcW w:w=\"1600\" w:type=\"dxa\"/></w:tcPr><w:p><w:r><w:t></w:t></w:r></w:p></w:tc></w:tr>");
        }
        sb.append("</w:tbl>");

        sb.append(docxBox("3. Tạm đình chỉ chấp hành án phạt tù:", safe(v, "tam_dinh_chi"), 1000));
        sb.append(docxBox("4. Tha tù trước thời hạn có điều kiện:", safe(v, "tha_tu_truoc_thoi_han"), 1000));

        sb.append("<w:p><w:pPr><w:spacing w:before=\"100\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"22\"/></w:rPr><w:t>5. Khen thưởng:</w:t></w:r></w:p>");
        sb.append("<w:tbl><w:tblPr><w:tblW w:w=\"9700\" w:type=\"dxa\"/><w:tblBorders><w:top w:val=\"single\" w:sz=\"4\"/><w:left w:val=\"single\" w:sz=\"4\"/><w:bottom w:val=\"single\" w:sz=\"4\"/><w:right w:val=\"single\" w:sz=\"4\"/><w:insideH w:val=\"single\" w:sz=\"4\"/><w:insideV w:val=\"single\" w:sz=\"4\"/></w:tblBorders></w:tblPr>");
        sb.append("<w:tr><w:tc><w:tcPr><w:tcW w:w=\"2900\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"20\"/></w:rPr><w:t>Quyết định số/ngày</w:t></w:r></w:p></w:tc>");
        sb.append("<w:tc><w:tcPr><w:tcW w:w=\"3400\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"20\"/></w:rPr><w:t>Nội dung khen thưởng</w:t></w:r></w:p></w:tc>");
        sb.append("<w:tc><w:tcPr><w:tcW w:w=\"2000\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"20\"/></w:rPr><w:t>Hình thức</w:t></w:r></w:p></w:tc>");
        sb.append("<w:tc><w:tcPr><w:tcW w:w=\"1400\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"20\"/></w:rPr><w:t>Ghi chú</w:t></w:r></w:p></w:tc></w:tr>");
        sb.append("<w:tr><w:trPr><w:trHeight w:val=\"700\"/></w:trPr><w:tc><w:tcPr><w:tcW w:w=\"2900\" w:type=\"dxa\"/></w:tcPr><w:p><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"20\"/></w:rPr><w:t>").append(safe(v, "khen_thuong")).append("</w:t></w:r></w:p></w:tc><w:tc><w:tcPr><w:tcW w:w=\"3400\" w:type=\"dxa\"/></w:tcPr><w:p><w:r><w:t></w:t></w:r></w:p></w:tc><w:tc><w:tcPr><w:tcW w:w=\"2000\" w:type=\"dxa\"/></w:tcPr><w:p><w:r><w:t></w:t></w:r></w:p></w:tc><w:tc><w:tcPr><w:tcW w:w=\"1400\" w:type=\"dxa\"/></w:tcPr><w:p><w:r><w:t></w:t></w:r></w:p></w:tc></w:tr>");
        sb.append("</w:tbl>");
        sb.append("<w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"20\"/></w:rPr><w:t>- 6 -</w:t></w:r></w:p>");
        sb.append(pageBreak());

        // Trang 7
        sb.append("<w:p><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"26\"/></w:rPr><w:t>V. QUÁ TRÌNH CHẤP HÀNH ÁN PHẠT TÙ (TIẾP)</w:t></w:r></w:p>");
        sb.append("<w:p><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"22\"/></w:rPr><w:t>6. Kỷ luật:</w:t></w:r></w:p>");
        sb.append("<w:tbl><w:tblPr><w:tblW w:w=\"9700\" w:type=\"dxa\"/><w:tblBorders><w:top w:val=\"single\" w:sz=\"4\"/><w:left w:val=\"single\" w:sz=\"4\"/><w:bottom w:val=\"single\" w:sz=\"4\"/><w:right w:val=\"single\" w:sz=\"4\"/><w:insideH w:val=\"single\" w:sz=\"4\"/><w:insideV w:val=\"single\" w:sz=\"4\"/></w:tblBorders></w:tblPr>");
        sb.append("<w:tr><w:tc><w:tcPr><w:tcW w:w=\"2700\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"20\"/></w:rPr><w:t>Quyết định số/ngày</w:t></w:r></w:p></w:tc>");
        sb.append("<w:tc><w:tcPr><w:tcW w:w=\"2700\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"20\"/></w:rPr><w:t>Nội dung vi phạm</w:t></w:r></w:p></w:tc>");
        sb.append("<w:tc><w:tcPr><w:tcW w:w=\"2100\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"20\"/></w:rPr><w:t>Hình thức kỷ luật</w:t></w:r></w:p></w:tc>");
        sb.append("<w:tc><w:tcPr><w:tcW w:w=\"2200\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"20\"/></w:rPr><w:t>QĐ tiến bộ số/ngày</w:t></w:r></w:p></w:tc></w:tr>");
        sb.append("<w:tr><w:trPr><w:trHeight w:val=\"650\"/></w:trPr><w:tc><w:tcPr><w:tcW w:w=\"2700\" w:type=\"dxa\"/></w:tcPr><w:p><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"20\"/></w:rPr><w:t>").append(safe(v, "ky_luat")).append("</w:t></w:r></w:p></w:tc><w:tc><w:tcPr><w:tcW w:w=\"2700\" w:type=\"dxa\"/></w:tcPr><w:p><w:r><w:t></w:t></w:r></w:p></w:tc><w:tc><w:tcPr><w:tcW w:w=\"2100\" w:type=\"dxa\"/></w:tcPr><w:p><w:r><w:t></w:t></w:r></w:p></w:tc><w:tc><w:tcPr><w:tcW w:w=\"2200\" w:type=\"dxa\"/></w:tcPr><w:p><w:r><w:t></w:t></w:r></w:p></w:tc></w:tr>");
        sb.append("</w:tbl>");

        sb.append("<w:p><w:pPr><w:spacing w:before=\"100\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"22\"/></w:rPr><w:t>7. Giam riêng:</w:t></w:r></w:p>");
        sb.append("<w:tbl><w:tblPr><w:tblW w:w=\"9700\" w:type=\"dxa\"/><w:tblBorders><w:top w:val=\"single\" w:sz=\"4\"/><w:left w:val=\"single\" w:sz=\"4\"/><w:bottom w:val=\"single\" w:sz=\"4\"/><w:right w:val=\"single\" w:sz=\"4\"/><w:insideH w:val=\"single\" w:sz=\"4\"/><w:insideV w:val=\"single\" w:sz=\"4\"/></w:tblBorders></w:tblPr>");
        sb.append("<w:tr><w:tc><w:tcPr><w:tcW w:w=\"2700\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"20\"/></w:rPr><w:t>Quyết định số/ngày</w:t></w:r></w:p></w:tc>");
        sb.append("<w:tc><w:tcPr><w:tcW w:w=\"3300\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"20\"/></w:rPr><w:t>Lý do giam riêng</w:t></w:r></w:p></w:tc>");
        sb.append("<w:tc><w:tcPr><w:tcW w:w=\"1600\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"20\"/></w:rPr><w:t>Thời gian</w:t></w:r></w:p></w:tc>");
        sb.append("<w:tc><w:tcPr><w:tcW w:w=\"2100\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"20\"/></w:rPr><w:t>QĐ tiến bộ số/ngày</w:t></w:r></w:p></w:tc></w:tr>");
        sb.append("<w:tr><w:trPr><w:trHeight w:val=\"650\"/></w:trPr><w:tc><w:tcPr><w:tcW w:w=\"2700\" w:type=\"dxa\"/></w:tcPr><w:p><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"20\"/></w:rPr><w:t>").append(safe(v, "giam_rieng")).append("</w:t></w:r></w:p></w:tc><w:tc><w:tcPr><w:tcW w:w=\"3300\" w:type=\"dxa\"/></w:tcPr><w:p><w:r><w:t></w:t></w:r></w:p></w:tc><w:tc><w:tcPr><w:tcW w:w=\"1600\" w:type=\"dxa\"/></w:tcPr><w:p><w:r><w:t></w:t></w:r></w:p></w:tc><w:tc><w:tcPr><w:tcW w:w=\"2100\" w:type=\"dxa\"/></w:tcPr><w:p><w:r><w:t></w:t></w:r></w:p></w:tc></w:tr>");
        sb.append("</w:tbl>");

        sb.append(docxBox("8. Phạm tội mới trong thời gian chấp hành án:", safe(v, "pham_toi_moi"), 1000));
        sb.append(docxBox("9. Phân loại quản chế:", safe(v, "phan_loai_quan_che"), 1000));
        sb.append("<w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"20\"/></w:rPr><w:t>- 7 -</w:t></w:r></w:p>");
        sb.append(pageBreak());

        // Trang 8
        sb.append("<w:p><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"26\"/></w:rPr><w:t>V. QUÁ TRÌNH CHẤP HÀNH ÁN PHẠT TÙ (TIẾP)</w:t></w:r></w:p>");
        sb.append(docxBox("10. Trích xuất:", safe(v, "trich_xuat"), 1200));
        sb.append(docxBox("11. Chuyển đội, Phân trại hoặc trại khác:", safe(v, "chuyen_doi_phan_trai"), 1200));
        sb.append(docxBox("12. Nhận xét đánh giá của cán bộ được giao phụ trách:", safe(v, "nhan_xet_can_bo"), 1600));
        sb.append(docxBox("13. Thông tin khác:", safe(v, "thong_tin_khac"), 1200));
        sb.append("<w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"20\"/></w:rPr><w:t>- 8 -</w:t></w:r></w:p>");
        sb.append(pageBreak());

        // =========================================================================
        // TRANG 9 & 10: VI. CÁN BỘ QUẢN GIÁO PHỤ TRÁCH TỔ, ĐỘI
        // =========================================================================
        sb.append("<w:p><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"26\"/></w:rPr><w:t>VI. CÁN BỘ QUẢN GIÁO PHỤ TRÁCH TỔ, ĐỘI</w:t></w:r></w:p>");

        String officerHeader = "<w:tbl><w:tblPr><w:tblW w:w=\"9700\" w:type=\"dxa\"/><w:tblBorders><w:top w:val=\"single\" w:sz=\"4\"/><w:left w:val=\"single\" w:sz=\"4\"/><w:bottom w:val=\"single\" w:sz=\"4\"/><w:right w:val=\"single\" w:sz=\"4\"/><w:insideH w:val=\"single\" w:sz=\"4\"/><w:insideV w:val=\"single\" w:sz=\"4\"/></w:tblBorders></w:tblPr>"
                + "<w:tr><w:tc><w:tcPr><w:tcW w:w=\"2100\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"22\"/></w:rPr><w:t>Từ ngày</w:t></w:r></w:p></w:tc>"
                + "<w:tc><w:tcPr><w:tcW w:w=\"2100\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"22\"/></w:rPr><w:t>Đến ngày</w:t></w:r></w:p></w:tc>"
                + "<w:tc><w:tcPr><w:tcW w:w=\"3400\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"22\"/></w:rPr><w:t>Họ tên cán bộ</w:t></w:r></w:p></w:tc>"
                + "<w:tc><w:tcPr><w:tcW w:w=\"2100\" w:type=\"dxa\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"22\"/></w:rPr><w:t>Ký xác nhận</w:t></w:r></w:p></w:tc></w:tr>";

        sb.append(officerHeader);

        for (int i = 1; i <= 8; i++) {
            if (i == 5) {
                sb.append("</w:tbl>");
                sb.append("<w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"20\"/></w:rPr><w:t>- 9 -</w:t></w:r></w:p>");
                sb.append(pageBreak());
                sb.append("<w:p><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"26\"/></w:rPr><w:t>VI. CÁN BỘ QUẢN GIÁO PHỤ TRÁCH TỔ, ĐỘI (TIẾP THEO)</w:t></w:r></w:p>");
                sb.append(officerHeader);
            }

            sb.append("<w:tr><w:trPr><w:trHeight w:val=\"1350\"/></w:trPr>");
            sb.append("<w:tc><w:tcPr><w:tcW w:w=\"2100\" w:type=\"dxa\"/><w:vAlign w:val=\"center\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"22\"/></w:rPr><w:t>").append(safe(v, "cb" + i + "_tu_ngay")).append("</w:t></w:r></w:p></w:tc>");
            sb.append("<w:tc><w:tcPr><w:tcW w:w=\"2100\" w:type=\"dxa\"/><w:vAlign w:val=\"center\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"22\"/></w:rPr><w:t>").append(safe(v, "cb" + i + "_den_ngay")).append("</w:t></w:r></w:p></w:tc>");
            sb.append("<w:tc><w:tcPr><w:tcW w:w=\"3400\" w:type=\"dxa\"/><w:vAlign w:val=\"center\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:b/><w:sz w:val=\"22\"/></w:rPr><w:t>").append(safe(v, "cb" + i + "_ho_ten")).append("</w:t></w:r></w:p></w:tc>");
            sb.append("<w:tc><w:tcPr><w:tcW w:w=\"2100\" w:type=\"dxa\"/><w:vAlign w:val=\"bottom\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:i/><w:sz w:val=\"18\"/></w:rPr><w:t>(Ký, họ tên)</w:t></w:r></w:p></w:tc></w:tr>");
        }
        sb.append("</w:tbl>");
        sb.append("<w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"20\"/></w:rPr><w:t>- 10 -</w:t></w:r></w:p>");

        sb.append(secPr);
        sb.append("</w:body></w:document>");
        return sb.toString();
    }

    // =========================================================
    // XUẤT PDF GIỮ NGUYÊN BẢN CŨ
    // =========================================================

    private void choosePdfFile() {
        JSONObject record = findRecordById(pendingPdfRecordId);
        String name = "PT78";

        if (record != null) {
            JSONObject data = record.optJSONObject("data");
            if (data != null) {
                String n = data.optString("ho_ten", "");
                if (!n.trim().isEmpty()) name = n.trim();
            }
        }

        name = name.replaceAll("[\\\\/:*?\"<>|]", "_");

        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.setType("application/pdf");
        intent.putExtra(Intent.EXTRA_TITLE, "PT78-" + name + ".pdf");
        launchExternalActivity(intent, REQ_PDF);
    }

    private static class PdfForm {
        static final int PAGE_W = 595;
        static final int PAGE_H = 842;

        final PdfDocument document;
        PdfDocument.Page page;
        Canvas canvas;
        final Paint line = new Paint();

        int pageNumber = 0;

        PdfForm(PdfDocument document) {
            this.document = document;
            line.setColor(Color.BLACK);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(0.7f);
            line.setAntiAlias(true);
        }

        void newPage() {
            pageNumber++;
            PdfDocument.PageInfo info = new PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNumber).create();
            page = document.startPage(info);
            canvas = page.getCanvas();
            canvas.drawColor(Color.WHITE);
        }

        void finishPage() {
            if (page == null) return;
            footer();
            document.finishPage(page);
            page = null;
            canvas = null;
        }

        void footer() {
            Paint p = textPaint(8, false);
            String s = "- " + pageNumber + " -";
            canvas.drawText(s, (PAGE_W - p.measureText(s)) / 2f, 826, p);
        }

        Paint textPaint(float size, boolean isBold) {
            Paint p = new Paint();
            p.setColor(Color.BLACK);
            p.setAntiAlias(true);
            p.setStyle(Paint.Style.FILL);
            p.setTextSize(size);
            p.setTypeface(isBold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            return p;
        }

        void t(String value, float x, float y, float size, boolean isBold) {
            if (value == null) value = "";
            canvas.drawText(value, x, y, textPaint(size, isBold));
        }

        void centered(String value, float cx, float y, float size, boolean isBold) {
            if (value == null) value = "";
            Paint p = textPaint(size, isBold);
            canvas.drawText(value, cx - p.measureText(value) / 2f, y, p);
        }

        void rect(float left, float top, float right, float bottom) {
            canvas.drawRect(left, top, right, bottom, line);
        }

        void line(float x1, float y1, float x2, float y2) {
            canvas.drawLine(x1, y1, x2, y2, line);
        }

        void outerFrame() {
            rect(22, 22, PAGE_W - 22, 812);
        }

        float wrapText(String value, float x, float y, float width, float size, boolean isBold, float lineHeight, float maxBottom) {
            if (value == null) value = "";
            value = value.replace("\r", "");
            Paint p = textPaint(size, isBold);
            String[] paragraphs = value.split("\n", -1);

            for (String paragraph : paragraphs) {
                if (paragraph.length() == 0) {
                    y += lineHeight;
                    continue;
                }
                String[] words = paragraph.split("\\s+");
                String current = "";

                for (String word : words) {
                    String candidate = current.isEmpty() ? word : current + " " + word;
                    if (p.measureText(candidate) <= width) {
                        current = candidate;
                    } else {
                        if (!current.isEmpty()) {
                            if (y <= maxBottom) canvas.drawText(current, x, y, p);
                            y += lineHeight;
                        }
                        current = word;
                    }
                    if (y > maxBottom) return y;
                }

                if (!current.isEmpty()) {
                    if (y <= maxBottom) canvas.drawText(current, x, y, p);
                    y += lineHeight;
                }
            }
            return y;
        }

        void field(String label, String value, float x, float y, float w, float h) {
            rect(x, y, x + w, y + h);
            t(label, x + 4, y + 11, 7.5f, true);
            wrapText(value, x + 4, y + 24, w - 8, 8.5f, false, 10, y + h - 4);
        }

        void ruledBox(String label, String value, float x, float y, float w, float h) {
            rect(x, y, x + w, y + h);
            t(label, x + 5, y + 12, 8, true);
            float first = y + 26;
            float row = 17;
            for (float yy = first; yy < y + h - 3; yy += row) {
                line(x + 3, yy, x + w - 3, yy);
            }
            wrapText(value, x + 5, y + 38, w - 10, 8, false, 10, y + h - 5);
        }

        void header(String section, String title) {
            t("CỤC C10", 34, 38, 8, true);
            t("TRẠI GIAM THỦ ĐỨC", 34, 50, 8, true);
            centered("PHIẾU THEO DÕI QUÁ TRÌNH CHẤP HÀNH ÁN PHẠT TÙ", PAGE_W / 2f, 39, 10, true);
            centered("CỦA PHẠM NHÂN", PAGE_W / 2f, 52, 10, true);
            t(section, 34, 70, 9, true);
            t(title, 34, 83, 9, true);
        }

        void tableHeader(String[] labels, float[] widths, float x, float y, float h) {
            float xx = x;
            for (int i = 0; i < labels.length; i++) {
                float w = widths[i];
                rect(xx, y, xx + w, y + h);
                wrapText(labels[i], xx + 3, y + 12, w - 6, 7.2f, true, 9, y + h - 3);
                xx += w;
            }
        }

        void tableRow(String[] values, float[] widths, float x, float y, float h) {
            float xx = x;
            for (int i = 0; i < values.length; i++) {
                float w = widths[i];
                rect(xx, y, xx + w, y + h);
                wrapText(values[i], xx + 3, y + 12, w - 6, 7.5f, false, 9, y + h - 3);
                xx += w;
            }
        }
    }

    private void drawPdfPage1(PdfForm p, JSONObject d) {
        p.newPage();
        p.outerFrame();
        p.t("CỤC C10", 38, 43, 9, true);
        p.t("TRẠI GIAM THỦ ĐỨC", 38, 56, 9, true);
        p.centered("PHIẾU THEO DÕI QUÁ TRÌNH", PdfForm.PAGE_W / 2f, 44, 12, true);
        p.centered("CHẤP HÀNH ÁN PHẠT TÙ CỦA PHẠM NHÂN", PdfForm.PAGE_W / 2f, 61, 12, true);
        p.centered("Mẫu PT78", PdfForm.PAGE_W / 2f, 79, 9, false);
        p.t("BH theo TT số 74/2026/TT-BCA", 38, 98, 7.5f, false);
        p.t("Ngày 01/06/2026", 430, 98, 7.5f, false);

        float x = 38;
        float w = 519;
        p.field("Họ và tên phạm nhân", d.optString("ho_ten", ""), x, 125, w, 44);
        p.field("Ngày sinh", d.optString("ngay_sinh", ""), x, 175, 170, 43);
        p.field("Nơi ĐKTT", d.optString("noi_dktt", ""), x + 178, 175, w - 178, 43);
        p.field("Tội danh", d.optString("toi_danh", ""), x, 225, w, 50);
        p.field("Ngày bắt", d.optString("ngay_bat", ""), x, 285, 170, 43);
        p.field("Án phạt", d.optString("an_phat", ""), x + 178, 285, w - 178, 43);
        p.field("Sử dụng từ ngày", d.optString("su_dung_tu_ngay", ""), x, 335, 255, 43);
        p.field("Đến ngày", d.optString("den_ngay", ""), x + 263, 335, w - 263, 43);

        p.t("Ghi chú sử dụng hồ sơ:", 38, 420, 9, true);
        p.ruledBox("", "", 38, 430, w, 180);
        p.centered("PHIẾU PT78", PdfForm.PAGE_W / 2f, 680, 14, true);
        p.centered("Hồ sơ theo dõi quá trình chấp hành án phạt tù", PdfForm.PAGE_W / 2f, 698, 9, false);
        p.finishPage();
    }

    private void drawPdfPage2(PdfForm p, JSONObject d) {
        p.newPage();
        p.outerFrame();
        p.header("I.", "SƠ LƯỢC LÝ LỊCH");

        float x = 30;
        float y = 92;
        float w = 535;

        p.field("SHSPN", d.optString("shspn", ""), x, y, 150, 38);
        p.field("Họ tên", d.optString("ly_lich_ho_ten", ""), x + 155, y, 225, 38);
        p.field("Ngày sinh", d.optString("ly_lich_ngay_sinh", ""), x + 385, y, 150, 38);

        y += 44;
        p.field("Họ tên khác", d.optString("ho_ten_khac", ""), x, y, 260, 38);
        p.field("Quê quán", d.optString("que_quan", ""), x + 265, y, 270, 38);

        y += 44;
        p.field("Nơi thường trú", d.optString("noi_thuong_tru", ""), x, y, w, 40);

        y += 46;
        p.field("CCCD/CC/Hộ chiếu", d.optString("cccd", ""), x, y, 240, 38);
        p.field("Ngày cấp", d.optString("cccd_ngay_cap", ""), x + 245, y, 130, 38);
        p.field("Nơi cấp", d.optString("cccd_noi_cap", ""), x + 380, y, 155, 38);

        y += 44;
        p.field("Dân tộc", d.optString("dan_toc", ""), x, y, 125, 38);
        p.field("Quốc tịch", d.optString("quoc_tich", ""), x + 130, y, 135, 38);
        p.field("Tôn giáo", d.optString("ton_giao", ""), x + 270, y, 130, 38);
        p.field("Trình độ học vấn", d.optString("trinh_do_hoc_van", ""), x + 405, y, 130, 38);

        y += 44;
        p.field("Tội danh", d.optString("ly_lich_toi_danh", ""), x, y, 275, 38);
        p.field("Ngày bắt", d.optString("ly_lich_ngay_bat", ""), x + 280, y, 125, 38);
        p.field("Án phạt", d.optString("ly_lich_an_phat", ""), x + 410, y, 125, 38);

        y += 44;
        p.field("Ngày đến trại", d.optString("ngay_den_trai", ""), x, y, 150, 38);
        p.field("Bản án/Quyết định số", d.optString("ban_an_so", ""), x + 155, y, 190, 38);
        p.field("Ngày", d.optString("ban_an_ngay", ""), x + 350, y, 85, 38);
        p.field("TAND", d.optString("ban_an_tand", ""), x + 440, y, 95, 38);

        y += 44;
        p.field("Quyết định T.H.A phạt tù số", d.optString("tha_phat_tu_so", ""), x, y, 225, 38);
        p.field("Ngày", d.optString("tha_phat_tu_ngay", ""), x + 230, y, 120, 38);
        p.field("TAND", d.optString("tha_phat_tu_tand", ""), x + 355, y, 180, 38);

        y += 44;
        p.ruledBox("Thời gian tạm giữ/tạm giam", d.optString("tam_giu_tam_giam", ""), x, y, w, 55);

        y += 61;
        p.ruledBox("Hành vi phạm tội trong thời gian tạm giữ/tạm giam", d.optString("hanh_vi_trong_tam_giam", ""), x, y, w, 58);

        y += 64;
        p.field("Bắt buộc chữa bệnh", d.optString("bat_buoc_chua_benh", ""), x, y, 250, 40);
        p.field("Bỏ trốn/vi phạm nội quy cơ sở bắt buộc chữa bệnh", d.optString("bo_tron_chua_benh", ""), x + 255, y, 280, 40);

        y += 46;
        p.field("Tiền án", d.optString("tien_an", ""), x, y, 175, 38);
        p.field("Tiền sự", d.optString("tien_su", ""), x + 180, y, 175, 38);
        p.field("Tiền sử ma túy", d.optString("tien_su_ma_tuy", ""), x + 360, y, 175, 38);

        y += 44;
        p.field("Tiền sử bệnh tật", d.optString("tien_su_benh_tat", ""), x, y, 175, 38);
        p.field("Trốn trại", d.optString("tron_trai", ""), x + 180, y, 175, 38);
        p.field("Bắt lại/đầu thú", d.optString("bat_lai_dau_thu", ""), x + 360, y, 175, 38);

        p.finishPage();
    }

    private void drawPdfPage3(PdfForm p, JSONObject d) {
        p.newPage();
        p.outerFrame();
        p.header("", "HÌNH PHẠT BỔ SUNG");

        float x = 30;
        float y = 92;
        float w = 535;

        String[] headers = {"Nội dung", "Số tiền / nghĩa vụ", "Đã thực hiện", "Chưa thực hiện"};
        float[] widths = {175, 130, 115, 115};

        p.tableHeader(headers, widths, x, y, 35);
        y += 35;

        String[][] rows = {
                {"Phạt tiền", d.optString("phat_tien", ""), d.optString("phat_tien_da_thuc_hien", ""), d.optString("phat_tien_chua_thuc_hien", "")},
                {"Bồi thường thiệt hại", d.optString("boi_thuong", ""), d.optString("boi_thuong_da", ""), d.optString("boi_thuong_chua", "")},
                {"Nghĩa vụ trả lại tài sản", d.optString("tra_lai_tai_san", ""), d.optString("tra_lai_tai_san_da", ""), d.optString("tra_lai_tai_san_chua", "")},
                {"Nghĩa vụ trả lại tài sản khác", d.optString("tra_lai_tai_san_khac", ""), d.optString("tai_san_khac_da", ""), d.optString("tai_san_khac_chua", "")},
                {"Án phí hình sự", d.optString("an_phi_hinh_su", ""), d.optString("an_phi_hinh_su_da", ""), d.optString("an_phi_hinh_su_chua", "")},
                {"Án phí dân sự", d.optString("an_phi_dan_su", ""), d.optString("an_phi_dan_su_da", ""), d.optString("an_phi_dan_su_chua")}
        };

        for (String[] row : rows) {
            p.tableRow(row, widths, x, y, 48);
            y += 48;
        }

        p.ruledBox("Hình phạt bổ sung khác", d.optString("hinh_phat_bo_sung_khac", ""), x, y + 10, w, 82);
        p.t("II. TÓM TẮT HÀNH VI PHẠM TỘI", x, y + 112, 10, true);
        p.ruledBox("", d.optString("tom_tat_hanh_vi", ""), x, y + 120, w, 315);

        p.finishPage();
    }

    private void drawPdfPage4(PdfForm p, JSONObject d) {
        p.newPage();
        p.outerFrame();
        p.header("III.", "QUAN HỆ GIA ĐÌNH");

        float x = 30;
        float y = 92;
        float w = 535;

        String[] headers = {"Quan hệ", "Họ tên", "Năm sinh", "Nguyên quán", "Nơi ĐKTT", "Chỗ ở hiện tại", "Nghề nghiệp"};
        float[] widths = {55, 105, 55, 85, 80, 90, 65};

        p.tableHeader(headers, widths, x, y, 45);
        y += 45;

        String[][] rows = {
                {"Bố", d.optString("bo_ho_ten", ""), d.optString("bo_nam_sinh", ""), d.optString("bo_nguyen_quan", ""), d.optString("bo_noi_dktt", ""), d.optString("bo_cho_o", ""), d.optString("bo_nghe_nghiep", "")},
                {"Mẹ", d.optString("me_ho_ten", ""), d.optString("me_nam_sinh", ""), d.optString("me_nguyen_quan", ""), d.optString("me_noi_dktt", ""), d.optString("me_cho_o", ""), d.optString("me_nghe_nghiep", "")},
                {"Vợ/chồng", d.optString("vo_chong_ho_ten", ""), d.optString("vo_chong_nam_sinh", ""), d.optString("vo_chong_nguyen_quan", ""), "", d.optString("vo_chong_cho_o", ""), d.optString("vo_chong_nghe_nghiep")}
        };

        for (String[] row : rows) {
            p.tableRow(row, widths, x, y, 70);
            y += 70;
        }

        p.ruledBox("Các con", d.optString("cac_con", ""), x, y + 8, w, 115);
        y += 127;
        p.ruledBox("Anh, chị, em", d.optString("anh_chi_em", ""), x, y, w, 115);
        y += 127;
        p.ruledBox("Bố, mẹ, con nuôi", d.optString("bo_me_con_nuoi", ""), x, y, w, 115);

        p.finishPage();
    }

    private void drawPdfPage5(PdfForm p, JSONObject d) {
        p.newPage();
        p.outerFrame();
        p.header("IV.", "QUAN HỆ XÃ HỘI");

        p.ruledBox("Ghi rõ họ tên, năm sinh, quê quán, trú quán, chỗ ở hiện tại, nghề nghiệp của từng người", d.optString("quan_he_xa_hoi", ""), 30, 92, 535, 175);
        p.t("V. QUÁ TRÌNH CHẤP HÀNH ÁN PHẠT TÙ", 30, 290, 10, true);
        p.t("1. Xếp loại chấp hành án phạt tù", 30, 307, 9, true);

        float x = 30;
        float y = 320;
        float[] widths = {48, 30, 30, 38, 30, 30, 30, 38, 30, 30, 30, 38, 30, 30, 30, 38, 30};
        String[] months = {"Năm", "12", "1", "2", "QI", "3", "4", "5", "QII", "6", "7", "8", "QIII", "9", "10", "11", "QIV"};

        p.tableHeader(months, widths, x, y, 36);
        y += 36;

        for (int r = 0; r < 7; r++) {
            String[] values = new String[17];
            values[0] = r < 5 ? String.valueOf(2025 + r) : "";
            if (r < 5) {
                int displayYear = 2025 + r;
                values[1] = monthRatingSymbol(d, displayYear - 1, 12);
                values[2] = monthRatingSymbol(d, displayYear, 1);
                values[3] = monthRatingSymbol(d, displayYear, 2);
                values[4] = quarterRatingSymbol(d, String.valueOf(displayYear), 1);
                values[5] = monthRatingSymbol(d, displayYear, 3);
                values[6] = monthRatingSymbol(d, displayYear, 4);
                values[7] = monthRatingSymbol(d, displayYear, 5);
                values[8] = quarterRatingSymbol(d, String.valueOf(displayYear), 2);
                values[9] = monthRatingSymbol(d, displayYear, 6);
                values[10] = monthRatingSymbol(d, displayYear, 7);
                values[11] = monthRatingSymbol(d, displayYear, 8);
                values[12] = quarterRatingSymbol(d, String.valueOf(displayYear), 3);
                values[13] = monthRatingSymbol(d, displayYear, 9);
                values[14] = monthRatingSymbol(d, displayYear, 10);
                values[15] = monthRatingSymbol(d, displayYear, 11);
                values[16] = quarterRatingSymbol(d, String.valueOf(displayYear), 4);
            } else {
                for (int i = 1; i < values.length; i++) values[i] = "";
            }
            p.tableRow(values, widths, x, y, 40);
            y += 40;
        }

        p.ruledBox("Thông tin xếp loại bổ sung / ghi chú", d.optString("xep_loai_chap_hanh", ""), 30, y + 8, 535, 135);
        p.finishPage();
    }

    private void drawPdfPage6(PdfForm p, JSONObject d) {
        p.newPage();
        p.outerFrame();
        p.header("V.", "QUÁ TRÌNH CHẤP HÀNH ÁN PHẠT TÙ");

        float x = 30;
        float w = 535;
        p.t("2. Giảm thời hạn chấp hành án phạt tù", x, 96, 9, true);

        float[] widths1 = {45, 75, 150, 150, 115};
        p.tableHeader(new String[]{"Năm", "Mức giảm", "Quyết định số.../ngày/tháng/năm", "Tòa ra quyết định", "Ghi chú"}, widths1, x, 106, 40);

        JSONArray pdfRedDecisions = parseReductionDecisions(d.optString("quyet_dinh_giam_an_json", ""));
        int maxPdfRows = Math.max(3, pdfRedDecisions.length());
        for (int i = 0; i < Math.min(3, maxPdfRows); i++) {
            JSONObject dec = i < pdfRedDecisions.length() ? pdfRedDecisions.optJSONObject(i) : null;
            if (dec != null) {
                String ngayBh = dec.optString("ngay_ban_hanh", "");
                String namQd = ngayBh.length() >= 4 ? ngayBh.substring(ngayBh.length() - 4) : "";
                String soVaNgay = dec.optString("so_quyet_dinh", "") + (ngayBh.isEmpty() ? "" : " ngày " + ngayBh);
                p.tableRow(new String[]{namQd, dec.optString("thoi_gian_giam", ""), soVaNgay, "TAND", dec.optString("can_cu", "")}, widths1, x, 146 + i * 46, 46);
            } else {
                p.tableRow(new String[]{"", "", i == 0 ? d.optString("giam_thoi_han", "") : "", "", ""}, widths1, x, 146 + i * 46, 46);
            }
        }

        p.ruledBox("3. Tạm đình chỉ chấp hành án phạt tù", d.optString("tam_dinh_chi", ""), x, 295, w, 105);
        p.ruledBox("4. Tha tù trước thời hạn có điều kiện", d.optString("tha_tu_truoc_thoi_han", ""), x, 412, w, 105);
        p.t("5. Khen thưởng", x, 544, 9, true);

        float[] widths2 = {150, 155, 125, 105};
        p.tableHeader(new String[]{"Quyết định số....... ngày/tháng/năm", "Nội dung khen thưởng", "Hình thức khen thưởng", "Ghi chú"}, widths2, x, 553, 42);
        p.tableRow(new String[]{d.optString("khen_thuong", ""), "", "", ""}, widths2, x, 595, 90);
        p.tableRow(new String[]{"", "", "", ""}, widths2, x, 685, 90);

        p.finishPage();
    }

    private void drawPdfPage7(PdfForm p, JSONObject d) {
        p.newPage();
        p.outerFrame();
        p.header("V.", "QUÁ TRÌNH CHẤP HÀNH ÁN PHẠT TÙ");

        float x = 30;
        float w = 535;
        p.t("6. Kỷ luật (ghi rõ các lần, hành vi vi phạm, hình thức kỷ luật)", x, 96, 9, true);

        float[] kWidths = {135, 140, 120, 140};
        p.tableHeader(new String[]{"Quyết định số....., Ngày/tháng/năm", "Nội dung vi phạm", "Hình thức kỷ luật", "Quyết định công nhận tiến bộ số........., ngày/tháng/năm"}, kWidths, x, 105, 45);
        p.tableRow(new String[]{d.optString("ky_luat", ""), "", "", ""}, kWidths, x, 150, 85);
        p.tableRow(new String[]{"", "", "", ""}, kWidths, x, 235, 75);

        p.t("7. Giam riêng (ghi rõ các lần, lý do, thời gian)", x, 333, 9, true);
        float[] gWidths = {140, 170, 75, 150};
        p.tableHeader(new String[]{"Quyết định số..., ngày/tháng/năm", "Lý do", "Thời gian", "Quyết định công nhận tiến bộ số...., ngày/tháng/năm"}, gWidths, x, 342, 45);
        p.tableRow(new String[]{d.optString("giam_rieng", ""), "", "", ""}, gWidths, x, 387, 85);

        p.t("8. Phạm tội mới trong thời gian chấp hành án (ghi rõ tội gì, mức án):", x, 493, 9, true);
        p.ruledBox("", d.optString("pham_toi_moi", ""), x, 502, w, 115);

        p.t("9. Phân loại quản chế (ghi rõ ngày, tháng, năm phân loại gì; ngày, tháng, năm từng nâng hạ loại):", x, 640, 8.5f, true);
        p.ruledBox("", d.optString("phan_loai_quan_che", ""), x, 648, w, 120);

        p.finishPage();
    }

    private void drawPdfPage8(PdfForm p, JSONObject d) {
        p.newPage();
        p.outerFrame();
        p.header("V.", "QUÁ TRÌNH CHẤP HÀNH ÁN PHẠT TÙ");

        float x = 30;
        float w = 535;
        p.t("10. Trích xuất (ghi rõ ngày, tháng, năm trích xuất, trả trích xuất, lý do trích xuất, cơ quan trích xuất):", x, 96, 8.5f, true);
        p.ruledBox("", d.optString("trich_xuat", ""), x, 104, w, 105);

        p.t("11. Chuyển đội, Phân trại hoặc trại khác: (ghi rõ ngày, tháng, năm, chuyển từ đâu đến đâu; lý do):", x, 230, 8.5f, true);
        p.ruledBox("", d.optString("chuyen_doi_phan_trai", ""), x, 238, w, 105);

        p.t("12. Nhận xét đánh giá của cán bộ được giao phụ trách về ý thức, thái độ chấp hành các quy định của phạm nhân và những điều cần lưu ý trước khi chuyển tổ, đội, chuyển phân trại, trại khác:", x, 365, 8.2f, true);
        p.ruledBox("", d.optString("nhan_xet_can_bo", ""), x, 378, w, 175);

        p.t("13. Thông tin khác:", x, 577, 9, true);
        p.ruledBox("", d.optString("thong_tin_khac", ""), x, 587, w, 185);

        p.finishPage();
    }

    private void drawOfficerPage(PdfForm p, JSONObject d, int startIndex, int endIndex, int pageNo) {
        p.newPage();
        p.outerFrame();
        p.header("VI.", "CÁN BỘ QUẢN GIÁO PHỤ TRÁCH TỔ, ĐỘI");

        float x = 30;
        float w = 535;
        float y = 95;

        for (int i = startIndex; i <= endIndex; i++) {
            p.t("Cán bộ " + i, x, y, 9, true);
            p.field("Từ ngày", d.optString("cb" + i + "_tu_ngay", ""), x, y + 8, 165, 40);
            p.field("Đến ngày", d.optString("cb" + i + "_den_ngay", ""), x + 175, y + 8, 165, 40);
            p.field("Họ tên cán bộ", d.optString("cb" + i + "_ho_ten", ""), x + 350, y + 8, 185, 40);

            p.line(x, y + 68, x + w, y + 68);
            p.t("Chữ ký", x + 20, y + 88, 8, false);
            p.t("Họ tên", x + 365, y + 88, 8, false);

            y += 165;
        }

        p.finishPage();
    }

    private void writePdf(Uri uri, String recordId) {
        PdfDocument document = new PdfDocument();
        try {
            JSONObject record = findRecordById(recordId);
            if (record == null) throw new Exception("Không tìm thấy hồ sơ.");

            JSONObject d = record.optJSONObject("data");
            if (d == null) d = new JSONObject();

            PdfForm p = new PdfForm(document);

            drawPdfPage1(p, d);
            drawPdfPage2(p, d);
            drawPdfPage3(p, d);
            drawPdfPage4(p, d);
            drawPdfPage5(p, d);
            drawPdfPage6(p, d);
            drawPdfPage7(p, d);
            drawPdfPage8(p, d);
            drawOfficerPage(p, d, 1, 4, 9);
            drawOfficerPage(p, d, 5, 8, 10);

            OutputStream out = getContentResolver().openOutputStream(uri);
            if (out == null) throw new Exception("Không mở được tệp PDF.");

            document.writeTo(out);
            out.flush();
            out.close();

            showMessage("Đã tạo PDF PT78 gồm 10 trang.");

        } catch (Exception e) {
            showMessage("Xuất PDF lỗi: " + e.getMessage());
        } finally {
            document.close();
        }
    }

    // =========================================================
    // ACTIVITY RESULT & BACK
    // =========================================================

    private void launchExternalActivity(Intent intent, int requestCode) {
        // Trình chọn tệp làm Activity hiện tại mất foreground. Giữ phiên mở khóa
        // trong thời gian ngắn này để không khóa nhầm khi người dùng đang chọn tệp.
        suppressAutoLock = true;
        try {
            startActivityForResult(intent, requestCode);
        } catch (RuntimeException e) {
            suppressAutoLock = false;
            throw e;
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        // Luôn trả lại cơ chế tự khóa, kể cả khi người dùng bấm Hủy trong trình chọn tệp.
        suppressAutoLock = false;

        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;

        Uri uri = data.getData();

        if (requestCode == REQ_BACKUP) {
            writeBackup(uri);
        } else if (requestCode == REQ_RESTORE) {
            restoreFromUri(uri);
        } else if (requestCode == REQ_PDF) {
            if (pendingPdfRecordId == null || pendingPdfRecordId.isEmpty()) {
                showMessage("Chưa chọn hồ sơ.");
                return;
            }
            writePdf(uri, pendingPdfRecordId);
        } else if (requestCode == REQ_DOCX) {
            if (pendingDocxRecordId == null || pendingDocxRecordId.isEmpty()) {
                showMessage("Chưa chọn hồ sơ.");
                return;
            }
            if ("__ALL__".equals(pendingDocxRecordId) || "__SELECTED__".equals(pendingDocxRecordId)) {
                writeDocxAll(uri);
                pendingDocxIds.clear();
            } else {
                writeDocx(uri, pendingDocxRecordId);
            }
        } else if (requestCode == REQ_EXCEL) {
            writeExcel(uri, pendingExcelRecordId);
            pendingExcelIds.clear();
        } else if (requestCode == REQ_IMPORT_FILE) {
            handleImportedFileUri(uri);
        }
    }

    @Override
    public void onBackPressed() {
        // Không cho phím Back đưa người dùng vượt qua màn hình khóa.
        if (hasPin() && !sessionUnlocked) {
            showUnlock();
            return;
        }

        View current = ((ViewGroup) findViewById(android.R.id.content)).getChildAt(0);
        if (current == homeView) {
            super.onBackPressed();
        } else if (current == formView) {
            new AlertDialog.Builder(this)
                    .setMessage("Bỏ các thay đổi chưa lưu?")
                    .setNegativeButton("Ở LẠI", null)
                    .setPositiveButton("BỎ", (dialog, which) -> showHome())
                    .show();
        } else {
            activeListFilter = "";
            showHome();
        }
    }

    // =========================================================
    // NÂNG CẤP NGHIỆP VỤ QUẢN GIÁO & TIỆN ÍCH NHẬP LIỆU
    // =========================================================

    private void addDateField(String key, String label, String value) {
        TextView labelView = new TextView(this);
        labelView.setText(label);
        labelView.setTextSize(14);
        labelView.setTypeface(Typeface.DEFAULT_BOLD);
        labelView.setPadding(0, dp(8), 0, dp(2));
        formContainer.addView(labelView);

        EditText edit = new EditText(this);
        edit.setText(value == null ? "" : value);
        edit.setHint("dd/MM/yyyy (Nhấn giữ để mở lịch hoặc nhập tay)");
        edit.setTextSize(15);
        edit.setPadding(dp(10), dp(8), dp(10), dp(8));
        edit.setBackgroundColor(Color.rgb(248, 248, 248));
        edit.setMinHeight(dp(52));
        edit.setInputType(InputType.TYPE_CLASS_DATETIME | InputType.TYPE_DATETIME_VARIATION_DATE);

        edit.setOnLongClickListener(v -> {
            java.util.Calendar cal = java.util.Calendar.getInstance();
            Date existing = parseFlexibleDate(edit.getText().toString());
            if (existing != null) cal.setTime(existing);
            new android.app.DatePickerDialog(this, (view, y, m, d) ->
                    edit.setText(String.format(Locale.US, "%02d/%02d/%04d", d, m + 1, y)),
                    cal.get(java.util.Calendar.YEAR),
                    cal.get(java.util.Calendar.MONTH),
                    cal.get(java.util.Calendar.DAY_OF_MONTH)).show();
            return true;
        });

        formContainer.addView(edit, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        fields.add(edit);
        fieldKeys.add(key);
    }

    private void addPlqcChoiceField(String key, String label, String value) {
        TextView labelView = new TextView(this);
        labelView.setText(label);
        labelView.setTextSize(14);
        labelView.setTypeface(Typeface.DEFAULT_BOLD);
        labelView.setPadding(0, dp(8), 0, dp(2));
        formContainer.addView(labelView);

        final EditText choice = new EditText(this);
        choice.setText(value == null || value.trim().isEmpty() ? "B1" : value.trim());
        choice.setHint("Chạm để chọn mức PLQC hiện tại");
        choice.setTextSize(15);
        choice.setPadding(dp(12), dp(8), dp(12), dp(8));
        choice.setBackgroundColor(Color.rgb(248, 248, 248));
        choice.setMinHeight(dp(52));
        choice.setFocusable(false);
        choice.setClickable(true);

        final String[] levels = {"A — Nghiêm ngặt", "B1 — Quản lý chặt", "B2 — Quản lý thông thường", "C — Nới lỏng / Tự giác"};
        final String[] codes = {"A", "B1", "B2", "C"};

        choice.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Chọn Phân loại quản chế (PLQC)")
                .setItems(levels, (dialog, which) -> choice.setText(codes[which]))
                .show());

        formContainer.addView(choice, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        fields.add(choice);
        fieldKeys.add(key);
    }

    private void duplicateRecord(String recordId) {
        try {
            JSONObject original = findRecordById(recordId);
            if (original == null) {
                showMessage("Không tìm thấy hồ sơ gốc để nhân bản.");
                return;
            }
            JSONObject origData = original.optJSONObject("data");
            JSONObject copyData = origData == null ? new JSONObject() : new JSONObject(origData.toString());
            String oldName = copyData.optString("ho_ten", original.optString("name", ""));
            copyData.put("ho_ten", oldName + " (Bản sao)");
            copyData.put("ly_lich_ho_ten", oldName + " (Bản sao)");
            copyData.put("shspn", "");
            copyData.put("cccd", "");

            JSONObject newRec = new JSONObject();
            String newId = new SimpleDateFormat("yyyyMMddHHmmssSSS", Locale.US).format(new Date());
            newRec.put("id", newId);
            newRec.put("name", copyData.optString("ho_ten"));
            newRec.put("data", copyData);
            newRec.put("updated", new SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(new Date()));

            JSONArray records = getRecords();
            records.put(newRec);
            saveRecordsToSqlite(records);
            prefs.edit().putString(RECORDS, records.toString()).commit();
            showMessage("Đã nhân bản hồ sơ. Đang mở để chỉnh sửa thông tin cá nhân...");
            showForm(newId);
        } catch (Exception e) {
            showMessage("Lỗi nhân bản hồ sơ: " + e.getMessage());
        }
    }

    // =========================================================
    // BỘ QUY TẮC SÀNG LỌC GIẢM ÁN, TTCTH & KỶ LUẬT
    // Căn cứ: BLHS (Điều 63, 64, 66, 105, 106), NQ 03/2024/NQ-HĐTP (Điều 5, 6),
    // NQ 01/2018/NQ-HĐTP (Điều 2, 3, 4), NĐ 170/2026/NĐ-CP (Điều 21-33, 45)
    // =========================================================

    private int countPriorConvictions(String tienAnText) {
        if (tienAnText == null) return 0;
        String t = tienAnText.trim().toLowerCase(Locale.ROOT);
        if (!hasContent(t)) return 0;
        java.util.regex.Matcher mNum = java.util.regex.Pattern.compile("(\\d+)\\s*(?:tiền án|lần)").matcher(t);
        if (mNum.find()) {
            try { return Integer.parseInt(mNum.group(1)); } catch (Exception ignored) {}
        }
        String[] parts = t.split("[;\\n]+");
        int count = 0;
        for (String p : parts) {
            if (!p.trim().isEmpty()) count++;
        }
        return Math.max(1, count);
    }

    /**
     * Số quý xếp loại Khá/Tốt liên tục liền kề thời điểm xét giảm lần đầu
     * (Điều 5 Khoản 1 Điểm b NQ 03/2024/NQ-HĐTP & Bảng hướng dẫn)
     */
    private int baseConsecutiveQuartersForReduction(double totalMonths, boolean isLifeFromDeath, boolean isLife) {
        if (isLifeFromDeath) return 20;      // Chung thân giảm từ tử hình: 20 quý
        if (isLife) return 16;               // Chung thân: 16 quý
        if (totalMonths > 240.0) return 14;  // Trên 20 năm đến 30 năm: 14 quý
        if (totalMonths > 180.0) return 12;  // Trên 15 năm đến 20 năm: 12 quý
        if (totalMonths > 120.0) return 8;   // Trên 10 năm đến 15 năm: 08 quý
        if (totalMonths > 60.0) return 4;    // Trên 5 năm đến 10 năm: 04 quý
        if (totalMonths > 36.0) return 2;    // Trên 3 năm đến 5 năm: 02 quý
        return 1;                            // Từ 3 năm trở xuống: 01 quý (hoặc 03 tháng Khá liền kề)
    }

    /**
     * Tổng số quý Khá/Tốt trong trường hợp xếp loại Khá KHÔNG liên tục
     * (Điều 5 Khoản 5 NQ 03/2024/NQ-HĐTP & Bảng hướng dẫn):
     * - Trên 10 năm (kể cả chung thân): Tổng nhiều hơn mức chuẩn >= 02 quý, và có ít nhất 04 quý Khá liền kề thời điểm xét giảm
     * - Trên 5 năm đến 10 năm: Tổng >= 05 quý Khá (nhiều hơn chuẩn 01 quý), và có ít nhất 02 quý Khá liền kề thời điểm xét giảm
     */
    private int requiredTotalQuartersNonContinuous(double totalMonths, boolean isLifeFromDeath, boolean isLife, int priorCount) {
        int base = baseConsecutiveQuartersForReduction(totalMonths, isLifeFromDeath, isLife);
        int priorExtra = priorCount > 0 ? ((totalMonths > 36.0) ? priorCount * 2 : priorCount) : 0;
        if (isLife || isLifeFromDeath || totalMonths > 120.0) {
            return base + 2 + priorExtra;
        }
        if (totalMonths > 60.0) {
            return base + 1 + priorExtra; // 4 + 1 = 5 quý
        }
        return base + priorExtra;
    }

    /**
     * Số quý Khá/Tốt liên tục liền kề thời điểm xét giảm (đã tính đủ các trường hợp đặc biệt,
     * dưới 18 tuổi, tiền án, giảm lần tiếp theo và kỷ luật theo Điều 5 & Điều 6 NQ 03/2024/NQ-HĐTP)
     */
    private int requiredConsecutiveQuartersForReduction(double totalMonths, boolean isLifeFromDeath, boolean isLife,
                                                        int priorCount, int disciplineLevel,
                                                        boolean isSubsequentReduction, boolean isSpecialOrUnder18) {
        // Khoản 7 Điều 5 NQ 03/2024: Đã được giảm thời hạn chấp hành án phạt tù:
        // Giảm đúng đợt thì liên tục Khá trở lên; giảm không liên tục cần tổng 04 quý Khá (trong đó có ít nhất 02 quý liền kề)
        if (isSubsequentReduction) {
            int req = 2;
            if (disciplineLevel == 2) req = Math.max(req, 5);
            else if (disciplineLevel == 1) req = Math.max(req, 4);
            return req;
        }

        int q = baseConsecutiveQuartersForReduction(totalMonths, isLifeFromDeath, isLife);

        // Khoản 4 Điều 5 & Khoản 1 Điều 6 NQ 03/2024: Trường hợp đặc biệt hoặc Người dưới 18 tuổi phạm tội:
        // - Trên 15 năm: được thiếu 04 quý Khá đầu tiên
        // - Trên 5 năm đến 15 năm: được thiếu 02 quý Khá đầu tiên
        // - Trên 3 năm đến 5 năm: được thiếu 01 quý Khá đầu tiên
        // - Từ 3 năm trở xuống: nhận xét "Chấp hành nghiêm chỉnh nội quy cơ sở giam giữ" (0 quý)
        if (isSpecialOrUnder18 && !isLife && !isLifeFromDeath) {
            if (totalMonths > 180.0) q = Math.max(0, q - 4);
            else if (totalMonths > 60.0) q = Math.max(0, q - 2);
            else if (totalMonths > 36.0) q = Math.max(0, q - 1);
            else q = 0;
        }

        // Khoản 6 Điều 5 NQ 03/2024: Có tiền án: trên 3 năm mỗi tiền án +02 quý; từ 3 năm trở xuống mỗi tiền án +01 quý
        if (priorCount > 0) {
            q += (totalMonths > 36.0) ? (priorCount * 2) : priorCount;
        }

        // Khoản 8 Điều 5 NQ 03/2024: Kỷ luật sau khi công nhận tiến bộ:
        // Cảnh cáo hoặc 02 lần khiển trách -> tối thiểu 04 quý liền kề; Giam tại buồng kỷ luật -> tối thiểu 05 quý liền kề
        if (disciplineLevel == 1) q = Math.max(q, 4);
        if (disciplineLevel == 2) q = Math.max(q, 5);
        return q;
    }

    private int requiredConsecutiveQuartersForTTCTH(double totalMonths, boolean isLifeReduced) {
        // Điều 2 Khoản 3 Nghị quyết 01/2018/NQ-HĐTP
        if (isLifeReduced) return 20;
        if (totalMonths > 240.0) return 16;         // Trên 20 năm đến 30 năm
        if (totalMonths > 180.0) return 12;         // Trên 15 năm đến 20 năm
        if (totalMonths > 120.0) return 8;          // Trên 10 năm đến 15 năm
        if (totalMonths > 60.0) return 6;           // Trên 5 năm đến 10 năm
        if (totalMonths > 36.0) return 4;           // Trên 3 năm đến 5 năm
        return 2;                                   // Từ 3 năm trở xuống
    }

    private int[] countGoodOrFairQuartersStats(JSONObject d, Date milestone) {
        // Trả về mảng 2 phần tử: [0] = số quý Khá/Tốt liên tục liền kề; [1] = tổng số quý Khá/Tốt tích lũy
        if (d == null || milestone == null) return new int[]{0, 0};
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.setTime(milestone);
        int year = cal.get(java.util.Calendar.YEAR);
        int month = cal.get(java.util.Calendar.MONTH) + 1;

        int qYear = year;
        int qNum;
        if (month == 12) { qYear = year + 1; qNum = 1; }
        else if (month <= 2) { qNum = 1; }
        else if (month <= 5) { qNum = 2; }
        else if (month <= 8) { qNum = 3; }
        else { qNum = 4; }

        int streak = 0;
        int totalGoodFair = 0;
        boolean streakBroken = false;
        for (int step = 0; step < 32; step++) {
            String sym = quarterRatingSymbol(d, String.valueOf(qYear), qNum);
            if ("T".equals(sym) || "Kh".equals(sym)) {
                totalGoodFair++;
                if (!streakBroken) streak++;
            } else if (sym.isEmpty() && step == 0) {
                // Quý hiện tại chưa kết thúc kỳ xếp loại, lùi về quý liền kề trước đó
            } else {
                streakBroken = true;
            }
            qNum--;
            if (qNum < 1) {
                qNum = 4;
                qYear--;
            }
        }
        return new int[]{streak, totalGoodFair};
    }

    private int countConsecutiveGoodOrFairMonths(JSONObject d, Date milestone) {
        // Khoản 1 Điểm b Điều 5 NQ 03/2024: Án từ 03 năm trở xuống chưa đến kỳ xếp loại quý
        // nhưng có 03 tháng liền kề thời điểm xét giảm được xếp loại Khá trở lên thì vẫn có thể xét giảm
        if (d == null || milestone == null) return 0;
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.setTime(milestone);
        int y = cal.get(java.util.Calendar.YEAR);
        int m = cal.get(java.util.Calendar.MONTH) + 1;
        int streak = 0;
        for (int step = 0; step < 12; step++) {
            String sym = monthRatingSymbol(d, y, m);
            if ("T".equals(sym) || "Kh".equals(sym)) {
                streak++;
            } else if (sym.isEmpty() && step == 0) {
                // Tháng hiện tại chưa kết thúc
            } else {
                break;
            }
            m--;
            if (m < 1) {
                m = 12;
                y--;
            }
        }
        return streak;
    }

    /**
     * Kiểm tra tội danh và mức án thuộc diện KHÔNG ĐƯỢC XÉT tha tù trước thời hạn có điều kiện
     * theo Khoản 2 Điều 66 Bộ luật Hình sự & Điều 3 Nghị quyết 01/2018/NQ-HĐTP.
     */
    private String checkTTCTHExcludedCrime(String crimeLower, double totalMonths, boolean isLife) {
        if (crimeLower == null) return "";
        // Các tội xâm phạm an ninh quốc gia, phá hoại hòa bình, chống loài người, tội phạm chiến tranh, khủng bố
        if (crimeLower.contains("an ninh quốc gia") || crimeLower.contains("khủng bố")
                || crimeLower.contains("phản bội") || crimeLower.contains("gián điệp")
                || crimeLower.contains("lật đổ") || crimeLower.contains("bạo loạn")) {
            return "Thuộc nhóm tội xâm phạm ANQG/khủng bố (Khoản 2 Điều 66 BLHS)";
        }
        // Người bị phạt tù 10 năm trở lên do cố ý về tội xâm phạm tính mạng, sức khỏe, nhân phẩm, danh dự (Chương XIV BLHS)
        boolean isChapter14Intentional = crimeLower.contains("giết người")
                || crimeLower.contains("cố ý gây thương tích")
                || crimeLower.contains("hiếp dâm")
                || crimeLower.contains("cưỡng dâm")
                || crimeLower.contains("giao cấu")
                || crimeLower.contains("dâm ô")
                || crimeLower.contains("mua bán người")
                || crimeLower.contains("bắt cóc");
        if (isChapter14Intentional && (isLife || totalMonths >= 120.0)) {
            return "Tội xâm phạm tính mạng/sức khỏe/nhân phẩm có mức án >= 10 năm tù (Điểm a Khoản 2 Điều 66 BLHS)";
        }
        // Người bị phạt tù 07 năm trở lên về tội Cướp tài sản, Bắt cóc nhằm chiếm đoạt tài sản,
        // Sản xuất/Mua bán/Chiếm đoạt trái phép chất ma túy
        boolean is7YearExcluded = crimeLower.contains("cướp tài sản")
                || crimeLower.contains("bắt cóc nhằm chiếm đoạt")
                || crimeLower.contains("sản xuất trái phép chất ma túy")
                || crimeLower.contains("mua bán trái phép chất ma túy")
                || crimeLower.contains("mua bán tpc ma túy")
                || crimeLower.contains("chiếm đoạt chất ma túy");
        if (is7YearExcluded && (isLife || totalMonths >= 84.0)) {
            return "Tội Cướp TS / Sản xuất, Mua bán ma túy có mức án >= 07 năm tù (Điểm a Khoản 2 Điều 66 BLHS)";
        }
        return "";
    }

    private void showDisciplineCalculatorDialog() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(20), dp(10), dp(20), dp(10));

        final String[] forms = {
                "1. Khiển trách (Lần đầu - thử thách 01 tháng - Đ.33.2 NĐ 170/2026)",
                "2. Cảnh cáo (Lần đầu - thử thách 02 tháng - Đ.33.2 NĐ 170/2026)",
                "3. Giam tại buồng kỷ luật đến 07 ngày (07 ngày + 03 tháng thử thách)",
                "4. Giam tại buồng kỷ luật đến 10 ngày (10 ngày + 03 tháng thử thách)",
                "5. Khiển trách (Tái phạm lần 2 trong 12 tháng - Đ.33.2 NĐ 170/2026)",
                "6. Cảnh cáo (Tái phạm lần 2 trong 12 tháng - Đ.33.2 NĐ 170/2026)",
                "7. Giam tại buồng kỷ luật (Tái phạm lần 2 trong 12 tháng - Đ.33.2 NĐ 170/2026)"
        };

        TextView lbl1 = new TextView(this);
        lbl1.setText("Hình thức kỷ luật (Điều 25, 26, 33 NĐ 170/2026/NĐ-CP & Điều 5.8 NQ 03/2024):");
        lbl1.setTypeface(Typeface.DEFAULT_BOLD);
        layout.addView(lbl1);

        android.widget.Spinner spinner = new android.widget.Spinner(this);
        android.widget.ArrayAdapter<String> adapter = new android.widget.ArrayAdapter<>(
                this, android.R.layout.simple_spinner_dropdown_item, forms);
        spinner.setAdapter(adapter);
        layout.addView(spinner);

        TextView lbl2 = new TextView(this);
        lbl2.setText("Ngày quyết định kỷ luật có hiệu lực / đưa vào buồng kỷ luật:");
        lbl2.setTypeface(Typeface.DEFAULT_BOLD);
        lbl2.setPadding(0, dp(8), 0, 0);
        layout.addView(lbl2);

        EditText execDate = new EditText(this);
        execDate.setHint("dd/MM/yyyy");
        execDate.setText(formatDate(new Date()));
        layout.addView(execDate);

        TextView resultView = new TextView(this);
        resultView.setPadding(0, dp(12), 0, 0);
        resultView.setTextSize(13.5f);
        resultView.setTextColor(Color.rgb(25, 55, 95));
        layout.addView(resultView);

        Button calcBtn = button("TÍNH MỐC THỬ THÁCH & XẾP LOẠI THEO NĐ 170/2026");
        layout.addView(calcBtn);

        calcBtn.setOnClickListener(v -> {
            Date start = parseFlexibleDate(execDate.getText().toString());
            if (start == null) {
                showMessage("Vui lòng nhập đúng ngày định dạng dd/MM/yyyy.");
                return;
            }
            int pos = spinner.getSelectedItemPosition();
            int poorMonths;
            int cellDays = 0;
            String reqReductionQuarters;
            switch (pos) {
                case 0:
                    poorMonths = 1;
                    reqReductionQuarters = "Nếu bị kỷ luật khiển trách 02 lần: phải có đủ 04 quý Khá trở lên liền kề thời điểm xét giảm (Đ.5.8 NQ 03/2024).";
                    break;
                case 1:
                    poorMonths = 2;
                    reqReductionQuarters = "Bị kỷ luật Cảnh cáo: phải có đủ 04 quý Khá trở lên liền kề thời điểm xét giảm (Đ.5.8 NQ 03/2024).";
                    break;
                case 2:
                    cellDays = 7;
                    poorMonths = 3;
                    reqReductionQuarters = "Bị Giam tại buồng kỷ luật: phải có đủ 05 quý Khá trở lên liền kề thời điểm xét giảm (Đ.5.8 NQ 03/2024).";
                    break;
                case 3:
                    cellDays = 10;
                    poorMonths = 3;
                    reqReductionQuarters = "Bị Giam tại buồng kỷ luật: phải có đủ 05 quý Khá trở lên liền kề thời điểm xét giảm (Đ.5.8 NQ 03/2024).";
                    break;
                case 4:
                    poorMonths = 2;
                    reqReductionQuarters = "Tái phạm trong 12 tháng: thử thách 02 tháng (Đ.33.2 NĐ 170/2026) & cần đủ 04 quý Khá liền kề để xét giảm án.";
                    break;
                case 5:
                    poorMonths = 4;
                    reqReductionQuarters = "Tái phạm trong 12 tháng: thử thách 04 tháng (Đ.33.2 NĐ 170/2026) & cần đủ 04 quý Khá liền kề để xét giảm án.";
                    break;
                default:
                    cellDays = 10;
                    poorMonths = 6;
                    reqReductionQuarters = "Tái phạm trong 12 tháng: thử thách 06 tháng (Đ.33.2 NĐ 170/2026) & cần đủ 05 quý Khá liền kề để xét giảm án.";
                    break;
            }
            // Điều 33.2 & 33.3 NĐ 170/2026/NĐ-CP: Thử thách giam buồng kỷ luật tính từ ngày đưa ra khỏi buồng kỷ luật
            Date probationStart = addDays(start, cellDays);
            Date endPoor = addMonths(probationStart, poorMonths);

            // Điều 25 Khoản 2a NĐ 170/2026/NĐ-CP: Ít nhất 03 tháng liền kề sau tháng có QĐ công nhận cải tạo tiến bộ phải xếp loại Trung bình
            java.util.Calendar calRec = java.util.Calendar.getInstance();
            calRec.setTime(endPoor);
            calRec.set(java.util.Calendar.DAY_OF_MONTH, 1);
            Date firstAvgMonth = addMonths(calRec.getTime(), 1);
            Date thirdAvgMonthEnd = addDays(addMonths(firstAvgMonth, 3), -1);
            Date earliestFairMonth = addMonths(firstAvgMonth, 3);

            resultView.setText(
                    "KẾT QUẢ TRA CỨU THEO NĐ 170/2026/NĐ-CP, TT 85/2026 & NQ 03/2024:\n" +
                    "1. Thời gian theo dõi, thử thách (xếp loại KÉM - Điều 26.2 & Điều 33.2 NĐ 170/2026):\n" +
                    (cellDays > 0 ? "   • Giam buồng kỷ luật: " + cellDays + " ngày (đến " + formatDate(probationStart) + ")\n" : "") +
                    "   • Thời hạn thử thách: " + poorMonths + " tháng (đến hết ngày " + formatDate(endPoor) + ")\n" +
                    "   • Xét công nhận cải tạo tiến bộ: Trong 03 ngày kể từ ngày hết thử thách; hiệu lực từ " + formatDate(endPoor) + " (Đ.33.3 NĐ 170/2026 & Đ.11 TT 85/2026)\n" +
                    "2. Thời gian xếp loại TRUNG BÌNH bắt buộc (Đoạn 2 Điểm a Khoản 2 Điều 25 NĐ 170/2026):\n" +
                    "   • Ít nhất 03 tháng liền kề sau tháng có QĐ công nhận tiến bộ: từ tháng " +
                    new SimpleDateFormat("MM/yyyy", Locale.US).format(firstAvgMonth) + " đến hết ngày " + formatDate(thirdAvgMonthEnd) + "\n" +
                    "3. Mốc sớm nhất được xét xếp loại KHÁ / TỐT trở lại (Điều 24 NĐ 170/2026):\n" +
                    "   • Từ tháng " + new SimpleDateFormat("MM/yyyy", Locale.US).format(earliestFairMonth) + " trở đi\n" +
                    "4. Khen thưởng & Giảm án (Khoản 9 Điều 7 TT 85/2026 & Điều 5.8 NQ 03/2024):\n" +
                    "   • Dừng xét khen thưởng thi đua trong kỳ có vi phạm bị xử lý kỷ luật.\n" +
                    "   • " + reqReductionQuarters
            );
        });

        new AlertDialog.Builder(this)
                .setTitle("TRA CỨU THỬ THÁCH KỶ LUẬT (NĐ 170/2026)")
                .setView(layout)
                .setPositiveButton("ĐÓNG", null)
                .show();
    }

        private boolean hasRewardRecord(JSONObject d) {
        if (d == null) return false;
        String kt = d.optString("khen_thuong", "").trim().toLowerCase(Locale.ROOT);
        if (hasContent(kt)) {
            return true;
        }
        String q1 = quarterRatingSymbol(d, filterRatingYear, 1);
        String q2 = quarterRatingSymbol(d, filterRatingYear, 2);
        String q3 = quarterRatingSymbol(d, filterRatingYear, 3);
        String q4 = quarterRatingSymbol(d, filterRatingYear, 4);
        return ("T".equals(q1) && "T".equals(q2))
                || ("T".equals(q1) && "T".equals(q2) && "T".equals(q3) && "T".equals(q4));
    }

    private boolean matchesRewardFilter(JSONObject d, String mode) {
        if (mode == null || "ALL".equals(mode)) return true;
        String kt = d == null ? "" : d.optString("khen_thuong", "").trim().toLowerCase(Locale.ROOT);
        boolean hasTextReward = hasContent(kt);
        String q1 = quarterRatingSymbol(d, filterRatingYear, 1);
        String q2 = quarterRatingSymbol(d, filterRatingYear, 2);
        String q3 = quarterRatingSymbol(d, filterRatingYear, 3);
        String q4 = quarterRatingSymbol(d, filterRatingYear, 4);
        boolean hasDiscipline = hasDisciplineRecord(d);

        if ("HAS_REWARD".equals(mode)) return hasTextReward;
        if ("NO_REWARD".equals(mode)) return !hasTextReward;
        if ("REWARD_6M".equals(mode)) return !hasDiscipline && ("T".equals(q1) && "T".equals(q2));
        if ("REWARD_YEAR".equals(mode)) return !hasDiscipline && ("T".equals(q1) && "T".equals(q2) && "T".equals(q3) && "T".equals(q4));
        return true;
    }

    private boolean hasDisciplineRecord(JSONObject d) {
        if (d == null) return false;
        String kl = d.optString("ky_luat", "").trim().toLowerCase(Locale.ROOT);
        String gr = d.optString("giam_rieng", "").trim().toLowerCase(Locale.ROOT);
        boolean hasKl = hasContent(kl);
        boolean hasGr = hasContent(gr);
        return hasKl || hasGr;
    }

    private boolean isInDisciplineProbation(JSONObject d) {
        if (!hasDisciplineRecord(d)) return false;
        String kl = d.optString("ky_luat", "").trim().toLowerCase(Locale.ROOT);
        return !kl.contains("tiến bộ") && !kl.contains("công nhận tiến bộ");
    }

    private boolean matchesDisciplineFilter(JSONObject d, String mode) {
        if (mode == null || "ALL".equals(mode)) return true;
        boolean hasDisc = hasDisciplineRecord(d);
        boolean inProb = isInDisciplineProbation(d);
        if ("HAS_DISCIPLINE".equals(mode)) return hasDisc;
        if ("NO_DISCIPLINE".equals(mode)) return !hasDisc;
        if ("IN_PROBATION".equals(mode)) return hasDisc && inProb;
        if ("PROGRESS_APPROVED".equals(mode)) return hasDisc && !inProb;
        return true;
    }

    private boolean matchesRatingFilter(JSONObject d) {
        if (filterRatingLevel == null || filterRatingLevel.isEmpty()) return true;
        String targetVal;
        if ("ALL".equals(filterRatingQuarter)) {
            java.util.Calendar cal = java.util.Calendar.getInstance();
            int m = cal.get(java.util.Calendar.MONTH) + 1;
            int y = cal.get(java.util.Calendar.YEAR);
            targetVal = monthRatingSymbol(d, y, m);
        } else {
            int q = "Q1".equals(filterRatingQuarter) ? 1 : "Q2".equals(filterRatingQuarter) ? 2 : "Q3".equals(filterRatingQuarter) ? 3 : 4;
            targetVal = quarterRatingSymbol(d, filterRatingYear, q);
        }

        if ("UNRATED".equals(filterRatingLevel)) {
            return targetVal == null || targetVal.trim().isEmpty();
        }
        return filterRatingLevel.equalsIgnoreCase(targetVal);
    }

    private String evaluateBatchReductionStatus(JSONObject d, Date milestone, boolean isSpecial) {
        if (d == null || milestone == null) return "NOT_ELIGIBLE";
        Date start = sentenceStartDate(d);
        if (start == null || milestone.before(start)) return "NOT_ELIGIBLE";

        String anText = d.optString("an_phat", "").trim();
        if (anText.isEmpty()) anText = d.optString("ly_lich_an_phat", "").trim();
        boolean isLife = anText.toLowerCase(Locale.ROOT).contains("chung thân");
        double totalMonths = parseSentenceMonths(anText);
        if (!isLife && totalMonths <= 0) return "NOT_ELIGIBLE";

        long diffMs = milestone.getTime() - start.getTime();
        double servedMonths = diffMs / (1000.0 * 60 * 60 * 24 * 30.4375);
        double reducedMonths = reducedMonthsFromRecord(d);
        JSONArray redDecisions = parseReductionDecisions(d.optString("quyet_dinh_giam_an_json", ""));
        boolean hasReducedBefore = reducedMonths > 0 || redDecisions.length() > 0;

        boolean passTime;
        if (isLife) {
            passTime = servedMonths >= (isSpecial ? 120.0 : 144.0);
        } else {
            double minRatio = isSpecial ? 0.25 : (1.0 / 3.0);
            double minActualRatio = isSpecial ? 0.40 : 0.50;
            double ratio = servedMonths / totalMonths;
            passTime = (ratio >= minRatio) && (!hasReducedBefore || ratio >= minActualRatio);
        }
        if (!passTime) return "NOT_ELIGIBLE";

        int priorCount = countPriorConvictions(d.optString("tien_an", ""));
        int discLevel = 0;
        if (hasDisciplineRecord(d)) {
            String kl = d.optString("ky_luat", "").toLowerCase(Locale.ROOT);
            discLevel = (kl.contains("buồng kỷ luật") || kl.contains("giam riêng")) ? 2 : 1;
        }

        int[] qStats = countGoodOrFairQuartersStats(d, milestone);
        int streakQuarters = qStats[0];
        int reqQuarters = requiredConsecutiveQuartersForReduction(
                totalMonths, false, isLife, priorCount, discLevel, hasReducedBefore, isSpecial);

        if (streakQuarters >= reqQuarters && !isInDisciplineProbation(d)
                && !isLife && !needsManualReview(d, milestone)) {
            return "ELIGIBLE_REDUCTION";
        }
        return "TIME_ONLY_CHECK";
    }

    private boolean needsManualReview(JSONObject d, Date milestone) {
        String[] unpaid = {"phat_tien_chua_thuc_hien", "boi_thuong_chua", "tra_lai_tai_san_chua",
                "tai_san_khac_chua", "an_phi_hinh_su_chua", "an_phi_dan_su_chua"};
        for (String key : unpaid) if (hasContent(d.optString(key, ""))) return true;
        if (hasContent(d.optString("pham_toi_moi", ""))) return true;
        Date end = calculateEndDate(d);
        boolean underOneYear = end != null && !end.before(milestone) && end.before(addYMD(milestone, 1, 0, 0));
        JSONArray decisions = parseReductionDecisions(d.optString("quyet_dinh_giam_an_json", ""));
        for (int i = 0; i < decisions.length(); i++) {
            JSONObject dec = decisions.optJSONObject(i);
            Date dt = dec == null ? null : parseFlexibleDate(dec.optString("ngay_ban_hanh", ""));
            if (dt != null && milestone.before(addYMD(dt, 1, 0, 0)) && !underOneYear) return true;
        }
        return false;
    }

    private boolean matchesAllCombinedFilters(JSONObject record, Date milestone) {
        if (record == null) return false;
        JSONObject d = record.optJSONObject("data");
        if (d == null) d = new JSONObject();

        if (!matchesRatingFilter(d)) return false;
        if (!matchesRewardFilter(d, filterRewardMode)) return false;
        if (!matchesDisciplineFilter(d, filterDisciplineMode)) return false;

        if (filterBatchStatus != null && !"ALL".equals(filterBatchStatus)) {
            String status = evaluateBatchReductionStatus(d, milestone, filterSpecialCase);
            if (!filterBatchStatus.equals(status)) return false;
        }
        return true;
    }

    private void showBatchReductionScreeningScreen() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(245, 247, 250));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(8), dp(6), dp(8), dp(6));

        Button back = button("←");
        TextView title = titleText("SÀNG LỌC GIẢM ÁN & BỘ LỌC");
        title.setTextSize(17);
        top.addView(back, new LinearLayout.LayoutParams(dp(56), dp(52)));
        top.addView(title, new LinearLayout.LayoutParams(0, dp(52), 1));

        Button exportFilteredBtn = compactActionButton("📊 XUẤT");
        Button resetBtn = compactActionButton("↺ ĐẶT LẠI");
        top.addView(exportFilteredBtn, new LinearLayout.LayoutParams(dp(78), dp(44)));
        top.addView(resetBtn, new LinearLayout.LayoutParams(dp(88), dp(44)));
        root.addView(top);

        ScrollView outerScroll = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(12), dp(4), dp(12), dp(24));
        outerScroll.addView(body);
        root.addView(outerScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        LinearLayout batchBox = new LinearLayout(this);
        batchBox.setOrientation(LinearLayout.VERTICAL);
        batchBox.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable boxBg = new GradientDrawable();
        boxBg.setColor(Color.WHITE);
        boxBg.setCornerRadius(dp(12));
        boxBg.setStroke(dp(1), Color.rgb(212, 220, 230));
        batchBox.setBackground(boxBg);

        TextView lblMilestone = new TextView(this);
        lblMilestone.setText("1. Ngày mốc tính đợt giảm án (dd/MM/yyyy):");
        lblMilestone.setTypeface(Typeface.DEFAULT_BOLD);
        lblMilestone.setTextSize(13);
        batchBox.addView(lblMilestone);

        LinearLayout milestoneRow = new LinearLayout(this);
        milestoneRow.setOrientation(LinearLayout.HORIZONTAL);
        milestoneRow.setGravity(Gravity.CENTER_VERTICAL);

        EditText milestoneEdit = new EditText(this);
        milestoneEdit.setText(filterBatchMilestoneDate);
        milestoneEdit.setHint("dd/MM/yyyy");
        milestoneEdit.setTextSize(14);
        milestoneRow.addView(milestoneEdit, new LinearLayout.LayoutParams(0, dp(46), 1));

        Button btnTet = compactActionButton("10/12/2026");
        Button btn029 = compactActionButton("02/09/2027");
        btnTet.setOnClickListener(v -> milestoneEdit.setText("10/12/2026"));
        btn029.setOnClickListener(v -> milestoneEdit.setText("02/09/2027"));
        milestoneRow.addView(btnTet, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)));
        milestoneRow.addView(btn029, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)));
        batchBox.addView(milestoneRow);

        CheckBox cbSpecial = new CheckBox(this);
        cbSpecial.setText("Áp dụng mốc đặc biệt / lập công / dưới 18t (NĐ 170/2026 & TTLT 02/2013)");
        cbSpecial.setChecked(filterSpecialCase);
        cbSpecial.setTextSize(12.5f);
        batchBox.addView(cbSpecial);

        TextView lblBatchStatus = new TextView(this);
        lblBatchStatus.setText("2. Lọc theo đợt giảm án:");
        lblBatchStatus.setTypeface(Typeface.DEFAULT_BOLD);
        lblBatchStatus.setTextSize(13);
        lblBatchStatus.setPadding(0, dp(6), 0, dp(4));
        batchBox.addView(lblBatchStatus);

        android.widget.Spinner spBatchStatus = new android.widget.Spinner(this);
        String[] batchLabels = {
                "Tất cả phạm nhân",
                "Đủ điều kiện giảm án đợt này",
                "Đạt mốc thời gian — cần đối chiếu xếp loại/KL/TA",
                "Chưa đạt mốc thời gian đợt này"
        };
        String[] batchCodes = {"ALL", "ELIGIBLE_REDUCTION", "TIME_ONLY_CHECK", "NOT_ELIGIBLE"};
        spBatchStatus.setAdapter(new android.widget.ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, batchLabels));
        for (int i = 0; i < batchCodes.length; i++) {
            if (batchCodes[i].equals(filterBatchStatus)) spBatchStatus.setSelection(i);
        }
        batchBox.addView(spBatchStatus);

        TextView lblRating = new TextView(this);
        lblRating.setText("3. Lọc kết quả xếp loại (Năm, Quý & Mức):");
        lblRating.setTypeface(Typeface.DEFAULT_BOLD);
        lblRating.setTextSize(13);
        lblRating.setPadding(0, dp(8), 0, dp(4));
        batchBox.addView(lblRating);

        LinearLayout ratingRow = new LinearLayout(this);
        ratingRow.setOrientation(LinearLayout.HORIZONTAL);

        android.widget.Spinner spYear = new android.widget.Spinner(this);
        String[] yLabels = {"2025", "2026", "2027"};
        spYear.setAdapter(new android.widget.ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, yLabels));
        for (int i = 0; i < yLabels.length; i++) {
            if (yLabels[i].equals(filterRatingYear)) spYear.setSelection(i);
        }

        android.widget.Spinner spQuarter = new android.widget.Spinner(this);
        String[] qLabels = {"Tháng hiện tại", "Quý I", "Quý II", "Quý III", "Quý IV"};
        String[] qCodes = {"ALL", "Q1", "Q2", "Q3", "Q4"};
        spQuarter.setAdapter(new android.widget.ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, qLabels));
        for (int i = 0; i < qCodes.length; i++) {
            if (qCodes[i].equals(filterRatingQuarter)) spQuarter.setSelection(i);
        }

        android.widget.Spinner spRateLevel = new android.widget.Spinner(this);
        String[] rLabels = {"Mọi xếp loại", "Tốt (T)", "Khá (Kh)", "Trung bình (TB)", "Kém (K)", "Chưa đủ (CĐ)", "Chưa nhập"};
        String[] rCodes = {"", "T", "Kh", "TB", "K", "CĐ", "UNRATED"};
        spRateLevel.setAdapter(new android.widget.ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, rLabels));
        for (int i = 0; i < rCodes.length; i++) {
            if (rCodes[i].equals(filterRatingLevel)) spRateLevel.setSelection(i);
        }
        ratingRow.addView(spYear, new LinearLayout.LayoutParams(0, dp(44), 0.85f));
        ratingRow.addView(spQuarter, new LinearLayout.LayoutParams(0, dp(44), 1.05f));
        ratingRow.addView(spRateLevel, new LinearLayout.LayoutParams(0, dp(44), 1.1f));
        batchBox.addView(ratingRow);

        TextView lblRewardDisc = new TextView(this);
        lblRewardDisc.setText("4. Lọc theo Khen thưởng & Kỷ luật:");
        lblRewardDisc.setTypeface(Typeface.DEFAULT_BOLD);
        lblRewardDisc.setTextSize(13);
        lblRewardDisc.setPadding(0, dp(8), 0, dp(4));
        batchBox.addView(lblRewardDisc);

        LinearLayout rdRow = new LinearLayout(this);
        rdRow.setOrientation(LinearLayout.HORIZONTAL);

        android.widget.Spinner spReward = new android.widget.Spinner(this);
        String[] rwLabels = {"KT: Tất cả", "Có khen thưởng", "Đủ ĐK KT 6 tháng", "Đủ ĐK KT năm", "Chưa có KT"};
        String[] rwCodes = {"ALL", "HAS_REWARD", "REWARD_6M", "REWARD_YEAR", "NO_REWARD"};
        spReward.setAdapter(new android.widget.ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, rwLabels));
        for (int i = 0; i < rwCodes.length; i++) {
            if (rwCodes[i].equals(filterRewardMode)) spReward.setSelection(i);
        }

        android.widget.Spinner spDisc = new android.widget.Spinner(this);
        String[] dsLabels = {"KL: Tất cả", "Bị kỷ luật", "Đang thử thách", "Đã tiến bộ", "Không vi phạm"};
        String[] dsCodes = {"ALL", "HAS_DISCIPLINE", "IN_PROBATION", "PROGRESS_APPROVED", "NO_DISCIPLINE"};
        spDisc.setAdapter(new android.widget.ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, dsLabels));
        for (int i = 0; i < dsCodes.length; i++) {
            if (dsCodes[i].equals(filterDisciplineMode)) spDisc.setSelection(i);
        }

        rdRow.addView(spReward, new LinearLayout.LayoutParams(0, dp(44), 1));
        rdRow.addView(spDisc, new LinearLayout.LayoutParams(0, dp(44), 1));
        batchBox.addView(rdRow);

        Button applyBtn = button("🔍 ÁP DỤNG BỘ LỌC & SÀNG LỌC");
        applyBtn.setPadding(0, dp(6), 0, dp(6));
        batchBox.addView(applyBtn);

        body.addView(batchBox);
        addSpace(body, 10);

        TextView summaryTv = new TextView(this);
        summaryTv.setTextSize(13.5f);
        summaryTv.setTypeface(Typeface.DEFAULT_BOLD);
        summaryTv.setTextColor(Color.rgb(25, 55, 95));
        summaryTv.setPadding(dp(4), dp(4), dp(4), dp(8));
        body.addView(summaryTv);

        LinearLayout resultList = new LinearLayout(this);
        resultList.setOrientation(LinearLayout.VERTICAL);
        body.addView(resultList);

        Runnable runFilter = () -> {
            String mStr = milestoneEdit.getText().toString().trim();
            Date milestone = parseFlexibleDate(mStr);
            if (milestone == null) {
                showMessage("Ngày mốc đợt xét không hợp lệ (dd/MM/yyyy).");
                return;
            }
            filterBatchMilestoneDate = mStr;
            filterSpecialCase = cbSpecial.isChecked();
            filterBatchStatus = batchCodes[spBatchStatus.getSelectedItemPosition()];
            filterRatingYear = yLabels[spYear.getSelectedItemPosition()];
            filterRatingQuarter = qCodes[spQuarter.getSelectedItemPosition()];
            filterRatingLevel = rCodes[spRateLevel.getSelectedItemPosition()];
            filterRewardMode = rwCodes[spReward.getSelectedItemPosition()];
            filterDisciplineMode = dsCodes[spDisc.getSelectedItemPosition()];

            resultList.removeAllViews();
            JSONArray allRecords = getRecords();

            int totalEligible = 0;
            int totalTimeCheck = 0;
            int totalRewarded = 0;
            int totalDisciplined = 0;
            List<JSONObject> matched = new ArrayList<>();

            for (int i = 0; i < allRecords.length(); i++) {
                JSONObject rec = allRecords.optJSONObject(i);
                if (rec == null) continue;
                JSONObject d = rec.optJSONObject("data");
                if (d == null) d = new JSONObject();

                String st = evaluateBatchReductionStatus(d, milestone, filterSpecialCase);
                if ("ELIGIBLE_REDUCTION".equals(st)) totalEligible++;
                else if ("TIME_ONLY_CHECK".equals(st)) totalTimeCheck++;
                if (hasRewardRecord(d)) totalRewarded++;
                if (hasDisciplineRecord(d)) totalDisciplined++;

                if (matchesAllCombinedFilters(rec, milestone)) {
                    matched.add(rec);
                }
            }

            summaryTv.setText(
                    "Mốc xét: " + formatDate(milestone)
                            + " | Kết quả lọc: " + matched.size() + " phạm nhân\n"
                            + "• Đủ ĐK giảm án: " + totalEligible
                            + " | Cần đối chiếu thêm: " + totalTimeCheck
                            + " | Có khen thưởng: " + totalRewarded
                            + " | Bị kỷ luật: " + totalDisciplined
            );

            selectedRecordIds.clear();
            for (int i = 0; i < matched.size(); i++) {
                JSONObject rec = matched.get(i);
                JSONObject d = rec.optJSONObject("data");
                if (d == null) d = new JSONObject();
                String rid = rec.optString("id", "");
                if (!rid.isEmpty()) selectedRecordIds.add(rid);

                String name = d.optString("ho_ten", rec.optString("name", "Chưa rõ tên"));
                String st = evaluateBatchReductionStatus(d, milestone, filterSpecialCase);
                String stText = "ELIGIBLE_REDUCTION".equals(st) ? "✅ ĐỦ ĐK GIẢM ÁN"
                        : "TIME_ONLY_CHECK".equals(st) ? "⚠️ ĐẠT MỐC TG - CẦN ĐỐI CHIẾU"
                        : "— Chưa đạt mốc đợt";

                String q1 = quarterRatingSymbol(d, filterRatingYear, 1);
                String q2 = quarterRatingSymbol(d, filterRatingYear, 2);
                String q3 = quarterRatingSymbol(d, filterRatingYear, 3);
                String q4 = quarterRatingSymbol(d, filterRatingYear, 4);

                LinearLayout card = new LinearLayout(this);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setPadding(dp(12), dp(10), dp(12), dp(10));
                GradientDrawable cBg = new GradientDrawable();
                cBg.setColor(Color.WHITE);
                cBg.setCornerRadius(dp(10));
                cBg.setStroke(dp(1), Color.rgb(218, 224, 232));
                card.setBackground(cBg);

                TextView tv1 = new TextView(this);
                tv1.setText((i + 1) + ". " + name + "  [" + stText + "]");
                tv1.setTypeface(Typeface.DEFAULT_BOLD);
                tv1.setTextSize(15);
                tv1.setTextColor(Color.rgb(25, 45, 70));
                card.addView(tv1);

                addCardLine(card, "Tội danh / Mức án", d.optString("toi_danh", "") + " — " + d.optString("an_phat", ""));
                addCardLine(card, "Xếp loại quý (" + filterRatingYear + ")",
                        "Q1: " + (q1.isEmpty() ? "—" : q1)
                                + " | Q2: " + (q2.isEmpty() ? "—" : q2)
                                + " | Q3: " + (q3.isEmpty() ? "—" : q3)
                                + " | Q4: " + (q4.isEmpty() ? "—" : q4));
                addCardLine(card, "Khen thưởng", d.optString("khen_thuong", "Không"));
                addCardLine(card, "Kỷ luật", d.optString("ky_luat", "Không"));

                card.setOnClickListener(v -> showRecordActions(rid));
                resultList.addView(card, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                addSpace(resultList, 8);
            }
        };

        exportFilteredBtn.setOnClickListener(v -> {
            if (selectedRecordIds.isEmpty()) {
                showMessage("Danh sách lọc hiện đang trống.");
            } else {
                showExcelPreview(true);
            }
        });
        applyBtn.setOnClickListener(v -> runFilter.run());
        resetBtn.setOnClickListener(v -> {
            milestoneEdit.setText("10/12/2026");
            cbSpecial.setChecked(false);
            spBatchStatus.setSelection(0);
            spYear.setSelection(1);
            spQuarter.setSelection(0);
            spRateLevel.setSelection(0);
            spReward.setSelection(0);
            spDisc.setSelection(0);
            runFilter.run();
        });
        back.setOnClickListener(v -> showHome());

        setContentView(root);
        runFilter.run();
    }

    private void showEligibilityScreeningDialog() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(16), dp(10), dp(16), dp(10));

        TextView lbl = new TextView(this);
        lbl.setText("Ngày mốc tính đợt xét (VD: Đợt Tết 2027 là 10/12/2026 hoặc 08/12/2026; Đợt 30/4 là 10/03/2027):");
        lbl.setTypeface(Typeface.DEFAULT_BOLD);
        lbl.setTextSize(13);
        layout.addView(lbl);

        EditText targetDateInput = new EditText(this);
        targetDateInput.setHint("dd/MM/yyyy");
        targetDateInput.setText("10/12/2026");
        layout.addView(targetDateInput);

        final CheckBox specialCaseCheck = new CheckBox(this);
        specialCaseCheck.setText("Áp dụng Điều 64 & 105 BLHS / Điều 6 NQ 03/2024 (Lập công, quá già yếu >=70t, bệnh hiểm nghèo, dưới 18t: mốc 1/4 giảm án, 1/3 TTCTH)");
        specialCaseCheck.setTextSize(12.5f);
        layout.addView(specialCaseCheck);

        Button runBtn = button("⚖ CHẠY RÀ SOÁT CHI TIẾT THEO BLHS, NQ 03/2024, NQ 01/2018 & NĐ 170/2026");
        layout.addView(runBtn);

        ScrollView scroll = new ScrollView(this);
        TextView report = new TextView(this);
        report.setTextSize(13);
        report.setPadding(dp(4), dp(10), dp(4), dp(10));
        scroll.addView(report);
        layout.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(370)));

        runBtn.setOnClickListener(v -> {
            Date milestone = parseFlexibleDate(targetDateInput.getText().toString());
            if (milestone == null) {
                showMessage("Ngày mốc không hợp lệ (dd/MM/yyyy).");
                return;
            }
            boolean isSpecial = specialCaseCheck.isChecked();
            JSONArray records = getRecords();
            StringBuilder sb = new StringBuilder();
            int countGiamAn = 0;
            int countTTCTH = 0;
            int countCanRaSoat = 0;

            for (int i = 0; i < records.length(); i++) {
                JSONObject r = records.optJSONObject(i);
                if (r == null) continue;
                JSONObject d = r.optJSONObject("data");
                if (d == null) continue;

                String name = d.optString("ho_ten", r.optString("name", "Chưa rõ tên"));
                String anText = d.optString("an_phat", "").trim();
                if (anText.isEmpty()) anText = d.optString("ly_lich_an_phat", "").trim();
                String anLow = anText.toLowerCase(Locale.ROOT);
                String toiDanhLow = d.optString("toi_danh", "").toLowerCase(Locale.ROOT);

                boolean isLife = anLow.contains("chung thân");
                boolean isLifeFromDeath = isLife && (anLow.contains("tử hình") || anLow.contains("ân giảm"));
                boolean isMultiCrimeWithLife = isLife && (anLow.contains("nhiều tội") || anLow.contains("tổng hợp") || toiDanhLow.contains(";") || toiDanhLow.contains(","));
                boolean isCorruptionEmbezzlement = toiDanhLow.contains("tham ô") || toiDanhLow.contains("nhận hối lộ");
                double totalMonths = parseSentenceMonths(anText);
                Date start = sentenceStartDate(d);

                if (start == null || milestone.before(start)) continue;
                if (!isLife && totalMonths <= 0) continue;

                long diffMs = milestone.getTime() - start.getTime();
                double servedMonths = diffMs / (1000.0 * 60 * 60 * 24 * 30.4375);
                double reducedMonths = reducedMonthsFromRecord(d);
                JSONArray redDecisions = parseReductionDecisions(d.optString("quyet_dinh_giam_an_json", ""));
                boolean hasReducedBefore = reducedMonths > 0 || redDecisions.length() > 0;

                // Kiểm tra khoảng cách 01 năm kể từ lần giảm án gần nhất (Khoản 1 Điều 38 Luật THAHS)
                Date lastReductionDate = null;
                for (int k = 0; k < redDecisions.length(); k++) {
                    JSONObject dec = redDecisions.optJSONObject(k);
                    if (dec != null) {
                        Date dt = parseFlexibleDate(dec.optString("ngay_ban_hanh", ""));
                        if (dt != null && (lastReductionDate == null || dt.after(lastReductionDate))) {
                            lastReductionDate = dt;
                        }
                    }
                }
                Date endDate = calculateEndDate(d);
                boolean remainingUnder1Year = endDate != null && !endDate.before(milestone) && endDate.before(addYMD(milestone, 1, 0, 0));
                boolean pass1YearInterval = (lastReductionDate == null)
                        || !milestone.before(addYMD(lastReductionDate, 1, 0, 0))
                        || remainingUnder1Year;

                String phamToiMoi = d.optString("pham_toi_moi", "").trim();
                boolean hasNewCrime = hasContent(phamToiMoi);

                // 1. KIỂM TRA MỐC THỜI GIAN XÉT GIẢM ÁN (Điều 63, 64 BLHS & Điều 5, 6 NQ 03/2024/NQ-HĐTP)
                boolean passReductionTime = false;
                String timeRuleDesc;
                if (isLifeFromDeath) {
                    passReductionTime = servedMonths >= 300.0 && (!hasReducedBefore || servedMonths >= 360.0);
                    timeRuleDesc = "Tử hình ân giảm: tối thiểu 25 năm (đã giảm nhiều lần thực tế phải đủ 30 năm - Đ.63.6 BLHS)";
                } else if (isMultiCrimeWithLife) {
                    double minM = isSpecial ? 144.0 : 180.0;
                    double minActualM = isSpecial ? 240.0 : 300.0;
                    passReductionTime = servedMonths >= minM && (!hasReducedBefore || servedMonths >= minActualM);
                    timeRuleDesc = isSpecial
                            ? "Nhiều tội có Chung thân (ĐB - Đ.6 NQ 03/2024): tối thiểu 12 năm (thực tế đủ 20 năm)"
                            : "Nhiều tội có Chung thân (Đ.63.3 BLHS): tối thiểu 15 năm (thực tế đủ 25 năm)";
                } else if (isLife) {
                    double minLife = isSpecial ? 120.0 : 144.0;
                    double minLifeActual = isSpecial ? 180.0 : 240.0;
                    passReductionTime = servedMonths >= minLife && (!hasReducedBefore || servedMonths >= minLifeActual);
                    timeRuleDesc = isSpecial
                            ? "Chung thân (ĐB - Đ.6 NQ 03/2024): tối thiểu 10 năm (thực tế đủ 15 năm)"
                            : "Chung thân (Đ.63.1-2 BLHS): tối thiểu 12 năm (thực tế đủ 20 năm)";
                } else {
                    double minRatio = isSpecial ? 0.25 : (1.0 / 3.0);
                    double minActualRatio = isSpecial ? 0.40 : 0.50;
                    if (hasNewCrime) {
                        minRatio = 0.50;
                    }
                    double ratio = servedMonths / totalMonths;
                    passReductionTime = (ratio >= minRatio) && (!hasReducedBefore || ratio >= minActualRatio);
                    timeRuleDesc = String.format(Locale.US, "Đã thụ án %s (%.0f%% của %.1f tháng) — Yêu cầu >= %s%s",
                            dateDiffText(start, milestone), ratio * 100.0, totalMonths,
                            isSpecial ? "1/4 án (Đ.6 NQ 03/2024)" : "1/3 án (Đ.63.1 BLHS)",
                            hasReducedBefore ? (isSpecial ? " & thực tế >= 2/5 án" : " & thực tế >= 1/2 án") : "");
                }

                // 2. KIỂM TRA MỐC THỜI GIAN XÉT THA TÙ TRƯỚC THỜI HẠN CÓ ĐIỀU KIỆN (Điều 66 BLHS & NQ 01/2018/NQ-HĐTP)
                boolean passTTCTHTime = false;
                if (isLife && !isLifeFromDeath) {
                    double minLifeTT = isSpecial ? 144.0 : 180.0;
                    passTTCTHTime = servedMonths >= minLifeTT;
                } else if (!isLife && totalMonths > 0) {
                    double ttRatio = isSpecial ? (1.0 / 3.0) : 0.50;
                    passTTCTHTime = (servedMonths / totalMonths) >= ttRatio;
                }

                if (!passReductionTime && !passTTCTHTime) continue;

                // 3. KIỂM TRA ĐIỀU KIỆN XẾP LOẠI, TIỀN ÁN, TỘI DANH LOẠI TRỪ, KỶ LUẬT & NGHĨA VỤ DÂN SỰ
                int priorCount = countPriorConvictions(d.optString("tien_an", ""));
                String excludedCrimeReason = checkTTCTHExcludedCrime(toiDanhLow, totalMonths, isLife);
                // Khoản 1 Điều 66 BLHS & Khoản 1 Điều 2 NQ 01/2018: Chỉ tội nghiêm trọng/rất nghiêm trọng/đặc biệt nghiêm trọng (> 3 năm)
                // mới bắt buộc đã được giảm án; tội ít nghiêm trọng (<= 36 tháng) KHÔNG bắt buộc đã được giảm án.
                boolean isMinorCrime = !isLife && totalMonths <= 36.0;
                boolean passPriorReductionForTT = isMinorCrime || hasReducedBefore;

                String kyLuat = d.optString("ky_luat", "").trim().toLowerCase(Locale.ROOT);
                String giamRieng = d.optString("giam_rieng", "").trim().toLowerCase(Locale.ROOT);
                int discLevel = 0;
                if (hasContent(giamRieng) || kyLuat.contains("buồng kỷ luật") || kyLuat.contains("giam riêng")) {
                    discLevel = 2;
                } else if (kyLuat.contains("cảnh cáo") || kyLuat.contains("khiển trách")) {
                    discLevel = 1;
                }

                int[] qStats = countGoodOrFairQuartersStats(d, milestone);
                int actualStreakQuarters = qStats[0];
                int actualTotalQuarters = qStats[1];
                int actualStreakMonths = countConsecutiveGoodOrFairMonths(d, milestone);

                int reqQuartersRed = requiredConsecutiveQuartersForReduction(totalMonths, isLifeFromDeath, isLife, priorCount, discLevel, hasReducedBefore, isSpecial);
                int reqTotalNonCont = requiredTotalQuartersNonContinuous(totalMonths, isLifeFromDeath, isLife, priorCount);
                int reqStreakNonCont = (isLife || isLifeFromDeath || totalMonths > 120.0) ? 4 : 2;
                int reqQuartersTT = requiredConsecutiveQuartersForTTCTH(totalMonths, isLife);

                boolean okQuartersRed = (actualStreakQuarters >= reqQuartersRed);
                String quarterPassNote = "";
                if (!okQuartersRed && !isLife && totalMonths <= 36.0 && actualStreakMonths >= 3 && priorCount == 0 && discLevel == 0) {
                    okQuartersRed = true;
                    quarterPassNote = " [Đạt theo Đ.5.1.b NQ 03/2024: đủ 03 tháng Khá liền kề]";
                } else if (!okQuartersRed && hasReducedBefore && actualTotalQuarters >= 4 && actualStreakQuarters >= Math.max(2, discLevel == 2 ? 5 : (discLevel == 1 ? 4 : 2))) {
                    okQuartersRed = true;
                    quarterPassNote = " [Đạt theo Đ.5.7 NQ 03/2024: giảm không liên tục đủ tổng >=4Q Khá, có >=2Q liền kề]";
                } else if (!okQuartersRed && !hasReducedBefore && totalMonths > 60.0 && actualTotalQuarters >= reqTotalNonCont && actualStreakQuarters >= Math.max(reqStreakNonCont, discLevel == 2 ? 5 : (discLevel == 1 ? 4 : 0))) {
                    okQuartersRed = true;
                    quarterPassNote = " [Đạt theo Đ.5.5 NQ 03/2024: Khá không liên tục đủ tổng " + actualTotalQuarters + "/" + reqTotalNonCont + "Q & >= " + reqStreakNonCont + "Q liền kề]";
                }

                boolean okQuartersTT = actualStreakQuarters >= reqQuartersTT;

                List<String> unpaidItems = new ArrayList<>();
                if (hasContent(d.optString("phat_tien_chua_thuc_hien", ""))) unpaidItems.add("Phạt tiền: " + d.optString("phat_tien_chua_thuc_hien").trim());
                if (hasContent(d.optString("boi_thuong_chua", ""))) unpaidItems.add("Bồi thường: " + d.optString("boi_thuong_chua").trim());
                if (hasContent(d.optString("tra_lai_tai_san_chua", ""))) unpaidItems.add("Trả tài sản: " + d.optString("tra_lai_tai_san_chua").trim());
                if (hasContent(d.optString("an_phi_hinh_su_chua", ""))) unpaidItems.add("Án phí HS: " + d.optString("an_phi_hinh_su_chua").trim());
                if (hasContent(d.optString("an_phi_dan_su_chua", ""))) unpaidItems.add("Án phí DS: " + d.optString("an_phi_dan_su_chua").trim());

                String tamDinhChi = d.optString("tam_dinh_chi", "").trim();
                boolean hadSuspension = hasContent(tamDinhChi);

                String noiCuTru = d.optString("noi_thuong_tru", "").trim();
                boolean hasClearResidence = !noiCuTru.isEmpty();

                int stt = countGiamAn + countTTCTH + countCanRaSoat + 1;
                sb.append(stt).append(". ").append(name.toUpperCase(Locale.getDefault()))
                  .append(" (SHSPN: ").append(d.optString("shspn", "—")).append(")\n")
                  .append("   • Tội danh: ").append(d.optString("toi_danh", "—")).append(" | Án: ").append(anText).append("\n")
                  .append("   • Thời gian: ").append(timeRuleDesc).append("\n")
                  .append("   • Xếp loại Khá/Tốt: ").append(actualStreakQuarters).append(" quý liền kề (tổng ")
                  .append(actualTotalQuarters).append(" quý; ").append(actualStreakMonths).append(" tháng liền kề)")
                  .append(" — Chuẩn giảm án: ").append(reqQuartersRed).append("Q liền kề")
                  .append(" | Chuẩn TTCTH: ").append(reqQuartersTT).append("Q liền kề").append(quarterPassNote).append("\n");

                if (!excludedCrimeReason.isEmpty()) {
                    sb.append("   • Loại trừ TTCTH (Điều 66.2 BLHS): ").append(excludedCrimeReason).append("\n");
                }
                if (priorCount > 0) {
                    sb.append("   • Tiền án (Đ.5.6 NQ 03/2024): ").append(priorCount).append(" tiền án (Đã cộng thêm ")
                      .append(totalMonths > 36.0 ? (priorCount * 2) : priorCount).append(" quý Khá vào tiêu chuẩn giảm án; không đủ ĐK TTCTH)\n");
                }
                if (!pass1YearInterval) {
                    sb.append("   • Khoảng cách 01 năm (Khoản 1 Điều 38 Luật THAHS): Chưa đủ 01 năm kể từ QĐ giảm án ngày ")
                      .append(formatDate(lastReductionDate)).append(" và án còn lại >= 01 năm\n");
                }
                if (discLevel > 0) {
                    sb.append("   • Kỷ luật/Giam riêng (Đ.5.8 NQ 03/2024): Có ghi nhận (Bắt buộc tối thiểu ")
                      .append(discLevel == 2 ? "05" : "04").append(" quý Khá liền kề sau QĐ tiến bộ)\n");
                }
                if (hadSuspension) {
                    sb.append("   • Tạm đình chỉ/Bắt buộc chữa bệnh (Đ.5.11 NQ 03/2024): Cần kèm xác nhận của UBND cấp xã/cơ sở y tế về việc chấp hành nghiêm chỉnh pháp luật trong thời gian tại ngoại\n");
                }
                if (isLife && isCorruptionEmbezzlement) {
                    sb.append("   • Án chung thân tội Tham ô/Nhận hối lộ (Đ.63.1 BLHS): Bắt buộc đã chủ động nộp lại ít nhất 3/4 tài sản tham ô, nhận hối lộ & hợp tác tích cực/lập công lớn\n");
                }
                if (!unpaidItems.isEmpty()) {
                    sb.append("   • Nghĩa vụ dân sự/HPBS chưa xong: ").append(android.text.TextUtils.join("; ", unpaidItems))
                      .append(" (Giảm án cần đạt >= 1/2 nghĩa vụ dân sự theo Đ.5.1.c NQ 03/2024; TTCTH cần xong 100% theo Đ.2.5 NQ 01/2018)\n");
                }

                boolean okTTCTHAll = passTTCTHTime && okQuartersTT && priorCount == 0 && excludedCrimeReason.isEmpty()
                        && passPriorReductionForTT && unpaidItems.isEmpty() && hasClearResidence && !hasNewCrime && !isLifeFromDeath;

                if (okTTCTHAll) {
                    countTTCTH++;
                    sb.append("   ✅ ĐỦ TIÊU CHUẨN XÉT THA TÙ TRƯỚC THỜI HẠN CÓ ĐIỀU KIỆN (Đ.66 BLHS & NQ 01/2018) & ĐỦ ĐK GIẢM ÁN\n")
                      .append("      (Lưu ý đối chiếu mục Nhân thân bản án về thời hạn đương nhiên xóa án tích theo Đ.70 BLHS)\n");
                } else if (passReductionTime && okQuartersRed && pass1YearInterval && unpaidItems.isEmpty()) {
                    countGiamAn++;
                    sb.append("   ✅ ĐỦ TIÊU CHUẨN ĐỀ NGHỊ GIẢM THỜI HẠN CHẤP HÀNH ÁN PHẠT TÙ (Đ.63 BLHS & NQ 03/2024)\n");
                } else {
                    countCanRaSoat++;
                    sb.append("   ⚠️ ĐẠT MỐC THỜI GIAN — CẦN RÀ SOÁT / ĐỐI CHIẾU HỒ SƠ: ");
                    List<String> reasons = new ArrayList<>();
                    if (!okQuartersRed) reasons.add("Chưa đủ quý xếp loại Khá/Tốt (" + actualStreakQuarters + "/" + reqQuartersRed + "Q liền kề)");
                    if (!pass1YearInterval) reasons.add("Chưa đủ khoảng cách 01 năm từ lần giảm gần nhất (Đ.38.1 Luật THAHS)");
                    if (!unpaidItems.isEmpty()) reasons.add("Còn nghĩa vụ dân sự/án phí/phạt tiền (kiểm tra biên lai nộp >= 1/2 NVDS để xét giảm án)");
                    if (passTTCTHTime && !excludedCrimeReason.isEmpty()) reasons.add("Tội danh thuộc diện không xét TTCTH theo Đ.66.2 BLHS");
                    if (passTTCTHTime && priorCount > 0) reasons.add("Có tiền án (không xét TTCTH, chỉ xét giảm án)");
                    if (passTTCTHTime && !passPriorReductionForTT) reasons.add("Án > 3 năm nhưng chưa giảm án lần nào (chưa đủ ĐK TTCTH theo Đ.2.1 NQ 01/2018)");
                    if (hasNewCrime) reasons.add("Phạm tội mới (cần đủ 1/2 hoặc 2/3 hình phạt chung theo Đ.5.9-10 NQ 03/2024)");
                    sb.append(android.text.TextUtils.join("; ", reasons)).append("\n");
                }
                sb.append("\n");
            }

            if ((countGiamAn + countTTCTH + countCanRaSoat) == 0) {
                report.setText("Không có phạm nhân nào đạt mốc thời gian xét giảm án hoặc TTCTH tính đến ngày " + formatDate(milestone) + ".");
            } else {
                String headerSummary = "BÁO CÁO RÀ SOÁT ĐỢT XÉT MỐC " + formatDate(milestone) + "\n" +
                        "Căn cứ: BLHS (Đ.63, 64, 66, 70), Luật THAHS (Đ.38), NQ 03/2024/NQ-HĐTP, NQ 01/2018/NQ-HĐTP, NĐ 170/2026/NĐ-CP\n" +
                        "• Đủ điều kiện TTCTH có điều kiện: " + countTTCTH + " hồ sơ\n" +
                        "• Đủ điều kiện đề nghị Giảm thời hạn: " + countGiamAn + " hồ sơ\n" +
                        "• Đạt mốc thời gian nhưng cần đối chiếu quý xếp loại / biên lai NVDS (>=1/2) / tiền án: " + countCanRaSoat + " hồ sơ\n" +
                        "--------------------------------------------------\n\n";
                report.setText(headerSummary + sb);
            }
        });

        new AlertDialog.Builder(this)
                .setTitle("SÀNG LỌC GIẢM ÁN & TTCTH (NQ 03/2024 & NQ 01/2018)")
                .setView(layout)
                .setPositiveButton("ĐÓNG", null)
                .show();
    }

    // =========================================================
    // NHẬP HỒ SƠ TỰ ĐỘNG TỪ FILE WORD (.DOCX) VÀ EXCEL (.XLSX)
    // =========================================================

    private void startImportFromFile() {
        new AlertDialog.Builder(this)
                .setTitle("NHẬP HỒ SƠ TỪ TỆP WORD / EXCEL")
                .setMessage("Hỗ trợ đọc 100% Offline trên điện thoại:\n" +
                        "• Tệp Word (.docx): Phiếu PT78 hoặc Phiếu trích ngang thông tin phạm nhân (ví dụ: 01_HoangVanAn.docx) → Tự điền vào biểu mẫu để kiểm tra trước khi lưu.\n" +
                        "• Tệp Excel (.xlsx): Danh sách phạm nhân (chuẩn cột ứng dụng hoặc bảng danh sách Đội) → Xem trước và nhập hàng loạt nhiều phạm nhân cùng lúc.")
                .setNegativeButton("HỦY", null)
                .setPositiveButton("CHỌN TỆP (.DOCX / .XLSX)", (dialog, which) -> {
                    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    intent.setType("*/*");
                    intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                    });
                    launchExternalActivity(intent, REQ_IMPORT_FILE);
                })
                .show();
    }

    private String getDisplayFileName(Uri uri) {
        String name = "";
        Cursor c = null;
        try {
            c = getContentResolver().query(uri, null, null, null, null);
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) name = c.getString(idx);
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        if (name == null || name.isEmpty()) {
            String path = uri.getPath();
            if (path != null) {
                int slash = path.lastIndexOf('/');
                name = slash >= 0 ? path.substring(slash + 1) : path;
            }
        }
        return name == null ? "" : name;
    }

    private void handleImportedFileUri(Uri uri) {
        try {
            String fileName = getDisplayFileName(uri).toLowerCase(Locale.ROOT);
            if (fileName.endsWith(".docx")) {
                importFromDocxUri(uri);
            } else if (fileName.endsWith(".xlsx")) {
                importFromXlsxUri(uri);
            } else if (fileName.endsWith(".doc") || fileName.endsWith(".xls")) {
                showMessage("Định dạng cũ (.doc/.xls) chưa hỗ trợ trực tiếp. Vui lòng lưu tệp sang chuẩn .docx hoặc .xlsx rồi chọn lại.");
            } else {
                // Thử nhận diện cấu trúc ZIP bên trong (word/document.xml hoặc xl/workbook.xml)
                String kind = detectOfficeZipKind(uri);
                if ("docx".equals(kind)) importFromDocxUri(uri);
                else if ("xlsx".equals(kind)) importFromXlsxUri(uri);
                else showMessage("Không nhận diện được tệp. Chỉ hỗ trợ tệp Word (.docx) hoặc Excel (.xlsx).");
            }
        } catch (Exception e) {
            showMessage("Lỗi đọc tệp nhập liệu: " + e.getMessage());
        }
    }

    private String detectOfficeZipKind(Uri uri) {
        try (InputStream in = getContentResolver().openInputStream(uri);
             ZipInputStream zis = new ZipInputStream(in)) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                String n = entry.getName();
                if ("word/document.xml".equals(n)) return "docx";
                if ("xl/workbook.xml".equals(n)) return "xlsx";
            }
        } catch (Exception ignored) {}
        return "";
    }

    // ---------------------------------------------------------
    // BỘ ĐỌC FILE WORD (.DOCX) -> TỰ ĐỘNG ĐIỀN FORM HỒ SƠ
    // ---------------------------------------------------------
    private void importFromDocxUri(Uri uri) throws Exception {
        List<String> paragraphs = new ArrayList<>();
        try (InputStream in = getContentResolver().openInputStream(uri);
             ZipInputStream zis = new ZipInputStream(in)) {
            ZipEntry entry;
            boolean foundDoc = false;
            while ((entry = zis.getNextEntry()) != null) {
                if ("word/document.xml".equals(entry.getName())) {
                    foundDoc = true;
                    XmlPullParserFactory factory = XmlPullParserFactory.newInstance();
                    factory.setNamespaceAware(true);
                    XmlPullParser parser = factory.newPullParser();
                    parser.setInput(zis, "UTF-8");

                    StringBuilder curPara = new StringBuilder();
                    boolean inParagraph = false;
                    int event = parser.getEventType();
                    while (event != XmlPullParser.END_DOCUMENT) {
                        String tag = parser.getName();
                        if (event == XmlPullParser.START_TAG) {
                            if ("p".equals(tag)) {
                                inParagraph = true;
                                curPara.setLength(0);
                            } else if ("tab".equals(tag) && inParagraph) {
                                curPara.append(" ; ");
                            } else if ("br".equals(tag) && inParagraph) {
                                curPara.append("\\n");
                            } else if ("t".equals(tag) && inParagraph) {
                                String txt = parser.nextText();
                                if (txt != null) curPara.append(txt);
                            }
                        } else if (event == XmlPullParser.END_TAG && "p".equals(tag)) {
                            String line = cleanDocxDots(curPara.toString());
                            if (!line.isEmpty()) paragraphs.add(line);
                            inParagraph = false;
                        }
                        event = parser.next();
                    }
                    break;
                }
            }
            if (!foundDoc) throw new Exception("Tệp Word .docx không hợp lệ (thiếu word/document.xml).");
        }

        if (paragraphs.isEmpty()) {
            showMessage("Tệp Word trống hoặc không có văn bản đọc được.");
            return;
        }

        JSONObject extracted = parseDocxParagraphsToRecordData(paragraphs, getDisplayFileName(uri));
        showFormWithPrefilledData(extracted, "HỒ SƠ NẠP TỪ WORD");
    }

    private String cleanDocxDots(String s) {
        if (s == null) return "";
        String cleaned = s.replaceAll("[\\.…_]{3,}", " ")
                .replaceAll("\\s+", " ")
                .trim();
        return cleaned;
    }

    private JSONObject parseDocxParagraphsToRecordData(List<String> lines, String fileName) throws Exception {
        JSONObject d = new JSONObject();
        StringBuilder fullText = new StringBuilder();
        for (String line : lines) {
            fullText.append(line).append("\\n");
        }
        String joined = fullText.toString();

        java.util.regex.Matcher mShspn = java.util.regex.Pattern.compile("(?i)(?:SHSPN|Số hồ sơ|Mã hồ sơ)[:\\s]*([A-Za-z0-9/\\-]+)").matcher(joined);
        if (mShspn.find()) d.put("shspn", mShspn.group(1).trim());

        for (String line : lines) {
            String[] segments = line.split("\\s*;\\s*");
            for (String seg : segments) {
                mapLabelValueToJson(d, seg.trim());
            }
        }

        java.util.regex.Matcher mBanAn = java.util.regex.Pattern.compile("(?i)Bản án(?:/Quyết định)?\\s*số\\s*([^\\s,;]+)\\s*ngày\\s*([0-9/\\-]+)\\s*(?:của\\s*TAND\\s*(.+))?").matcher(joined);
        if (mBanAn.find()) {
            if (d.optString("ban_an_so").isEmpty()) d.put("ban_an_so", mBanAn.group(1).trim());
            if (d.optString("ban_an_ngay").isEmpty()) d.put("ban_an_ngay", mBanAn.group(2).trim());
            if (mBanAn.group(3) != null && d.optString("ban_an_tand").isEmpty()) d.put("ban_an_tand", mBanAn.group(3).trim());
        }

        java.util.regex.Matcher mTha = java.util.regex.Pattern.compile("(?i)Quyết định\\s*T\\.?H\\.?A\\s*(?:phạt tù)?\\s*số\\s*([^\\s,;]+)\\s*ngày\\s*([0-9/\\-]+)\\s*(?:của\\s*TAND\\s*(.+))?").matcher(joined);
        if (mTha.find()) {
            if (d.optString("tha_phat_tu_so").isEmpty()) d.put("tha_phat_tu_so", mTha.group(1).trim());
            if (d.optString("tha_phat_tu_ngay").isEmpty()) d.put("tha_phat_tu_ngay", mTha.group(2).trim());
            if (mTha.group(3) != null && d.optString("tha_phat_tu_tand").isEmpty()) d.put("tha_phat_tu_tand", mTha.group(3).trim());
        }

        if (d.optString("ho_ten").isEmpty() && fileName != null) {
            String base = fileName.replaceFirst("(?i)\\.docx$", "")
                    .replaceFirst("^[0-9]+[._\\-\\s]*", "")
                    .replace('_', ' ')
                    .trim();
            if (!base.isEmpty()) d.put("ho_ten", base);
        }

        if (d.optString("ly_lich_ho_ten").isEmpty()) d.put("ly_lich_ho_ten", d.optString("ho_ten", ""));
        if (d.optString("ly_lich_ngay_sinh").isEmpty()) d.put("ly_lich_ngay_sinh", d.optString("ngay_sinh", ""));
        if (d.optString("ly_lich_toi_danh").isEmpty()) d.put("ly_lich_toi_danh", d.optString("toi_danh", ""));
        if (d.optString("ly_lich_ngay_bat").isEmpty()) d.put("ly_lich_ngay_bat", d.optString("ngay_bat", ""));
        if (d.optString("ly_lich_an_phat").isEmpty()) d.put("ly_lich_an_phat", d.optString("an_phat", ""));
        if (d.optString("plqc").isEmpty()) d.put("plqc", "B1");
        return d;
    }

    private void mapLabelValueToJson(JSONObject d, String segment) throws Exception {
        int colon = segment.indexOf(':');
        if (colon <= 0) return;
        String rawLabel = segment.substring(0, colon).trim().toLowerCase(Locale.ROOT);
        String val = segment.substring(colon + 1).trim();
        if (val.isEmpty()) return;

        if (rawLabel.contains("họ tên phạm nhân") || rawLabel.equals("họ và tên") || rawLabel.equals("họ tên")) {
            if (d.optString("ho_ten").isEmpty()) d.put("ho_ten", val);
        } else if (rawLabel.contains("họ tên khác") || rawLabel.contains("tên gọi khác")) {
            d.put("ho_ten_khac", val);
        } else if (rawLabel.contains("ngày sinh") || rawLabel.contains("sinh ngày") || rawLabel.equals("năm sinh")) {
            if (d.optString("ngay_sinh").isEmpty()) d.put("ngay_sinh", val);
        } else if (rawLabel.contains("quê quán") || rawLabel.contains("nguyên quán")) {
            d.put("que_quan", val);
        } else if (rawLabel.contains("nơi thường trú") || rawLabel.contains("trú quán") || rawLabel.contains("nơi đktt") || rawLabel.contains("hộ khẩu")) {
            d.put("noi_thuong_tru", val);
        } else if (rawLabel.contains("cccd") || rawLabel.contains("căn cước") || rawLabel.contains("cmnd") || rawLabel.contains("hộ chiếu")) {
            d.put("cccd", val);
        } else if (rawLabel.equals("ngày cấp")) {
            d.put("cccd_ngay_cap", val);
        } else if (rawLabel.equals("nơi cấp")) {
            d.put("cccd_noi_cap", val);
        } else if (rawLabel.equals("dân tộc")) {
            d.put("dan_toc", val);
        } else if (rawLabel.equals("quốc tịch")) {
            d.put("quoc_tich", val);
        } else if (rawLabel.equals("tôn giáo")) {
            d.put("ton_giao", val);
        } else if (rawLabel.contains("học vấn") || rawLabel.contains("trình độ")) {
            d.put("trinh_do_hoc_van", val);
        } else if (rawLabel.contains("tội danh") || rawLabel.contains("can tội") || rawLabel.equals("tội")) {
            if (d.optString("toi_danh").isEmpty()) d.put("toi_danh", val);
        } else if (rawLabel.contains("ngày bắt") || rawLabel.contains("bị bắt ngày")) {
            if (d.optString("ngay_bat").isEmpty()) d.put("ngay_bat", val);
        } else if (rawLabel.contains("án phạt") || rawLabel.contains("mức án") || rawLabel.contains("hình phạt")) {
            if (d.optString("an_phat").isEmpty()) d.put("an_phat", val);
        } else if (rawLabel.contains("ngày đến trại") || rawLabel.contains("ngày nhập trại") || rawLabel.equals("ngày nhập")) {
            d.put("ngay_den_trai", val);
        } else if (rawLabel.contains("tạm giữ") || rawLabel.contains("tạm giam")) {
            d.put("tam_giu_tam_giam", val);
        } else if (rawLabel.startsWith("tiền án")) {
            d.put("tien_an", val);
        } else if (rawLabel.startsWith("tiền sự")) {
            d.put("tien_su", val);
        } else if (rawLabel.contains("ma túy") || rawLabel.contains("ma tuý")) {
            d.put("tien_su_ma_tuy", val);
        } else if (rawLabel.contains("bệnh tật")) {
            d.put("tien_su_benh_tat", val);
        } else if (rawLabel.contains("phạt tiền")) {
            d.put("phat_tien", val);
        } else if (rawLabel.contains("bồi thường")) {
            d.put("boi_thuong", val);
        } else if (rawLabel.contains("án phí hình sự")) {
            d.put("an_phi_hinh_su", val);
        } else if (rawLabel.contains("án phí dân sự")) {
            d.put("an_phi_dan_su", val);
        } else if (rawLabel.contains("tóm tắt hành vi")) {
            d.put("tom_tat_hanh_vi", val);
        } else if (rawLabel.contains("phân loại quản chế") || rawLabel.equals("plqc")) {
            d.put("plqc", val);
        } else if (rawLabel.contains("sử dụng từ ngày")) {
            d.put("su_dung_tu_ngay", val);
        } else if (rawLabel.equals("đến ngày")) {
            d.put("den_ngay", val);
        }
    }

    private void showFormWithPrefilledData(JSONObject prefilledData, String bannerTitle) {
        currentRecordId = "";
        showForm(null);
        pendingImportData = prefilledData;
        for (int i = 0; i < fieldKeys.size(); i++) {
            String key = fieldKeys.get(i);
            String val = prefilledData.optString(key, "");
            if (!val.isEmpty()) {
                fields.get(i).setText(val);
            }
        }
        showMessage(bannerTitle + ": Đã tự động điền thông tin. Vui lòng kiểm tra và bấm LƯU HỒ SƠ.");
    }

    // ---------------------------------------------------------
    // BỘ ĐỌC FILE EXCEL (.XLSX) -> XEM TRƯỚC & NHẬP HÀNG LOẠT
    // ---------------------------------------------------------
    private void importFromXlsxUri(Uri uri) throws Exception {
        List<String> sharedStrings = new ArrayList<>();
        byte[] sheetBytes = null;

        try (InputStream in = getContentResolver().openInputStream(uri);
             ZipInputStream zis = new ZipInputStream(in)) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                String name = entry.getName();
                if ("xl/sharedStrings.xml".equals(name)) {
                    sharedStrings = parseXlsxSharedStrings(zis);
                } else if ("xl/worksheets/sheet1.xml".equals(name)) {
                    java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = zis.read(buf)) > 0) baos.write(buf, 0, n);
                    sheetBytes = baos.toByteArray();
                }
            }
        }

        if (sheetBytes == null) {
            throw new Exception("Không tìm thấy trang tính sheet1.xml trong tệp Excel .xlsx.");
        }

        List<Map<Integer, String>> rows = parseXlsxSheetRows(new java.io.ByteArrayInputStream(sheetBytes), sharedStrings);
        if (rows.size() < 2) {
            showMessage("Tệp Excel không có dữ liệu hồ sơ.");
            return;
        }

        int headerRowIdx = -1;
        for (int r = 0; r < Math.min(5, rows.size()); r++) {
            for (String cellVal : rows.get(r).values()) {
                String low = cellVal.toLowerCase(Locale.ROOT);
                if (low.contains("họ và tên") || low.contains("họ tên") || low.contains("tội danh") || low.contains("can tội")) {
                    headerRowIdx = r;
                    break;
                }
            }
            if (headerRowIdx >= 0) break;
        }
        if (headerRowIdx < 0) headerRowIdx = 0;

        Map<Integer, String> headerMap = rows.get(headerRowIdx);
        Map<Integer, String> subHeaderMap = (headerRowIdx + 1 < rows.size()) ? rows.get(headerRowIdx + 1) : new HashMap<>();

        List<JSONObject> parsedRecords = new ArrayList<>();
        for (int r = headerRowIdx + 1; r < rows.size(); r++) {
            Map<Integer, String> rowCells = rows.get(r);
            if (rowCells.isEmpty()) continue;

            JSONObject d = new JSONObject();
            for (Map.Entry<Integer, String> cell : rowCells.entrySet()) {
                int colIdx = cell.getKey();
                String val = cell.getValue().trim();
                if (val.isEmpty()) continue;

                String h1 = headerMap.containsKey(colIdx) ? headerMap.get(colIdx).trim() : "";
                String h2 = subHeaderMap.containsKey(colIdx) ? subHeaderMap.get(colIdx).trim() : "";
                mapExcelColumnToData(d, h1, h2, val);
            }

            String hoTen = d.optString("ho_ten", "").trim();
            if (hoTen.isEmpty() || hoTen.equalsIgnoreCase("Họ và tên") || hoTen.equalsIgnoreCase("Họ và Tên / Năm Sinh - Quê Quán")) {
                continue;
            }
            if (d.optString("ly_lich_ho_ten").isEmpty()) d.put("ly_lich_ho_ten", hoTen);
            if (d.optString("ly_lich_ngay_sinh").isEmpty()) d.put("ly_lich_ngay_sinh", d.optString("ngay_sinh", ""));
            if (d.optString("ly_lich_toi_danh").isEmpty()) d.put("ly_lich_toi_danh", d.optString("toi_danh", ""));
            if (d.optString("ly_lich_ngay_bat").isEmpty()) d.put("ly_lich_ngay_bat", d.optString("ngay_bat", ""));
            if (d.optString("ly_lich_an_phat").isEmpty()) d.put("ly_lich_an_phat", d.optString("an_phat", ""));
            if (d.optString("plqc").isEmpty()) d.put("plqc", "B1");

            parsedRecords.add(d);
        }

        if (parsedRecords.isEmpty()) {
            showMessage("Không trích xuất được phạm nhân nào từ tệp Excel. Hãy kiểm tra tên cột tiêu đề (Họ và tên, Ngày sinh, Tội danh, Ngày bắt, Mức án...).");
            return;
        }

        showExcelImportConfirmDialog(parsedRecords);
    }

    private void mapExcelColumnToData(JSONObject d, String h1, String h2, String val) throws Exception {
        String low1 = h1.toLowerCase(Locale.ROOT);
        String low2 = h2.toLowerCase(Locale.ROOT);
        if ((low1.contains("ngày") || low1.contains("năm sinh")) && val.matches("\\d{5}(\\.\\d+)?")) {
            java.util.Calendar serial = java.util.Calendar.getInstance();
            serial.clear();
            serial.set(1899, java.util.Calendar.DECEMBER, 30);
            serial.add(java.util.Calendar.DAY_OF_MONTH, (int) Double.parseDouble(val));
            val = formatDate(serial.getTime());
        }

        String monthHeader = low2.matches("^(0?[1-9]|1[0-2])/(20)?\\d{2}$") ? low2
                : (low1.matches("^(0?[1-9]|1[0-2])/(20)?\\d{2}$") ? low1 : "");
        if (!monthHeader.isEmpty()) {
            String[] parts = monthHeader.split("/");
            int m = Integer.parseInt(parts[0]);
            int y = Integer.parseInt(parts[1]);
            if (y < 100) y += 2000;
            String sym = ratingSymbol(val);
            if (!sym.isEmpty() && !"CĐ".equals(sym)) {
                d.put("rating_" + y + "_" + String.format(Locale.US, "%02d", m), sym);
            }
            return;
        }

        if (low1.contains("họ và tên") || low1.contains("họ tên")) {
            if (val.contains("/")) {
                String[] p = val.split("/", 2);
                d.put("ho_ten", p[0].trim());
                String rest = p[1].trim();
                if (rest.contains("—") || rest.contains("-")) {
                    String[] bo = rest.split("[—\\-]", 2);
                    if (d.optString("ngay_sinh").isEmpty()) d.put("ngay_sinh", bo[0].trim());
                    if (bo.length > 1 && d.optString("que_quan").isEmpty()) d.put("que_quan", bo[1].trim());
                } else if (d.optString("ngay_sinh").isEmpty()) {
                    d.put("ngay_sinh", rest);
                }
            } else {
                d.put("ho_ten", val);
            }
        } else if (low1.contains("shspn") || low1.contains("số hồ sơ")) {
            d.put("shspn", val);
        } else if (low1.contains("ngày sinh") || low1.contains("năm sinh")) {
            d.put("ngay_sinh", val);
        } else if (low1.contains("quê quán") || low1.contains("nguyên quán")) {
            d.put("que_quan", val);
        } else if (low1.contains("trú quán") || low1.contains("thường trú") || low1.contains("đktt")) {
            d.put("noi_thuong_tru", val);
        } else if (low1.contains("can tội") || low1.contains("tội danh")) {
            d.put("toi_danh", val);
        } else if (low1.contains("ngày bắt")) {
            d.put("ngay_bat", val);
        } else if (low1.contains("mức án") || low1.contains("án phạt")) {
            d.put("an_phat", val);
        } else if (low1.contains("ngày nhập") || low1.contains("đến trại")) {
            d.put("ngay_den_trai", val);
        } else if (low1.equals("t.a") || low1.contains("tiền án")) {
            d.put("tien_an", val);
        } else if (low1.equals("t.s") || low1.contains("tiền sự")) {
            d.put("tien_su", val);
        } else if (low1.equals("n.t") || low1.contains("ma túy") || low1.contains("ma tuý")) {
            d.put("nt", val);
            d.put("tien_su_ma_tuy", val);
        } else if (low1.contains("án giảm") || low1.contains("giảm thời hạn")) {
            d.put("giam_thoi_han", val);
        } else if (low1.contains("plqc") || low1.contains("phân loại")) {
            d.put("plqc", val);
        } else if (low1.contains("ghi chú")) {
            d.put("thong_tin_khac", val);
        }
    }

    private void showExcelImportConfirmDialog(List<JSONObject> parsedRecords) {
        StringBuilder preview = new StringBuilder();
        preview.append("Tìm thấy ").append(parsedRecords.size()).append(" hồ sơ phạm nhân từ tệp Excel:\\n\\n");
        for (int i = 0; i < parsedRecords.size(); i++) {
            JSONObject d = parsedRecords.get(i);
            preview.append(i + 1).append(". ")
                   .append(d.optString("ho_ten", ""))
                   .append(" (").append(d.optString("ngay_sinh", "chưa rõ NS")).append(")")
                   .append(" — Tội: ").append(d.optString("toi_danh", "—"))
                   .append(" — Án: ").append(d.optString("an_phat", "—"))
                   .append("\\n");
        }

        ScrollView scroll = new ScrollView(this);
        TextView tv = new TextView(this);
        tv.setText(preview.toString());
        tv.setTextSize(14);
        tv.setPadding(dp(18), dp(12), dp(18), dp(12));
        scroll.addView(tv);

        new AlertDialog.Builder(this)
                .setTitle("XÁC NHẬN NHẬP TỪ EXCEL")
                .setView(scroll)
                .setNegativeButton("HỦY", null)
                .setNeutralButton("NẠP HỒ SƠ ĐẦU VÀO FORM", (dialog, which) -> {
                    showFormWithPrefilledData(parsedRecords.get(0), "HỒ SƠ ĐẦU TIÊN TỪ EXCEL");
                })
                .setPositiveButton("NHẬP TẤT CẢ (" + parsedRecords.size() + " HỒ SƠ)", (dialog, which) -> {
                    try {
                        JSONArray existing = getRecords();
                        String nowStr = new SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(new Date());
                        long baseId = System.currentTimeMillis();
                        for (int i = 0; i < parsedRecords.size(); i++) {
                            JSONObject d = parsedRecords.get(i);
                            JSONObject rec = new JSONObject();
                            rec.put("id", String.valueOf(baseId + i));
                            rec.put("name", d.optString("ho_ten", ""));
                            rec.put("data", d);
                            rec.put("updated", nowStr);
                            existing.put(rec);
                        }
                        saveRecordsToSqlite(existing);
                        prefs.edit().putString(RECORDS, existing.toString()).commit();
                        showMessage("Đã nhập thành công " + parsedRecords.size() + " hồ sơ mới từ Excel!");
                        showHome();
                    } catch (Exception e) {
                        showMessage("Lỗi lưu danh sách nhập từ Excel: " + e.getMessage());
                    }
                })
                .show();
    }

    private List<String> parseXlsxSharedStrings(InputStream is) throws Exception {
        List<String> list = new ArrayList<>();
        XmlPullParserFactory factory = XmlPullParserFactory.newInstance();
        factory.setNamespaceAware(true);
        XmlPullParser parser = factory.newPullParser();
        parser.setInput(is, "UTF-8");

        StringBuilder curItem = new StringBuilder();
        boolean inSi = false;
        int event = parser.getEventType();
        while (event != XmlPullParser.END_DOCUMENT) {
            String tag = parser.getName();
            if (event == XmlPullParser.START_TAG) {
                if ("si".equals(tag)) {
                    inSi = true;
                    curItem.setLength(0);
                } else if ("t".equals(tag) && inSi) {
                    String txt = parser.nextText();
                    if (txt != null) curItem.append(txt);
                }
            } else if (event == XmlPullParser.END_TAG && "si".equals(tag)) {
                list.add(curItem.toString());
                inSi = false;
            }
            event = parser.next();
        }
        return list;
    }

    private List<Map<Integer, String>> parseXlsxSheetRows(InputStream is, List<String> sharedStrings) throws Exception {
        List<Map<Integer, String>> rows = new ArrayList<>();
        XmlPullParserFactory factory = XmlPullParserFactory.newInstance();
        factory.setNamespaceAware(true);
        XmlPullParser parser = factory.newPullParser();
        parser.setInput(is, "UTF-8");

        Map<Integer, String> curRow = null;
        int curColIndex = 0;
        String cellType = "";
        StringBuilder cellVal = new StringBuilder();
        boolean inCell = false;

        int event = parser.getEventType();
        while (event != XmlPullParser.END_DOCUMENT) {
            String tag = parser.getName();
            if (event == XmlPullParser.START_TAG) {
                if ("row".equals(tag)) {
                    curRow = new HashMap<>();
                } else if ("c".equals(tag) && curRow != null) {
                    inCell = true;
                    cellVal.setLength(0);
                    String ref = parser.getAttributeValue(null, "r");
                    cellType = parser.getAttributeValue(null, "t");
                    if (cellType == null) cellType = "";
                    curColIndex = ref != null ? xlsxColumnRefToIndex(ref) : (curColIndex + 1);
                } else if (("v".equals(tag) || "t".equals(tag)) && inCell) {
                    String txt = parser.nextText();
                    if (txt != null) cellVal.append(txt);
                }
            } else if (event == XmlPullParser.END_TAG) {
                if ("c".equals(tag) && inCell && curRow != null) {
                    String finalVal = cellVal.toString();
                    if ("s".equals(cellType)) {
                        try {
                            int idx = Integer.parseInt(finalVal.trim());
                            finalVal = (idx >= 0 && idx < sharedStrings.size()) ? sharedStrings.get(idx) : "";
                        } catch (Exception ignored) {}
                    }
                    if (!finalVal.trim().isEmpty()) {
                        curRow.put(curColIndex, finalVal.trim());
                    }
                    inCell = false;
                } else if ("row".equals(tag) && curRow != null) {
                    rows.add(curRow);
                    curRow = null;
                    curColIndex = 0;
                }
            }
            event = parser.next();
        }
        return rows;
    }

    private int xlsxColumnRefToIndex(String cellRef) {
        int col = 0;
        for (int i = 0; i < cellRef.length(); i++) {
            char ch = cellRef.charAt(i);
            if (ch >= 'A' && ch <= 'Z') {
                col = col * 26 + (ch - 'A' + 1);
            } else if (ch >= 'a' && ch <= 'z') {
                col = col * 26 + (ch - 'a' + 1);
            } else {
                break;
            }
        }
        return col > 0 ? col : 1;
    }

}
