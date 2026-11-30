// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import javax.net.ssl.SSLException;

/**
 * Phân biệt đầu xe TỪ CHỐI chứng chỉ của điện thoại với các kiểu đứt kết nối khác, để log/báo lỗi
 * nói đúng nguyên nhân thay vì chỉ "TLS lỗi".
 *
 * Đầu xe có 2 cách từ chối:
 *  1. Trong lúc bắt tay TLS: gửi TLS alert rồi đóng (SSLEngine ném SSLException có chữ "alert").
 *  2. Sau khi TLS xong: gửi AUTH_COMPLETE (AAP message id 4) với trường status (proto field 1,
 *     int32) khác 0. Các mã liên quan tới chứng chỉ theo giao thức AAP chuẩn (không phải bí mật
 *     riêng của ai, các dự án mở như openauto/aasdk đều biết các mã này):
 *       -2  STATUS_CERTIFICATE_ERROR
 *       -3  STATUS_AUTHENTICATION_FAILURE
 *       -23 STATUS_AUTHENTICATION_FAILURE_CERT_NOT_YET_VALID  (đồng hồ xe chạy sau)
 *       -24 STATUS_AUTHENTICATION_FAILURE_CERT_EXPIRED        (hết hạn, hoặc đồng hồ xe chạy trước)
 *
 * Nhiều đầu xe (kể cả một số máy zin) chấp nhận chứng chỉ tự ký; cách duy nhất để biết chắc là thử
 * trên đúng máy đó. Không có gì ở đây giúp vượt qua việc đầu xe đòi chứng chỉ do Google cấp.
 */
final class CertRejection {
    private CertRejection() {}

    /** true nếu message AAP là AUTH_COMPLETE mang status báo lỗi xác thực/chứng chỉ. */
    static boolean isAuthFailureStatus(int status) {
        return status == -2 || status == -3 || status == -23 || status == -24;
    }

    /** Dòng tiếng Việt, ngắn, để đưa vào log/host.onStopped khi AUTH_COMPLETE báo lỗi. */
    static String describeAuthStatus(int status) {
        switch (status) {
            case -23:
                return "đầu xe từ chối: nghĩ chứng chỉ CHƯA tới hạn hiệu lực (đồng hồ xe chạy sau?)";
            case -24:
                return "đầu xe từ chối: nghĩ chứng chỉ ĐÃ hết hạn (đồng hồ xe chạy trước, hoặc chứng chỉ thật đã hết hạn)";
            case -2:
                return "đầu xe từ chối chứng chỉ (STATUS_CERTIFICATE_ERROR) — máy này đòi chứng chỉ do Google cấp,"
                        + " chứng chỉ tự ký của Govi Auto không được chấp nhận";
            case -3:
                return "đầu xe từ chối xác thực (STATUS_AUTHENTICATION_FAILURE) — có thể vì chứng chỉ";
            default:
                return "AUTH_COMPLETE báo lỗi (status=" + status + ")";
        }
    }

    /**
     * true nếu lỗi xảy ra trong lúc bắt tay TLS là đầu xe CHỦ ĐỘNG từ chối (TLS alert nó gửi),
     * không phải cáp/Wi‑Fi rớt hay lỗi khác. SSLEngine của Java ghi "alert" vào message khi nhận
     * được cảnh báo TLS từ phía kia (ví dụ certificate_unknown, bad_certificate…).
     */
    static boolean isExplicitTlsAlert(Throwable error) {
        Throwable e = error;
        while (e != null) {
            if (e instanceof SSLException) {
                String m = e.getMessage();
                if (m != null && m.toLowerCase(java.util.Locale.US).contains("alert")) return true;
            }
            e = e.getCause();
        }
        return false;
    }

    /** Dòng tiếng Việt khi bắt tay TLS thất bại — phân biệt bị từ chối hẳn hay chỉ đứt kết nối. */
    static String describeTlsFailure(Throwable error) {
        if (isExplicitTlsAlert(error)) {
            return "đầu xe từ chối ngay trong lúc bắt tay TLS (gửi cảnh báo rồi đóng) — nhiều khả năng"
                    + " máy này đòi chứng chỉ do Google cấp, không chấp nhận chứng chỉ tự ký của Govi Auto";
        }
        return "TLS lỗi: " + (error == null ? "?" : error.getMessage());
    }
}
