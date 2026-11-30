// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.service;

import android.service.notification.NotificationListenerService;

/**
 * Listener rỗng: chỉ để Govi Auto được cấp "Truy cập thông báo" — Android yêu cầu quyền này để
 * MediaSessionManager.getActiveSessions() đọc bài đang phát (NowPlaying) cho màn xe. Không đọc nội dung thông báo.
 */
public class AutoNotificationListener extends NotificationListenerService {
}
