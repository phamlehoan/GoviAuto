// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (C) 2026 Phạm Lê Hoàn — Govi Auto (https://github.com/phamlehoan/GoviAuto)
// Chỉ dùng phi thương mại (xem LICENSE). Dùng thương mại cần giấy phép trả phí: COMMERCIAL-LICENSE.md. Tên "Govi", logo: TRADEMARKS.md.
package com.phamlehoan.goviauto.aa;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.content.ComponentName;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.media.projection.MediaProjectionConfig;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.phamlehoan.goviauto.R;
import com.phamlehoan.goviauto.adb.DevModeGuard;
import com.phamlehoan.goviauto.adb.ShellBridge;
import com.phamlehoan.goviauto.adb.WirelessAdb;
import com.phamlehoan.goviauto.adb.WirelessPairing;
import com.phamlehoan.goviauto.util.IntegrityGuard;

/**
 * Android Auto: chọn cách chiếu (Qua ADB / Phản chiếu), ghép nối + cấp quyền, và một nút Kết nối / Ngắt kết nối
 * ở cuối màn hình. Kết nối tự nhận có dây / không dây, tự chẩn đoán; Ngắt kết nối tắt hẳn mọi thứ.
 */
public class AutoCarActivity extends Activity implements AaLog.Listener, AaStatus.Listener {
    private static final int REQ_AUDIO_CAPTURE = 72;
    private static final String GEARHEAD = "com.google.android.projection.gearhead";

    private View hero;
    private View dot;
    private TextView tvState;
    private TextView tvSub;
    private TextView tvLog;
    private ScrollView scroll;
    private TextView btnConnect;

    private TextView btnModeAdb;
    private TextView btnModeMirror;
    private TextView tvPairState;
    private TextView tvPairHint;
    private EditText etPairCode;
    private TextView tvShareState;
    private TextView tvChipMode;
    private TextView tvChipLink;
    /** Cổng ADB qua mạng 127.0.0.1:5555 (adb tcpip) đang mở — thăm dò ở luồng nền. */
    private volatile boolean adbTcpOpen;

