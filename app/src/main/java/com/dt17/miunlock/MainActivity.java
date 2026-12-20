package com.dt17.miunlock;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.lang.reflect.Method;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public class MainActivity extends Activity {

    private static final String ACTION_USB_PERMISSION = "com.dt17.miunlock.USB_PERMISSION";
    private static final String ADMIN_WA_NUMBER = "6285156776974";
    private static final int ACTION_NONE = 0;
    private static final int ACTION_ADB_REBOOT = 1;
    private static final int ACTION_FASTBOOT_DETECT = 2;
    private static final int ACTION_FASTBOOT_FLASH = 3;

    private UsbManager usbManager;
    private FastbootUsb fastbootUsb;
    private AdbUsb adbUsb;
    private LicenseManager licenseManager;

    private TextView tvDeviceInfo, tvLog, tvFlashStatus;
    private ScrollView svLog;
    private Spinner spRegion;
    private EditText etData, etRomPath;
    private Button btnHeaderAdmin, btnOpenDebloat, btnAdbReboot, btnDetect, btnRequestToken, btnUnlock, btnFlashRom, btnBrowseRom;

    private int pendingUsbAction = ACTION_NONE;
    private File pendingFlashScript = null;
    private String detectedProduct = null;
    private String detectedToken = null;
    private String receivedUnlockTokenHex = null;

    private final BroadcastReceiver usbReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (ACTION_USB_PERMISSION.equals(intent.getAction())) {
                synchronized (this) {
                    UsbDevice device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                    if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) && device != null) {
                        if (pendingUsbAction == ACTION_ADB_REBOOT) {
                            executeAdbReboot(device);
                        } else if (pendingUsbAction == ACTION_FASTBOOT_DETECT) {
                            readDeviceFastbootInfo(device);
                        } else if (pendingUsbAction == ACTION_FASTBOOT_FLASH && pendingFlashScript != null) {
                            startFlashingThread(device, pendingFlashScript);
                        }
                    } else {
                        appendLog("Izin USB ditolak oleh pengguna.");
                    }
                    pendingUsbAction = ACTION_NONE;
                }
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        usbManager = (UsbManager) getSystemService(Context.USB_SERVICE);
        fastbootUsb = new FastbootUsb(usbManager);
        adbUsb = new AdbUsb(this, usbManager);

        tvDeviceInfo = findViewById(R.id.tvDeviceInfo);
        tvLog = findViewById(R.id.tvLog);
        tvFlashStatus = findViewById(R.id.tvFlashStatus);
        svLog = findViewById(R.id.svLog);
        spRegion = findViewById(R.id.spRegion);
        etData = findViewById(R.id.etData);
        etRomPath = findViewById(R.id.etRomPath);
        btnHeaderAdmin = findViewById(R.id.btnHeaderAdmin);
        btnOpenDebloat = findViewById(R.id.btnOpenDebloat);
        btnAdbReboot = findViewById(R.id.btnAdbReboot);
        btnDetect = findViewById(R.id.btnDetect);
        btnRequestToken = findViewById(R.id.btnRequestToken);
        btnUnlock = findViewById(R.id.btnUnlock);
        btnFlashRom = findViewById(R.id.btnFlashRom);
        btnBrowseRom = findViewById(R.id.btnBrowseRom);

        String section = getIntent().getStringExtra("section");
        if ("ubl".equals(section)) {
            findViewById(R.id.cardFlashRom).setVisibility(View.GONE);
            btnOpenDebloat.setVisibility(View.GONE);
        } else if ("flash".equals(section)) {
            findViewById(R.id.cardUnlock).setVisibility(View.GONE);
            btnOpenDebloat.setVisibility(View.GONE);
        }

        btnUnlock.setEnabled(false);

        String[] regions = {"global", "india", "china", "russia", "europe"};
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, regions);
        spRegion.setAdapter(adapter);

        IntentFilter filter = new IntentFilter(ACTION_USB_PERMISSION);
        UsbReceiverCompat.register(this, usbReceiver, filter);

        // HomeActivity owns the live license check while the tool screen is open.
        licenseManager = new LicenseManager(this);

        // Tombol Hubungi Admin di pojok kanan atas (klik = WA, tahan 10 detik = Login Admin)
        final Handler holdHandler = new Handler(Looper.getMainLooper());
        final boolean[] triggeredAdmin = {false};
        final Runnable openAdminRunnable = new Runnable() {
            @Override
            public void run() {
                triggeredAdmin[0] = true;
                Intent intent = new Intent(MainActivity.this, AdminActivity.class);
                intent.putExtra("current_device_id", licenseManager.getDeviceId());
                startActivity(intent);
            }
        };

        btnHeaderAdmin.setOnTouchListener(new View.OnTouchListener() {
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

        btnOpenDebloat.setOnClickListener(new View.OnClickListener() {
				@Override
				public void onClick(View v) {
					startActivity(new Intent(MainActivity.this, DebloatActivity.class));
				}
			});

        btnAdbReboot.setOnClickListener(new View.OnClickListener() {
				@Override
				public void onClick(View v) {
					triggerAdbReboot();
				}
			});

        btnDetect.setOnClickListener(new View.OnClickListener() {
				@Override
				public void onClick(View v) {
					detectDevice();
				}
			});

        btnRequestToken.setOnClickListener(new View.OnClickListener() {
				@Override
				public void onClick(View v) {
					startRequestToken();
				}
			});

        btnUnlock.setOnClickListener(new View.OnClickListener() {
				@Override
				public void onClick(View v) {
					showUnlockConfirmationDialog();
				}
			});

        btnBrowseRom.setOnClickListener(new View.OnClickListener() {
				@Override
				public void onClick(View v) {
					if (!ensureStoragePermission()) return;
					File startDir = new File(Environment.getExternalStorageDirectory(), "Download");
					if (!startDir.exists() || !startDir.isDirectory()) {
						startDir = Environment.getExternalStorageDirectory();
					}
					openFileManager(startDir);
				}
			});

        btnFlashRom.setOnClickListener(new View.OnClickListener() {
				@Override
				public void onClick(View v) {
					prepareFastbootFlash();
				}
			});
    }

    private void openWhatsAppAdmin() {
        try {
            String devId = licenseManager != null ? licenseManager.getDeviceId() : "";
            String msg = "Halo Admin, saya pengguna aplikasi Mi Unlock & Flash OTG.\nDevice ID: " + devId;
            String url = "https://wa.me/" + ADMIN_WA_NUMBER + "?text=" + URLEncoder.encode(msg, "UTF-8");
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            Toast.makeText(this, "Gagal membuka WhatsApp.", Toast.LENGTH_SHORT).show();
        }
    }

    private void openFileManager(final File currentDir) {
        final File rootDir = Environment.getExternalStorageDirectory();
        File[] rawFiles = currentDir.listFiles();

        final List<File> folders = new ArrayList<File>();
        final List<File> tgzFiles = new ArrayList<File>();

        if (rawFiles != null) {
            for (File f : rawFiles) {
                if (f.getName().startsWith(".")) continue;
                if (f.isDirectory()) {
                    folders.add(f);
                } else {
                    String low = f.getName().toLowerCase();
                    if (low.endsWith(".tgz") || low.endsWith(".tar.gz")) {
                        tgzFiles.add(f);
                    }
                }
            }
        }

        Comparator<File> nameSort = new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return a.getName().compareToIgnoreCase(b.getName());
            }
        };
        Collections.sort(folders, nameSort);
        Collections.sort(tgzFiles, nameSort);

        final List<File> entries = new ArrayList<File>();
        final List<String> displayNames = new ArrayList<String>();

        boolean canGoUp = currentDir.getParentFile() != null
			&& !currentDir.getAbsolutePath().equals(rootDir.getAbsolutePath());

        if (canGoUp) {
            entries.add(currentDir.getParentFile());
            displayNames.add(".. (Kembali)");
        }

        for (File d : folders) {
            entries.add(d);
            displayNames.add("[FOLDER] " + d.getName());
        }
        for (File f : tgzFiles) {
            entries.add(f);
            long mb = f.length() / (1024 * 1024);
            displayNames.add("[TGZ] " + f.getName() + " (" + mb + " MB)");
        }

        String[] items = displayNames.toArray(new String[displayNames.size()]);

        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(currentDir.getAbsolutePath());

        if (items.length == 0) {
            builder.setMessage("Folder ini tidak berisi subfolder atau file .tgz.");
        } else {
            builder.setItems(items, new DialogInterface.OnClickListener() {
					@Override
					public void onClick(DialogInterface dialog, int which) {
						File chosen = entries.get(which);
						if (chosen.isDirectory()) {
							openFileManager(chosen);
						} else {
							etRomPath.setText(chosen.getAbsolutePath());
							appendLog("File ROM dipilih: " + chosen.getName());
						}
					}
				});
        }

        builder.setPositiveButton("Pilih Folder Ini", new DialogInterface.OnClickListener() {
				@Override
				public void onClick(DialogInterface dialog, int which) {
					etRomPath.setText(currentDir.getAbsolutePath());
					appendLog("Folder ROM dipilih: " + currentDir.getName());
				}
			});
        builder.setNegativeButton("Tutup", null);
        builder.show();
    }

    private boolean ensureStoragePermission() {
        if (Build.VERSION.SDK_INT >= 30) {
            boolean isManager = false;
            try {
                Method m = Environment.class.getMethod("isExternalStorageManager");
                isManager = (Boolean) m.invoke(null);
            } catch (Exception e) {
                isManager = true;
            }
            if (!isManager) {
                appendLog("Meminta izin All Files Access untuk membaca file ROM...");
                try {
                    Intent intent = new Intent("android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION");
                    intent.setData(Uri.parse("package:" + getPackageName()));
                    startActivity(intent);
                } catch (Exception e) {
                    startActivity(new Intent("android.settings.MANAGE_ALL_FILES_ACCESS_PERMISSION"));
                }
                return false;
            }
            return true;
        } else if (Build.VERSION.SDK_INT >= 23) {
            if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{
									   Manifest.permission.READ_EXTERNAL_STORAGE,
									   Manifest.permission.WRITE_EXTERNAL_STORAGE
								   }, 101);
                return false;
            }
        }
        return true;
    }

    private void prepareFastbootFlash() {
        if (!ensureStoragePermission()) return;

        String pathStr = etRomPath.getText().toString().trim();
        if (pathStr.isEmpty()) {
            appendLog("Masukkan atau pilih path folder ROM / file .tgz terlebih dahulu!");
            return;
        }

        final File inputFile = new File(pathStr);
        if (!inputFile.exists()) {
            appendLog("File atau folder tidak ditemukan: " + pathStr);
            return;
        }

        btnFlashRom.setEnabled(false);
        btnBrowseRom.setEnabled(false);
        new Thread(new Runnable() {
				@Override
				public void run() {
					try {
						final File romDir = FastbootFlasher.resolveRomInput(inputFile, new FastbootFlasher.FlashCallback() {
								@Override
								public void onLog(String message) {
									appendLog(message);
								}

								@Override
								public void onProgress(String status) {
									updateFlashStatus(status);
								}
							});

						final List<FastbootFlasher.ScriptOption> scripts = FastbootFlasher.getSafeScripts(romDir);
						if (scripts.isEmpty()) {
							throw new Exception("Tidak ditemukan skrip flash aman (flash_all.sh / except_data / except_storage).");
						}

						runOnUiThread(new Runnable() {
								@Override
								public void run() {
									btnFlashRom.setEnabled(true);
									btnBrowseRom.setEnabled(true);
									updateFlashStatus("Status Flash: Menunggu pilihan mode...");
									showScriptSelectionDialog(scripts);
								}
							});

					} catch (Exception e) {
						appendLog("GAGAL MEMUAT ROM: " + e.getMessage());
						updateFlashStatus("Status Flash: Error");
						runOnUiThread(new Runnable() {
								@Override
								public void run() {
									btnFlashRom.setEnabled(true);
									btnBrowseRom.setEnabled(true);
								}
							});
					}
				}
			}).start();
    }

    private void showScriptSelectionDialog(final List<FastbootFlasher.ScriptOption> scripts) {
        String[] labels = new String[scripts.size()];
        for (int i = 0; i < scripts.size(); i++) {
            labels[i] = scripts.get(i).label + "\n(" + scripts.get(i).scriptFile.getName() + ")";
        }

        new AlertDialog.Builder(this)
			.setTitle("Pilih Mode Flash (Tanpa Lock BL)")
			.setItems(labels, new DialogInterface.OnClickListener() {
				@Override
				public void onClick(DialogInterface dialog, int which) {
					confirmAndTriggerFlash(scripts.get(which));
				}
			})
			.setNegativeButton("Batal", null)
			.show();
    }

    private void confirmAndTriggerFlash(final FastbootFlasher.ScriptOption selected) {
        new AlertDialog.Builder(this)
			.setTitle("Konfirmasi Flashing")
			.setMessage("Mode: " + selected.label + "\nSkrip: " + selected.scriptFile.getName() +
                        "\n\nPastikan HP dalam mode FASTBOOT dan baterai cukup. Kabel OTG jangan sampai lepas!")
			.setCancelable(false)
			.setPositiveButton("Mulai Flash", new DialogInterface.OnClickListener() {
				@Override
				public void onClick(DialogInterface dialog, int which) {
					UsbDevice device = fastbootUsb.findFastbootDevice();
					if (device == null) {
						appendLog("Perangkat Fastboot tidak terdeteksi! Hubungkan HP dalam mode Fastboot via OTG.");
						return;
					}
					if (!usbManager.hasPermission(device)) {
						pendingUsbAction = ACTION_FASTBOOT_FLASH;
						pendingFlashScript = selected.scriptFile;
						int flags = Build.VERSION.SDK_INT >= 31 ? 33554432 : 0;
						Intent permissionIntent = new Intent(ACTION_USB_PERMISSION).setPackage(getPackageName());
						PendingIntent pi = PendingIntent.getBroadcast(MainActivity.this, 0, permissionIntent, flags);
						usbManager.requestPermission(device, pi);
					} else {
						startFlashingThread(device, selected.scriptFile);
					}
				}
			})
			.setNegativeButton("Batal", null)
			.show();
    }

    private void startFlashingThread(final UsbDevice device, final File scriptFile) {
        setAllButtonsEnabled(false);
        new Thread(new Runnable() {
				@Override
				public void run() {
					try {
						if (!fastbootUsb.open(device)) {
							throw new Exception("Gagal membuka koneksi USB Fastboot.");
						}

						FastbootFlasher.executeScript(fastbootUsb, scriptFile, new FastbootFlasher.FlashCallback() {
								@Override
								public void onLog(String message) {
									appendLog(message);
								}

								@Override
								public void onProgress(String status) {
									updateFlashStatus(status);
								}
							});

						fastbootUsb.close();
						appendLog("=== FLASHING ROM SELESAI DENGAN SUKSES ===");
						updateFlashStatus("Status Flash: SELESAI!");

					} catch (Exception e) {
						fastbootUsb.close();
						appendLog("ERROR FLASHING: " + e.getMessage());
						updateFlashStatus("Status Flash: GAGAL!");
					} finally {
						runOnUiThread(new Runnable() {
								@Override
								public void run() {
									setAllButtonsEnabled(true);
									btnUnlock.setEnabled(receivedUnlockTokenHex != null);
								}
							});
					}
				}
			}).start();
    }

    private void setAllButtonsEnabled(boolean enabled) {
        btnOpenDebloat.setEnabled(enabled);
        btnAdbReboot.setEnabled(enabled);
        btnDetect.setEnabled(enabled);
        btnRequestToken.setEnabled(enabled);
        btnUnlock.setEnabled(enabled);
        btnFlashRom.setEnabled(enabled);
        btnBrowseRom.setEnabled(enabled);
    }

    private void triggerAdbReboot() {
        UsbDevice device = adbUsb.findAdbDevice();
        if (device == null) {
            appendLog("Perangkat ADB tidak ditemukan. Pastikan HP menyala, Debugging USB aktif, dan OTG terpasang.");
            return;
        }
        if (!usbManager.hasPermission(device)) {
            pendingUsbAction = ACTION_ADB_REBOOT;
            int flags = Build.VERSION.SDK_INT >= 31 ? 33554432 : 0;
            Intent permissionIntent = new Intent(ACTION_USB_PERMISSION).setPackage(getPackageName());
            PendingIntent pi = PendingIntent.getBroadcast(this, 0, permissionIntent, flags);
            usbManager.requestPermission(device, pi);
        } else {
            executeAdbReboot(device);
        }
    }

    private void executeAdbReboot(final UsbDevice device) {
        btnAdbReboot.setEnabled(false);
        new Thread(new Runnable() {
				@Override
				public void run() {
					try {
						if (!adbUsb.open(device)) {
							appendLog("Gagal membuka interface USB ADB.");
							return;
						}
						adbUsb.rebootToBootloader(new AdbUsb.LogCallback() {
								@Override
								public void onLog(String msg) {
									appendLog(msg);
								}
							});
						adbUsb.close();
					} catch (Exception e) {
						adbUsb.close();
						appendLog("Error ADB: " + e.getMessage());
					} finally {
						runOnUiThread(new Runnable() {
								@Override
								public void run() {
									btnAdbReboot.setEnabled(true);
								}
							});
					}
				}
			}).start();
    }

    private void detectDevice() {
        receivedUnlockTokenHex = null;
        btnUnlock.setEnabled(false);

        UsbDevice device = fastbootUsb.findFastbootDevice();
        if (device == null) {
            appendLog("Perangkat Fastboot tidak ditemukan. Pastikan HP sudah masuk mode Fastboot.");
            return;
        }
        if (!usbManager.hasPermission(device)) {
            pendingUsbAction = ACTION_FASTBOOT_DETECT;
            int flags = Build.VERSION.SDK_INT >= 31 ? 33554432 : 0;
            Intent permissionIntent = new Intent(ACTION_USB_PERMISSION).setPackage(getPackageName());
            PendingIntent pi = PendingIntent.getBroadcast(this, 0, permissionIntent, flags);
            usbManager.requestPermission(device, pi);
        } else {
            readDeviceFastbootInfo(device);
        }
    }

    private String cleanFastbootToken(String raw) {
        if (raw == null) return "";
        StringBuilder sb = new StringBuilder();
        String[] lines = raw.split("\\r?\\n");
        for (String line : lines) {
            int idx = line.toLowerCase().indexOf("token:");
            if (idx >= 0) {
                sb.append(line.substring(idx + 6).trim());
            } else {
                sb.append(line.trim());
            }
        }
        return sb.toString().replaceAll("\\s+", "");
    }

    private void readDeviceFastbootInfo(final UsbDevice device) {
        new Thread(new Runnable() {
				@Override
				public void run() {
					try {
						if (!fastbootUsb.open(device)) {
							appendLog("Gagal membuka interface USB Fastboot.");
							return;
						}
						String prod = fastbootUsb.sendCommand("getvar:product").trim();
						String tok = "";
						try {
							tok = cleanFastbootToken(fastbootUsb.sendCommand("getvar:token"));
						} catch (Exception ignored) {}

						if (tok.isEmpty()) {
							tok = cleanFastbootToken(fastbootUsb.sendCommand("oem get_token"));
						}
						fastbootUsb.close();

						detectedProduct = prod;
						detectedToken = tok;

						runOnUiThread(new Runnable() {
								@Override
								public void run() {
									tvDeviceInfo.setText("Product: " + detectedProduct + "\nToken: " + detectedToken);
									appendLog("Perangkat terdeteksi! Product=" + detectedProduct);
								}
							});
					} catch (Exception e) {
						fastbootUsb.close();
						appendLog("Error Fastboot: " + e.getMessage());
					}
				}
			}).start();
    }

    private void startRequestToken() {
        final String region = spRegion.getSelectedItem().toString();
        final String hexData = etData.getText().toString().trim();

        if (detectedProduct == null || detectedToken == null || detectedToken.isEmpty()) {
            appendLog("Deteksi perangkat Fastboot terlebih dahulu!");
            return;
        }
        if (hexData.isEmpty()) {
            appendLog("Masukkan kode HEX DATA dari account.apk!");
            return;
        }

        receivedUnlockTokenHex = null;
        btnUnlock.setEnabled(false);
        btnRequestToken.setEnabled(false);

        new Thread(new Runnable() {
				@Override
				public void run() {
					try {
						XiaomiUnlockApi api = new XiaomiUnlockApi();
						api.parseLoginData(hexData);

						final String unlockTokenHex = api.requestUnlockToken(region, detectedProduct, detectedToken,
                            new XiaomiUnlockApi.LogCallback() {
                                @Override
                                public void onLog(String msg) {
                                    appendLog(msg);
                                }
                            });

						receivedUnlockTokenHex = unlockTokenHex.trim();

						runOnUiThread(new Runnable() {
								@Override
								public void run() {
									btnUnlock.setEnabled(true);
									appendLog("BERHASIL! Unlock Token diterima dari server.");
									appendLog("Silakan klik tombol '3. Unlock Bootloader' untuk melanjutkan.");
								}
							});

					} catch (Exception e) {
						appendLog("GAGAL REQUEST TOKEN: " + e.getMessage());
					} finally {
						runOnUiThread(new Runnable() {
								@Override
								public void run() {
									btnRequestToken.setEnabled(true);
								}
							});
					}
				}
			}).start();
    }

    private void showUnlockConfirmationDialog() {
        if (receivedUnlockTokenHex == null || receivedUnlockTokenHex.isEmpty()) {
            appendLog("Unlock Token belum tersedia. Lakukan Request Token terlebih dahulu.");
            return;
        }

        new AlertDialog.Builder(this)
			.setTitle("Peringatan Unlock Bootloader")
			.setMessage("Proses ini akan menghapus seluruh data dan perangkat akan di-reset (factory reset).\n\nPastikan kabel OTG tidak tersenggol. Lanjutkan?")
			.setCancelable(false)
			.setPositiveButton("Konfirmasi", new DialogInterface.OnClickListener() {
				@Override
				public void onClick(DialogInterface dialog, int which) {
					executeFastbootUnlock();
				}
			})
			.setNegativeButton("Batalkan", new DialogInterface.OnClickListener() {
				@Override
				public void onClick(DialogInterface dialog, int which) {
					appendLog("Proses Unlock Bootloader dibatalkan oleh pengguna.");
					dialog.dismiss();
				}
			})
			.show();
    }

    private void executeFastbootUnlock() {
        btnUnlock.setEnabled(false);
        btnRequestToken.setEnabled(false);

        new Thread(new Runnable() {
				@Override
				public void run() {
					try {
						appendLog("Mengirim Unlock Token ke perangkat via OTG...");

						UsbDevice device = fastbootUsb.findFastbootDevice();
						if (device == null || !fastbootUsb.open(device)) {
							throw new Exception("Koneksi Fastboot OTG terputus. Cek kabel dan coba lagi.");
						}

						byte[] tokenBin = XiaomiUnlockApi.hexToBytes(receivedUnlockTokenHex);
						String stageRes = fastbootUsb.stageData(tokenBin);
						appendLog("Stage OK: " + stageRes);

						String unlockRes = fastbootUsb.sendCommand("oem unlock");
						appendLog("OEM UNLOCK SELESAI: " + unlockRes);
						fastbootUsb.close();

						receivedUnlockTokenHex = null;

					} catch (Exception e) {
						fastbootUsb.close();
						appendLog("GAGAL UNLOCK: " + e.getMessage());
						runOnUiThread(new Runnable() {
								@Override
								public void run() {
									if (receivedUnlockTokenHex != null) {
										btnUnlock.setEnabled(true);
									}
								}
							});
					} finally {
						runOnUiThread(new Runnable() {
								@Override
								public void run() {
									btnRequestToken.setEnabled(true);
								}
							});
					}
				}
			}).start();
    }

    private void updateFlashStatus(final String text) {
        runOnUiThread(new Runnable() {
				@Override
				public void run() {
					tvFlashStatus.setText(text);
				}
			});
    }

    private void appendLog(final String text) {
        runOnUiThread(new Runnable() {
				@Override
				public void run() {
					tvLog.append("> " + text + "\n");
					svLog.post(new Runnable() {
							@Override
							public void run() {
								svLog.fullScroll(View.FOCUS_DOWN);
							}
						});
				}
			});
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (licenseManager != null) licenseManager.stop();
        unregisterReceiver(usbReceiver);
        fastbootUsb.close();
        adbUsb.close();
    }
}
