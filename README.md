# Govi Auto

**Dự án mã nguồn xem được (không phải mã nguồn mở, xem mục Giấy phép) thay thế Android Auto cho những thiết bị Android đời cũ sắp bị "khai tử"** — những chiếc điện thoại vẫn còn dùng tốt nhưng sắp không còn được Android Auto hỗ trợ. Mục tiêu là để chúng tiếp tục đưa bản đồ, nhạc và ứng dụng lên màn hình ô tô, thay vì phải bỏ đi.

> *Govi Auto is a source-available (not open-source) alternative to Android Auto for older Android phones that are about to be left behind. It lets the phone act as the projection source for a car head unit. See the head unit limitation below before trying it.*

Govi Auto chạy trên **điện thoại**, đóng vai nguồn chiếu Android Auto: nối với màn hình xe qua cáp USB hoặc không dây (bắt tay qua Bluetooth rồi truyền qua Wi‑Fi), gửi hình lên xe và nhận thao tác chạm từ màn hình xe.

---

## ⚠️ Đọc trước: màn hình xe nào dùng được

Govi Auto đi kèm một chứng chỉ **tự ký** của dự án và **không chứa khoá của Google**.

- **Dùng được** với đầu xe **không kiểm tra chứng chỉ do Google cấp**.
- **Đầu xe nguyên bản theo xe thường chỉ chấp nhận chứng chỉ do Google cấp**, nên nhiều khả năng sẽ **từ chối kết nối**.

Dự án không cung cấp và không hướng dẫn cách lấy chứng chỉ hay khoá của Google.

---

## Phiên bản Android

Mức cài đặt tối thiểu: **Android 5.0 (API 21)**. Tính năng dùng được tuỳ theo phiên bản:

| Android | Chiếu lên màn xe | Chạm từ màn xe | Tiếng ra xe | Thiết lập ADB |
|---|---|---|---|---|
| **5.0 – 6.0** | Chỉ phản chiếu màn hình điện thoại | Không | Qua Bluetooth của màn hình xe | Không cần cho phản chiếu |
| **7.0 – 7.1** | Chỉ phản chiếu màn hình điện thoại | Có (dịch vụ Trợ năng) | Qua Bluetooth của màn hình xe | Không cần cho phản chiếu |
| **8.0 – 9** | Thêm mở ứng dụng trong từng ô trên màn xe | Có | **Qua Bluetooth của màn hình xe** | Cần cắm cáp vào máy tính |
| **10** | Như trên | Có | Thêm chuyển tiếng ứng dụng qua phiên chiếu (cần đồng ý chia sẻ màn hình) | Cần cắm cáp vào máy tính |
| **11** | Như trên | Có | Như Android 10 | **Gỡ lỗi không dây**, không cần máy tính |
| **12 trở lên** | Như trên | Có | Thêm cách lấy tiếng qua ADB, không cần hộp thoại chia sẻ màn hình | Gỡ lỗi không dây |

**Về tiếng trên Android 8–9:** app chưa tự chuyển được tiếng của ứng dụng. Hãy ghép điện thoại với màn hình xe qua **Bluetooth** để nghe nhạc, dẫn đường bằng đường tiếng này, song song với phần hình của Govi Auto. Việc hai đường chạy cùng lúc tuỳ vào từng màn hình xe.

**Android 10 trở xuống — bật ADB một lần bằng máy tính:**

1. Bật *Gỡ lỗi USB* trong *Tùy chọn nhà phát triển*.
2. Cắm điện thoại vào máy tính bằng cáp USB.
3. Chạy `adb tcpip 5555`.
4. Rút cáp rồi bấm **Kết nối** trong app.

Sau mỗi lần khởi động lại điện thoại, cần làm lại bước chạy lệnh.

> **Trạng thái kiểm thử:** bảng trên được lập từ yêu cầu của hệ điều hành và mã nguồn, **chưa được kiểm trên đủ các phiên bản Android**. Một số hãng điện thoại có giới hạn riêng. Rất hoan nghênh báo cáo kèm tên máy, phiên bản Android và loại màn hình xe.

---

## Quyền ứng dụng sử dụng

Govi Auto cần một số quyền mạnh để chiếu và điều khiển màn hình. Hãy đọc mã nguồn và chỉ cấp khi bạn hiểu quyền đó dùng làm gì.