    private boolean selfTestRunning;
    private boolean logShown;
    private volatile boolean busy;
    /** Extra: mở màn này và tự bật/tắt Android Auto ngay (nút nhanh ở màn hình chính). */
    public static final String EXTRA_TOGGLE = "toggle";
    private boolean pendingConnect;      // đang chờ người dùng chia sẻ màn hình rồi mới nối tiếp
    private volatile boolean silentAbort;
    private long shareGrantedAt;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!IntegrityGuard.enforce(this)) return;
        setContentView(R.layout.activity_auto_car);
        com.phamlehoan.goviauto.util.AutoInstallSource.maybePrompt(this);
        com.phamlehoan.goviauto.util.Provenance.logAtStart();
        // Cập nhật OTA từ GitHub Releases: tự kiểm khi mở app (tối đa 6 giờ/lần); kiểm tay ở menu ba chấm
        com.phamlehoan.goviauto.util.AppUpdater.checkAsync(this, false);
        setupOverflowMenu();

        hero = findViewById(R.id.aaHero);
        dot = findViewById(R.id.aaDot);
        tvState = findViewById(R.id.tvAaState);
        tvSub = findViewById(R.id.tvAaSub);
        tvLog = findViewById(R.id.tvAaLog);
        scroll = (ScrollView) findViewById(R.id.aaScroll);
        btnConnect = findViewById(R.id.btnConnect);
        btnModeAdb = findViewById(R.id.btnModeAdb);
        btnModeMirror = findViewById(R.id.btnModeMirror);
        tvPairState = findViewById(R.id.tvPairState);
        tvPairHint = findViewById(R.id.tvPairHint);
        etPairCode = findViewById(R.id.etPairCode);
        tvShareState = findViewById(R.id.tvShareState);
        tvChipMode = findViewById(R.id.tvChipMode);
        tvChipLink = findViewById(R.id.tvChipLink);
        tvLog.setText(AaLog.dump());
        String lastCrash = com.phamlehoan.goviauto.GoviAutoApp.takeLastCrash(this);
        if (lastCrash != null) {
            AaLog.line(this, "LẦN TRƯỚC APP BỊ LỖI:\n" + lastCrash);
            tvLog.setText(AaLog.dump());
        }


        setupDiag();

        setupControls();
        setupAlerts();
        tvState.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View v) { toggleLog(); return true; }
        });

        onStatus(AaStatus.state(), AaStatus.detail());
        if (savedInstanceState == null) handleToggleExtra(getIntent());   // không lặp lại khi xoay màn hình

        if (getIntent() != null && getIntent().getBooleanExtra("selftest", false)) {
            runSelfTest();
        }
        if (getIntent() != null && getIntent().hasExtra("demo_alert")) {
            AlertDemo.run(this, getIntent().getStringExtra("demo_alert"), getIntent().getIntExtra("secs", 60));
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleToggleExtra(intent);
        if (intent != null && intent.getBooleanExtra("selftest", false)) runSelfTest();
        if (intent != null && intent.hasExtra("demo_alert")) {
            // Chỉ bản debug: dữ liệu cảnh báo giả để xem thử bong bóng.
            AlertDemo.run(this, intent.getStringExtra("demo_alert"), intent.getIntExtra("secs", 60));
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        CarAudio.setChangeListener(new Runnable() {
            public void run() {
                runOnUiThread(new Runnable() {
                    public void run() { if (!isFinishing()) refreshAll(); }
                });
            }
        });
        AaLog.setListener(this);
        AaStatus.setListener(this);
        onStatus(AaStatus.state(), AaStatus.detail());
    }

    @Override
    protected void onResume() {
        super.onResume();
        com.phamlehoan.goviauto.util.RemoteLicense.refreshIfStale(this);
        if (!IntegrityGuard.enforce(this)) return;
        com.phamlehoan.goviauto.util.AutoInstallSource.resumePending(this);
        com.phamlehoan.goviauto.util.WazeModInstaller.commitIfInstalled(this);   // vừa cài xong Waze Mod → ghi mốc
        WazeModClient.invalidatePackageCache();
        refreshAll();
        refreshAlertRows();
        refreshAdbAsync();
        checkWazeRemoteAsync();
    }

    // ---------- Menu ba chấm: Giấy phép & mã nguồn / Ủng hộ tác giả / Kiểm tra cập nhật ----------

    private void setupOverflowMenu() {
        findViewById(R.id.btnOverflow).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                android.widget.PopupMenu pm = new android.widget.PopupMenu(AutoCarActivity.this, v);
                pm.getMenu().add(0, 1, 0, "Giấy phép & mã nguồn");
                pm.getMenu().add(0, 2, 1, "Ủng hộ tác giả");
                pm.getMenu().add(0, 3, 2, "Kiểm tra cập nhật");
                pm.setOnMenuItemClickListener(new android.widget.PopupMenu.OnMenuItemClickListener() {
                    public boolean onMenuItemClick(android.view.MenuItem item) {
                        switch (item.getItemId()) {
                            case 1:
                                com.phamlehoan.goviauto.util.LicenseNotice.show(AutoCarActivity.this);
                                return true;
                            case 2:
                                com.phamlehoan.goviauto.util.DonateDialog.show(AutoCarActivity.this);
                                return true;
                            case 3:
                                com.phamlehoan.goviauto.util.AppUpdater.checkAsync(AutoCarActivity.this, true);
                                return true;
                            default:
                                return false;
                        }
                    }
                });
                pm.show();
            }
        });
    }

    @Override
    protected void onStop() {
        CarAudio.setChangeListener(null);
        AaLog.setListener(null);
        AaStatus.setListener(null);
        super.onStop();
    }

    // ---------- Cảnh báo Waze Mod (không phải Waze Google Play) ----------

    private static final int REQ_ALERT_WAZE = 73;

    private android.widget.Switch swAlertWaze;
    private boolean alertBinding;
    private com.phamlehoan.goviauto.util.WazeModInstaller.Remote wazeRemote;
    private boolean wazeRemoteBusy;
    private long wazeRemoteAt;
    private com.phamlehoan.goviauto.util.WazeModInstaller.Task wazeTask;
    private boolean wazeDownloading;

    /** Chẩn đoán lỗi: khung nền đen ngay trên màn hình này, thu log cho tới khi người dùng Gửi log hoặc Hủy. */
    private void setupDiag() {
        final TextView start = (TextView) findViewById(R.id.btnAaDiag);
        final View panel = findViewById(R.id.diagPanel);
        final ScrollView ds = (ScrollView) findViewById(R.id.diagScroll);
        final TextView dl = (TextView) findViewById(R.id.tvDiagLog);
        final StringBuilder shown = new StringBuilder();

        ds.setOnTouchListener(new View.OnTouchListener() {
            public boolean onTouch(View v, android.view.MotionEvent e) {
                v.getParent().requestDisallowInterceptTouchEvent(true);
                return false;
            }
        });

        final Runnable stop = new Runnable() {
            public void run() {
                com.phamlehoan.goviauto.util.DiagReport.setListener(null);
                com.phamlehoan.goviauto.util.DiagReport.stop();
                panel.setVisibility(View.GONE);
                start.setVisibility(View.VISIBLE);
            }
        };

        start.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                shown.setLength(0);
                shown.append("Bắt đầu thu log...\n");
                dl.setText(shown);
                start.setVisibility(View.GONE);
                panel.setVisibility(View.VISIBLE);
                com.phamlehoan.goviauto.util.DiagReport.start();
                com.phamlehoan.goviauto.util.DiagReport.setListener(
                        new com.phamlehoan.goviauto.util.DiagReport.LineListener() {
                    public void onLine(String line) {
                        shown.append(line).append('\n');
                        if (shown.length() > 40000) shown.delete(0, shown.length() - 30000);
                        dl.setText(shown);
                        ds.post(new Runnable() {
                            public void run() { ds.fullScroll(View.FOCUS_DOWN); }
                        });
                    }
                });
            }
        });
        findViewById(R.id.btnDiagCancel).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { stop.run(); }
        });
        findViewById(R.id.btnDiagSend).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                com.phamlehoan.goviauto.ui.DiagForm.show(AutoCarActivity.this, stop);
            }
        });
    }

    private void setupAlerts() {
        swAlertWaze = (android.widget.Switch) findViewById(R.id.swAlertWaze);
        findViewById(R.id.btnAlertWazeGet).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { onWazeGetClicked(); }
        });
        findViewById(R.id.btnWazeCancel).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (wazeTask != null) wazeTask.cancel();
            }
        });
        swAlertWaze.setOnCheckedChangeListener(alertListener(AaAlerts.WAZE));
        refreshAlertRows();
    }

    /** Hỏi máy chủ Waze Mod bản mới nhất (nền, tối đa 1 lần / 30 phút) để biết có cần cập nhật không. */
    private void checkWazeRemoteAsync() {
        if (wazeRemoteBusy || wazeDownloading) return;
        long now = System.currentTimeMillis();
        if (wazeRemote != null && now - wazeRemoteAt < 30L * 60L * 1000L) return;
        wazeRemoteBusy = true;
        new Thread(new Runnable() {
            public void run() {
                com.phamlehoan.goviauto.util.WazeModInstaller.Remote r = null;
                try { r = com.phamlehoan.goviauto.util.WazeModInstaller.fetchRemote(AutoCarActivity.this); } catch (Throwable ignored) {}
                final com.phamlehoan.goviauto.util.WazeModInstaller.Remote fr = r;
                runOnUiThread(new Runnable() {
                    public void run() {
                        wazeRemoteBusy = false;
                        if (fr != null) { wazeRemote = fr; wazeRemoteAt = System.currentTimeMillis(); }
                        if (!isFinishing()) refreshAlertRows();
                    }
                });
            }
        }, "waze-remote").start();
    }

    /** Nút Cài / Cập nhật Waze Mod: kiểm điều kiện máy → cảnh báo dung lượng và Wi-Fi → tải → cài (nguồn com.android.vending). */
    private void onWazeGetClicked() {
        if (wazeDownloading) return;
        final String bad = com.phamlehoan.goviauto.util.WazeModInstaller.unsupportedReason();
        if (bad != null) {
            new AlertDialog.Builder(this).setTitle("Không cài được Waze Mod").setMessage(bad)
                    .setPositiveButton("Đóng", null).show();
            return;
        }
        // Đã tải sẵn (lần trước chưa cài xong, ví dụ phải bật quyền cài từ nguồn này): cài luôn, không tải lại
        final java.io.File have = com.phamlehoan.goviauto.util.WazeModInstaller.downloadedApk(this);
        if (have != null) {
            com.phamlehoan.goviauto.util.WazeModInstaller.install(this, have);
            return;
        }
        final boolean update = com.phamlehoan.goviauto.util.WazeModInstaller.installedPackage(this) != null;
        android.net.ConnectivityManager cm = (android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        boolean metered = cm != null && cm.isActiveNetworkMetered();
        long size = wazeRemote != null && wazeRemote.size > 0
                ? wazeRemote.size : com.phamlehoan.goviauto.util.WazeModInstaller.APPROX_SIZE;
        String space = com.phamlehoan.goviauto.util.WazeModInstaller.checkSpace(this, size);
        if (space != null) {
            new AlertDialog.Builder(this).setTitle("Không đủ dung lượng").setMessage(space)
                    .setPositiveButton("Đóng", null).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(update ? "Cập nhật Waze Mod" : "Cài Waze Mod")
                .setMessage("Tải khoảng " + (size / (1024 * 1024)) + " MB từ trang của nhóm Waze Mod."
                        + (metered ? "\n\nBạn đang dùng mạng di động — nên dùng Wi-Fi." : "\n\nNên dùng Wi-Fi.")
                        + "\n\nĐây là Waze Mod riêng, không phải Waze trên Google Play. Cài xong, bật \"Hiện cảnh báo\" "
                        + "rồi cho phép Govi Auto đọc dữ liệu ở màn hình của Waze Mod.")
                .setNegativeButton("Hủy", null)
                .setPositiveButton("Tải và cài", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { startWazeDownload(); }
                }).show();
    }

    private void startWazeDownload() {
        wazeDownloading = true;
        final TextView tv = (TextView) findViewById(R.id.tvWazeDl);
        final android.widget.ProgressBar pb = (android.widget.ProgressBar) findViewById(R.id.pbWazeDl);
        findViewById(R.id.btnWazeCancel).setVisibility(View.VISIBLE);
        tv.setVisibility(View.VISIBLE);
        pb.setVisibility(View.VISIBLE);
        pb.setProgress(0);
        tv.setText("Đang tải…");
        refreshAlertRows();
        wazeTask = com.phamlehoan.goviauto.util.WazeModInstaller.download(this, wazeRemote,
                new com.phamlehoan.goviauto.util.WazeModInstaller.Listener() {
            public void onProgress(final long done, final long total) {
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (total > 0) {
                            pb.setProgress((int) (done * 100L / total));
                            tv.setText("Đang tải " + (done / (1024 * 1024)) + " / " + (total / (1024 * 1024)) + " MB");
                        } else {
                            tv.setText("Đang tải " + (done / (1024 * 1024)) + " MB");
                        }
                    }
                });
            }
            public void onDone(final java.io.File apk) {
                runOnUiThread(new Runnable() {
                    public void run() {
                        wazeDownloading = false;
                        endWazeDownloadUi();
                        if (isFinishing()) return;
                        tv.setVisibility(View.VISIBLE);
                        tv.setText("Đã tải xong — đang mở trình cài đặt…");
                        com.phamlehoan.goviauto.util.WazeModInstaller.install(AutoCarActivity.this, apk);
                    }
                });
            }
            public void onError(final String message) {
                runOnUiThread(new Runnable() {
                    public void run() {
                        wazeDownloading = false;
                        endWazeDownloadUi();
                        tv.setVisibility(View.VISIBLE);
                        tv.setText("Tải lỗi: " + message);
                        AaLog.line(AutoCarActivity.this, "Waze Mod: tải lỗi — " + message);
                    }
                });
            }
        });
    }

    private void endWazeDownloadUi() {
        findViewById(R.id.btnWazeCancel).setVisibility(View.GONE);
        findViewById(R.id.pbWazeDl).setVisibility(View.GONE);
        refreshAlertRows();
    }

    private android.widget.CompoundButton.OnCheckedChangeListener alertListener(final String source) {
        return new android.widget.CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                if (alertBinding) return;
                onAlertToggle(source, on);
            }
        };
    }

    private void onAlertToggle(String source, boolean on) {
        AaAlerts.setEnabled(this, source, on);
        if (on && !AaAlerts.installedOk(this, source)) {
            // Chưa cài Waze Mod: giữ công tắc bật, cảnh báo tự hiện sau khi cài; xin quyền khi bật lại lúc đã cài
            android.widget.Toast.makeText(this, "Chưa cài Waze Mod — cài xong cảnh báo sẽ hiện", android.widget.Toast.LENGTH_SHORT).show();
            AlertSources.refresh(this);
            refreshAlertRows();
            return;
        }
        if (on) {
            int r = AlertConsent.request(this, source, REQ_ALERT_WAZE);
            if (r == AlertConsent.LAUNCHED) return;
            if (r == AlertConsent.ERROR) AaAlerts.setEnabled(this, source, false);
        }
        AlertSources.refresh(this);
        refreshAlertRows();
    }

    /** Thẻ Waze Mod: trạng thái (chưa cài / đã cài vX / có bản mới), nút Cài / Cập nhật, công tắc hiện cảnh báo. */
    private void refreshAlertRows() {
        if (swAlertWaze == null) return;
        boolean installed = AaAlerts.installedOk(this, AaAlerts.WAZE);
        String ver = com.phamlehoan.goviauto.util.WazeModInstaller.installedVersionName(this);
        boolean update = installed && com.phamlehoan.goviauto.util.WazeModInstaller.updateAvailable(this, wazeRemote);
        String unsupported = com.phamlehoan.goviauto.util.WazeModInstaller.unsupportedReason();

        TextView st = (TextView) findViewById(R.id.tvAlertWazeState);
        if (wazeDownloading) {
            st.setText("Đang tải");
            st.setTextColor(0xFFFBBF24);
        } else if (!installed) {
            st.setText("Chưa cài");
            st.setTextColor(0xFFA5AEBE);
        } else if (update) {
            st.setText((ver == null ? "Đã cài" : "v" + ver) + " · có bản mới");
            st.setTextColor(0xFFFBBF24);
        } else {
            st.setText("Đã cài" + (ver == null ? "" : " · v" + ver));
            st.setTextColor(0xFF34D399);
        }

        TextView get = (TextView) findViewById(R.id.btnAlertWazeGet);
        boolean showGet = !wazeDownloading && (!installed || update);
        get.setVisibility(showGet ? View.VISIBLE : View.GONE);
        get.setText(installed ? "Cập nhật" : "Cài");
        get.setAlpha(unsupported == null ? 1f : 0.5f);

        // Công tắc luôn hiện và phản ánh đúng trạng thái đã lưu (bản cũ đã bật thì vẫn thấy đang bật)
        alertBinding = true;
        swAlertWaze.setChecked(AaAlerts.enabled(this, AaAlerts.WAZE));
        alertBinding = false;
    }

    private boolean alertToggleLater;

    private void alertConsentResult(String source, boolean granted) {
        if (!granted) AaAlerts.setEnabled(this, source, false);
        AlertSources.refresh(this);
        refreshAlertRows();
    }

    // ---------- trạng thái ----------

    @Override
    public void onStatus(int state, String detail) {
        if (tvState == null) return;
        boolean on = DesktopPrefs.aaEnabled(this);
        switch (state) {
            case AaStatus.LIVE:
                hero.setBackgroundResource(R.drawable.bg_aa_hero_live);
                dot.setBackgroundResource(R.drawable.bg_aa_dot_live);
                tvState.setText("Đang chiếu lên màn xe");
                say("");
                break;
            case AaStatus.CONNECTING:
                hero.setBackgroundResource(R.drawable.bg_aa_hero_idle);
                dot.setBackgroundResource(R.drawable.bg_aa_dot_wait);
                tvState.setText("Đang kết nối…");
                say(detail);
                break;
            case AaStatus.WAITING:
                hero.setBackgroundResource(R.drawable.bg_aa_hero_idle);
                dot.setBackgroundResource(R.drawable.bg_aa_dot_wait);
                tvState.setText(detail == null || detail.length() == 0 ? "Đang chờ xe" : detail);
                say("");
                break;
            default:
                hero.setBackgroundResource(R.drawable.bg_aa_hero_idle);
                dot.setBackgroundResource(R.drawable.bg_aa_dot_off);
                if (on) {
                    tvState.setText("Đã bật — chờ xe");
                    say("");
                } else {
                    tvState.setText(detail != null && detail.length() > 0 ? detail : "Chưa kết nối");
                    say("");
                }
                break;
        }
        refreshAll();
    }

    private void say(String sub) {
        boolean has = sub != null && sub.length() > 0;
        tvSub.setText(has ? sub : "");
        tvSub.setVisibility(has ? View.VISIBLE : View.GONE);
    }

    private void pairMsg(String m) {
        boolean has = m != null && m.length() > 0;
        tvPairHint.setText(has ? m : "");
        tvPairHint.setVisibility(has ? View.VISIBLE : View.GONE);
    }

    // ---------- dựng giao diện ----------

    private void setupControls() {
        btnModeAdb.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { setMirrorMode(false); }
        });
        btnModeMirror.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { setMirrorMode(true); }
        });
        findViewById(R.id.btnShareScreen).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { requestAudioCapture(); }
        });
        findViewById(R.id.btnStopShare).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                AudioProjectionService.stop(AutoCarActivity.this);
                tvState.postDelayed(new Runnable() {
                    public void run() { if (!isFinishing()) refreshAll(); }
                }, 600);
            }
        });
        findViewById(R.id.btnOpenGovi).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { askGoviRotation(); }
        });
        findViewById(R.id.btnPairOpen).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                WirelessPairing.begin(AutoCarActivity.this);
                try {
                    startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
                } catch (Exception ignored) {
                }
                pairMsg("");
            }
        });
        findViewById(R.id.btnPairGo).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { submitPairCode(); }
        });
        btnConnect.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (busy) return;
                if (isConnected()) disconnect();
                else connect();
            }
        });
        refreshAll();
    }

    /**
     * Đang kết nối THẬT chưa? Cờ "bật" lưu trong cài đặt có thể còn sót từ lần trước (khởi động lại máy, Gỡ lỗi
     * không dây bị tắt…), nên với chế độ Qua ADB phải có cầu nối ADB sẵn sàng hoặc đang chiếu thì mới tính là đã kết nối.
     */
    private boolean isConnected() {
        if (!DesktopPrefs.aaEnabled(this)) return false;
        if (DesktopPrefs.mirrorMode(this)) return true;
        return ShellBridge.isReady() || AaStatus.state() == AaStatus.LIVE;
    }

    /** Điều kiện tối thiểu để Qua ADB có thể nối được (hoặc tự bật được khi bấm Kết nối nhờ quyền hệ thống). */
    private boolean devOk() {
        return DevModeGuard.devOptionsOn(this) || DevModeGuard.canToggle(this);
    }

    private boolean wirelessReady() {
        return WirelessAdb.supported() && WirelessAdb.isPaired(this)
                && (DevModeGuard.wirelessDebugOn(this) || DevModeGuard.canToggle(this));
    }

    private boolean adbPrereqMet() {
        return devOk() && (adbTcpOpen || ShellBridge.isReady() || wirelessReady());
    }

    /** Cuộn màn hình chính tới mục Ghép nối ADB (đóng hộp thoại điều kiện trước khi gọi). */
    private void scrollToPair() {
        final View sec = findViewById(R.id.secPair);
        if (scroll == null || sec == null) return;
        scroll.post(new Runnable() {
            public void run() { scroll.smoothScrollTo(0, Math.max(0, sec.getTop() - dp(8))); }
        });
    }

    /** Mở từ nút nhanh ở màn hình chính: tự bật/tắt luôn. */
    private void handleToggleExtra(Intent in) {
        if (in == null || !in.getBooleanExtra(EXTRA_TOGGLE, false)) return;
        in.removeExtra(EXTRA_TOGGLE);
        btnConnect.post(new Runnable() {
            public void run() {
                if (isFinishing() || busy) return;
                if (isConnected()) disconnect();
                else connect();
            }
        });
    }

    /** Cập nhật mọi phần tử theo trạng thái hiện tại (an toàn gọi nhiều lần, trên luồng giao diện). */
    private void refreshAll() {
        refreshPermDialog();
        if (btnConnect == null) return;
        boolean mirror = DesktopPrefs.mirrorMode(this);
        boolean on = DesktopPrefs.aaEnabled(this);
        boolean wadb = WirelessAdb.supported();
        boolean paired = wadb && WirelessAdb.isPaired(this);
        boolean adbUp = ShellBridge.isReady();

        btnModeAdb.setBackgroundResource(mirror ? R.drawable.bg_aa_btn_tonal : R.drawable.btn_teal);
        btnModeMirror.setBackgroundResource(mirror ? R.drawable.btn_teal : R.drawable.bg_aa_btn_tonal);
        // Qua ADB: ghép nối
        boolean showPair = !mirror && wadb;
        findViewById(R.id.secPair).setVisibility(showPair ? View.VISIBLE : View.GONE);
        findViewById(R.id.aaPair).setVisibility(showPair ? View.VISIBLE : View.GONE);
        if (showPair) {
            if (paired) {
                tvPairState.setText(adbUp ? "Đã kết nối ADB" : "Đã ghép nối");
            } else {
                tvPairState.setText("Chưa ghép nối");
            }
            findViewById(R.id.boxPairForm).setVisibility(paired ? View.GONE : View.VISIBLE);
        }

        // Phản chiếu: chia sẻ màn hình
        findViewById(R.id.secMirror).setVisibility(mirror ? View.VISIBLE : View.GONE);
        findViewById(R.id.aaMirror).setVisibility(mirror ? View.VISIBLE : View.GONE);
        boolean sharing = CarAudio.hasProjection();
        tvShareState.setText(sharing ? "Đang chia sẻ" : "Chưa chia sẻ");
        findViewById(R.id.btnStopShare).setVisibility(sharing ? View.VISIBLE : View.GONE);
        ((TextView) findViewById(R.id.btnShareScreen)).setText(
                sharing ? "Chia sẻ lại toàn bộ màn hình" : "Chia sẻ toàn bộ màn hình");

        // Thẻ trạng thái: cách chiếu + tình trạng liên kết
        tvChipMode.setText(mirror ? "Phản chiếu" : "Qua ADB");
        if (mirror) {
            tvChipLink.setText(sharing ? "Đang chia sẻ màn hình" : "Chưa chia sẻ màn hình");
            tvChipLink.setTextColor(sharing ? 0xFF34D399 : 0xFFFBBF24);
        } else {
            tvChipLink.setText(adbUp ? "ADB đã kết nối" : "ADB chưa kết nối");
            tvChipLink.setTextColor(adbUp ? 0xFF34D399 : 0xFFFBBF24);
        }

        // Nút Kết nối / Ngắt kết nối: "Ngắt kết nối" CHỈ khi thật sự đang kết nối. Thiếu điều kiện thì bấm Kết nối
        // sẽ hiện hộp thoại liệt kê từng điều kiện (tick xanh khi đạt) — màn chính không bày các dòng này.
        boolean connected = isConnected();
        btnConnect.setText(busy ? "Đang xử lý…" : (connected ? "Ngắt kết nối" : "Kết nối"));
        btnConnect.setBackgroundResource(connected ? R.drawable.btn_red : R.drawable.btn_primary);
        btnConnect.setEnabled(true);
        btnConnect.setAlpha(busy ? 0.6f : 1f);
    }

    private void setBusy(boolean b) {
        busy = b;
        refreshAll();
    }

    private void setMirrorMode(final boolean on) {
        if (DesktopPrefs.mirrorMode(this) == on) return;
        if (!DesktopPrefs.aaEnabled(this)) {
            DesktopPrefs.setMirrorMode(this, on);
            refreshAll();
            return;
        }
        if (busy) return;
        new AlertDialog.Builder(this)
                .setTitle(on ? "Chuyển sang Phản chiếu?" : "Chuyển sang Qua ADB?")
                .setMessage("Đổi cách chiếu ngay, không cần ngắt kết nối.")
                .setNegativeButton("Hủy", null)
                .setPositiveButton("Chuyển", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        switchMode(on);
                    }
                }).show();
    }

    // ---------- ghép nối ----------

    private void submitPairCode() {
        final String code = etPairCode.getText().toString().replaceAll("\\D", "");
        if (code.length() != 6) {
            pairMsg("Nhập đủ mã 6 số.");
            return;
        }
        pairMsg("Đang ghép nối…");
        WirelessPairing.pair(this, code, new WirelessPairing.Result() {
            public void done(final boolean ok, final String message) {
                AaLog.post(new Runnable() {
                    public void run() {
                        if (isFinishing()) return;
                        pairMsg(message);
                        if (ok) etPairCode.setText("");
                        refreshAll();
                        refreshAdbAsync();
                    }
                });
            }
        });
    }

    private void refreshAdbAsync() {
        new Thread(new Runnable() {
            public void run() {
                // Thăm dò cổng ADB qua mạng (adb tcpip 5555) — luôn làm, để biết điều kiện kết nối thật
                adbTcpOpen = probeAdbTcp();
                if (DesktopPrefs.aaEnabled(AutoCarActivity.this) || ShellBridge.isReady()) {
                    ShellBridge.ensure(AutoCarActivity.this);
                }
                AaLog.post(new Runnable() {
                    public void run() { if (!isFinishing()) refreshAll(); }
                });
            }
        }, "jarvis-aa-adb-hint").start();
    }

    /** Cổng 5555 của adbd cục bộ có đang mở không (timeout ngắn). */
    private static boolean probeAdbTcp() {
        java.net.Socket s = new java.net.Socket();
        try {
            s.connect(new java.net.InetSocketAddress("127.0.0.1", 5555), 400);
            return true;
        } catch (Throwable t) {
            return false;
        } finally {
            try { s.close(); } catch (Throwable ignored) {}
        }
    }

    // ---------- cấp quyền ----------

    /** Cấp im lặng qua ADB (chạy trên luồng nền): quyền hệ thống, đọc thông báo, bỏ tối ưu pin. */
    private void grantQuietly() {
        final String pkg = getPackageName();
        String r = DevModeGuard.grantViaAdb(this);
        AaLog.line(this, "WRITE_SECURE_SETTINGS: " + r);
        runQuiet("cmd notification allow_listener " + new ComponentName(this,
                com.phamlehoan.goviauto.service.AutoNotificationListener.class).flattenToString() + " 2>&1; echo done");
        runQuiet("dumpsys deviceidle whitelist +" + pkg + " 2>&1; echo done");
        if (Build.VERSION.SDK_INT >= 33) {
            runQuiet("pm grant " + pkg + " android.permission.POST_NOTIFICATIONS 2>&1; echo done");
        }
    }

    private void runQuiet(String cmd) {
        try {
            String out = ShellBridge.shell(cmd, 8000);
            AaLog.line(this, cmd.split(" ")[0] + ": " + (out == null ? "" : out.trim()));
        } catch (Exception e) {
            AaLog.line(this, "lệnh lỗi: " + e.getMessage());
        }
    }

    /** Tự bật Trợ năng nếu có quyền, không thì mở màn hình Trợ năng để người dùng bật. */
    private void enableMirrorA11y() {
        if (!DevModeGuard.accessibilityBegin(this)) {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        }
        tvState.postDelayed(new Runnable() {
            public void run() { if (!isFinishing()) refreshAll(); }
        }, 1200);
    }

    private static final String GOVI_PKG = "com.mnsoft.navi";

    /** Gửi cho Govi (Pro) lệnh bật khóa ngang / trả lại như cũ. */
    private void sendGoviRotation(boolean restore) {
        try {
            Intent i = new Intent("com.phamlehoan.gnavipro.ACTION_SET_ORIENTATION_LOCK");
            i.setComponent(new ComponentName(GOVI_PKG, "com.phamlehoan.gnavipro.receivers.OrientationLockReceiver"));
            i.putExtra(restore ? "restore" : "on", true);
            i.addFlags(0x20);   // FLAG_INCLUDE_STOPPED_PACKAGES
            sendBroadcast(i);
        } catch (Throwable t) {
            AaLog.line(this, "xoay Govi: " + t.getMessage());
        }
    }

    /** Nhấn Mở Govi: hỏi có bật xoay ngang trong Govi không. */
    private void askGoviRotation() {
        if (DesktopPrefs.goviRotSet(this)) {
            launchGovi();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Bật xoay màn hình?")
                .setMessage("Govi sẽ chuyển sang chiều ngang cho vừa màn xe. Ngắt kết nối sẽ trả lại như cũ.")
                .setNegativeButton("Không", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { launchGovi(); }
                })
                .setPositiveButton("Có", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        DesktopPrefs.setGoviRotSet(AutoCarActivity.this, true);
                        sendGoviRotation(false);
                        launchGovi();
                    }
                }).show();
    }

    private void launchGovi() {
        Intent i = getPackageManager().getLaunchIntentForPackage("com.mnsoft.navi");
        if (i == null) {
            AaLog.line(this, "Chưa cài Govi (com.mnsoft.navi) trên điện thoại");
            return;
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
    }

    // ---------- KẾT NỐI ----------

    private static final class Issue {
        final String text;
        final Intent fix;
        final String fixLabel;
        /** true = đã có dòng riêng trong danh sách quyền (tick xanh), không lặp lại ở mục "Cần xử lý khác". */
        boolean perm;
        Issue(String text, Intent fix, String fixLabel) {
            this.text = text; this.fix = fix; this.fixLabel = fixLabel;
        }
        Issue(String text, Intent fix, String fixLabel, boolean perm) {
            this(text, fix, fixLabel);
            this.perm = perm;
        }
    }

    private boolean usbPlugged() {
        try {
            Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (b == null || b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != BatteryManager.BATTERY_PLUGGED_USB) return false;
            // Cắm vào máy tính (đang ở chế độ ADB/USB debugging) thì KHÔNG phải cáp xe.
            String st = sysProp("sys.usb.state") + "," + sysProp("sys.usb.config");
            if (st.contains("adb")) {
                AaLog.line(this, "USB đang nối máy tính (" + st + ") — dùng không dây");
                return false;
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Tắt Android Auto gốc: có cầu nối ADB thì buộc dừng luôn; không thì mở trang thông tin ứng dụng để người dùng tự buộc dừng / tắt. */
    private void stopGearheadOrOpen() {
        if (ShellBridge.isReady()) {
            new Thread(new Runnable() {
                public void run() {
                    try { ShellBridge.shell("am force-stop " + GEARHEAD + "; echo done", 6000); } catch (Exception ignored) {}
                    runOnUiThread(new Runnable() { public void run() { refreshAll(); } });
                }
            }, "stop-gearhead").start();
        } else {
            openSafely(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + GEARHEAD)));
        }
    }

    /** Android Auto gốc còn hoạt động? Đã bị buộc dừng (FLAG_STOPPED) hoặc đã vô hiệu hóa thì không. */
    private boolean gearheadActive() {
        try {
            android.content.pm.ApplicationInfo ai = getPackageManager().getApplicationInfo(GEARHEAD, 0);
            if (!ai.enabled) return false;
            return (ai.flags & (1 << 21)) == 0;   // ApplicationInfo.FLAG_STOPPED
        } catch (Throwable t) {
            return false;
        }
    }

    private static String sysProp(String key) {
        try {
            Class<?> c = Class.forName("android.os.SystemProperties");
            Object v = c.getMethod("get", String.class, String.class).invoke(null, key, "");
            return v == null ? "" : v.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    private boolean installed(String pkg) {
        try {
            getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Kết nối: nhận diện có dây / không dây (ưu tiên có dây), chẩn đoán và cấp những gì còn thiếu cho đúng
     * cách chiếu đã chọn, rồi mới bật chiếu.
     */
    /** Xin quyền đọc ảnh một lần để lấy hình nền điện thoại; bị từ chối thì thôi, không hỏi lại. */
    private void askWallpaperPermissionOnce() {
        try {
            if (Build.VERSION.SDK_INT < 23) return;
            if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) return;
            android.content.SharedPreferences sp = getSharedPreferences("jarvis_aa_desktop", MODE_PRIVATE);
            if (sp.getBoolean("wallpaper_perm_asked", false)) return;
            sp.edit().putBoolean("wallpaper_perm_asked", true).apply();
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, 43);
        } catch (Throwable ignored) {
        }
    }

    private void connect() {
        final boolean mirror = DesktopPrefs.mirrorMode(this);
        final boolean wired = usbPlugged();
        lastWired = wired;
        permOthers = new java.util.ArrayList<Issue>();
        // Mỗi lần bấm Kết nối đều kiểm tra LẠI từ đầu, không dùng trạng thái cũ: thăm dò cổng ADB mới rồi mới quyết định
        // (cổng ADB / quyền / Android Auto gốc có thể đã đổi từ lần trước). Việc thăm dò chạy ở luồng nền.
        setBusy(true);
        say("Đang kiểm tra…");
        new Thread(new Runnable() {
            public void run() {
                adbTcpOpen = probeAdbTcp();
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (isFinishing()) return;
                        busy = false;
                        connectAfterRecheck(mirror, wired);
                    }
                });
            }
        }, "aa-recheck").start();
    }

    /** Điều kiện bắt buộc còn thiếu (đọc lại trạng thái thật ngay lúc gọi). */
    private boolean requiredMissing(boolean mirror, boolean wired) {
        // Vị trí / Bluetooth luôn bắt buộc, kể cả khi đang cắm USB: cắm USB có thể chỉ là sạc hoặc nối máy tính, không
        // chắc là cáp tới xe, nên không được coi "có dây" là lý do bỏ qua quyền.
        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return true;
        if (Build.VERSION.SDK_INT >= 31
                && checkSelfPermission("android.permission.BLUETOOTH_CONNECT") != PackageManager.PERMISSION_GRANTED) return true;
        if (!mirror && !adbPrereqMet()) return true;
        // Android Auto gốc chưa tắt: hiện hộp thoại (thay vì lặng lẽ kết nối) để người dùng tắt trước
        if (installed(GEARHEAD) && gearheadActive()) return true;
        return false;
    }

    private void connectAfterRecheck(boolean mirror, boolean wired) {
        if (requiredMissing(mirror, wired)) {
            refreshAll();
            showPermDialog();   // liệt kê đủ quyền / điều kiện một lần; cấp xong bấm Xong để kết nối
            return;
        }
        connectChecked(mirror, wired);
    }

    private void connectChecked(final boolean mirror, final boolean wired) {
        askWallpaperPermissionOnce();
        setBusy(true);
        AaLog.line(this, "—— kết nối: " + (wired ? "có dây (USB)" : "không dây")
                + " · " + (mirror ? "phản chiếu" : "qua ADB") + " ——");
        say("Đang kiểm tra…");
        new Thread(new Runnable() {
            public void run() {
                final java.util.List<Issue> issues = diagnose(mirror, wired);
                AaLog.post(new Runnable() {
                    public void run() {
                        if (isFinishing()) return;
                        if (!issues.isEmpty()) {
                            busy = false;
                            refreshAll();
                            if (!silentAbort) showIssues(issues);
                            silentAbort = false;
                            return;
                        }
                        DesktopPrefs.setAaEnabled(AutoCarActivity.this, true);
                        if (wired) {
                            AaStatus.set(AaStatus.WAITING, "Đang chờ cáp USB");
                            AaProjectionService.start(AutoCarActivity.this, "usb");
                        } else {
                            AaStatus.set(AaStatus.WAITING, "Đang chờ xe (không dây)");
                            AaProjectionService.start(AutoCarActivity.this, "wireless");
                        }
                        AlertSources.refresh(AutoCarActivity.this);
                        busy = false;
                        refreshAll();
                    }
                });
            }
        }, "jarvis-aa-diagnose").start();
    }

    /** Chẩn đoán trên luồng nền. Danh sách rỗng = sẵn sàng chiếu. */
    private java.util.List<Issue> diagnose(boolean mirror, boolean wired) {
        java.util.List<Issue> out = new java.util.ArrayList<Issue>();

        // Samsung: Trình chặn tự động chặn lệnh USB/ADB.
        try {
            if (Settings.Secure.getInt(getContentResolver(), "auto_blocker_enabled", 0) == 1) {
                out.add(new Issue("Trình chặn tự động (Samsung) đang bật, sẽ chặn kết nối ADB/USB. "
                        + "Vào Cài đặt › Bảo mật và quyền riêng tư › Trình chặn tự động để tắt.",
                        new Intent(Settings.ACTION_SECURITY_SETTINGS), "Mở Cài đặt"));
            }
        } catch (Throwable ignored) {
        }

        // Android Auto gốc của máy chiếm cổng/kết nối với xe.
        if (installed(GEARHEAD) && gearheadActive()) {
            boolean stopped = false;
            if (ShellBridge.isReady() || (!mirror && ShellBridge.ensure(this))) {
                try {
                    ShellBridge.shell("am force-stop " + GEARHEAD + "; echo done", 6000);
                    stopped = true;
                    AaLog.line(this, "đã dừng Android Auto gốc để khỏi tranh cổng");
                } catch (Exception ignored) {
                }
            }
            if (!stopped && !wired) {
                out.add(new Issue("Android Auto gốc của máy có thể tranh kết nối không dây với xe. "
                        + "Hãy Buộc dừng Android Auto (hoặc tắt tự khởi động) rồi bấm Kết nối lại.",
                        new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + GEARHEAD)),
                        "Mở Android Auto"));
            }
        }

        // Không dây: cần Bluetooth đã ghép với màn hình xe thật.
        if (!wired) {
            BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
            if (bt == null || !bt.isEnabled()) {
                out.add(new Issue("Bluetooth đang tắt. Bật Bluetooth và ghép với màn hình xe.",
                        new Intent(Settings.ACTION_BLUETOOTH_SETTINGS), "Mở Bluetooth"));
            } else {
                int bonded = 0;
                try {
                    bonded = bt.getBondedDevices() == null ? 0 : bt.getBondedDevices().size();
                } catch (Throwable ignored) {
                }
                if (bonded == 0) {
                    // Govi (Pro) nối qua Wi-Fi nên không bắt buộc; chỉ Android Auto gốc của xe mới cần Bluetooth.
                    AaLog.line(this, "chưa ghép Bluetooth với màn hình xe (cần nếu dùng Android Auto gốc của xe)");
                }
            }
        }

        if (mirror) {
            if (!GoviAccessibilityService.isRunning() && !DevModeGuard.accessibilityBegin(this)) {
                out.add(new Issue("Cần bật Trợ năng “Govi Auto” để chạm vào màn hình điện thoại từ màn xe.",
                        new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), "Mở Trợ năng", true));
            }
            boolean freshShare = System.currentTimeMillis() - shareGrantedAt < 8000;
            if (!CarAudio.hasProjection() && !freshShare) {
                // Chưa chia sẻ: hỏi ngay, không hiện bảng lỗi; chia sẻ xong sẽ tự kết nối tiếp.
                out.clear();
                out.add(new Issue("", null, null));
                silentAbort = true;
                pendingConnect = true;
                runOnUiThread(new Runnable() {
                    public void run() { requestAudioCapture(); }
                });
            }
        } else {
            adbChecks(out);
        }
        if (!notifOk()) {
            out.add(new Issue("Cho phép Govi Auto đọc thông báo để hiện nhạc và chỉ đường trên xe.",
                    new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS), "Mở cài đặt", true));
        }
        if (!batteryOk()) {
            Intent bi;
            if (Build.VERSION.SDK_INT >= 23) {
                bi = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName()));
            } else {
                bi = new Intent(Settings.ACTION_SETTINGS);
            }
            out.add(new Issue("Cho phép chạy nền không bị hạn chế pin để chiếu ổn định khi khóa máy.", bi, "Cho phép", true));
        }
        return out;
    }

    /** Kiểm tra riêng cho chế độ Qua ADB: bật lại Developer mode nếu cần, nối cầu nối, cấp quyền. */
    private void adbChecks(java.util.List<Issue> out) {
            boolean up = ShellBridge.isReady();
            if (!up) {
                // Developer mode có thể đã bị tắt (do Ngắt kết nối): thử tự bật lại trước.
                if (DevModeGuard.canToggle(this) && !(DevModeGuard.devOptionsOn(this) && DevModeGuard.wirelessDebugOn(this))) {
                    DevModeGuard.enableForConnect(this);
                    try { Thread.sleep(2500); } catch (InterruptedException ignored) {}
                }
                up = ShellBridge.ensure(this);
            }
            if (!up) {
                boolean devOn = DevModeGuard.devOptionsOn(this);
                boolean wifiOn = DevModeGuard.wirelessDebugOn(this);
                boolean needPair = WirelessAdb.supported() && WirelessAdb.isPaired(this) == false;
                if (!devOn) {
                    out.add(new Issue("Cần bật Tùy chọn nhà phát triển:\n"
                            + "1. Cài đặt › Giới thiệu điện thoại › Thông tin phần mềm\n"
                            + "2. Chạm 7 lần vào “Số bản dựng”\n"
                            + "3. Quay lại bấm Kết nối",
                            new Intent(Settings.ACTION_DEVICE_INFO_SETTINGS), "Mở cài đặt"));
                } else if (Build.VERSION.SDK_INT < 30) {
                    // Android 10 trở xuống không có Gỡ lỗi không dây: chỉ còn cách bật ADB qua mạng bằng cáp một lần.
                    out.add(new Issue("Android " + Build.VERSION.RELEASE + " chưa có Gỡ lỗi không dây. Làm một lần:\n"
                            + "1. Bật Gỡ lỗi USB trong Tùy chọn nhà phát triển\n"
                            + "2. Cắm cáp USB vào máy tính\n"
                            + "3. Chạy lệnh: adb tcpip 5555\n"
                            + "4. Rút cáp rồi bấm Kết nối\n"
                            + "(Sau khi khởi động lại điện thoại cần chạy lại lệnh.)",
                            new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS), "Mở cài đặt"));
                } else if (!wifiOn) {
                    out.add(new Issue("Cần bật ADB, chọn 1 trong 2 cách:\n"
                            + "Cách 1 (không cần máy tính): Tùy chọn nhà phát triển › bật “Gỡ lỗi không dây” "
                            + "(cần đang nối Wi-Fi), rồi ghép nối mã 6 số ở mục “Ghép nối ADB”.\n"
                            + "Cách 2: cắm cáp USB vào máy tính, chạy lệnh adb tcpip 5555 rồi rút cáp.\n"
                            + "Xong quay lại bấm Kết nối.",
                            new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS), "Mở cài đặt"));
                } else if (needPair) {
                    out.add(new Issue("Chưa ghép nối ADB. Chọn 1 trong 2 cách:\n"
                            + "Cách 1: nhập mã ghép nối 6 số ở mục “Ghép nối ADB” rồi bấm Kết nối lại.\n"
                            + "Cách 2: cắm cáp USB vào máy tính, chạy lệnh adb tcpip 5555 rồi rút cáp.",
                            null, null));
                } else {
                    out.add(new Issue("Chưa nối được ADB. Kiểm tra Wi-Fi đang nối và Gỡ lỗi không dây đang bật, "
                            + "hoặc cắm cáp USB vào máy tính và chạy adb tcpip 5555 rồi rút cáp.",
                            new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS), "Mở cài đặt"));
                }
            } else {
                grantQuietly();
                if (Build.VERSION.SDK_INT < 31 && !CarAudio.hasProjection()) {
                    AaLog.line(this, "Android < 12: cần chia sẻ màn hình để lấy tiếng");
                }
            }
    }

    /** Đổi cách chiếu khi đang chiếu: chỉ làm phần khác biệt, không ngắt kết nối, không đụng Developer mode. */
    private void switchMode(final boolean mirror) {
        DesktopPrefs.setMirrorMode(this, mirror);
        setBusy(true);
        new Thread(new Runnable() {
            public void run() {
                final java.util.List<Issue> issues = new java.util.ArrayList<Issue>();
                boolean needShare = false;
                if (mirror) {
                    if (!GoviAccessibilityService.isRunning() && !DevModeGuard.accessibilityBegin(AutoCarActivity.this)) {
                        issues.add(new Issue("Cần bật Trợ năng “Govi Auto” để chạm vào màn hình điện thoại từ màn xe.",
                                new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), "Mở Trợ năng", true));
                    }
                    needShare = !CarAudio.hasProjection();
                } else {
                    adbChecks(issues);
                }
                final boolean share = needShare;
                AaLog.post(new Runnable() {
                    public void run() {
                        if (isFinishing()) return;
                        busy = false;
                        if (!issues.isEmpty()) {
                            DesktopPrefs.setMirrorMode(AutoCarActivity.this, !mirror);   // chưa chuyển được: giữ như cũ
                            refreshAll();
                            showIssues(issues);
                            return;
                        }
                        refreshAll();
                        if (share) requestAudioCapture();
                    }
                });
            }
        }, "jarvis-aa-switch").start();
    }

    private void showIssues(java.util.List<Issue> issues) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < issues.size(); i++) {
            if (i > 0) sb.append("\n\n");
            sb.append("• ").append(issues.get(i).text);
        }
        say(issues.get(0).text);
        AaLog.line(this, "chưa thể kết nối: " + sb.toString().replace('\n', ' '));
        permOthers = new java.util.ArrayList<Issue>();
        for (Issue is : issues) {
            if (!is.perm && is.text != null && is.text.length() > 0) permOthers.add(is);
        }
        showPermDialog();
    }

    // ---------- Hộp thoại quyền: MỘT danh sách, tick xanh khi đã cấp, tự cập nhật khi quay lại ----------

    private boolean lastWired;
    private java.util.List<Issue> permOthers = new java.util.ArrayList<Issue>();
    private AlertDialog permDialog;
    private LinearLayout permList;

    private static final class PermItem {
        final String name, desc;
        final boolean ok;
        final Runnable setup;
        PermItem(String name, String desc, boolean ok, Runnable setup) {
            this.name = name; this.desc = desc; this.ok = ok; this.setup = setup;
        }
    }

    private void openSafely(Intent i) {
        try { startActivity(i); } catch (Exception e) {
            try { startActivity(new Intent(Settings.ACTION_SETTINGS)); } catch (Exception ignored) {}
        }
    }

    private void openAppDetails() {
        openSafely(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
    }

    /** Toàn bộ quyền app đang kiểm; trạng thái đọc lại mỗi lần gọi. */
    private java.util.List<PermItem> buildPermItems() {
        final boolean mirror = DesktopPrefs.mirrorMode(this);
        java.util.List<PermItem> l = new java.util.ArrayList<PermItem>();
        {
            boolean loc = Build.VERSION.SDK_INT < 23
                    || checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
            l.add(new PermItem("Vị trí", "Tìm và nối không dây với màn hình xe", loc, new Runnable() {
                public void run() { requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, 41); }
            }));
            if (Build.VERSION.SDK_INT >= 31) {
                boolean bt = checkSelfPermission("android.permission.BLUETOOTH_CONNECT") == PackageManager.PERMISSION_GRANTED;
                l.add(new PermItem("Bluetooth", "Bắt tay với xe qua Bluetooth", bt, new Runnable() {
                    public void run() { requestPermissions(new String[]{"android.permission.BLUETOOTH_CONNECT"}, 41); }
                }));
            }
        }
        if (!mirror) {
            // Điều kiện kết nối của chế độ Qua ADB — chỉ hiện trong hộp thoại này, tick xanh khi đạt
            final boolean can = DevModeGuard.canToggle(this);
            final String auto = can ? " (tự bật khi bấm Kết nối)" : "";
            final Runnable devSettings = new Runnable() {
                public void run() {
                    openSafely(new Intent(DevModeGuard.devOptionsOn(AutoCarActivity.this)
                            ? Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS : Settings.ACTION_DEVICE_INFO_SETTINGS));
                }
            };
            l.add(new PermItem("Tùy chọn nhà phát triển",
                    "Cài đặt → Thông tin điện thoại → chạm 7 lần vào Số hiệu bản dựng" + auto, devOk(), devSettings));
            if (WirelessAdb.supported()) {
                l.add(new PermItem("Gỡ lỗi không dây", "Bật trong Tùy chọn nhà phát triển" + auto,
                        DevModeGuard.wirelessDebugOn(this) || can, devSettings));
                l.add(new PermItem("Ghép nối ADB", "Nhập mã 6 số ở mục Ghép nối ADB (hoặc mở ADB qua mạng bằng adb tcpip 5555)",
                        WirelessAdb.isPaired(this) || adbTcpOpen, new Runnable() {
                    public void run() {
                        if (permDialog != null) permDialog.dismiss();
                        scrollToPair();
                    }
                }));
            } else {
                l.add(new PermItem("ADB qua mạng (cổng 5555)",
                        "Android " + Build.VERSION.RELEASE + " chưa có Gỡ lỗi không dây: chạy adb tcpip 5555 từ máy tính",
                        adbTcpOpen, null));
            }
        }
        if (Build.VERSION.SDK_INT >= 23 && Build.VERSION.SDK_INT < 33) {
            boolean img = checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
            l.add(new PermItem("Đọc ảnh (tuỳ chọn)", "Dùng hình nền điện thoại làm nền màn xe", img, new Runnable() {
                public void run() { requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, 43); }
            }));
        }
        if (installed(GEARHEAD)) {
            // Android Auto gốc của máy chiếm kết nối với xe: phải tắt (buộc dừng) trước khi Govi Auto kết nối
            l.add(new PermItem("Tắt Android Auto gốc", "Buộc dừng hoặc tắt Android Auto của máy để khỏi tranh kết nối với xe",
                    !gearheadActive(), new Runnable() {
                public void run() { stopGearheadOrOpen(); }
            }));
        }
        l.add(new PermItem("Đọc thông báo", "Hiện nhạc và chỉ đường trên xe", notifOk(), new Runnable() {
            public void run() { openSafely(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)); }
        }));
        l.add(new PermItem("Chạy nền không hạn chế pin", "Chiếu ổn định khi khoá máy", batteryOk(), new Runnable() {
            public void run() { openBatterySettings(); }
        }));
        if (mirror) {
            l.add(new PermItem("Trợ năng “Govi Auto”", "Chạm vào màn hình điện thoại từ màn xe",
                    GoviAccessibilityService.isRunning(), new Runnable() {
                public void run() { openSafely(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); }
            }));
            l.add(new PermItem("Chia sẻ toàn bộ màn hình", "Chiếu màn hình và lấy tiếng ứng dụng",
                    CarAudio.hasProjection(), new Runnable() {
                public void run() { requestAudioCapture(); }
            }));
        }
        return l;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void showPermDialog() {
        if (permDialog != null && permDialog.isShowing()) {
            refreshPermDialog();
            return;
        }
        ScrollView sv = new ScrollView(this);
        permList = new LinearLayout(this);
        permList.setOrientation(LinearLayout.VERTICAL);
        permList.setPadding(dp(20), dp(8), dp(20), dp(8));
        sv.addView(permList);
        permDialog = new AlertDialog.Builder(this)
                .setTitle("Cần thiết lập trước khi kết nối")
                .setView(sv)
                .setNegativeButton("Đóng", null)
                .setPositiveButton("Xong", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        if (!isConnected() && !busy) connect();
                    }
                }).create();
        permDialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            public void onDismiss(DialogInterface d) { permDialog = null; permList = null; }
        });
        permDialog.show();
        refreshPermDialog();
    }

    /** Vẽ lại các dòng tại chỗ (không đóng/mở lại hộp thoại) để tick xanh theo trạng thái thật. */
    private void refreshPermDialog() {
        if (permDialog == null || !permDialog.isShowing() || permList == null) return;
        permList.removeAllViews();
        for (final PermItem p : buildPermItems()) addPermRow(p.name, p.desc, p.ok, p.ok ? null : p.setup);
        if (!permOthers.isEmpty()) {
            TextView h = new TextView(this);
            h.setText("Cần xử lý khác");
            h.setTextSize(14);
            h.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            h.setPadding(0, dp(14), 0, dp(4));
            permList.addView(h);
            for (final Issue is : permOthers) {
                final Intent fix = is.fix;
                addPermRow(null, is.text, false, fix == null ? null : new Runnable() {
                    public void run() { openSafely(fix); }
                }, is.fixLabel);
            }
        }
    }

    private void addPermRow(String name, String desc, boolean ok, Runnable setup) {
        addPermRow(name, desc, ok, setup, "Thiết lập");
    }

    private void addPermRow(String name, String desc, boolean ok, final Runnable setup, String btnLabel) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(6), 0, dp(6));

        TextView mark = new TextView(this);
        if (name != null) {
            mark.setText(ok ? "✓" : "○");
            mark.setTextColor(ok ? 0xFF2E9E5B : 0xFF9AA0A6);
        } else {
            mark.setText("!");
            mark.setTextColor(0xFFE6A100);
        }
        mark.setTextSize(20);
        mark.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        mark.setGravity(android.view.Gravity.CENTER);
        row.addView(mark, new LinearLayout.LayoutParams(dp(28), LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        if (name != null) {
            TextView n = new TextView(this);
            n.setText(name);
            n.setTextSize(15);
            n.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            col.addView(n);
        }
        TextView d = new TextView(this);
        d.setText(desc);
        d.setTextSize(name != null ? 12 : 13);
        d.setAlpha(0.75f);
        col.addView(d);
        row.addView(col, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        if (setup != null) {
            TextView b = new TextView(this);
            b.setText(btnLabel == null ? "Thiết lập" : btnLabel);
            b.setTextColor(0xFFFFFFFF);
            b.setTextSize(13);
            b.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            b.setGravity(android.view.Gravity.CENTER);
            b.setPadding(dp(14), dp(8), dp(14), dp(8));
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setColor(0xFF1E88E5);
            bg.setCornerRadius(dp(18));
            b.setBackground(bg);
            b.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    try { setup.run(); } catch (Exception ignored) {}
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = dp(8);
            row.addView(b, lp);
        }
        permList.addView(row);
    }

    // ---------- NGẮT KẾT NỐI ----------

    /** Tắt hoàn toàn: chiếu, cổng 5277, chia sẻ màn hình, cầu nối ADB, Developer mode. */
    private void disconnect() {
        disconnect(null);
    }

    private void disconnect(final Runnable then) {
        setBusy(true);
        if (DesktopPrefs.goviRotSet(this)) {
            sendGoviRotation(true);
            DesktopPrefs.setGoviRotSet(this, false);
        }
        say("Đang ngắt kết nối…");
        DesktopPrefs.setAaEnabled(this, false);
        AlertSources.refresh(this);
        AaStatus.set(AaStatus.IDLE, "");
        new Thread(new Runnable() {
            public void run() {
                // Việc nặng (đóng phiên chiếu, bộ mã hóa, giải phóng màn hình) chạy ở luồng nền, không làm khựng giao diện.
                try { GoviListen.stop(); } catch (Throwable t) { AaLog.line(AutoCarActivity.this, "dừng nghe: " + t); }
                try { stopService(new Intent(AutoCarActivity.this, AaProjectionService.class)); } catch (Throwable ignored) {}
                try { AudioProjectionService.stop(AutoCarActivity.this); } catch (Throwable ignored) {}
                try { WirelessPairing.stop(); } catch (Throwable ignored) {}
                try { Thread.sleep(500); } catch (InterruptedException ignored) {}
                ShellBridge.disconnect();
                final boolean clean = DevModeGuard.forceOff(AutoCarActivity.this);
                final boolean a11yOn = DevModeGuard.a11yStillOn(AutoCarActivity.this);
                AaLog.line(AutoCarActivity.this, "ngắt kết nối: Developer mode " + (clean ? "đã tắt" : "còn bật"));
                AaLog.post(new Runnable() {
                    public void run() {
                        if (isFinishing()) return;
                        busy = false;
                        refreshAll();
                        onStatus(AaStatus.IDLE, "Đã ngắt kết nối");
                        if (a11yOn) askTurnOffAccessibility();
                        if (!clean && then == null) askTurnOffDeveloper();
                        if (then != null) then.run();
                    }
                });
            }
        }, "jarvis-aa-disconnect").start();
    }

    /** Không tự gỡ được Trợ năng (thiếu quyền hệ thống): mở Cài đặt cho người dùng tắt (app ngân hàng yêu cầu). */
    private void askTurnOffAccessibility() {
        new AlertDialog.Builder(this)
                .setTitle("Tắt Trợ năng")
                .setMessage("Cài đặt › Trợ năng › Ứng dụng đã cài đặt › Govi Auto › Tắt. Một số app ngân hàng không cho giao dịch khi còn bật.")
                .setNegativeButton("Để sau", null)
                .setPositiveButton("Mở Cài đặt", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); } catch (Exception ignored) {}
                    }
                }).show();
    }

    private void askTurnOffDeveloper() {
        new AlertDialog.Builder(this)
                .setTitle("Tắt Tùy chọn nhà phát triển")
                .setMessage("Chưa tắt tự động được Developer mode (thiếu quyền hệ thống). "
                        + "Mở Cài đặt để tự tắt Tùy chọn nhà phát triển, Gỡ lỗi USB và Gỡ lỗi không dây.")
                .setNegativeButton("Để sau", null)
                .setPositiveButton("Mở Cài đặt", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        try {
                            startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
                        } catch (Exception e) {
                            startActivity(new Intent(Settings.ACTION_SETTINGS));
                        }
                    }
                }).show();
    }

    private void toggleLog() {
        logShown = !logShown;
        tvLog.setVisibility(logShown ? View.VISIBLE : View.GONE);
        if (logShown && scroll != null) scroll.post(new Runnable() {
            public void run() { scroll.fullScroll(View.FOCUS_DOWN); }
        });
    }

    // ---------- kiểm tra quyền ----------

    private boolean notifOk() {
        String flat = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        if (flat == null) return false;
        ComponentName cn = new ComponentName(this, com.phamlehoan.goviauto.service.AutoNotificationListener.class);
        return flat.contains(cn.flattenToString()) || flat.contains(getPackageName());
    }

    private boolean batteryOk() {
        if (Build.VERSION.SDK_INT < 23) return true;
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    private void openBatterySettings() {
        if (Build.VERSION.SDK_INT < 23) return;
        try {
            Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            i.setData(Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        }
    }

    // ---------- log ----------

    @Override
    public void onLine(String line) {
        if (tvLog == null) return;
        tvLog.append(line + "\n");
        if (logShown && scroll != null) scroll.post(new Runnable() {
            public void run() { scroll.fullScroll(View.FOCUS_DOWN); }
        });
    }

    // ---------- chia sẻ toàn bộ màn hình (MediaProjection) ----------

    private void requestAudioCapture() {
        if (Build.VERSION.SDK_INT < 29) {
            say("Máy quá cũ, chưa thu tiếng app");
            return;
        }
        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 42);
            return;
        }
        MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        Intent intent;
        if (Build.VERSION.SDK_INT >= 34) {
            // Chỉ cho chia sẻ toàn bộ màn hình, không chọn theo app.
            intent = mpm.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay());
        } else {
            intent = mpm.createScreenCaptureIntent();
        }
        startActivityForResult(intent, REQ_AUDIO_CAPTURE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_ALERT_WAZE) {
            alertToggleLater = true;
            AlertConsent.handleResult(this, AaAlerts.WAZE,
                    requestCode, resultCode, new AlertConsent.Done() {
                        public void done(String source, boolean granted) { alertConsentResult(source, granted); }
                    });
            return;
        }
        if (requestCode != REQ_AUDIO_CAPTURE) return;
        if (resultCode != RESULT_OK || data == null) {
            AaLog.line(this, "user từ chối MediaProjection");
            refreshAll();
            if (pendingConnect) {
                pendingConnect = false;
                showShareDenied();
            }
            return;
        }
        AudioGrantActivity.markWanted(this, true);
        AudioProjectionService.start(this, resultCode, data);
        tvState.postDelayed(new Runnable() {
            public void run() { if (!isFinishing()) refreshAll(); }
        }, 800);
        shareGrantedAt = System.currentTimeMillis();
        if (pendingConnect) {
            pendingConnect = false;
            tvState.postDelayed(new Runnable() {
                public void run() { if (!isFinishing() && !DesktopPrefs.aaEnabled(AutoCarActivity.this)) connect(); }
            }, 1200);
        }
    }

    /** Người dùng từ chối chia sẻ màn hình: báo ngắn gọn và cho thử lại. */
    private void showShareDenied() {
        new AlertDialog.Builder(this)
                .setTitle("Chưa chia sẻ màn hình")
                .setMessage("Cần chọn “Toàn bộ màn hình” để chiếu lên xe.")
                .setNegativeButton("Đóng", null)
                .setPositiveButton("Thử lại", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        pendingConnect = true;
                        requestAudioCapture();
                    }
                }).show();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if ((requestCode == 41 || requestCode == 43) && permDialog != null && results.length > 0
                && results[0] != PackageManager.PERMISSION_GRANTED && Build.VERSION.SDK_INT >= 23
                && !shouldShowRequestPermissionRationale(permissions[0])) {
            openAppDetails();   // đã bị chặn hỏi lại: đưa người dùng tới Cài đặt ứng dụng để tự bật
        }
        refreshPermDialog();
        if (requestCode == 42 && results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            requestAudioCapture();
        } else if (requestCode == 42 && pendingConnect) {
            pendingConnect = false;
            showShareDenied();
        }
    }

    // ---------- tự kiểm ----------

    private void runSelfTest() {
        if (selfTestRunning) return;
        selfTestRunning = true;
        AaStatus.set(AaStatus.CONNECTING, "Đang tự kiểm tra…");
        AaLog.line(this, "—— tự kiểm ——");
        new Thread(new Runnable() {
            public void run() {
                final String result = SimHeadUnit.run(AutoCarActivity.this, new SimHeadUnit.Log() {
                    public void line(String text) { AaLog.line(AutoCarActivity.this, text); }
                });
                AaLog.post(new Runnable() {
                    public void run() {
                        selfTestRunning = false;
                        AaStatus.set(AaStatus.IDLE, "Tự kiểm: " + result);
                    }
                });
            }
        }, "jarvis-aa-selftest").start();
    }
}
