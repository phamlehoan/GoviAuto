# Vietmap Live — tài liệu tích hợp (ĐÃ GỠ khỏi code, giữ lại để dùng lại sau)

Govi Auto từng hỗ trợ đọc cảnh báo dẫn đường của **Vietmap Live** và hiện lên màn xe Android Auto (bong bóng cảnh báo) / gửi sang Govi.
Mục này đã **xoá hẳn khỏi mã nguồn** (class `VietmapWidgetReader`, công tắc, nhánh trong `AaAlerts`, `AlertSources`, `AlertConsent`, `AlertLink`,
`AlertBubbles`, `AlertDemo`, `AutoCarActivity`, manifest, layout). Tài liệu này mô tả đầy đủ cách nó từng hoạt động để có thể làm lại.

## 1. Phiên bản và gói

| Mục | Giá trị |
|---|---|
| Tên gói | `vn.vietmap.live` |
| Phiên bản đã thử và là phiên bản DUY NHẤT được hỗ trợ | **3.4.3** (`versionName`), kiểm bằng `PackageInfo.versionName.equals("3.4.3")` |
| Cài từ | Google Play (`market://details?id=vn.vietmap.live`, web `https://play.google.com/store/apps/details?id=vn.vietmap.live`) |
| Cơ chế | Đọc **widget màn hình chính công khai** của Vietmap (Govi Auto đóng vai `AppWidgetHost`) |
| Chưa chạy trên máy thật | Ánh xạ ảnh → loại cảnh báo chưa kiểm; chỉ biết cấu trúc widget qua giải mã APK 3.4.3 |

Sai phiên bản (cài bản khác 3.4.3) thì coi như chưa cài (UI hiện chữ "Cần bản 3.4.3"), vì tên view/tài nguyên bên trong widget đổi theo bản.

## 2. Nguyên lý đọc dữ liệu

Vietmap Live 3.4.3 xuất 4 widget công khai (receiver `exported`), package `vn.vietmap.live.homewidget`:

| Chỉ số | Provider | Vai trò |
|---|---|---|
| [0] | `VMOnlySpeedLimitWidgetProvider` | Giới hạn tốc độ (**bắt buộc**), 126×94 dp |
| [1] | `VMOnlyStickyAlertWidgetProvider` | Cảnh báo "dính", 126×94 dp |
| [2] | `VMAlertWidgetProvider` | Cảnh báo, 150×185 dp |
| — | `VMTPMSWidgetProvider` | Áp suất lốp (không dùng) |

Govi Auto:
1. Làm `AppWidgetHost` với `HOST_ID = 0x474E5631`, cấp 3 `appWidgetId`, `bindAppWidgetIdIfAllowed(id, ComponentName(VIETMAP_PKG, provider))`.
2. `host.startListening()`; tạo `AppWidgetHostView` bằng `host.createView(...)` qua `AppWidgetHost.onCreateView` ghi đè (bắt `updateAppWidget(RemoteViews)` và `onProviderChanged`).
3. Giữ view **ẩn** (chỉ `measure`/`layout` theo kích thước dp ở trên, không gắn vào cửa sổ), ghi nhớ `RemoteViews` cuối.
4. Quét **cây view mỗi 1 giây** (và 50 ms sau mỗi lần widget cập nhật): duyệt đệ quy `TextView`/`ImageView`, đọc chữ, `contentDescription`, tên id tài nguyên (qua `createPackageContext(VIETMAP_PKG).getResources().getResourceEntryName(id)`) và nhìn trạng thái hiển thị (VISIBLE tất cả cha).
5. Đẩy kết quả vào `AaAlerts` (nguồn `vietmap`); nếu không có giới hạn tốc độ và không có cảnh báo thì xoá dữ liệu.
Mọi thao tác trên luồng chính (`Handler(Looper.getMainLooper())`); mọi lỗi bị nuốt, không bao giờ làm văng app.

### 2.1 Layout widget đã giải mã (Vietmap Live 3.4.3)
- **Tốc độ** (`only_speedlimit_widget_layout`, 126×51 dp tối thiểu): `TextView osw_current_speed_tv` (số km/h), `osw_unit_textView` ("km/h"), `ImageView obd_image_id` (GONE mặc định). Chữ mặc định là chuỗi tài nguyên (không phải số) → `speedLimit = 0`.
- **Cảnh báo dính** (`only_sticky_alert_widget_layout`) và **cảnh báo** (`alerts_layout`): hai ô; mỗi ô có `ImageView warning_alert_image` / `second_warning_alert_image` (GONE khi không có cảnh báo, VISIBLE khi có) và `TextView place_holder_textView` / `second_place_holder_textView` (mặc định "--", là khoảng cách). Ngoài ra `warning_speed_limit_widget_text_view`.
- Loại cảnh báo **chỉ là ảnh**, đọc theo thứ tự ưu tiên: `contentDescription` → tên tài nguyên ảnh lấy bằng phản chiếu `RemoteViews.mActions` (`ReflectionAction` với `methodName == "setImageResource"`, trường `value` là id tài nguyên, `viewId` ở lớp cha — **hidden API**, có thể bị chặn Android 9+) → mặc định `kind = "other"`.
- Chu kỳ cập nhật widget: 100 ms (tốc độ / dính), 0 (cảnh báo).

