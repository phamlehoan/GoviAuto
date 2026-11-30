# Waze mod data API (phân tích tĩnh)

Nguồn: dex Waze mod, lớp `com.waze.gw.WazeModDataService` (Binder viết tay, không AIDL).

> **Waze Mod KHÔNG phải Waze trên Google Play.** Đây là bản riêng của nhóm Waze Mod (được cấp phép dùng mã nguồn, dữ liệu và có hướng
> phát triển riêng). Govi Auto không dùng, không gợi ý và không mở Google Play cho Waze; bản Google Play không có API này nên bị coi là
> "chưa cài Waze Mod".

## Gói cài đặt và nhận diện
- Bản hiện tại (đã kiểm chứng APK 26/11/2026): **bản CLONE** tên gói **`com.chisadin.wazemod`**, `versionName` 5.27.90.900, `versionCode` 1030751,
  `minSdk` 29 (Android 10+), chỉ ABI **`arm64-v8a`**, nhãn "Waze Mod", ~168 MB. Cài **song song** được với Waze Google Play.
- Bản cũ dùng gói `com.waze` (ghi đè Waze) — vẫn hỗ trợ nếu gói đó có action BIND.
- **Nhận diện** không dựa vào tên gói: gói nào đăng ký service action `com.wazemod.api.action.BIND` thì là Waze Mod
  (`PackageManager.queryIntentServices`). Manifest Govi Auto khai `<queries><intent><action android:name="com.wazemod.api.action.BIND"/></intent></queries>`
  (Android 11+). Xem `WazeModClient.findPackage`.
- Tên lớp service là **đầy đủ** `com.waze.gw.WazeModDataService` (không phải `.gw.` tương đối theo tên gói vì gói clone khác `com.waze`).

## Cài đặt / cập nhật trong app
- Liên kết tải: mặc định `https://wazemod.io.vn/api/download/cmwxe05tw01o701nibe9ublh9` (HTTP 302 → tệp APK
  `WazeMod_CLONE_com.chisadin.wazemod_<yyyyMMdd_HHmmss>.apk`, `application/vnd.android.package-archive`, có `ETag`/`Last-Modified`).
- **Liên kết đọc từ Firebase RTDB** để đổi được không cần build lại: node **`waze_mod/download_url`** (công khai, giá trị là chuỗi `https://…`,
  < 600 ký tự, không khoảng trắng). App `GET https://g-navi-pro-default-rtdb.asia-southeast1.firebasedatabase.app/waze_mod/download_url.json`,
  kiểm hợp lệ, nhớ vào SharedPreferences (`waze_mod_installer` / `download_url`); không có hoặc lỗi mạng thì dùng liên kết mặc định.
  Đọc lại trước mỗi lần kiểm bản mới và trước mỗi lần tải (`WazeModInstaller.refreshUrl`, luồng nền).
- Điều kiện máy: Android >= 10 và `arm64-v8a`, còn đủ dung lượng; cảnh báo tải ~170 MB nên dùng Wi-Fi; có thanh tiến độ và nút huỷ.
- Tải về thư mục OTA của app (`WazeMod.apk`), kiểm tệp có service `com.waze.gw.WazeModDataService`, rồi cài bằng intent cài đặt chuẩn
  với nguồn cài `com.android.vending` (như King Installer: `ACTION_INSTALL_PACKAGE` + `EXTRA_INSTALLER_PACKAGE_NAME`,
  `EXTRA_NOT_UNKNOWN_SOURCE`, `EXTRA_REFERRER=android-app://com.android.vending`) — `AutoInstallSource.install`.
- Phát hiện bản mới: so mốc (dấu thời gian trong tên tệp sau chuyển hướng, không có thì `ETag`) với mốc của lần cài gần nhất; chưa có mốc thì so
  `versionCode` đã cài với bản đã kiểm chứng (1030751).

