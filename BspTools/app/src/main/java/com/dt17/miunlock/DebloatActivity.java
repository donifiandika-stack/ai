package com.dt17.miunlock;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class DebloatActivity extends Activity {

    private static final String ACTION_ADB_PERMISSION = "com.dt17.miunlock.ADB_DEBLOAT_PERMISSION";
    private static final int FILTER_ALL = 0;
    private static final int FILTER_SYSTEM = 1;
    private static final int FILTER_USER = 2;
    private static final int FILTER_DISABLED = 3;

    private UsbManager usbManager;
    private AdbUsb adbUsb;

    private Button btnScanApps, btnFilterAll, btnFilterSystem, btnFilterUser, btnFilterDisabled;
    private EditText etSearchApp;
    private TextView tvDebloatStatus;
    private ListView lvApps;

    private int currentFilter = FILTER_ALL;
    private final List<AppItem> allApps = new ArrayList<AppItem>();
    private final List<AppItem> filteredApps = new ArrayList<AppItem>();
    private AppListAdapter listAdapter;

    private static final Map<String, String> KNOWN_APPS = new HashMap<String, String>();
    static {
        KNOWN_APPS.put("com.google.android.gms", "Google Play Services");
        KNOWN_APPS.put("com.android.vending", "Google Play Store");
        KNOWN_APPS.put("com.google.android.gsf", "Google Services Framework");
        KNOWN_APPS.put("com.google.android.youtube", "YouTube");
        KNOWN_APPS.put("com.android.chrome", "Google Chrome");
        KNOWN_APPS.put("com.google.android.gm", "Gmail");
        KNOWN_APPS.put("com.google.android.apps.maps", "Google Maps");
        KNOWN_APPS.put("com.google.android.apps.photos", "Google Photos");
        KNOWN_APPS.put("com.android.browser", "Mi Browser");
        KNOWN_APPS.put("com.mi.globalbrowser", "Mi Browser Global");
        KNOWN_APPS.put("com.miui.msa.global", "MIUI System Ads (MSA)");
        KNOWN_APPS.put("com.miui.analytics", "MIUI Analytics");
        KNOWN_APPS.put("com.miui.daemon", "MIUI Daemon");
        KNOWN_APPS.put("com.miui.securitycenter", "Keamanan (Security Center)");
        KNOWN_APPS.put("com.miui.gallery", "Galeri MIUI");
        KNOWN_APPS.put("com.miui.calculator", "Kalkulator");
        KNOWN_APPS.put("com.miui.weather2", "Cuaca");
        KNOWN_APPS.put("com.miui.notes", "Catatan (Notes)");
        KNOWN_APPS.put("com.miui.compass", "Kompas");
        KNOWN_APPS.put("com.miui.player", "Musik (Mi Music)");
        KNOWN_APPS.put("com.miui.videoplayer", "Mi Video");
        KNOWN_APPS.put("com.miui.cleaner", "Pembersih (Cleaner)");
        KNOWN_APPS.put("com.miui.cloudservice", "Xiaomi Cloud");
        KNOWN_APPS.put("com.xiaomi.mipicks", "GetApps (Mi Store)");
        KNOWN_APPS.put("com.xiaomi.glgm", "Game Center");
        KNOWN_APPS.put("com.xiaomi.joyose", "Joyose (Game Service)");
        KNOWN_APPS.put("com.facebook.katana", "Facebook");
        KNOWN_APPS.put("com.facebook.services", "Facebook Services");
        KNOWN_APPS.put("com.facebook.system", "Facebook App Installer");
        KNOWN_APPS.put("com.facebook.appmanager", "Facebook App Manager");
        KNOWN_APPS.put("com.whatsapp", "WhatsApp");
        KNOWN_APPS.put("com.android.systemui", "System UI (JANGAN HAPUS)");
        KNOWN_APPS.put("com.android.settings", "Setelan (Settings)");
    }

    private static class AppItem {
        String appName;
        String packageName;
        boolean enabled;
        boolean systemApp;

        AppItem(String appName, String packageName, boolean enabled, boolean systemApp) {
            this.appName = appName;
            this.packageName = packageName;
            this.enabled = enabled;
            this.systemApp = systemApp;
        }
    }

    private final BroadcastReceiver usbReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (ACTION_ADB_PERMISSION.equals(intent.getAction())) {
                UsbDevice device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) && device != null) {
                    scanPackagesThread(device);
                } else {
                    setStatus("Izin USB ditolak.");
                }
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_debloat);

        usbManager = (UsbManager) getSystemService(Context.USB_SERVICE);
        adbUsb = new AdbUsb(this, usbManager);

        btnScanApps = findViewById(R.id.btnScanApps);
        btnFilterAll = findViewById(R.id.btnFilterAll);
        btnFilterSystem = findViewById(R.id.btnFilterSystem);
        btnFilterUser = findViewById(R.id.btnFilterUser);
        btnFilterDisabled = findViewById(R.id.btnFilterDisabled);
        etSearchApp = findViewById(R.id.etSearchApp);
        tvDebloatStatus = findViewById(R.id.tvDebloatStatus);
        lvApps = findViewById(R.id.lvApps);

        listAdapter = new AppListAdapter();
        lvApps.setAdapter(listAdapter);

        UsbReceiverCompat.register(this, usbReceiver, new IntentFilter(ACTION_ADB_PERMISSION));

        updateFilterButtons();

        btnScanApps.setOnClickListener(new View.OnClickListener() {
				@Override
				public void onClick(View v) {
					triggerScan();
				}
			});

        btnFilterAll.setOnClickListener(new View.OnClickListener() {
				@Override public void onClick(View v) { setFilter(FILTER_ALL); }
			});
        btnFilterSystem.setOnClickListener(new View.OnClickListener() {
				@Override public void onClick(View v) { setFilter(FILTER_SYSTEM); }
			});
        btnFilterUser.setOnClickListener(new View.OnClickListener() {
				@Override public void onClick(View v) { setFilter(FILTER_USER); }
			});
        btnFilterDisabled.setOnClickListener(new View.OnClickListener() {
				@Override public void onClick(View v) { setFilter(FILTER_DISABLED); }
			});

        etSearchApp.addTextChangedListener(new TextWatcher() {
				@Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
				@Override public void afterTextChanged(Editable s) {}
				@Override
				public void onTextChanged(CharSequence s, int start, int before, int count) {
					applyFilter(s.toString());
				}
			});

        lvApps.setOnItemClickListener(new AdapterView.OnItemClickListener() {
				@Override
				public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
					if (position >= 0 && position < filteredApps.size()) {
						showAppActionDialog(filteredApps.get(position));
					}
				}
			});
    }

    private void setFilter(int filter) {
        currentFilter = filter;
        updateFilterButtons();
        applyFilter(etSearchApp.getText().toString());
    }

    private void updateFilterButtons() {
        int activeColor = Color.parseColor("#2563EB");
        int idleColor = Color.parseColor("#334155");
        btnFilterAll.setBackgroundColor(currentFilter == FILTER_ALL ? activeColor : idleColor);
        btnFilterSystem.setBackgroundColor(currentFilter == FILTER_SYSTEM ? activeColor : idleColor);
        btnFilterUser.setBackgroundColor(currentFilter == FILTER_USER ? activeColor : idleColor);
        btnFilterDisabled.setBackgroundColor(currentFilter == FILTER_DISABLED ? activeColor : idleColor);
    }

    private void triggerScan() {
        UsbDevice device = adbUsb.findAdbDevice();
        if (device == null) {
            setStatus("HP target tidak terdeteksi. Pastikan Debugging USB aktif & OTG terpasang.");
            return;
        }
        if (!usbManager.hasPermission(device)) {
            int flags = Build.VERSION.SDK_INT >= 31 ? 33554432 : 0;
            Intent permissionIntent = new Intent(ACTION_ADB_PERMISSION).setPackage(getPackageName());
            PendingIntent pi = PendingIntent.getBroadcast(this, 0, permissionIntent, flags);
            usbManager.requestPermission(device, pi);
        } else {
            scanPackagesThread(device);
        }
    }

    private void scanPackagesThread(final UsbDevice device) {
        btnScanApps.setEnabled(false);
        setStatus("Memindai semua aplikasi (System, Terinstal, Disabled)...");

        new Thread(new Runnable() {
				@Override
				public void run() {
					try {
						if (!adbUsb.open(device)) {
							throw new Exception("Gagal membuka koneksi USB ADB.");
						}

						AdbUsb.LogCallback cb = new AdbUsb.LogCallback() {
							@Override
							public void onLog(String msg) {
								setStatus(msg);
							}
						};

						String enabledOut = adbUsb.runShell("pm list packages -e", cb);
						String disabledOut = adbUsb.runShell("pm list packages -d", cb);
						String systemOut = adbUsb.runShell("pm list packages -s", cb);
						adbUsb.close();

						Set<String> enabledSet = parsePackageSet(enabledOut);
						Set<String> disabledSet = parsePackageSet(disabledOut);
						Set<String> systemSet = parsePackageSet(systemOut);

						Set<String> allSet = new HashSet<String>();
						allSet.addAll(enabledSet);
						allSet.addAll(disabledSet);

						final List<AppItem> scanned = new ArrayList<AppItem>();
						for (String pkg : allSet) {
							boolean isEnabled = !disabledSet.contains(pkg);
							boolean isSystem = systemSet.contains(pkg);
							String title = resolveAppTitle(pkg);
							scanned.add(new AppItem(title, pkg, isEnabled, isSystem));
						}

						Collections.sort(scanned, new Comparator<AppItem>() {
								@Override
								public int compare(AppItem a, AppItem b) {
									return a.appName.compareToIgnoreCase(b.appName);
								}
							});

						runOnUiThread(new Runnable() {
								@Override
								public void run() {
									allApps.clear();
									allApps.addAll(scanned);
									applyFilter(etSearchApp.getText().toString());
									setStatus("Selesai! Total " + allApps.size() + " aplikasi ditemukan.");
									btnScanApps.setEnabled(true);
								}
							});

					} catch (Exception e) {
						adbUsb.close();
						setStatus("Error Scan: " + e.getMessage());
						runOnUiThread(new Runnable() {
								@Override
								public void run() {
									btnScanApps.setEnabled(true);
								}
							});
					}
				}
			}).start();
    }

    private String resolveAppTitle(String pkg) {
        if (KNOWN_APPS.containsKey(pkg)) {
            return KNOWN_APPS.get(pkg);
        }
        // Cek apakah aplikasi yang sama ada di HP host untuk ambil nama asli
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            CharSequence label = pm.getApplicationLabel(ai);
            if (label != null && label.length() > 0 && !label.toString().equals(pkg)) {
                return label.toString();
            }
        } catch (Exception ignored) {}

        // Fallback: rapikan bagian akhir nama package menjadi judul yang mudah dibaca
        String[] parts = pkg.split("\\.");
        if (parts.length == 0) return pkg;
        String last = parts[parts.length - 1];
        if (last.equalsIgnoreCase("android") || last.equalsIgnoreCase("app") || last.equalsIgnoreCase("global")) {
            if (parts.length >= 2) {
                last = parts[parts.length - 2] + " " + last;
            }
        }
        last = last.replace("_", " ").replace("-", " ").trim();
        String[] words = last.split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (String w : words) {
            if (w.length() > 0) {
                sb.append(Character.toUpperCase(w.charAt(0)))
					.append(w.length() > 1 ? w.substring(1) : "")
					.append(" ");
            }
        }
        return sb.toString().trim();
    }

    private Set<String> parsePackageSet(String raw) {
        Set<String> set = new HashSet<String>();
        if (raw == null) return set;
        String[] lines = raw.split("\\r?\\n");
        for (String line : lines) {
            line = line.trim();
            if (line.startsWith("package:")) {
                String pkg = line.substring(8).trim();
                if (!pkg.isEmpty()) set.add(pkg);
            }
        }
        return set;
    }

    private void applyFilter(String query) {
        String q = query == null ? "" : query.trim().toLowerCase();
        filteredApps.clear();

        for (AppItem item : allApps) {
            if (currentFilter == FILTER_SYSTEM && !item.systemApp) continue;
            if (currentFilter == FILTER_USER && item.systemApp) continue;
            if (currentFilter == FILTER_DISABLED && item.enabled) continue;

            if (q.isEmpty()
				|| item.appName.toLowerCase().contains(q)
				|| item.packageName.toLowerCase().contains(q)) {
                filteredApps.add(item);
            }
        }
        listAdapter.notifyDataSetChanged();
    }

    private class AppListAdapter extends BaseAdapter {
        @Override public int getCount() { return filteredApps.size(); }
        @Override public Object getItem(int position) { return filteredApps.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout row;
            TextView tvTitle, tvPkg;

            if (convertView == null) {
                row = new LinearLayout(DebloatActivity.this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(16, 12, 16, 12);

                tvTitle = new TextView(DebloatActivity.this);
                tvTitle.setTextSize(13);
                tvTitle.setTypeface(null, Typeface.BOLD);
                tvTitle.setTag("title");

                tvPkg = new TextView(DebloatActivity.this);
                tvPkg.setTextSize(11);
                tvPkg.setTypeface(Typeface.MONOSPACE);
                tvPkg.setTextColor(Color.parseColor("#94A3B8"));
                tvPkg.setTag("pkg");

                row.addView(tvTitle);
                row.addView(tvPkg);
            } else {
                row = (LinearLayout) convertView;
                tvTitle = (TextView) row.findViewWithTag("title");
                tvPkg = (TextView) row.findViewWithTag("pkg");
            }

            AppItem item = filteredApps.get(position);
            String typeTag = item.systemApp ? "[SYS] " : "[USER] ";
            String stateTag = item.enabled ? " • AKTIF" : " • NONAKTIF";

            tvTitle.setText(typeTag + item.appName + stateTag);
            tvTitle.setTextColor(item.enabled ? Color.parseColor("#F8FAFC") : Color.parseColor("#F87171"));
            tvPkg.setText(item.packageName);

            return row;
        }
    }

    private void showAppActionDialog(final AppItem item) {
        String[] actions = new String[]{
			"Hapus Aplikasi (Uninstall)",
			"Nonaktifkan (Disable)",
			"Aktifkan (Enable)"
        };

        new AlertDialog.Builder(this)
			.setTitle(item.appName + "\n(" + item.packageName + ")")
			.setItems(actions, new DialogInterface.OnClickListener() {
				@Override
				public void onClick(DialogInterface dialog, int which) {
					if (which == 0) {
						confirmUninstall(item);
					} else if (which == 1) {
						executeAppAction(item, "disable");
					} else if (which == 2) {
						executeAppAction(item, "enable");
					}
				}
			})
			.setNegativeButton("Batal", null)
			.show();
    }

    private void confirmUninstall(final AppItem item) {
        new AlertDialog.Builder(this)
			.setTitle("Konfirmasi Hapus")
			.setMessage("Hapus aplikasi:\n" + item.appName + "\n(" + item.packageName + ")\n\nPastikan ini bukan aplikasi sistem inti agar HP tidak bootloop.")
			.setPositiveButton("Hapus", new DialogInterface.OnClickListener() {
				@Override
				public void onClick(DialogInterface dialog, int which) {
					executeAppAction(item, "uninstall");
				}
			})
			.setNegativeButton("Batal", null)
			.show();
    }

    private void executeAppAction(final AppItem item, final String action) {
        final UsbDevice device = adbUsb.findAdbDevice();
        if (device == null || !usbManager.hasPermission(device)) {
            Toast.makeText(this, "Koneksi ADB terputus. Tekan Scan ulang.", Toast.LENGTH_SHORT).show();
            return;
        }

        setStatus("Menjalankan " + action + " pada " + item.appName + "...");

        new Thread(new Runnable() {
				@Override
				public void run() {
					try {
						if (!adbUsb.open(device)) {
							throw new Exception("Gagal membuka koneksi USB ADB.");
						}

						String result = "";
						if ("uninstall".equals(action)) {
							result = adbUsb.runShell("pm uninstall " + item.packageName, null).trim();
							if (!result.toLowerCase().contains("success")) {
								setStatus("Uninstall standar gagal, mencoba --user 0...");
								result = adbUsb.runShell("pm uninstall -k --user 0 " + item.packageName, null).trim();
							}
						} else if ("disable".equals(action)) {
							result = adbUsb.runShell("pm disable-user --user 0 " + item.packageName, null).trim();
						} else if ("enable".equals(action)) {
							result = adbUsb.runShell("pm enable " + item.packageName, null).trim();
						}

						adbUsb.close();
						final String finalRes = result;

						runOnUiThread(new Runnable() {
								@Override
								public void run() {
									if ("uninstall".equals(action) && finalRes.toLowerCase().contains("success")) {
										allApps.remove(item);
									} else if ("disable".equals(action) && finalRes.toLowerCase().contains("disabled")) {
										item.enabled = false;
									} else if ("enable".equals(action) && finalRes.toLowerCase().contains("enabled")) {
										item.enabled = true;
									}
									applyFilter(etSearchApp.getText().toString());
									setStatus("Hasil (" + item.appName + "): " + finalRes);
									Toast.makeText(DebloatActivity.this, finalRes, Toast.LENGTH_LONG).show();
								}
							});

					} catch (Exception e) {
						adbUsb.close();
						setStatus("Gagal " + action + ": " + e.getMessage());
					}
				}
			}).start();
    }

    private void setStatus(final String text) {
        runOnUiThread(new Runnable() {
				@Override
				public void run() {
					tvDebloatStatus.setText(text);
				}
			});
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        unregisterReceiver(usbReceiver);
        adbUsb.close();
    }
}