| Quyền | Dùng để |
|---|---|
| Trợ năng | Giả lập chạm/vuốt khi bạn thao tác trên màn hình xe |
| Ghi màn hình (MediaProjection), micro | Phản chiếu màn hình, chuyển tiếng ứng dụng, micro xe |
| ADB / `WRITE_SECURE_SETTINGS` | Mở ứng dụng vào ô trên màn xe, bật/tắt chế độ nhà phát triển theo phiên chiếu |
| Truy cập thông báo | Đọc bài đang phát để hiện lên màn xe |
| Danh sách ứng dụng (`QUERY_ALL_PACKAGES`) | Chọn ứng dụng cho thanh dock trên màn xe |
| Bluetooth, Wi‑Fi, vị trí | Bắt tay và kết nối không dây với xe |
| Ảnh | Dùng hình nền điện thoại làm nền màn hình xe |

---

## Kết nối mạng ra bên ngoài

Bản mã nguồn này có hai chỗ liên lạc với máy chủ Firebase của dự án gốc:

- **Kiểm tra phiên bản** (`util/RemoteLicense.java`): đọc phiên bản tối thiểu. Nếu bản đang cài thấp hơn mức này, app yêu cầu cập nhật. Mất mạng thì app không bị khoá.
- **Báo cáo chẩn đoán** (`util/DiagReport.java`): dùng khi bạn chạy chức năng chẩn đoán và gửi báo cáo; nội dung gồm log hoạt động của app.

**Nếu bạn fork dự án**, hãy đổi các địa chỉ này sang máy chủ của bạn hoặc gỡ bỏ.

---

## Build

Yêu cầu: Docker và Git Bash (trên Windows). `compileSdk 34`, `targetSdk 29`, Android Gradle Plugin 7.2.2.

```bash
bash ./build-debug-fast.sh
```

Script tạo container Gradle, build `app-debug.apk` và cài lên các thiết bị đang cắm.

- **`app/google-services.json`** không nằm trong repo. Không có file này vẫn build được; chức năng gửi báo cáo lỗi sẽ tắt.
- **Bản phát hành:** đặt `release.keystore` ở thư mục gốc và khai báo `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`. Thiếu keystore thì bản release được ký bằng khoá debug và không dùng để phát hành.
- **`app/src/main/assets/aa/jarvis-aa.p12`** là chứng chỉ tự ký của dự án, mật khẩu có sẵn trong mã nguồn. Coi như khoá công khai: **không dùng nó làm bằng chứng xác thực** ở bất kỳ đâu.

---

## Cấu trúc mã nguồn

| Thư mục (`app/src/main/java/com/phamlehoan/goviauto/`) | Nội dung |
|---|---|
| `aa/` | Giao thức chiếu, màn hình xe (desktop, ô ứng dụng), hình, tiếng, cảm ứng |
| `adb/` | Cầu nối ADB, ghép nối gỡ lỗi không dây |
| `util/`, `ui/` | Kiểm tra phiên bản, chẩn đoán, màn hình phụ |
| `service/` | Dịch vụ đọc thông tin bài đang phát |

Thư mục `docs/` có ghi chú về nguồn cảnh báo từ **Waze Mod** ([`docs/waze-mod-api.md`](docs/waze-mod-api.md): giao thức, cài đặt, liên kết tải cấu hình ở Firebase RTDB `waze_mod/download_url`). **Vietmap Live đã gỡ khỏi mã** nhưng tài liệu cách làm lại vẫn giữ ở [`docs/VIETMAP-LIVE.md`](docs/VIETMAP-LIVE.md). Phần gửi cảnh báo sang đầu xe hiện **chưa được nối** (`aa/HuAlertSink.java`).

---

## An toàn khi lái xe

Hãy thiết lập khi xe đang đỗ. Không xem video hay thao tác phức tạp trong lúc lái, và tuân thủ luật giao thông nơi bạn ở.

---

## Tuyên bố

Govi Auto là dự án độc lập, **không liên kết, không được tài trợ hay xác nhận bởi Google**. *Android* và *Android Auto* là nhãn hiệu của Google LLC. Waze và Waze Mod là nhãn hiệu hoặc sản phẩm của các chủ sở hữu tương ứng. Phần mềm được cung cấp nguyên trạng; bạn tự chịu trách nhiệm khi sử dụng.

## Giấy phép

Govi Auto là phần mềm **mã nguồn xem được (source-available), không phải mã nguồn mở**. Mã nguồn phát hành theo **PolyForm Noncommercial License 1.0.0**, xem [`LICENSE`](LICENSE) (mã SPDX: `PolyForm-Noncommercial-1.0.0`): bạn được đọc, nghiên cứu và dùng **phi thương mại** miễn phí; **dùng thương mại phải mua giấy phép** của tác giả.

## Bản quyền & phân phối

