package com.dt17.miunlock;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.hardware.usb.UsbManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import java.net.URLEncoder;

public class HomeActivity extends Activity {

    private UsbManager usbManager;
    private FastbootUsb fastbootUsb;
    private AdbUsb adbUsb;
    private LicenseManager licenseManager;
    private TextView tvConnectionStatus;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable connectionPoll = new Runnable() {
        @Override
        public void run() {
            updateConnectionStatus();
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_home);

        usbManager = (UsbManager) getSystemService(USB_SERVICE);
        fastbootUsb = new FastbootUsb(usbManager);
        adbUsb = new AdbUsb(this, usbManager);
        tvConnectionStatus = findViewById(R.id.tvConnectionStatus);

        licenseManager = new LicenseManager(this);
        licenseManager.start();

        findViewById(R.id.btnHomeUbl).setOnClickListener(openMainSection("ubl"));
        findViewById(R.id.btnHomeFlashRom).setOnClickListener(openMainSection("flash"));
        findViewById(R.id.btnHomeRecovery).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(HomeActivity.this, RecoveryInstallerActivity.class));
            }
        });
        findViewById(R.id.btnHomeDebloat).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(HomeActivity.this, DebloatActivity.class));
            }
        });
        findViewById(R.id.btnHomeCmd).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(HomeActivity.this, CommandActivity.class));
            }
        });

        Button btnAdmin = findViewById(R.id.btnHomeAdmin);
        final Handler holdHandler = new Handler(Looper.getMainLooper());
        final boolean[] triggered = {false};
        final Runnable openAdmin = new Runnable() {
            @Override
            public void run() {
                triggered[0] = true;
                Intent intent = new Intent(HomeActivity.this, AdminActivity.class);
                intent.putExtra("current_device_id", licenseManager.getDeviceId());
                startActivity(intent);
            }
        };
        btnAdmin.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, android.view.MotionEvent event) {
                if (event.getAction() == android.view.MotionEvent.ACTION_DOWN) {
                    triggered[0] = false;
                    holdHandler.postDelayed(openAdmin, 10000);
                    return true;
                } else if (event.getAction() == android.view.MotionEvent.ACTION_UP) {
                    holdHandler.removeCallbacks(openAdmin);
                    if (!triggered[0]) {
                        openWhatsAppAdmin();
                    }
                    return true;
                } else if (event.getAction() == android.view.MotionEvent.ACTION_CANCEL) {
                    holdHandler.removeCallbacks(openAdmin);
                    return true;
                }
                return false;
            }
        });
    }

    private View.OnClickListener openMainSection(final String section) {
        return new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent intent = new Intent(HomeActivity.this, MainActivity.class);
                intent.putExtra("section", section);
                startActivity(intent);
            }

            private void openWhatsAppAdmin() {
                try {
                    String message = "Halo Admin, saya pengguna aplikasi Mi Unlock & Flash OTG.\nDevice ID: "
                        + licenseManager.getDeviceId();
                    String url = "https://wa.me/6285156776974?text=" + URLEncoder.encode(message, "UTF-8");
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                } catch (Exception e) {
                    Toast.makeText(this, "Gagal membuka WhatsApp.", Toast.LENGTH_SHORT).show();
                }
            }
        };
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.removeCallbacks(connectionPoll);
        handler.post(connectionPoll);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(connectionPoll);
        super.onPause();
    }

    private void updateConnectionStatus() {
        boolean fastboot = fastbootUsb.findFastbootDevice() != null;
        boolean adb = adbUsb.findAdbDevice() != null;
        if (fastboot) {
            tvConnectionStatus.setText("CONNECTED • FASTBOOT");
            tvConnectionStatus.setTextColor(Color.parseColor("#22C55E"));
        } else if (adb) {
            tvConnectionStatus.setText("CONNECTED • ADB / DEBUGGING");
            tvConnectionStatus.setTextColor(Color.parseColor("#22C55E"));
        } else {
            tvConnectionStatus.setText("DISCONNECTED • Sambungkan perangkat via OTG");
            tvConnectionStatus.setTextColor(Color.parseColor("#F59E0B"));
        }
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(connectionPoll);
        if (licenseManager != null) licenseManager.stop();
        if (fastbootUsb != null) fastbootUsb.close();
        if (adbUsb != null) adbUsb.close();
        super.onDestroy();
    }
}
