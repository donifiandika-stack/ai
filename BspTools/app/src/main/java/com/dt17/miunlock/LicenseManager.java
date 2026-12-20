package com.dt17.miunlock;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;

public class LicenseManager {

    private static final String FIREBASE_DB_URL = "https://toolsandroid-d2089-default-rtdb.asia-southeast1.firebasedatabase.app";
    private static final String ADMIN_WA_NUMBER = "6285156776974";

    private final Activity activity;
    private final String deviceId;
    private AlertDialog lockDialog;
    private TextView tvStatusMsg;
    private volatile boolean running = false;
    private volatile boolean isAllowed = false;
    private HttpURLConnection activeConn;

    public LicenseManager(Activity activity) {
        this.activity = activity;
        this.deviceId = resolveDeviceId(activity);
    }

    private String resolveDeviceId(Context ctx) {
        String id = Settings.Secure.getString(ctx.getContentResolver(), Settings.Secure.ANDROID_ID);
        if (id == null || id.trim().isEmpty()) {
            id = "UNKNOWN_DEVICE";
        }
        return id.trim().toUpperCase();
    }

    public String getDeviceId() {
        return deviceId;
    }

    public boolean isAllowed() {
        return isAllowed;
    }

    public void start() {
        if (running) return;
        running = true;

        showLockDialog("Memverifikasi lisensi perangkat ke server...");

        new Thread(new Runnable() {
				@Override
				public void run() {
					while (running) {
						HttpURLConnection conn = null;
						BufferedReader reader = null;
						try {
							String endpoint = FIREBASE_DB_URL + "/devices/" + deviceId + "/status.json";
							URL url = new URL(endpoint);
							conn = (HttpURLConnection) url.openConnection();
							activeConn = conn;
							conn.setRequestMethod("GET");
							conn.setRequestProperty("Accept", "text/event-stream");
							conn.setConnectTimeout(15000);
							conn.setReadTimeout(0);

							int code = conn.getResponseCode();
							if (code != 200) {
								updateLockState(false, "Gagal terhubung ke server lisensi (HTTP " + code + ").");
								sleepQuietly(5000);
								continue;
							}

							reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"));
							String line;
							while (running && (line = reader.readLine()) != null) {
								if (line.startsWith("data:")) {
									String jsonStr = line.substring(5).trim();
									if (jsonStr.isEmpty() || "null".equals(jsonStr)) continue;
									handleSseData(jsonStr);
								}
							}
						} catch (Exception e) {
							if (running) {
								updateLockState(false, "Koneksi internet terputus. Menghubungkan ulang...");
							}
						} finally {
							try { if (reader != null) reader.close(); } catch (Exception ignored) {}
							try { if (conn != null) conn.disconnect(); } catch (Exception ignored) {}
							activeConn = null;
						}

						if (running) {
							sleepQuietly(4000);
						}
					}
				}
			}).start();
    }

    private void handleSseData(String jsonStr) {
        try {
            JSONObject obj = new JSONObject(jsonStr);
            if (!obj.has("data")) return;

            if (obj.isNull("data")) {
                updateLockState(false, "Perangkat ini belum terdaftar.\nSalin Device ID di atas lalu hubungi Admin untuk aktivasi.");
                return;
            }

            String statusVal = obj.optString("data", "").trim().toLowerCase();
            if ("aktif".equals(statusVal)) {
                updateLockState(true, "Lisensi Aktif");
            } else {
                updateLockState(false, "Status perangkat: NONAKTIF.\nHubungi Admin untuk mengaktifkan kembali.");
            }
        } catch (Exception ignored) {}
    }

    private void updateLockState(final boolean allowed, final String message) {
        isAllowed = allowed;
        activity.runOnUiThread(new Runnable() {
				@Override
				public void run() {
					if (activity.isFinishing()) return;
					if (allowed) {
						dismissLockDialog();
					} else {
						showLockDialog(message);
					}
				}
			});
    }

