package com.dt17.miunlock;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

public class AdminActivity extends Activity {

    private static final String FIREBASE_DB_URL = "https://toolsandroid-d2089-default-rtdb.asia-southeast1.firebasedatabase.app";
    private static final String ADMIN_WA_NUMBER = "6285156776974";

    private LinearLayout layoutLogin, layoutPanel;
    private EditText etEmail, etPassword, etDeviceId, etNote;
    private Button btnLogin, btnSaveActive, btnSaveInactive, btnRefresh;
    private TextView tvPanelStatus;
    private ListView lvDevices;

    private String idToken = null;
    private String currentDeviceId = "";
    private final List<String> deviceIds = new ArrayList<String>();
    private final List<String> deviceDisplays = new ArrayList<String>();
    private ArrayAdapter<String> listAdapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        currentDeviceId = getIntent().getStringExtra("current_device_id");
        if (currentDeviceId == null) currentDeviceId = "";

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0F172A"));
        root.setPadding(36, 36, 36, 36);

        buildLoginView(root);
        buildPanelView(root);

        layoutLogin.setVisibility(View.VISIBLE);
        layoutPanel.setVisibility(View.GONE);

        setContentView(root);
    }

    private void buildLoginView(LinearLayout parent) {
        layoutLogin = new LinearLayout(this);
        layoutLogin.setOrientation(LinearLayout.VERTICAL);
        layoutLogin.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lpFull = new LinearLayout.LayoutParams(
			LinearLayout.LayoutParams.MATCH_PARENT,
			LinearLayout.LayoutParams.MATCH_PARENT
        );
        layoutLogin.setLayoutParams(lpFull);

        etEmail = createDarkInput("Email", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        layoutLogin.addView(etEmail);

        etPassword = createDarkInput("Sandi", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        LinearLayout.LayoutParams lpPass = new LinearLayout.LayoutParams(
			LinearLayout.LayoutParams.MATCH_PARENT,
			LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lpPass.topMargin = 20;
        etPassword.setLayoutParams(lpPass);
        layoutLogin.addView(etPassword);

        btnLogin = createButton("LOGIN", "#2563EB", 28);
        btnLogin.setOnClickListener(new View.OnClickListener() {
				@Override
				public void onClick(View v) {
					performFirebaseLogin();
				}
			});
        layoutLogin.addView(btnLogin);

        Button btnWa = createButton("HUBUNGI ADMIN", "#059669", 16);
        btnWa.setOnClickListener(new View.OnClickListener() {
				@Override
				public void onClick(View v) {
					openWhatsApp();
				}
			});
        layoutLogin.addView(btnWa);

        parent.addView(layoutLogin);
    }

    private void buildPanelView(LinearLayout parent) {
        layoutPanel = new LinearLayout(this);
        layoutPanel.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lpFull = new LinearLayout.LayoutParams(
			LinearLayout.LayoutParams.MATCH_PARENT,
			LinearLayout.LayoutParams.MATCH_PARENT
        );
        layoutPanel.setLayoutParams(lpFull);

        TextView tvTitle = new TextView(this);
        tvTitle.setText("KELOLA LISENSI DEVICE ID");
        tvTitle.setTextColor(Color.parseColor("#38BDF8"));
        tvTitle.setTextSize(15);
        tvTitle.setTypeface(null, Typeface.BOLD);
        tvTitle.setPadding(0, 0, 0, 16);
        layoutPanel.addView(tvTitle);

        etDeviceId = createDarkInput("Masukkan Device ID (huruf besar)", InputType.TYPE_CLASS_TEXT);
        layoutPanel.addView(etDeviceId);

        etNote = createDarkInput("Catatan (misal: Nama User / Tipe HP)", InputType.TYPE_CLASS_TEXT);
        LinearLayout.LayoutParams lpNote = new LinearLayout.LayoutParams(
			LinearLayout.LayoutParams.MATCH_PARENT,
			LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lpNote.topMargin = 14;
        etNote.setLayoutParams(lpNote);
        layoutPanel.addView(etNote);

        LinearLayout rowBtns = new LinearLayout(this);
        rowBtns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lpRow = new LinearLayout.LayoutParams(
			LinearLayout.LayoutParams.MATCH_PARENT,
			LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lpRow.topMargin = 16;
        rowBtns.setLayoutParams(lpRow);

        btnSaveActive = createButton("SIMPAN & AKTIFKAN", "#059669", 0);
        LinearLayout.LayoutParams lpHalf1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        btnSaveActive.setLayoutParams(lpHalf1);
        btnSaveActive.setOnClickListener(new View.OnClickListener() {
				@Override
				public void onClick(View v) {
					saveDevice("aktif");
				}
			});

        btnSaveInactive = createButton("NONAKTIFKAN", "#DC2626", 0);
        LinearLayout.LayoutParams lpHalf2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lpHalf2.leftMargin = 12;
        btnSaveInactive.setLayoutParams(lpHalf2);
        btnSaveInactive.setOnClickListener(new View.OnClickListener() {
				@Override
				public void onClick(View v) {
					saveDevice("nonaktif");
				}
			});

        rowBtns.addView(btnSaveActive);
        rowBtns.addView(btnSaveInactive);
        layoutPanel.addView(rowBtns);

        btnRefresh = createButton("MUAT ULANG DAFTAR DEVICE", "#2563EB", 14);
        btnRefresh.setOnClickListener(new View.OnClickListener() {
				@Override
				public void onClick(View v) {
					loadDeviceList();
				}
			});
        layoutPanel.addView(btnRefresh);

        tvPanelStatus = new TextView(this);
        tvPanelStatus.setText("Siap.");
        tvPanelStatus.setTextColor(Color.parseColor("#F59E0B"));
        tvPanelStatus.setTextSize(11);
        tvPanelStatus.setPadding(0, 12, 0, 8);
        layoutPanel.addView(tvPanelStatus);

        lvDevices = new ListView(this);
        lvDevices.setBackgroundColor(Color.parseColor("#1E293B"));
        LinearLayout.LayoutParams lpList = new LinearLayout.LayoutParams(
			LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        );
        lvDevices.setLayoutParams(lpList);

        listAdapter = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, deviceDisplays);
        lvDevices.setAdapter(listAdapter);

        lvDevices.setOnItemClickListener(new AdapterView.OnItemClickListener() {
				@Override
				public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
					if (position >= 0 && position < deviceIds.size()) {
						showQuickToggleDialog(deviceIds.get(position));
					}
				}
			});

        layoutPanel.addView(lvDevices);
        parent.addView(layoutPanel);
    }

    private EditText createDarkInput(String hint, int inputType) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setHintTextColor(Color.parseColor("#64748B"));
        et.setTextColor(Color.parseColor("#F8FAFC"));
        et.setBackgroundColor(Color.parseColor("#1E293B"));
        et.setPadding(24, 24, 24, 24);
        et.setTextSize(13);
        et.setSingleLine(true);
        et.setInputType(inputType);
        return et;
    }

    private Button createButton(String text, String hexColor, int topMargin) {
        Button btn = new Button(this);
        btn.setText(text);
        btn.setTextColor(Color.WHITE);
        btn.setBackgroundColor(Color.parseColor(hexColor));
        btn.setTextSize(12);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
			LinearLayout.LayoutParams.MATCH_PARENT,
			LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.topMargin = topMargin;
        btn.setLayoutParams(lp);
        return btn;
    }

    private void performFirebaseLogin() {
        final String email = etEmail.getText().toString().trim();
        final String pass = etPassword.getText().toString().trim();
        if (email.isEmpty() || pass.isEmpty()) {
            Toast.makeText(this, "Email dan sandi wajib diisi.", Toast.LENGTH_SHORT).show();
            return;
        }

        btnLogin.setEnabled(false);
        new Thread(new Runnable() {
				@Override
				public void run() {
					try {
						URL url = new URL("https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=" + AppConfig.getFirebaseApiKey());
						HttpURLConnection conn = (HttpURLConnection) url.openConnection();
						conn.setRequestMethod("POST");
						conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
						conn.setDoOutput(true);
						conn.setConnectTimeout(15000);

						JSONObject body = new JSONObject();
						body.put("email", email);
						body.put("password", pass);
						body.put("returnSecureToken", true);

						OutputStream os = conn.getOutputStream();
						os.write(body.toString().getBytes("UTF-8"));
						os.close();

						int code = conn.getResponseCode();
						String resp = readStream(code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream());
						conn.disconnect();

						if (code == 200) {
							JSONObject json = new JSONObject(resp);
							idToken = json.getString("idToken");
							runOnUiThread(new Runnable() {
									@Override
									public void run() {
										layoutLogin.setVisibility(View.GONE);
										layoutPanel.setVisibility(View.VISIBLE);
										loadDeviceList();
									}
								});
						} else {
							runOnUiThread(new Runnable() {
									@Override
									public void run() {
										btnLogin.setEnabled(true);
										Toast.makeText(AdminActivity.this, "Login gagal. Periksa email & sandi.", Toast.LENGTH_SHORT).show();
									}
								});
						}
					} catch (final Exception e) {
						runOnUiThread(new Runnable() {
								@Override
								public void run() {
									btnLogin.setEnabled(true);
									Toast.makeText(AdminActivity.this, "Error: " + e.getMessage(), Toast.LENGTH_SHORT).show();
								}
							});
					}
				}
			}).start();
    }

    private void saveDevice(final String status) {
        final String devId = etDeviceId.getText().toString().trim().toUpperCase();
        final String note = etNote.getText().toString().trim();

        if (devId.isEmpty()) {
            Toast.makeText(this, "Device ID tidak boleh kosong.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (idToken == null) return;

        tvPanelStatus.setText("Menyimpan " + devId + " (" + status + ")...");
        new Thread(new Runnable() {
				@Override
				public void run() {
					try {
						URL url = new URL(FIREBASE_DB_URL + "/devices/" + devId + ".json?auth=" + idToken);
						HttpURLConnection conn = (HttpURLConnection) url.openConnection();
						conn.setRequestMethod("PUT");
						conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
						conn.setDoOutput(true);
						conn.setConnectTimeout(15000);

						JSONObject payload = new JSONObject();
						payload.put("status", status);
						payload.put("catatan", note.isEmpty() ? "-" : note);

						OutputStream os = conn.getOutputStream();
						os.write(payload.toString().getBytes("UTF-8"));
						os.close();

						final int code = conn.getResponseCode();
						conn.disconnect();

						runOnUiThread(new Runnable() {
								@Override
								public void run() {
									if (code == 200) {
										tvPanelStatus.setText("Berhasil menyimpan " + devId + " -> " + status.toUpperCase());
										etDeviceId.setText("");
										etNote.setText("");
										loadDeviceList();
									} else {
										tvPanelStatus.setText("Gagal menyimpan (HTTP " + code + "). Cek Rules Firebase.");
									}
								}
							});
					} catch (final Exception e) {
						runOnUiThread(new Runnable() {
								@Override
								public void run() {
									tvPanelStatus.setText("Error: " + e.getMessage());
								}
							});
					}
				}
			}).start();
    }

    private void loadDeviceList() {
        if (idToken == null) return;
        tvPanelStatus.setText("Memuat daftar perangkat...");

        new Thread(new Runnable() {
				@Override
				public void run() {
					try {
						URL url = new URL(FIREBASE_DB_URL + "/devices.json?auth=" + idToken);
						HttpURLConnection conn = (HttpURLConnection) url.openConnection();
						conn.setRequestMethod("GET");
						conn.setConnectTimeout(15000);

						int code = conn.getResponseCode();
						String resp = readStream(code == 200 ? conn.getInputStream() : conn.getErrorStream());
						conn.disconnect();

						final List<String> ids = new ArrayList<String>();
						final List<String> displays = new ArrayList<String>();

						if (code == 200 && resp != null && !resp.trim().equals("null")) {
							JSONObject rootObj = new JSONObject(resp);
							Iterator<String> keys = rootObj.keys();
							List<String> sortedKeys = new ArrayList<String>();
							while (keys.hasNext()) sortedKeys.add(keys.next());
							Collections.sort(sortedKeys);

							for (String key : sortedKeys) {
								JSONObject item = rootObj.optJSONObject(key);
								String st = item != null ? item.optString("status", "-") : "-";
								String ct = item != null ? item.optString("catatan", "-") : "-";
								ids.add(key);
								displays.add("[" + st.toUpperCase() + "] " + key + "\nCatatan: " + ct);
							}
						}

						runOnUiThread(new Runnable() {
								@Override
								public void run() {
									deviceIds.clear();
									deviceIds.addAll(ids);
									deviceDisplays.clear();
									deviceDisplays.addAll(displays);
									listAdapter.notifyDataSetChanged();
									tvPanelStatus.setText("Total terdaftar: " + deviceIds.size() + " perangkat. Ketuk item untuk kelola.");
								}
							});
					} catch (final Exception e) {
						runOnUiThread(new Runnable() {
								@Override
								public void run() {
									tvPanelStatus.setText("Gagal memuat daftar: " + e.getMessage());
								}
							});
					}
				}
			}).start();
    }

    private void showQuickToggleDialog(final String devId) {
        String[] opts = {"Aktifkan", "Nonaktifkan", "Isi ke Kolom Edit", "Hapus Permanen"};
        new AlertDialog.Builder(this)
			.setTitle(devId)
			.setItems(opts, new DialogInterface.OnClickListener() {
				@Override
				public void onClick(DialogInterface dialog, int which) {
					if (which == 0) {
						etDeviceId.setText(devId);
						saveDevice("aktif");
					} else if (which == 1) {
						etDeviceId.setText(devId);
						saveDevice("nonaktif");
					} else if (which == 2) {
						etDeviceId.setText(devId);
					} else if (which == 3) {
						confirmDeleteDevice(devId);
					}
				}
			})
			.setNegativeButton("Tutup", null)
			.show();
    }

    private void confirmDeleteDevice(final String devId) {
        new AlertDialog.Builder(this)
			.setTitle("Hapus Device ID")
			.setMessage("Yakin ingin menghapus permanen:\n" + devId + " ?\n\nPerangkat ini akan langsung terkunci otomatis.")
			.setPositiveButton("Hapus", new DialogInterface.OnClickListener() {
				@Override
				public void onClick(DialogInterface dialog, int which) {
					deleteDevice(devId);
				}
			})
			.setNegativeButton("Batal", null)
			.show();
    }

    private void deleteDevice(final String devId) {
        if (idToken == null) return;
        tvPanelStatus.setText("Menghapus " + devId + "...");

        new Thread(new Runnable() {
				@Override
				public void run() {
					try {
						URL url = new URL(FIREBASE_DB_URL + "/devices/" + devId + ".json?auth=" + idToken);
						HttpURLConnection conn = (HttpURLConnection) url.openConnection();
						conn.setRequestMethod("DELETE");
						conn.setConnectTimeout(15000);

						final int code = conn.getResponseCode();
						conn.disconnect();

						runOnUiThread(new Runnable() {
								@Override
								public void run() {
									if (code == 200) {
										tvPanelStatus.setText("Berhasil menghapus " + devId);
										loadDeviceList();
									} else {
										tvPanelStatus.setText("Gagal menghapus (HTTP " + code + ").");
									}
								}
							});
					} catch (final Exception e) {
						runOnUiThread(new Runnable() {
								@Override
								public void run() {
									tvPanelStatus.setText("Error hapus: " + e.getMessage());
								}
							});
					}
				}
			}).start();
    }

    private void openWhatsApp() {
        try {
            String msg = "Halo Admin, saya ingin aktivasi aplikasi Mi Unlock & Flash OTG.\nDevice ID: " + currentDeviceId;
            String url = "https://wa.me/" + ADMIN_WA_NUMBER + "?text=" + URLEncoder.encode(msg, "UTF-8");
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            Toast.makeText(this, "Gagal membuka WhatsApp.", Toast.LENGTH_SHORT).show();
        }
    }

    private String readStream(InputStream is) throws Exception {
        if (is == null) return "";
        BufferedReader br = new BufferedReader(new InputStreamReader(is, "UTF-8"));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = br.readLine()) != null) {
            sb.append(line);
        }
        br.close();
        return sb.toString();
    }
}
