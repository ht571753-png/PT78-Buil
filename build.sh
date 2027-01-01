#!/bin/sh
# Can: JDK, apktool, d8, zipalign, apksigner, android.jar
# Dung: ANDROID_JAR=/duong/dan/android.jar sh build.sh PT78-Pro-2_2.apk pt78.keystore
set -e
apktool d -f "$1" -o app
python3 patch_mau.py app
mkdir -p cls dex
javac -encoding utf-8 --release 8 -cp "$ANDROID_JAR" -d cls XuatMau.java XuatPhieu.java HanThuThach.java NhacKyLuat.java LuatGiamAn.java XetGiamAn.java BoCuc.java LichCongViec.java XepLoaiTo.java ThongBao.java LichSu.java XuatDanhSach.java MauWord.java MauBieu.java DocPhieu.java NhapPhieu.java
d8 --min-api 24 --lib "$ANDROID_JAR" --output dex cls/vn/pt78/offline/pro/*.class
apktool b app -o chua-ky.apk
cp dex/classes.dex classes4.dex
zip -q chua-ky.apk classes4.dex
zipalign -f 4 chua-ky.apk can-le.apk
apksigner sign --ks "$2" ${KS_PASS:+--ks-pass env:KS_PASS} --out PT78-Pro-2_3.apk can-le.apk
apksigner verify PT78-Pro-2_3.apk
echo "Xong: PT78-Pro-2_3.apk"
