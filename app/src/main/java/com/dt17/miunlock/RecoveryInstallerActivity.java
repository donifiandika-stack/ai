package com.dt17.miunlock;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.View;
import android.text.method.ScrollingMovementMethod;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class RecoveryInstallerActivity extends Activity {

    private static final String ACTION_USB_PERMISSION = "com.dt17.miunlock.RECOVERY_USB_PERMISSION";
    private static final int PICK_BOOT_IMAGE = 1;
    private static final int PICK_RECOVERY_IMAGE = 2;
    private static final int FLASH_BOOT = 1;
    private static final int FLASH_RECOVERY = 2;

    private UsbManager usbManager;
    private FastbootUsb fastbootUsb;
    private Spinner spBootSlot;
    private TextView tvBootImage, tvRecoveryImage, tvBootOutput, tvRecoveryOutput;
    private Button btnFlashBoot, btnFlashRecovery;
    private Uri bootImageUri, recoveryImageUri;
    private int pendingFlash = 0;

    private final BroadcastReceiver usbReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (!ACTION_USB_PERMISSION.equals(intent.getAction())) return;
            UsbDevice device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
            if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) && device != null) {
                startFlash(device, pendingFlash);
            } else {
                appendOutput(pendingFlash == FLASH_BOOT ? tvBootOutput : tvRecoveryOutput,
                    "Izin USB ditolak.");
            }
            pendingFlash = 0;
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_recovery_installer);

        usbManager = (UsbManager) getSystemService(Context.USB_SERVICE);
        fastbootUsb = new FastbootUsb(usbManager);
        spBootSlot = findViewById(R.id.spBootSlot);
        tvBootImage = findViewById(R.id.tvBootImage);
        tvRecoveryImage = findViewById(R.id.tvRecoveryImage);
        tvBootOutput = findViewById(R.id.tvBootOutput);
        tvRecoveryOutput = findViewById(R.id.tvRecoveryOutput);
        btnFlashBoot = findViewById(R.id.btnFlashBoot);
        btnFlashRecovery = findViewById(R.id.btnFlashRecovery);
        tvBootOutput.setMovementMethod(new ScrollingMovementMethod());
        tvRecoveryOutput.setMovementMethod(new ScrollingMovementMethod());

        ArrayAdapter<String> slots = new ArrayAdapter<String>(this,
            android.R.layout.simple_spinner_dropdown_item,
            new String[]{"Manual slot A", "Manual slot B", "Auto detect slot", "Slot bersama"});
        spBootSlot.setAdapter(slots);

        UsbReceiverCompat.register(this, usbReceiver, new IntentFilter(ACTION_USB_PERMISSION));

        findViewById(R.id.btnPickBootImage).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickImage(PICK_BOOT_IMAGE);
            }
        });
        findViewById(R.id.btnPickRecoveryImage).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickImage(PICK_RECOVERY_IMAGE);
            }
        });
        btnFlashBoot.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmFlash(FLASH_BOOT);
            }
        });
        btnFlashRecovery.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmFlash(FLASH_RECOVERY);
            }
        });
    }

    private void pickImage(int requestCode) {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("*/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(Intent.createChooser(intent, "Pilih file image (.img)"), requestCode);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (requestCode == PICK_BOOT_IMAGE) {
            bootImageUri = uri;
            tvBootImage.setText(getDisplayName(uri));
        } else if (requestCode == PICK_RECOVERY_IMAGE) {
            recoveryImageUri = uri;
            tvRecoveryImage.setText(getDisplayName(uri));
        }
    }

    private void confirmFlash(final int action) {
        final Uri imageUri = action == FLASH_BOOT ? bootImageUri : recoveryImageUri;
        if (imageUri == null) {
            Toast.makeText(this, "Pilih file image .img terlebih dahulu.", Toast.LENGTH_SHORT).show();
            return;
        }

        String message;
        if (action == FLASH_RECOVERY) {
            message = "Flash image ke partisi recovery lalu reboot perangkat?";
        } else {
            message = "Mode: " + spBootSlot.getSelectedItem().toString()
                + "\nProses akan menulis partisi boot dan dapat mengubah slot aktif. Lanjutkan?";
        }
        new AlertDialog.Builder(this)
            .setTitle("Konfirmasi Flash")
            .setMessage(message)
            .setPositiveButton("Flash", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    requestFastboot(action);
                }
            })
            .setNegativeButton("Batal", null)
            .show();
    }

    private void requestFastboot(int action) {
        UsbDevice device = fastbootUsb.findFastbootDevice();
        if (device == null) {
            appendOutput(action == FLASH_BOOT ? tvBootOutput : tvRecoveryOutput,
                "Perangkat Fastboot tidak terdeteksi. Hubungkan perangkat melalui OTG.");
            return;
        }
        if (!usbManager.hasPermission(device)) {
            pendingFlash = action;
            int flags = Build.VERSION.SDK_INT >= 31 ? 33554432 : 0;
            Intent permissionIntent = new Intent(ACTION_USB_PERMISSION).setPackage(getPackageName());
            PendingIntent permission = PendingIntent.getBroadcast(this, action, permissionIntent, flags);
            usbManager.requestPermission(device, permission);
        } else {
            startFlash(device, action);
        }
    }

    private void startFlash(final UsbDevice device, final int action) {
        final Uri imageUri = action == FLASH_BOOT ? bootImageUri : recoveryImageUri;
        final TextView output = action == FLASH_BOOT ? tvBootOutput : tvRecoveryOutput;
        final int slotMode = spBootSlot.getSelectedItemPosition();
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                btnFlashBoot.setEnabled(false);
                btnFlashRecovery.setEnabled(false);
                output.setText("");
            }
        });

        new Thread(new Runnable() {
            @Override
            public void run() {
                File imageFile = null;
                try {
                    imageFile = copyImageToCache(imageUri);
                    if (!fastbootUsb.open(device)) {
                        throw new Exception("Gagal membuka koneksi USB Fastboot.");
                    }
                    if (action == FLASH_BOOT) {
                        flashBootImage(imageFile, output, slotMode);
                    } else {
                        appendOutput(output, "fastboot flash recovery " + getDisplayName(recoveryImageUri));
                        appendOutput(output, fastbootUsb.flashFile("recovery", imageFile, null));
                        runFastbootCommand("reboot", output);
                    }
                } catch (Exception e) {
                    appendOutput(output, "ERROR: " + e.getMessage());
                } finally {
                    fastbootUsb.close();
                    if (imageFile != null && imageFile.exists()) imageFile.delete();
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            btnFlashBoot.setEnabled(true);
                            btnFlashRecovery.setEnabled(true);
                        }
                    });
                }
            }
        }).start();
    }

    private void flashBootImage(File imageFile, TextView output, int mode) throws Exception {
        String slot = null;
        if (mode == 0) {
            slot = "a";
        } else if (mode == 1) {
            slot = "b";
        } else if (mode == 2) {
            String result = runFastbootCommand("getvar current-slot", output);
            Matcher matcher = Pattern.compile("current-slot\\s*:\\s*([ab])",
                Pattern.CASE_INSENSITIVE).matcher(result);
            if (!matcher.find()) {
                throw new Exception("Tidak dapat membaca current-slot dari respons Fastboot.");
            }
            String activeSlot = matcher.group(1).toLowerCase(Locale.US);
            slot = "a".equals(activeSlot) ? "b" : "a";
            appendOutput(output, "Slot aktif: " + activeSlot + ". Target slot: " + slot + ".");
        }

        String partition = slot == null ? "boot" : "boot_" + slot;
        appendOutput(output, "fastboot flash " + partition + " " + getDisplayName(bootImageUri));
        appendOutput(output, fastbootUsb.flashFile(partition, imageFile, null));

        if (slot != null) {
            runFastbootCommand("set_active " + slot, output);
        }
        runFastbootCommand("reboot", output);
    }

    private String runFastbootCommand(String command, TextView output) throws Exception {
        appendOutput(output, "fastboot " + command);
        String protocolCommand;
        if (command.startsWith("getvar ")) {
            protocolCommand = "getvar:" + command.substring(7).trim();
        } else if (command.startsWith("set_active ")) {
            protocolCommand = "set_active:" + command.substring(11).trim();
        } else {
            protocolCommand = command;
        }
        String result = fastbootUsb.sendCommand(protocolCommand);
        appendOutput(output, result);
        return result;
    }

    private File copyImageToCache(Uri uri) throws Exception {
        File out = new File(getCacheDir(), "recovery_image.img");
        InputStream input = getContentResolver().openInputStream(uri);
        if (input == null) throw new Exception("Tidak dapat membaca file yang dipilih.");
        FileOutputStream output = new FileOutputStream(out);
        try {
            byte[] buffer = new byte[65536];
            int read;
            while ((read = input.read(buffer)) != -1) {
                output.write(buffer, 0, read);
            }
        } finally {
            input.close();
            output.close();
        }
        if (out.length() == 0) throw new Exception("File image kosong.");
        return out;
    }

    private String getDisplayName(Uri uri) {
        Cursor cursor = getContentResolver().query(uri, null, null, null, null);
        if (cursor != null) {
            try {
                int nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (cursor.moveToFirst() && nameIndex >= 0) return cursor.getString(nameIndex);
            } finally {
                cursor.close();
            }
        }
        return uri.getLastPathSegment();
    }

    private void appendOutput(final TextView target, final String text) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                target.append(text + "\n");
            }
        });
    }

    @Override
    protected void onDestroy() {
        unregisterReceiver(usbReceiver);
        fastbootUsb.close();
        super.onDestroy();
    }
}