- **Giữ bản quyền:** © Phạm Lê Hoàn. Mọi quyền không được cấp rõ trong `LICENSE` đều được bảo lưu.
- **Được làm miễn phí (phi thương mại):** đọc và nghiên cứu mã nguồn; dùng cá nhân, sở thích, học tập, thử nghiệm; tổ chức phi lợi nhuận / trường học / cơ quan nhà nước dùng cho mục đích của họ — theo đúng điều khoản PolyForm Noncommercial trong `LICENSE`. Khi phân phối lại phải kèm giấy phép và dòng `Required Notice` của tác giả.
- **Phải mua giấy phép thương mại:** bán, cho thuê, cài sẵn trên thiết bị bán ra, cung cấp dịch vụ thu phí, dùng trong doanh nghiệp để kiếm lợi, hoặc bất kỳ việc gì ngoài phạm vi trên — xem [`COMMERCIAL-LICENSE.md`](COMMERCIAL-LICENSE.md). **Chưa có hợp đồng bằng văn bản do tác giả ký thì không được dùng thương mại.** Vi phạm là xâm phạm bản quyền.
- **Thương hiệu và khoá ký:** tên **"Govi"**, logo/biểu trưng, **chứng chỉ tự ký và khoá ký của dự án** (xem `app/src/main/assets/aa/` và keystore phát hành) **không** nằm trong giấy phép mã nguồn; muốn phân phối bản dùng tên/ thương hiệu Govi hoặc bản ký bằng khoá của dự án phải xin phép — xem [`TRADEMARKS.md`](TRADEMARKS.md).
- **Đóng góp mã:** xem [`CONTRIBUTING.md`](CONTRIBUTING.md) (cần đồng ý thỏa thuận đóng góp để tác giả có thể cấp giấy phép thương mại).
- **Liên hệ xin phép / mua giấy phép:** mở issue trên repo GitHub của dự án hoặc liên hệ trực tiếp tác giả.

> **English summary.** Govi Auto is source-available, **not** open source. © Phạm Lê Hoàn, licensed under the PolyForm Noncommercial License 1.0.0: free for noncommercial use and source review; any commercial use (selling, bundling, paid services, business use for profit) requires a paid commercial license signed in writing by the author. The "Govi" name, logos, and the project's signing keys are not covered by the license and need the author's permission.

## Phát hành tự động

Workflow [`.github/workflows/release.yml`](.github/workflows/release.yml) chạy khi có commit vào **`main`** hoặc **`develop`**, build APK release và đặt tên tệp theo quy ước `govi-auto.apk`:

- **Stable (`main`, kể cả merge pull request):** tạo GitHub Release mới đánh dấu **latest** trên repo này. Đây là bản OTA trong ứng dụng lấy về.
- **Beta (`develop`):** build lại mỗi khi có code mới và lưu `govi-auto.apk` làm **artifact** của lần chạy (giữ 14 ngày). Workflow **không** tạo release và không đụng repo `g-navi-pro`: tác giả tự tải artifact về rồi tự up lên bản phát hành của `g-navi-pro` (nơi trang chủ lấy bản beta). OTA trong ứng dụng không lấy bản beta.

- **Phiên bản:** `versionName` lấy từ giá trị mặc định trong `build.gradle`; `versionCode = 100 + số lần chạy workflow`. Tag là `v<versionName>-b<số lần chạy>`; mô tả release có dòng `versionCode: N` để ứng dụng so sánh khi cập nhật OTA. Muốn phát hành phiên bản mới thì sửa `versionName` mặc định trong `build.gradle` rồi merge.
- **Secrets cần thiết lập** (Settings → Secrets and variables → Actions):
  - `KEYSTORE_BASE64`: keystore release mã hoá base64 (`base64 -w0 release.keystore`)
  - `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`
  - `GOOGLE_SERVICES_JSON` (tuỳ chọn, chuỗi base64 của `app/google-services.json`) để bật báo cáo lỗi.
- **Thiếu keystore:** workflow vẫn build nhưng ký bằng khoá debug và chỉ tạo **pre-release** (không được coi là "latest" nên không có OTA), vì mỗi lần chạy khoá debug khác nhau sẽ làm bản cập nhật không cài đè được.
- **Tải trực tiếp:** stable `https://github.com/phamlehoan/GoviAuto/releases/latest/download/govi-auto.apk`; beta `https://github.com/phamlehoan/g-navi-pro/releases/latest/download/govi-auto.apk`. Trang chủ có hai nút Stable và Beta (`/govi-auto`, `/govi-auto-beta`).
- **Cài đè giữa hai kênh:** stable và beta phải ký bằng cùng một khoá thì mới cài đè lên nhau được; bản ký khoá debug phải gỡ rồi cài lại.
- **OTA trong ứng dụng:** Govi Auto tự kiểm tra bản "latest" khi mở (tối đa 6 giờ một lần) và có nút **Kiểm tra cập nhật** ở màn chính; tải `govi-auto.apk` rồi cài với nguồn cài là cửa hàng ứng dụng để Android Auto vẫn liệt kê.