### 2.2 Dữ liệu đã phân tích
- `speedLimit`: số nguyên từ `osw_current_speed_tv` (0 < v ≤ 200). Dự phòng: chữ số 5..140 dài ≤ 3 ký tự, không chứa "km", id không chứa `place_holder`.
- `alerts` (tối đa 2 ô × 3 widget, loại trùng theo `kind + distanceM`): `kind` suy từ gợi ý tên ảnh (chứa `police`/`csgt`/`canhsat` → police; `camera`/`cam_`/`speed_cam` → camera; `accident`/`crash` → accident; `jam`/`traffic`/`congest` → jam; `hazard`/`danger`/`warn` → hazard; còn lại other); `label` = `contentDescription` hoặc nhãn theo kind ("Cảnh sát", "Camera", "Tai nạn", "Kẹt xe", "Nguy hiểm", "Cảnh báo"); `distanceM` từ chữ `place_holder_textView` ("250 m", "1.2 km", "1,2km" → mét; không đọc được = -1).
- `navigating = speedLimit > 0 || alerts.size() > 0`.

## 3. Xin quyền (bind widget)
`bindAppWidgetIdIfAllowed` thất bại lần đầu → UI gọi `VietmapWidgetReader.bindIntent(ctx)` (`ACTION_APPWIDGET_BIND`, **mỗi widget một hộp thoại**) bằng `startActivityForResult`; trong `onActivityResult` gọi `onBindResult(ctx, resultCode == RESULT_OK)`:
trả `true` = còn widget cần xin → gọi lại `bindIntent`. Từ chối widget phụ (sticky/alert) thì không hỏi lại (lưu `vm_widget_declined`); từ chối widget tốc độ thì vẫn hỏi lại. Người dùng nên chọn "luôn cho phép" để `stop()` rồi `start()` không hỏi lại. ID widget lưu `SharedPreferences jarvis_aa_alerts` khoá `vm_widget_ids`.

Manifest cần: `<queries><package android:name="vn.vietmap.live"/></queries>` (Android 11+, để thấy gói/widget và `createPackageContext`). **Không** cần permission riêng.

## 4. Tích hợp lại — từng bước
1. Khôi phục class `aa/VietmapWidgetReader.java` theo mô tả mục 2–3 (cấu trúc: `Host` kế thừa `AppWidgetHost`, `ensureBound`, `bindIntent`, `onBindResult`, `start/stop`, `scanNow`, `walk`, `publish`).
2. `aa/AaAlerts.java`: thêm `VIETMAP = "vietmap"`, `VIETMAP_PKG`, `VIETMAP_VERSION = "3.4.3"`, trường `vietmap` trong `put/clear/get`, nhánh trong `shareSources`/`activeSources`, `installedOk` (kiểm `versionName`) và `installedWrongVersion`.
3. `aa/AlertSources.java`: gọi `VietmapWidgetReader.isBound(ctx)` + `start(ctx)` / `stop()` + `AaAlerts.clear(VIETMAP)` song song nhánh Waze; `stopAll()` dừng thêm.
4. `aa/AlertConsent.java`: nhánh Vietmap trong `request` (dùng `VietmapWidgetReader.bindIntent`) và `handleResult` (vòng lặp nhiều hộp thoại).
5. `aa/AlertLink.java`: mảng trạng thái 2 nguồn `{waze, vietmap}`, `ALERTSRC:waze,vietmap` và dòng `ALERT:vietmap|limit|speedNow|nav|kind~label~m;...` (nay chỉ còn Waze).
6. `aa/AlertBubbles.java`: `KEYS/PKGS/LETTERS/COLORS` thêm phần tử Vietmap (chữ "V", màu `0xFF1E88E5`); vẽ biểu tượng app bằng `getApplicationIcon(pkg)`.
7. `aa/AlertDemo.java`: ngoặc `AaAlerts.VIETMAP.equals(source) ? 60 : 50` cho dữ liệu giả (`--es demo_alert vietmap`).
8. `AutoCarActivity` + `activity_auto_car.xml`: hàng "Vietmap Live" (`swAlertVietmap`, `btnAlertVietmapGet` "Tải về" mở Play Store, `tvAlertVietmapVer` "Cần bản 3.4.3"), `REQ_ALERT_VIETMAP = 74`, `alertListener(VIETMAP)`, `bindAlertRow`.
9. `AndroidManifest.xml`: `<queries>` như mục 3.

## 5. Lỗi và giới hạn đã biết
- Chưa chạy trên máy thật: ánh xạ ảnh → loại cảnh báo (`kind`) chưa kiểm; Vietmap là app Flutter có thể đẩy bitmap (không có tên tài nguyên) → `kind = "other"`.
- Widget chỉ cập nhật khi Vietmap đang chạy dẫn đường (có thể cần Vietmap chạy foreground service).
- Phản chiếu `RemoteViews.mActions` có thể bị chặn từ Android 9 (try/catch, mất gợi ý ảnh).
- Chữ khoảng cách trong `place_holder_textView` là giả định; nội dung khác thì `distanceM = -1`.
- Chỉ đúng với bản 3.4.3; đổi bản là phải giải mã lại tên view (`osw_current_speed_tv`, `warning_alert_image`, `second_warning_alert_image`, `place_holder_textView`, `second_place_holder_textView`).
- Vietmap Live là app của bên thứ ba; việc đọc widget không được họ chính thức cam kết, có thể ngừng chạy khi họ đổi widget.
