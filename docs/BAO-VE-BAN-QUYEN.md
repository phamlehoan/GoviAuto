# Bảo vệ bản quyền Govi Auto — hướng dẫn nội bộ cho tác giả

> Tài liệu này là hướng dẫn thực hành, **không phải tư vấn pháp lý**. Khi cần kiện hoặc gửi thư pháp lý, hãy hỏi luật sư sở hữu trí tuệ.

## 1. Chuẩn bị bằng chứng ngay từ bây giờ
- [ ] **Đăng ký quyền tác giả** cho chương trình máy tính tại Cục Bản quyền tác giả (Việt Nam). Giấy chứng nhận là bằng chứng mạnh khi khởi kiện và khi yêu cầu cơ quan nhà nước xử lý.
- [ ] Giữ **lịch sử git đầy đủ**: commit ký (`git commit -S`) hoặc có dấu thời gian đáng tin cậy; đẩy lên GitHub sớm (ngày đẩy lên là bằng chứng ai có trước).
- [ ] Lưu bản sao mã nguồn + hash (SHA-256) của từng bản phát hành và của khoá ký chính thức.
- [ ] Giữ thỏa thuận đóng góp (DCO / CLA) của mọi người đóng góp — cần để cấp giấy phép thương mại và để kiện thay cho cả phần của họ.
- [ ] Không công khai danh sách dấu hiệu nhận dạng (canary) trong repo; ghi riêng ở nơi chỉ tác giả giữ.

## 2. Phát hiện
- Đặt cảnh báo tìm kiếm cho "Govi Auto", `com.phamlehoan.goviauto`, các chuỗi đặc trưng.
- Định kỳ tìm trên GitHub (code search theo chuỗi đặc trưng), Telegram, Facebook, diễn đàn ô tô, chợ APK, trang bán đầu android ô tô.
- Với APK đáng ngờ: giải nén, so tên package, chuỗi, dấu hiệu nhận dạng (`Provenance`), thông tin chữ ký, cấu trúc lớp (`jadx`).
- Tìm thông báo giấy phép trong ứng dụng: bản hợp lệ phải có màn "Giấy phép & mã nguồn" và liên kết tới mã nguồn.

## 3. Khi phát hiện vi phạm
1. **Lưu bằng chứng trước**: ảnh chụp trang bán / quảng cáo (có ngày), APK, hash, đường link, tài khoản người bán. Có thể dùng web.archive.org.
2. **Phân loại**:
   - Dùng thương mại (bán, cài sẵn, thu phí, doanh nghiệp kiếm lợi) khi chưa có hợp đồng → yêu cầu ngừng hoặc mua giấy phép thương mại.
   - Phân phối lại không kèm giấy phép / dòng `Required Notice`, hoặc xoá thông báo bản quyền → yêu cầu sửa.
   - Dùng tên / logo Govi hoặc khoá ký không phép → yêu cầu gỡ (thương hiệu / bản quyền thiết kế).
3. **Gửi thông báo vi phạm** (nên qua luật sư): nêu tác phẩm, hành vi, yêu cầu (ngừng phân phối / mua giấy phép / gỡ), thời hạn. Mục "Violations" của PolyForm cho phép bên vi phạm khôi phục quyền nếu sửa trong 32 ngày kể từ khi được thông báo — ghi rõ ngày gửi thông báo để làm mốc.
4. **Yêu cầu gỡ** trên nền tảng (GitHub DMCA, cửa hàng ứng dụng, sàn thương mại điện tử, Facebook/Zalo…).
5. Không phản hồi → xin tư vấn khởi kiện / yêu cầu cơ quan quản lý xử lý (bản quyền tác giả, thương mại).

## 4. Chính sách cấp phép (tóm tắt)
- Dùng **phi thương mại** miễn phí theo **PolyForm Noncommercial 1.0.0** (`LICENSE`).
- Dùng **thương mại**: **mua giấy phép thương mại** (xem `COMMERCIAL-LICENSE.md`).
- Tên "Govi", logo, khoá ký: **xin phép** (xem `TRADEMARKS.md`).
