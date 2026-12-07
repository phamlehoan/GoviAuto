# Govi Auto — quy tắc R8/ProGuard cho bản release

# Giữ số dòng cho stacktrace (báo cáo lỗi đọc được); ẩn tên file nguồn
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod
-renamesourcefileattribute SourceFile

# AudioShellMain được đẩy lên điện thoại và chạy bằng quyền shell qua `app_process ... com.phamlehoan.goviauto.aa.AudioShellMain`
# (gọi theo TÊN lớp, không có tham chiếu nào trong mã) — R8 sẽ xoá/đổi tên nếu không giữ.
-keep class com.phamlehoan.goviauto.aa.AudioShellMain { *; }
-keep class com.phamlehoan.goviauto.aa.AudioShellMain$* { *; }

# Reflection vào API ẩn của framework (SystemProperties, createRfcommSocket, PowerManager.wakeUp…) nằm trong lớp
# hệ thống — không bị đổi tên, chỉ cần không báo thiếu lớp.
-dontwarn android.net.wifi.**
-dontwarn android.bluetooth.**

# Shizuku chỉ được dò bằng Class.forName (có thể không có mặt)
-dontwarn rikka.shizuku.**

# ZXing (vẽ mã QR chuyển khoản)
-dontwarn com.google.zxing.**

# Gỡ lỗi không dây (libadb-android + Conscrypt + SPAKE2 + sun-security-android)
-keep class io.github.muntashirakon.** { *; }
-keep class org.conscrypt.** { *; }
-keep class android.sun.** { *; }
-keep class com.github.muntashirakon.** { *; }
-dontwarn io.github.muntashirakon.**
-dontwarn org.conscrypt.**
-dontwarn android.sun.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn javax.naming.**
-dontwarn sun.security.**
