#!/usr/bin/env python3
"""Thay than ham writeExcel bang loi goi XuatMau; tang phien ban 2.3."""
import re, sys, glob, os
app = sys.argv[1]
f = glob.glob(os.path.join(app, "smali*/vn/pt78/offline/MainActivity.smali"))
assert len(f) == 1, "khong thay MainActivity.smali"
s = open(f[0], encoding="utf-8").read()
new = (".method private writeExcel(Landroid/net/Uri;Ljava/lang/String;)V\n    .locals 0\n\n"
       "    invoke-static {p0, p1, p2}, Lvn/pt78/offline/pro/XuatMau;->write(Landroid/app/Activity;Landroid/net/Uri;Ljava/lang/String;)V\n\n"
       "    return-void\n.end method")
s, n = re.subn(r"\.method private writeExcel\(Landroid/net/Uri;Ljava/lang/String;\)V.*?\.end method", lambda m: new, s, flags=re.S)
assert n == 1, "khong thay writeExcel"
open(f[0], "w", encoding="utf-8").write(s)
# Phieu PT78: xuat Word bang cach dien vao mau
import shutil
os.makedirs(os.path.join(app, "assets"), exist_ok=True)
shutil.copy("PT78_Phieu.docx", os.path.join(app, "assets", "PT78_Phieu.docx"))
s = open(f[0], encoding="utf-8").read()
for name, sig, call, args in (
        ("writeDocx", "Landroid/net/Uri;Ljava/lang/String;", "write", "Ljava/lang/String;"),
        ("writeDocxAll", "Landroid/net/Uri;", "writeAll", "")):
    regs = "{p0, p1, p2}" if args else "{p0, p1}"
    s, n = re.subn(r"(\.method [^\n]*?" + name + r"\(" + re.escape(sig) + r"\)V)\n.*?\.end method",
        lambda m: m[1] + "\n    .locals 0\n\n    invoke-static " + regs + ", Lvn/pt78/offline/pro/XuatPhieu;->" + call
        + "(Landroid/app/Activity;Landroid/net/Uri;" + args + ")V\n\n    return-void\n.end method", s, flags=re.S)
    assert n == 1, "khong thay " + name
open(f[0], "w", encoding="utf-8").write(s)
# Nhac ky luat: goi khi mo ung dung
s, n = re.subn(r"(\.method [^\n]*?onCreate\(Landroid/os/Bundle;\)V\n\s*\.(?:locals|registers) \d+\n)",
    lambda m: m[1] + "\n    invoke-static/range {p0 .. p0}, Lvn/pt78/offline/pro/NhacKyLuat;->khoiDong(Landroid/app/Activity;)V\n", s)
assert n == 1, "khong thay onCreate"
open(f[0], "w", encoding="utf-8").write(s)
# Chen muc ky luat vao man hinh "Nhac viec & canh bao"
sc = glob.glob(os.path.join(app, "smali*/vn/pt78/offline/pro/Screens.smali"))
assert len(sc) == 1, "khong thay Screens.smali"
s = open(sc[0], encoding="utf-8").read()
s, n = re.subn(r"(\.method [^\n]*?alerts\(\)V.*?Core;->screen\(Ljava/lang/String;\)Landroid/widget/LinearLayout;\s+move-result-object ([vp]\d+)\n)",
    lambda m: m[1] + "\n    invoke-static/range {%s .. %s}, Lvn/pt78/offline/pro/NhacKyLuat;->muc(Landroid/widget/LinearLayout;)V\n" % (m[2], m[2]),
    s, count=1, flags=re.S)
assert n == 1, "khong thay alerts"
# Moc man han o man hinh Nhac viec: 90 -> 60 ngay, giong trang chu
def sau_muoi(m):
    t, k = re.subn(r"(const(?:-wide)?(?:/16)? [vp]\d+, )0x5a(L?)\b", r"\g<1>0x3c\2", m[0])
    assert k == 1 and "TRONG 90 NG" in t, "khong doi duoc moc 60 ngay (%d)" % k
    return t.replace("TRONG 90 NG", "TRONG 60 NG")
s = re.sub(r"\.method [^\n]*?alerts\(\)V.*?\.end method", sau_muoi, s, count=1, flags=re.S)
# Bao loi that khi mot ho so "khong tinh duoc"
def bao_loi(m):
    t, k = re.subn(r"(move-exception ([vp]\d+)\n)",
        lambda x: x[1] + "\n    invoke-static/range {%s .. %s}, Lvn/pt78/offline/pro/NhacKyLuat;->ghiLoi(Ljava/lang/Throwable;)V\n" % (x[2], x[2]), m[0])
    assert k >= 1, "khong thay cho bat loi"
    return t