## Điểm vào
- Bind: action `com.wazemod.api.action.BIND`, component `<gói Waze Mod>/com.waze.gw.WazeModDataService` (`<gói>` = `com.chisadin.wazemod` hoặc `com.waze`).
- Cấp quyền: `startActivityForResult(Intent("com.wazemod.api.action.REQUEST_ACCESS").setPackage("<gói Waze Mod>"))` (activity `com.waze.gw.ApiConsentActivity`, exported, category DEFAULT).
  `ApiConsentActivity` dùng `getCallingPackage()` nên bắt buộc startActivityForResult. Nút "Cho phép" bật sau 1 s.
- Mỗi lần transact, Waze kiểm `DataApiGrants.isAllowedUid(callingUid)`; chưa cấp -> `writeException(SecurityException "WazeMod: access not granted")`.

## Service Binder (descriptor `com.wazemod.api.IWazeModData`, API_VERSION = 1)
Mọi request bắt đầu bằng `writeInterfaceToken(DESC)`. Reply: `readException()` trước.

| Code | Tên | Request | Reply |
|---|---|---|---|
| 2 | GET_API_VERSION | token | int (=1) |
| 3 | GET_SNAPSHOT | token | int 1 + Bundle (`Bundle.writeToParcel`) |
| 4 | REGISTER_LISTENER | token + strongBinder | (chỉ no-exception); đăng ký xong Waze đẩy snapshot ngay |
| 5 | UNREGISTER_LISTENER | token + strongBinder | no-exception |

Listener là Binder phía client. Waze gọi `transact(code, data, null, FLAG_ONEWAY)` với
`data = token "com.wazemod.api.IWazeModListener"`:
- code 2 ON_UPDATE: `int 1` + `Bundle`
- code 3 ON_REVOKED: chỉ token

Waze kiểm tra thay đổi mỗi 200 ms (UPDATE_INTERVAL_MS) và chỉ đẩy khi snapshot đổi (lastSignature),
nên client còn poll GET_SNAPSHOT mỗi 5 s để dữ liệu không bị coi là cũ.

## Bundle snapshot (khóa)
- `api` int, `timestamp` long (elapsedRealtime của Waze)
- `navigating` bool, `speed` int km/h (>=0), `speed_limit` int (0 = không rõ), `speed_min` int (nếu >=10)
- `overspeed` bool, `current_street` string (có khi không rỗng)
- Khi đang dẫn đường: `turn`, `then_turn`, `turn_distance_m`, `roundabout_exit` (int), `lanes` (Bundle[]),
  `next_street`, `eta_clock`, `eta_minutes`, `remaining_m`
- `avg_zone` bool (+ `avg_remaining_m`, `avg_recommended_speed`, `avg_percent` khi true)
- `alerts` Bundle[] (tối đa 3 = MAX_ALERTS): `type` int, `distance_m` int, `value` int (tuỳ chọn, vd tốc độ camera),
  `jam_severity` / `jam_delay_min` (tuỳ chọn)

Mã `type` (HudAlertCodec): 1 cảnh sát, 2 camera tốc độ, 3 camera đèn đỏ, 4 hazard, 5 tai nạn, 6 kẹt xe, 7 đường đóng,
8 giảm tốc, 11 đường sắt, 13 xe dừng, 14 thi công, 15 ổ gà, 17 làn bị chặn, 18 đường nguy hiểm,
40-46 các loại camera (điện thoại/giả/dây an toàn/khoảng cách/làn buýt/ồn/biển dừng), 47-49 vật cản/động vật,
50 ngập, 51 sương mù, 54-55 trơn, 56 gờ giảm tốc, 57 khu trường học, 59 cua nguy hiểm, các mã khác là biển báo/luật.
Ánh xạ sang `AaAlerts.Alert.kind` nằm trong `WazeModClient.fillKind`.

## Chưa kiểm chứng
Phân tích tĩnh, chưa chạy trên máy: giá trị result code của ApiConsentActivity, và việc Waze có kiểm thêm chữ ký app gọi hay không.
