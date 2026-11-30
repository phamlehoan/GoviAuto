# Govi Remote — quy tắc R8/ProGuard cho bản release

# Giữ số dòng cho stacktrace (crash báo cáo đọc được); ẩn tên file nguồn
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod
-renamesourcefileattribute SourceFile

# SoftApCallback: tạo bằng java.lang.reflect.Proxy tới interface của framework (GpsSharingService).
# Phương thức được gọi theo TÊN ("onConnectedClientsChanged"…) — không được đổi tên/loại bỏ.
-keep class com.phamlehoan.gnaviclient.service.GpsSharingService { *; }
-keep class com.phamlehoan.gnaviclient.service.GpsSharingService$* { *; }

# Dịch vụ / Activity / Receiver khai báo trong manifest đã được AGP giữ tự động.

# BluetoothSPPServer / HTTP server tự viết: giữ lớp callback (gọi qua interface lồng nhau)
-keep class com.phamlehoan.gnaviclient.service.BluetoothSPPServer { *; }
-keep class com.phamlehoan.gnaviclient.service.BluetoothSPPServer$* { *; }
-keep class com.phamlehoan.gnaviclient.service.SimpleHttpServer { *; }
-keep class com.phamlehoan.gnaviclient.service.SimpleHttpServer$* { *; }

# Mượn giọng nói cho xe
-keep class com.phamlehoan.gnaviclient.service.VoiceBorrow { *; }

# ZXing (quét/sinh QR)
-dontwarn com.google.zxing.**

# org.json dùng reflection nhẹ ở một số API cũ
-keep class org.json.** { *; }

# Reflection vào API ẩn của framework (getWifiApState, registerSoftApCallback…) nằm trong lớp
# hệ thống — không bị đổi tên, chỉ cần không strip lệnh gọi.
-dontwarn android.net.wifi.**
-dontwarn android.bluetooth.**


# Gỡ lỗi không dây (libadb-android + Conscrypt + SPAKE2 + sun-security-android)
-keep class io.github.muntashirakon.** { *; }
-keep class org.conscrypt.** { *; }
-keep class android.sun.** { *; }
-keep class com.github.muntashirakon.** { *; }
-dontwarn io.github.muntashirakon.**
-dontwarn org.conscrypt.**
-dontwarn android.sun.**
-dontwarn org.bouncycastle.**