    private void showLockDialog(final String statusMessage) {
        activity.runOnUiThread(new Runnable() {
				@Override
				public void run() {
					if (activity.isFinishing()) return;

					if (lockDialog != null && lockDialog.isShowing()) {
						if (tvStatusMsg != null) {
							tvStatusMsg.setText(statusMessage);
						}
						return;
					}

					LinearLayout root = new LinearLayout(activity);
					root.setOrientation(LinearLayout.VERTICAL);
					root.setBackgroundColor(Color.parseColor("#0F172A"));
					root.setPadding(40, 36, 40, 36);

					TextView tvHeader = new TextView(activity);
					tvHeader.setText("AKSES PERANGKAT TERKUNCI");
					tvHeader.setTextColor(Color.parseColor("#F87171"));
					tvHeader.setTextSize(15);
					tvHeader.setTypeface(null, Typeface.BOLD);
					tvHeader.setGravity(Gravity.CENTER);
					root.addView(tvHeader);

					TextView tvLabelId = new TextView(activity);
					tvLabelId.setText("Device ID Anda:");
					tvLabelId.setTextColor(Color.parseColor("#94A3B8"));
					tvLabelId.setTextSize(11);
					tvLabelId.setPadding(0, 24, 0, 6);
					root.addView(tvLabelId);

					TextView tvDeviceId = new TextView(activity);
					tvDeviceId.setText(deviceId);
					tvDeviceId.setTextColor(Color.parseColor("#38BDF8"));
					tvDeviceId.setTextSize(14);
					tvDeviceId.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
					tvDeviceId.setBackgroundColor(Color.parseColor("#1E293B"));
					tvDeviceId.setPadding(20, 18, 20, 18);
					tvDeviceId.setGravity(Gravity.CENTER);
					root.addView(tvDeviceId);

					Button btnCopy = new Button(activity);
					btnCopy.setText("SALIN DEVICE ID");
					btnCopy.setTextColor(Color.WHITE);
					btnCopy.setBackgroundColor(Color.parseColor("#2563EB"));
					btnCopy.setTextSize(12);
					LinearLayout.LayoutParams lpCopy = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
					);
					lpCopy.topMargin = 16;
					btnCopy.setLayoutParams(lpCopy);
					btnCopy.setOnClickListener(new View.OnClickListener() {
							@Override
							public void onClick(View v) {
								ClipboardManager cm = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
								if (cm != null) {
									cm.setPrimaryClip(ClipData.newPlainText("Device ID", deviceId));
									Toast.makeText(activity, "Device ID disalin: " + deviceId, Toast.LENGTH_SHORT).show();
								}
							}
						});
					root.addView(btnCopy);

					tvStatusMsg = new TextView(activity);
					tvStatusMsg.setText(statusMessage);
					tvStatusMsg.setTextColor(Color.parseColor("#E2E8F0"));
					tvStatusMsg.setTextSize(12);
					tvStatusMsg.setGravity(Gravity.CENTER);
					tvStatusMsg.setPadding(0, 24, 0, 20);
					root.addView(tvStatusMsg);

					Button btnWa = new Button(activity);
					btnWa.setText("HUBUNGI ADMIN UNTUK AKTIVASI (WA)");
					btnWa.setTextColor(Color.WHITE);
					btnWa.setBackgroundColor(Color.parseColor("#059669"));
					btnWa.setTextSize(12);

					final Handler holdHandler = new Handler(Looper.getMainLooper());
					final boolean[] triggeredAdmin = {false};
					final Runnable openAdminRunnable = new Runnable() {
						@Override
						public void run() {
							triggeredAdmin[0] = true;
							Intent intent = new Intent(activity, AdminActivity.class);
							intent.putExtra("current_device_id", deviceId);
							activity.startActivity(intent);
						}
					};

					btnWa.setOnTouchListener(new View.OnTouchListener() {
							@Override
							public boolean onTouch(View v, MotionEvent event) {
								int action = event.getAction();
								if (action == MotionEvent.ACTION_DOWN) {
									triggeredAdmin[0] = false;
									holdHandler.postDelayed(openAdminRunnable, 10000);
									return true;
								} else if (action == MotionEvent.ACTION_UP) {
									holdHandler.removeCallbacks(openAdminRunnable);
									if (!triggeredAdmin[0]) {
										openWhatsAppAdmin();
									}
									return true;
								} else if (action == MotionEvent.ACTION_CANCEL) {
									holdHandler.removeCallbacks(openAdminRunnable);
									return true;
								}
								return false;
							}
						});
					root.addView(btnWa);

					TextView tvWatermark = new TextView(activity);
					tvWatermark.setText("TOOLS BY Doni Fiandi Kurniawan");
					tvWatermark.setTextColor(Color.parseColor("#64748B"));
					tvWatermark.setTextSize(10);
					tvWatermark.setGravity(Gravity.CENTER);
					tvWatermark.setPadding(0, 24, 0, 0);
					root.addView(tvWatermark);

					AlertDialog.Builder builder = new AlertDialog.Builder(activity);
					builder.setView(root);
					builder.setCancelable(false);
					lockDialog = builder.create();
					lockDialog.setCanceledOnTouchOutside(false);
					lockDialog.show();
				}
			});
    }

    private void openWhatsAppAdmin() {
        try {
            String msg = "Halo Admin, saya ingin aktivasi aplikasi Mi Unlock & Flash OTG.\nDevice ID: " + deviceId;
            String url = "https://wa.me/" + ADMIN_WA_NUMBER + "?text=" + URLEncoder.encode(msg, "UTF-8");
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            activity.startActivity(i);
        } catch (Exception e) {
            Toast.makeText(activity, "Gagal membuka WhatsApp.", Toast.LENGTH_SHORT).show();
        }
    }

    private void dismissLockDialog() {
        if (lockDialog != null && lockDialog.isShowing()) {
            lockDialog.dismiss();
        }
    }

    private void sleepQuietly(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }

    public void stop() {
        running = false;
        if (activeConn != null) {
            try { activeConn.disconnect(); } catch (Exception ignored) {}
        }
        dismissLockDialog();
    }
}