s = re.sub(r"\.method [^\n]*?alerts\(\)V.*?\.end method", bao_loi, s, count=1, flags=re.S)
open(sc[0], "w", encoding="utf-8").write(s)
y = os.path.join(app, "apktool.yml")
t = open(y).read()
t, a = re.subn(r"versionCode: .*", "versionCode: 7", t)
t, b = re.subn(r"versionName: .*", "versionName: 2.4", t)
assert a == 1 and b == 1, "khong sua duoc phien ban"
open(y, "w").write(t)
print("Da va writeExcel.")

import glob as G
for fn in G.glob("luat_*.txt"):  # van ban them vao thu vien
    dich = os.path.join(app, "assets", "luat", fn[5:])
    if os.path.basename(fn) == "luat_10.txt":  # van ban mat: khong dong goi
        open(dich, "w", encoding="utf-8").write("Văn bản này không được lưu trong ứng dụng.")
        continue
    shutil.copy(fn, dich)
if os.path.exists("sua_ngay.py"):  # xoa tep nay khoi kho neu muon bo phan sua tinh ngay
    import subprocess
    subprocess.run([sys.executable, "sua_ngay.py", app], check=True)

# Phai chay SAU sua_ngay.py vi tep do tim ham theo ten goc
# Xet giam an phai tinh ca muc ky luat moi
ma = glob.glob(os.path.join(app, "smali*/vn/pt78/offline/MainActivity.smali"))
assert len(ma) == 1, "khong thay MainActivity.smali"
s = open(ma[0], encoding="utf-8").read()
sig = "isInDisciplineProbation(Lorg/json/JSONObject;)Z"
s, n = re.subn(r"\.method private (?:final )?" + re.escape(sig),
    lambda m: m[0].replace("isInDisciplineProbation", "isInDisciplineProbationGoc"), s)
assert n == 1, "khong thay isInDisciplineProbation"
s += """
.method private %s
    .locals 1
    invoke-direct {p0, p1}, Lvn/pt78/offline/MainActivity;->isInDisciplineProbationGoc(Lorg/json/JSONObject;)Z
    move-result v0
    invoke-static {p1, v0}, Lvn/pt78/offline/pro/NhacKyLuat;->dangThuThach(Lorg/json/JSONObject;Z)Z
    move-result v0
    return v0
.end method
""" % sig
sg = "(Lorg/json/JSONObject;Ljava/util/Date;Z)Ljava/lang/String;"
s, n = re.subn(r"\.method private (?:final )?evaluateBatchReductionStatus" + re.escape(sg),
    lambda m: m[0].replace("Status", "StatusGoc"), s)
assert n == 1, "khong thay evaluateBatchReductionStatus"
s += """
.method private evaluateBatchReductionStatus%s
    .locals 0
    invoke-static {p0, p1, p2, p3}, Lvn/pt78/offline/pro/XetGiamAn;->xet(Ljava/lang/Object;Lorg/json/JSONObject;Ljava/util/Date;Z)Ljava/lang/String;
    move-result-object p0
    return-object p0
.end method
""" % sg
open(ma[0], "w", encoding="utf-8").write(s)

# Khai bao bo nhan thong bao hang ngay
mf = os.path.join(app, "AndroidManifest.xml")
t = open(mf, encoding="utf-8").read()
quyen = "".join('<uses-permission android:name="android.permission.%s"/>\n    ' % q
                for q in ("POST_NOTIFICATIONS", "RECEIVE_BOOT_COMPLETED") if "android.permission.%s\"" % q not in t)
nhan = """<receiver android:name="vn.pt78.offline.pro.ThongBao" android:exported="false">
            <intent-filter>
                <action android:name="android.intent.action.BOOT_COMPLETED"/>
                <action android:name="android.intent.action.MY_PACKAGE_REPLACED"/>
            </intent-filter>
        </receiver>
    """
nhan += '<activity android:name="vn.pt78.offline.pro.MauBieu" android:exported="false"/>\n    '
nhan += '<activity android:name="vn.pt78.offline.pro.NhapPhieu" android:exported="false"/>\n    '
assert t.count("</application>") == 1 and t.count("<application") == 1, "khong sua duoc manifest"
t = t.replace("<application", quyen + "<application", 1).replace("</application>", nhan + "</application>")
open(mf, "w", encoding="utf-8").write(t)
