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
y = os.path.join(app, "apktool.yml")
t = open(y).read()
t, a = re.subn(r"versionCode: .*", "versionCode: 6", t)
t, b = re.subn(r"versionName: .*", "versionName: 2.3", t)
assert a == 1 and b == 1, "khong sua duoc phien ban"
open(y, "w").write(t)
print("Da va writeExcel.")
