// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothServerSocket;
import android.bluetooth.BluetoothSocket;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbAccessory;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.PowerManager;

import com.phamlehoan.goviauto.R;

import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.net.Socket;

/**
 * Giữ phiên chiếu Android Auto khi màn hình điện thoại khoá.
 * mode trong intent: usb | wireless | stop
 */
public class AaProjectionService extends Service {
    public static final String ACTION_USB_PERMISSION = "com.phamlehoan.goviauto.USB_AA_PERMISSION";
    public static final String EXTRA_MODE = "mode";

    static final String CHANNEL = "jarvis_aa";
    static final int NOTIF = 7101;

    private final Object gate = new Object();
    private PowerManager.WakeLock wakeLock;
    private volatile boolean running;
    private GalSession session;
    private ParcelFileDescriptor accessoryFd;
    private BluetoothServerSocket btServer;
    private Thread worker;

    public static void start(Context context, String mode) {
        if (!com.phamlehoan.goviauto.util.IntegrityGuard.isUsable(context)) return;
        if ("listen".equals(mode) && !DesktopPrefs.aaEnabled(context)) return;   // đang tắt Android Auto
        Intent i = new Intent(context, AaProjectionService.class);
        i.putExtra(EXTRA_MODE, mode);
        if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i);
        else context.startService(i);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        ensureChannel();
        startForeground(NOTIF, buildNotif("Sẵn sàng · cổng 5277"));
        if (DesktopPrefs.aaEnabled(this)) {
            // Phiên chiếu đang được bật: khởi động lại app không được tắt Developer mode, và nếu đang Phản chiếu
            // thì bật lại Trợ năng (để chạm được).
            if (DesktopPrefs.mirrorMode(this)) {
                com.phamlehoan.goviauto.adb.DevModeGuard.accessibilityBegin(this);
            }
        } else {
            com.phamlehoan.goviauto.adb.DevModeGuard.restoreIfStale(this);
        }
        AaIdentity.warm(this);
        GoviListen.start(this);
        AlertSources.refresh(this);
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        // CPU luôn thức khi service sống; AaScreenKeeper lo phần màn tối + chống DOZE_SUSPEND.
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jarvis:aa");
        wakeLock.setReferenceCounted(false);
        wakeLock.acquire();
        // Phiên AA chạy lâu: cứ 5 phút hỏi lại phiên bản tối thiểu; nếu bị ép cập nhật thì phiên này bị tắt
        verHandler.postDelayed(verCheck, 5L * 60 * 1000);
    }

    private final android.os.Handler verHandler = new android.os.Handler();
    private final Runnable verCheck = new Runnable() {
        @Override public void run() {
            com.phamlehoan.goviauto.util.RemoteLicense.refreshIfStale(AaProjectionService.this);
            verHandler.postDelayed(this, 5L * 60 * 1000);
        }
    };

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!com.phamlehoan.goviauto.util.IntegrityGuard.isUsable(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        String mode = intent != null ? intent.getStringExtra(EXTRA_MODE) : "listen";
        if (mode == null) mode = "listen";
        if (!"stop".equals(mode)) { GoviListen.start(this); AlertSources.refresh(this); }
        if ("stop".equals(mode)) {
            AaStatus.set(AaStatus.IDLE, "");
            GoviListen.stop();
            stopSelf();
            return START_NOT_STICKY;
        }
        if ("listen".equals(mode)) {
            ensureWorker();   // đã bật Android Auto từ trước: lên xe là tự chờ/gọi xe, không cần mở app bấm Kết nối
            return START_STICKY;
        }
        running = true;
        if ("wireless".equals(mode)) startWorker(true);
        else startWorker(false);
        return START_STICKY;
    }

    /** Quyền runtime bắt buộc (vị trí; Bluetooth từ Android 12) còn thiếu, null nếu đủ. */
    private String missingRequiredPermission() {
        if (android.os.Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)
                        != android.content.pm.PackageManager.PERMISSION_GRANTED) return "Vị trí";
        if (android.os.Build.VERSION.SDK_INT >= 31
                && checkSelfPermission("android.permission.BLUETOOTH_CONNECT")
                        != android.content.pm.PackageManager.PERMISSION_GRANTED) return "Bluetooth";
        return null;
    }

    /** Chế độ nền: nếu người dùng đã bật Android Auto thì tự dựng luồng chờ xe (không dây, hoặc USB nếu đang cắm cáp). */
    private void ensureWorker() {
        if (!DesktopPrefs.aaEnabled(this)) return;
        if (session != null) return;
        Thread w = worker;
        if (w != null && w.isAlive() && running) return;
        // Tự chạy lại (khởi động app / máy) KHÔNG được bỏ qua kiểm tra: thiếu quyền bắt buộc (vd. người dùng vừa thu hồi
        // quyền) thì tắt cờ "đã bật" và dừng, để lần bấm Kết nối sau kiểm tra lại từ đầu và hiện hộp thoại thiết lập.
        String missing = missingRequiredPermission();
        if (missing != null) {
            AaLog.line(this, "không tự chờ xe: thiếu quyền " + missing + " — mở Govi Auto và bấm Kết nối");
            DesktopPrefs.setAaEnabled(this, false);
            AaStatus.set(AaStatus.IDLE, "Thiếu quyền " + missing);
            stopSelf();
            return;
        }
        boolean usb = false;
        try {
            UsbAccessory[] l = ((UsbManager) getSystemService(USB_SERVICE)).getAccessoryList();
            usb = l != null && l.length > 0;
        } catch (Exception ignored) {}
        AaLog.line(this, "tự chờ xe (" + (usb ? "USB" : "không dây") + ")");
        startWorker(!usb);
    }

    private void startWorker(final boolean wireless) {
        Thread old = worker;
        running = false;
        closeSession();
        if (old != null) old.interrupt();
        running = true;
        worker = new Thread(new Runnable() {
            public void run() {
                if (wireless) waitWireless();
                else waitUsb();
            }
        }, wireless ? "jarvis-aa-bt" : "jarvis-aa-usb");
        worker.start();
    }

    private void waitUsb() {
        AaLog.line(this, "chờ cáp Android Auto");
        AaStatus.set(AaStatus.WAITING, "Đang chờ cáp USB");
        UsbManager usb = (UsbManager) getSystemService(USB_SERVICE);
        IntentFilter filter = new IntentFilter(ACTION_USB_PERMISSION);
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                UsbAccessory acc = intent.getParcelableExtra(UsbManager.EXTRA_ACCESSORY);
                if (acc != null && intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) {
                    openAccessory(usb, acc);
                } else {
                    AaLog.line(AaProjectionService.this, "chưa được phép USB");
                }
            }
        };
        registerReceiver(receiver, filter);
        try {
            while (running) {
                UsbAccessory[] list = usb.getAccessoryList();
                if (list != null) {
                    for (UsbAccessory acc : list) {
                        AaLog.line(this, "USB " + acc.getManufacturer() + " / " + acc.getModel());
                        if (usb.hasPermission(acc)) openAccessory(usb, acc);
                        else {
                            PendingIntent pi = PendingIntent.getBroadcast(this, 0,
                                    new Intent(ACTION_USB_PERMISSION), PendingIntent.FLAG_UPDATE_CURRENT);
                            usb.requestPermission(acc, pi);
                        }
                    }
                }
                if (session != null) return;
                try { Thread.sleep(1000); } catch (InterruptedException e) { return; }
            }
        } finally {
            try { unregisterReceiver(receiver); } catch (Exception ignored) {}
        }
    }

    private void openAccessory(UsbManager usb, UsbAccessory acc) {
        synchronized (gate) {
            if (session != null) return;
            try {
                accessoryFd = usb.openAccessory(acc);
                if (accessoryFd == null) {
                    AaLog.line(this, "không mở được accessory");
                    return;
                }
                FileInputStream in = new FileInputStream(accessoryFd.getFileDescriptor());
                FileOutputStream out = new FileOutputStream(accessoryFd.getFileDescriptor());
                beginSession(in, out, "USB đã nối");
            } catch (Exception e) {
                AaLog.line(this, "USB: " + e.getMessage());
            }
        }
    }

    private void waitWireless() {
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null) return;
        if (!adapter.isEnabled()) {
            AaLog.line(this, "hãy bật Bluetooth (đang chờ)");
            // Chờ người dùng bật Bluetooth thay vì thoát luôn, để lên xe bật Bluetooth là tự chạy
            while (running && !adapter.isEnabled()) {
                try { Thread.sleep(3000); } catch (InterruptedException e) { return; }
            }
            if (!running) return;
        }
        try {
            btServer = adapter.listenUsingRfcommWithServiceRecord("Android Auto", WppLink.AA_WIRELESS);
            AaLog.line(this, "đang nghe Android Auto không dây");
            AaStatus.set(AaStatus.WAITING, "Đang chờ xe (không dây)");
            updateNotif("Đang nghe kết nối không dây");
            // Android Auto gốc: điện thoại là bên GỌI sang xe ngay khi Bluetooth nối. Làm như vậy ở đây,
            // song song với việc chờ xe gọi tới (một số đầu xe gọi trước).
            logEnvironment(adapter);
            startDialer(adapter);
            while (running) {
                BluetoothSocket socket = btServer.accept();
                AaLog.line(this, "Bluetooth đã nối (xe gọi tới): " + describe(socket.getRemoteDevice()));
                runWpp(socket);
            }
        } catch (Exception e) {
            AaLog.line(this, "Bluetooth: " + e.getMessage());
        } finally {
            stopDialer();
        }
    }

    private final java.util.concurrent.atomic.AtomicBoolean wppBusy = new java.util.concurrent.atomic.AtomicBoolean();
    private BroadcastReceiver aclReceiver;

    /** Chạy bắt tay WPP trên một socket Bluetooth (dù xe gọi tới hay mình gọi sang xe). Chỉ một phiên một lúc. */
    private void runWpp(BluetoothSocket socket) {
        if (!wppBusy.compareAndSet(false, true)) {
            try { socket.close(); } catch (Exception ignored) {}
            return;
        }
        try {
            final WppLink wpp = new WppLink(this, new WppLink.Callback() {
                public void log(String line) { AaLog.line(AaProjectionService.this, line); }
                public void onWifiJoin(String ssid) { updateNotif("Vào Wi-Fi " + ssid); }
                public void onTcpReady(Socket tcp) {
                    try {
                        beginSession(tcp.getInputStream(), tcp.getOutputStream(), "Không dây đã nối");
                    } catch (Exception e) {
                        AaLog.line(AaProjectionService.this, "phiên: " + e.getMessage());
                    }
                }
            });
            wpp.runSocket(socket.getInputStream(), socket.getOutputStream());
        } catch (Exception e) {
            AaLog.line(this, "WPP lỗi: " + e.getClass().getSimpleName() + ": " + e.getMessage());
        } finally {
            AaLog.line(this, "WPP đóng socket Bluetooth");
            try { socket.close(); } catch (Exception ignored) {}
            wppBusy.set(false);
        }
    }

    private void startDialer(final BluetoothAdapter adapter) {
        stopDialer();
        aclReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                android.bluetooth.BluetoothDevice d =
                        intent.getParcelableExtra(android.bluetooth.BluetoothDevice.EXTRA_DEVICE);
                if (d == null) return;
                if (android.bluetooth.BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(intent.getAction())) {
                    AaLog.line(AaProjectionService.this, "BT ngắt: " + describe(d));
                    return;
                }
                AaLog.line(AaProjectionService.this, "BT nối: " + describe(d));
                dial(adapter, d);
            }
        };
        try {
            IntentFilter f = new IntentFilter(android.bluetooth.BluetoothDevice.ACTION_ACL_CONNECTED);
            f.addAction(android.bluetooth.BluetoothDevice.ACTION_ACL_DISCONNECTED);
            registerReceiver(aclReceiver, f);
        } catch (Exception e) {
            AaLog.line(this, "không bắt được sự kiện Bluetooth nối: " + e.getMessage());
        }
        // Bluetooth xe đã nối sẵn từ trước khi bật chế độ này (hoặc app vừa khởi động lại)
        try {
            adapter.getProfileProxy(this, new android.bluetooth.BluetoothProfile.ServiceListener() {
                public void onServiceConnected(int profile, android.bluetooth.BluetoothProfile proxy) {
                    try {
                        java.util.List<android.bluetooth.BluetoothDevice> cd = proxy.getConnectedDevices();
                        AaLog.line(AaProjectionService.this, "đang nối sẵn (HFP): " + cd.size() + " thiết bị");
                        for (android.bluetooth.BluetoothDevice d : cd) {
                            AaLog.line(AaProjectionService.this, "  · " + describe(d));
                            dial(adapter, d);
                        }
                    } catch (Exception e) {
                        AaLog.line(AaProjectionService.this, "đọc thiết bị đã nối: " + e.getMessage());
                    } finally {
                        adapter.closeProfileProxy(profile, proxy);
                    }
                }
                public void onServiceDisconnected(int profile) {}
            }, android.bluetooth.BluetoothProfile.HEADSET);
        } catch (Exception e) {
            AaLog.line(this, "getProfileProxy: " + e.getMessage());
        }
    }

    private void stopDialer() {
        BroadcastReceiver r = aclReceiver;
        aclReceiver = null;
        if (r != null) {
            try { unregisterReceiver(r); } catch (Exception ignored) {}
        }
    }

    /** Gọi dịch vụ Android Auto không dây của thiết bị (đầu xe). Bỏ qua thiết bị không giống đầu xe/loa. */
    private void dial(final BluetoothAdapter adapter, final android.bluetooth.BluetoothDevice dev) {
        if (!running || session != null || wppBusy.get()) {
            AaLog.line(this, "bỏ qua gọi " + safeName(dev) + ": running=" + running + " cóPhiên=" + (session != null)
                    + " đangBắtTay=" + wppBusy.get());
            return;
        }
        try {
            android.bluetooth.BluetoothClass bc = dev.getBluetoothClass();
            if (bc != null && bc.getMajorDeviceClass() != android.bluetooth.BluetoothClass.Device.Major.AUDIO_VIDEO
                    && bc.getMajorDeviceClass() != android.bluetooth.BluetoothClass.Device.Major.UNCATEGORIZED) {
                AaLog.line(this, "bỏ qua gọi " + safeName(dev) + ": không phải thiết bị âm thanh/xe (major=0x"
                        + Integer.toHexString(bc.getMajorDeviceClass()) + ")");
                return;
            }
        } catch (Exception ignored) {}
        final String name = safeName(dev);
        new Thread(new Runnable() {
            public void run() {
                AaLog.line(AaProjectionService.this, "gọi sang xe: " + name);
                try { Thread.sleep(2500); } catch (InterruptedException e) { return; }   // chờ xe sẵn sàng sau khi nối
                for (int attempt = 0; attempt < 3 && running && session == null && !wppBusy.get(); attempt++) {
                    BluetoothSocket s = null;
                    long t0 = System.currentTimeMillis();
                    String how = attempt == 2 ? "kênh cố định 8" : attempt == 1 ? "UUID không mã hóa" : "UUID có mã hóa";
                    AaLog.line(AaProjectionService.this, "gọi " + name + " lần " + (attempt + 1) + "/3 bằng " + how);
                    try {
                        adapter.cancelDiscovery();
                        if (attempt == 2) {
                            // Một số đầu xe không công bố UUID trong SDP: thử kênh RFCOMM cố định 8 (kênh Android Auto thường dùng)
                            s = (BluetoothSocket) dev.getClass().getMethod("createRfcommSocket", int.class).invoke(dev, 8);
                        } else if (attempt == 1) {
                            s = dev.createInsecureRfcommSocketToServiceRecord(WppLink.AA_WIRELESS);
                        } else {
                            s = dev.createRfcommSocketToServiceRecord(WppLink.AA_WIRELESS);
                        }
                        s.connect();
                        AaLog.line(AaProjectionService.this, "Bluetooth đã nối (mình gọi sang xe " + name + ") sau "
                                + (System.currentTimeMillis() - t0) + "ms");
                        runWpp(s);
                        AaLog.line(AaProjectionService.this, "kết thúc bắt tay WPP với " + name);
                        return;
                    } catch (Exception e) {
                        Throwable c = e.getCause();
                        AaLog.line(AaProjectionService.this, "gọi " + name + " lần " + (attempt + 1) + " THẤT BẠI sau "
                                + (System.currentTimeMillis() - t0) + "ms: " + e.getClass().getSimpleName() + ": "
                                + e.getMessage() + (c != null ? " (gốc: " + c + ")" : ""));
                        if (s != null) { try { s.close(); } catch (Exception ignored) {} }
                        try { Thread.sleep(3000); } catch (InterruptedException ie) { return; }
                    }
                }
            }
        }, "jarvis-aa-dial").start();
    }

    /** Mô tả thiết bị Bluetooth: tên, MAC (che nửa đầu), lớp thiết bị, trạng thái ghép, có công bố dịch vụ AA không dây không. */
    private static String describe(android.bluetooth.BluetoothDevice d) {
        if (d == null) return "null";
        StringBuilder sb = new StringBuilder();
        try {
            String mac = d.getAddress();
            sb.append(safeName(d)).append(" [..").append(mac != null && mac.length() > 8 ? mac.substring(mac.length() - 8) : mac).append("]");
            android.bluetooth.BluetoothClass bc = d.getBluetoothClass();
            if (bc != null) {
                sb.append(" lớp=0x").append(Integer.toHexString(bc.getDeviceClass()))
                        .append(" (major=0x").append(Integer.toHexString(bc.getMajorDeviceClass())).append(')');
            } else {
                sb.append(" lớp=null");
            }
            sb.append(" ghép=").append(d.getBondState() == android.bluetooth.BluetoothDevice.BOND_BONDED ? "rồi"
                    : d.getBondState() == android.bluetooth.BluetoothDevice.BOND_BONDING ? "đang" : "chưa");
            android.os.ParcelUuid[] u = d.getUuids();
            if (u == null) {
                sb.append(" uuid=chưa có");
            } else {
                boolean aa = false;
                StringBuilder us = new StringBuilder();
                for (android.os.ParcelUuid p : u) {
                    if (WppLink.AA_WIRELESS.equals(p.getUuid())) aa = true;
                    us.append(p.getUuid().toString(), 0, 8).append(' ');
                }
                sb.append(" AAkhôngdây=").append(aa ? "CÓ" : "không").append(" uuid[").append(u.length).append("]=").append(us);
            }
        } catch (Throwable e) {
            sb.append(" (đọc lỗi: ").append(e).append(')');
        }
        return sb.toString();
    }

    /** Ghi một lần khi bắt đầu chờ xe: máy, quyền, Bluetooth, các thiết bị đã ghép, mạng. */
    private void logEnvironment(BluetoothAdapter adapter) {
        try {
            AaLog.line(this, "ENV máy=" + Build.MANUFACTURER + " " + Build.MODEL + " Android " + Build.VERSION.RELEASE
                    + " (SDK " + Build.VERSION.SDK_INT + ") app=" + com.phamlehoan.goviauto.BuildConfig.VERSION_NAME);
            boolean btPerm = Build.VERSION.SDK_INT < 31
                    || checkSelfPermission("android.permission.BLUETOOTH_CONNECT") == android.content.pm.PackageManager.PERMISSION_GRANTED;
            boolean loc = Build.VERSION.SDK_INT < 23
                    || checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED;
            AaLog.line(this, "ENV quyền BLUETOOTH_CONNECT=" + btPerm + " vị trí=" + loc
                    + " | Bluetooth bật=" + adapter.isEnabled() + " tên máy=" + adapter.getName());
            java.util.Set<android.bluetooth.BluetoothDevice> bonded = adapter.getBondedDevices();
            AaLog.line(this, "ENV đã ghép " + (bonded == null ? 0 : bonded.size()) + " thiết bị:");
            if (bonded != null) for (android.bluetooth.BluetoothDevice d : bonded) AaLog.line(this, "  · " + describe(d));
            AaLog.line(this, "ENV mạng: " + WppLink.netInfo(this));
        } catch (Throwable e) {
            AaLog.line(this, "ENV lỗi: " + e);
        }
    }

    private static String safeName(android.bluetooth.BluetoothDevice d) {
        try { String n = d.getName(); return n != null ? n : d.getAddress(); } catch (Exception e) { return "?"; }
    }

    private void beginSession(final java.io.InputStream in, final java.io.OutputStream out, String state) {
        synchronized (gate) {
            closeSession();
            updateNotif(state);
            AaLog.line(this, state);
            session = new GalSession(this, in, out, new GalSession.Host() {
                public void onLog(String line) { AaLog.line(AaProjectionService.this, line); }
                public void onState(String s) { updateNotif(s); }
                public void onStopped(String why) { AaLog.line(AaProjectionService.this, why); }
            });
            Thread t = new Thread(session, "jarvis-aa-session");
            t.start();
        }
    }

    private void closeSession() {
        GalSession s = session;
        session = null;
        if (s != null) s.close();
        if (accessoryFd != null) {
            try { accessoryFd.close(); } catch (Exception ignored) {}
            accessoryFd = null;
        }
    }

    @Override
    public void onDestroy() {
        running = false;
        verHandler.removeCallbacks(verCheck);
        stopDialer();
        AlertSources.stopAll();
        closeSession();
        if (btServer != null) {
            try { btServer.close(); } catch (Exception ignored) {}
        }
        if (worker != null) worker.interrupt();
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void ensureChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Chiếu màn xe", NotificationManager.IMPORTANCE_LOW);
        nm.createNotificationChannel(ch);
    }

    private Notification buildNotif(String text) {
        Intent open = new Intent(this, AutoCarActivity.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, flags);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        return b.setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("Android Auto")
                .setContentText(text)
                .setContentIntent(pi)
                .setVisibility(Notification.VISIBILITY_PUBLIC)   // hiện trạng thái cả khi khoá màn hình
                .setOngoing(true)
                .build();
    }

    private void updateNotif(final String text) {
        AaLog.post(new Runnable() {
            public void run() {
                NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                nm.notify(NOTIF, buildNotif(text));
            }
        });
    }
}
