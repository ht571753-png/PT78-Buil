#!/usr/bin/env python3
"""Sua loi lech ngay dat moc (PT78 Pro 2.2).
Dung:  apktool d PT78-Pro-2_2.apk -o app
       python3 sua_ngay.py app
       apktool b app -o moi.apk   (sau do zipalign va apksigner bang pt78.keystore)
"""
import re, sys, glob, os

HELPER = """.class public final Lvn/pt78/offline/pro/PtDate;
.super Ljava/lang/Object;

# so thang theo lich tu p0 den p1
.method public static monthsBetween(Ljava/util/Date;Ljava/util/Date;)D
    .registers 12
    invoke-static {}, Ljava/util/Calendar;->getInstance()Ljava/util/Calendar;
    move-result-object v0
    const/4 v1, 0x0
    move-object v2, p0
    :loop
    invoke-virtual {v0, p0}, Ljava/util/Calendar;->setTime(Ljava/util/Date;)V
    const/4 v3, 0x2
    add-int/lit8 v4, v1, 0x1
    invoke-virtual {v0, v3, v4}, Ljava/util/Calendar;->add(II)V
    invoke-virtual {v0}, Ljava/util/Calendar;->getTime()Ljava/util/Date;
    move-result-object v3
    invoke-virtual {v3, p1}, Ljava/util/Date;->after(Ljava/util/Date;)Z
    move-result v4
    if-nez v4, :done
    move-object v2, v3
    add-int/lit8 v1, v1, 0x1
    goto :loop
    :done
    invoke-virtual {p1}, Ljava/util/Date;->getTime()J
    move-result-wide v4
    invoke-virtual {v2}, Ljava/util/Date;->getTime()J
    move-result-wide v6
    invoke-virtual {v3}, Ljava/util/Date;->getTime()J
    move-result-wide v8
    sub-long/2addr v4, v6
    sub-long/2addr v8, v6
    long-to-double v4, v4
    long-to-double v8, v8
    div-double/2addr v4, v8
    int-to-double v6, v1
    add-double/2addr v4, v6
    return-wide v4
.end method

# nhieu toi co chung than: moc 15 nam (dac biet 12 nam)
.method public static nhieuToi(Ljava/lang/Object;D)D
    .registers 5
    invoke-static {p0}, Ljava/lang/String;->valueOf(Ljava/lang/Object;)Ljava/lang/String;
    move-result-object v0
    invoke-virtual {v0}, Ljava/lang/String;->toLowerCase()Ljava/lang/String;
    move-result-object v0
    const-string v1, "nhi\u1ec1u t\u1ed9i"
    invoke-virtual {v0, v1}, Ljava/lang/String;->contains(Ljava/lang/CharSequence;)Z
    move-result v1
    if-nez v1, :multi
    const-string v1, "t\u1ed5ng h\u1ee3p"
    invoke-virtual {v0, v1}, Ljava/lang/String;->contains(Ljava/lang/CharSequence;)Z
    move-result v1
    if-nez v1, :multi
    const-string v1, ";"
    invoke-virtual {v0, v1}, Ljava/lang/String;->contains(Ljava/lang/CharSequence;)Z
    move-result v1
    if-nez v1, :multi
    const-string v1, ","
    invoke-virtual {v0, v1}, Ljava/lang/String;->contains(Ljava/lang/CharSequence;)Z
    move-result v1
    if-nez v1, :multi
    return-wide p1
    :multi
    const-wide/high16 v0, 0x4062000000000000L
    cmpl-double v0, p1, v0
    if-ltz v0, :special
    const-wide v0, 0x4066800000000000L
    return-wide v0
    :special
    const-wide/high16 v0, 0x4062000000000000L
    return-wide v0
.end method
"""

# ten ham: (lenh nap ngay bat dau/ket thuc vao thanh ghi tam, cap thanh ghi goi)
SPOTS = {
    "evaluateBatchReductionStatus(": ("move-object/from16 v5, p2", "v12, v5"),
    "lambda$showEligibilityScreeningDialog$72(": ("move-object/from16 v5, v29", "v5, v11"),
}

def patch(src):
    for name, (move, regs) in SPOTS.items():
        m = re.search(r"\.method [^\n]*" + re.escape(name) + r".*?\.end method", src, re.S)
        assert m, "khong thay ham " + name
        body, n = re.subn(
            r"const-wide[\w/]* (v\d+), 0x41e397f208000000L[^\n]*\n(?:\s*(?:\.[^\n]*)?\n)*\s*div-double(?:/2addr)? \1[^\n]*\n",
            lambda x: x[0] + f"\n    {move}\n\n    invoke-static {{{regs}}}, Lvn/pt78/offline/pro/PtDate;->monthsBetween(Ljava/util/Date;Ljava/util/Date;)D\n\n    move-result-wide {x[1]}\n",
            m[0])
        assert n == 1, f"{name}: tim thay {n} cho, dung lai"
        src = src[:m.start()] + body + src[m.end():]
    # moc chung than nhieu toi khi ra soat hang loat
    m = re.search(r"\.method [^\n]*evaluateBatchReductionStatus\(.*?\.end method", src, re.S)
    body, n = re.subn(r"(const-wide/high16 v5, 0x4062000000000000L(?:(?!\.end method).)*?)(\n[ \t]*cmpl-double v1, v17, v5)",
        lambda x: x[1] + "\n    invoke-static {v13, v5, v6}, Lvn/pt78/offline/pro/PtDate;->nhieuToi(Ljava/lang/Object;D)D\n\n    move-result-wide v5\n" + x[2],
        m[0], flags=re.S)
    assert n == 1, "khong tim thay cho so moc chung than"
    src = src[:m.start()] + body + src[m.end():]
    return src

if __name__ == "__main__":
    f = glob.glob(os.path.join(sys.argv[1], "smali*/vn/pt78/offline/MainActivity.smali"))
    assert len(f) == 1, "khong thay MainActivity.smali"
    s = patch(open(f[0], encoding="utf-8").read())
    d = os.path.join(f[0].split("/vn/pt78/")[0], "vn/pt78/offline/pro")
    os.makedirs(d, exist_ok=True)
    open(os.path.join(d, "PtDate.smali"), "w").write(HELPER)
    open(f[0], "w", encoding="utf-8").write(s)
    print("Da sua 2 cho.")
