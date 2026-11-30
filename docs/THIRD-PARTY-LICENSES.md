# Thư viện bên thứ ba — cần xác minh giấy phép

Govi Auto dùng các thư viện dưới đây. Vì Govi Auto có **giấy phép thương mại / đóng mã nguồn** (xem [`COMMERCIAL-LICENSE.md`](../COMMERCIAL-LICENSE.md)),
**mọi thư viện phải có giấy phép cho phép dùng trong sản phẩm như vậy** (Apache-2.0, MIT, BSD…). Thư viện GPL / AGPL / LGPL nhúng tĩnh
sẽ **mâu thuẫn** với mô hình này.

| Thư viện | Dùng để | Giấy phép (cần tác giả tự xác minh trên trang chính thức của từng thư viện) |
|---|---|---|
| `libadb-android` 3.1.1 (**bản vá cục bộ** trong `app/libs`) | Kết nối ADB không dây | **Cần kiểm tra kỹ:** nếu chỉ có thể dùng theo GPL thì phải thay thế hoặc xin giấy phép riêng từ tác giả thư viện |
| `spake2-android` 2.2.1 (bản vá cục bộ) | Ghép nối ADB (SPAKE2) | Cần xác minh |
| `sun-security-android` 1.1 | Bổ trợ TLS cho ADB | Cần xác minh |
| `org.bouncycastle:bcprov-jdk15to18` 1.81 | Mật mã | MIT (thường) — xác minh |
| `org.conscrypt:conscrypt-android` 2.5.3 | TLS | Apache-2.0 (thường) — xác minh |
| `androidx.annotation` | Chú thích | Apache-2.0 |
| `com.google.zxing:core` 3.5.3 | Vẽ mã QR chuyển khoản | Apache-2.0 |

Việc cần làm trước khi bán giấy phép thương mại:
- [ ] Đọc `LICENSE` của từng thư viện, ghi lại phiên bản giấy phép đang dùng.
- [ ] Với bản **vá cục bộ**, giữ nguyên thông báo bản quyền gốc và công bố phần vá theo yêu cầu của giấy phép đó.
- [ ] Nếu có thư viện chỉ theo GPL / AGPL: thay thế bằng thư viện khác hoặc xin giấy phép riêng.
- [ ] Mã tham khảo từ dự án khác (ví dụ chú thích "LuxCar" trong `NowPlaying`) phải kiểm tra nguồn gốc và giấy phép trước khi coi là mã của tác giả.
- [ ] Hỏi luật sư trước khi phát hành bản thương mại đầu tiên.
