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
import android.text.method.ScrollingMovementMethod;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Locale;

public class CommandActivity extends Activity {

    private static final String ACTION_USB_PERMISSION = "com.dt17.miunlock.CMD_USB_PERMISSION";
    private static final int PICK_IMAGE = 1;
    private static final int MODE_FASTBOOT = 0;
    private static final int MODE_ADB = 1;

    private UsbManager usbManager;
    private FastbootUsb fastbootUsb;
    private AdbUsb adbUsb;
    private Spinner spMode;
    private EditText etCommand;
    private TextView tvSelectedImage, tvOutput;
    private Button btnExecute;
    private Uri imageUri;
    private String pendingCommand;
    private int pendingMode;

    private final BroadcastReceiver usbReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (!ACTION_USB_PERMISSION.equals(intent.getAction())) return;
            UsbDevice device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
            if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) && device != null) {
                executeCommand(device, pendingMode, pendingCommand);
            } else {
                appendOutput("Izin USB ditolak.");
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_command);

        usbManager = (UsbManager) getSystemService(Context.USB_SERVICE);
        fastbootUsb = new FastbootUsb(usbManager);
        adbUsb = new AdbUsb(this, usbManager);
        spMode = findViewById(R.id.spCommandMode);
        etCommand = findViewById(R.id.etCommand);
        tvSelectedImage = findViewById(R.id.tvCommandImage);
        tvOutput = findViewById(R.id.tvCommandOutput);
        btnExecute = findViewById(R.id.btnExecuteCommand);
        tvOutput.setMovementMethod(new ScrollingMovementMethod());

        ArrayAdapter<String> modes = new ArrayAdapter<String>(this,
            android.R.layout.simple_spinner_dropdown_item, new String[]{"Fastboot CMD", "ADB CMD"});
        spMode.setAdapter(modes);
        UsbReceiverCompat.register(this, usbReceiver, new IntentFilter(ACTION_USB_PERMISSION));

        findViewById(R.id.btnPickCommandImage).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
                intent.setType("*/*");
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                startActivityForResult(Intent.createChooser(intent, "Pilih file image (.img)"), PICK_IMAGE);
            }
        });
        btnExecute.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                submitCommand();
            }
        });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == PICK_IMAGE && resultCode == RESULT_OK && data != null) {
            imageUri = data.getData();
            if (imageUri != null) tvSelectedImage.setText(getDisplayName(imageUri));
        }
    }

    private void submitCommand() {
        final String command = etCommand.getText().toString().trim();
        if (command.isEmpty()) {
            Toast.makeText(this, "Masukkan perintah terlebih dahulu.", Toast.LENGTH_SHORT).show();
            return;
        }
        final int mode = spMode.getSelectedItemPosition();
        if (isRiskyCommand(mode, command)) {
            new AlertDialog.Builder(this)
                .setTitle("Konfirmasi Perintah")
                .setMessage("Perintah dapat mengubah partisi atau me-reboot perangkat:\n\n" + command)
                .setPositiveButton("Jalankan", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        requestDevice(mode, command);
                    }
                })
                .setNegativeButton("Batal", null)
                .show();
        } else {
            requestDevice(mode, command);
        }
    }

    private boolean isRiskyCommand(int mode, String command) {
        String normalized = command.trim().toLowerCase(Locale.US);
        if (mode == MODE_FASTBOOT) {
            if (normalized.startsWith("fastboot ")) normalized = normalized.substring(9).trim();
            return normalized.startsWith("flash ") || normalized.startsWith("erase ")
                || normalized.startsWith("format ") || normalized.startsWith("reboot")
                || normalized.contains(" unlock")
                || normalized.contains(" lock");
        }
        return normalized.matches("^adb\\s+reboot(?:\\s+.*)?$")
            || normalized.matches("^reboot(?:\\s+.*)?$")
            || normalized.contains("pm uninstall")
            || normalized.contains("pm disable-user")
            || normalized.contains("pm clear")
            || normalized.contains("rm -rf");
    }

    private void requestDevice(int mode, String command) {
        UsbDevice device = mode == MODE_FASTBOOT
            ? fastbootUsb.findFastbootDevice() : adbUsb.findAdbDevice();
        if (device == null) {
            appendOutput("Perangkat " + (mode == MODE_FASTBOOT ? "Fastboot" : "ADB")
                + " tidak terdeteksi. Periksa mode perangkat dan kabel OTG.");
            return;
        }
        if (usbManager.hasPermission(device)) {
            executeCommand(device, mode, command);
        } else {
            pendingMode = mode;
            pendingCommand = command;
            int flags = Build.VERSION.SDK_INT >= 31 ? 33554432 : 0;
            Intent permissionIntent = new Intent(ACTION_USB_PERMISSION).setPackage(getPackageName());
            PendingIntent permission = PendingIntent.getBroadcast(this, mode, permissionIntent, flags);
            usbManager.requestPermission(device, permission);
        }
    }

    private void executeCommand(final UsbDevice device, final int mode, final String command) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                btnExecute.setEnabled(false);
                appendOutput("> " + command);
            }
        });
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (mode == MODE_FASTBOOT) {
                        if (!fastbootUsb.open(device)) throw new Exception("Gagal membuka koneksi Fastboot USB.");
                        String result = executeFastboot(command);
                        appendOutput(result);
                    } else {
                        String result = executeAdb(device, command);
                        appendOutput(result);
                    }
                } catch (Exception e) {
                    appendOutput("ERROR: " + e.getMessage());
                } finally {
                    fastbootUsb.close();
                    adbUsb.close();
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            btnExecute.setEnabled(true);
                        }
                    });
                }
            }
        }).start();
    }

    private String executeFastboot(String rawCommand) throws Exception {
        String command = rawCommand.trim();
        if (command.toLowerCase(Locale.US).startsWith("fastboot ")) {
            command = command.substring(9).trim();
        }
        if (command.isEmpty()) throw new Exception("Masukkan perintah Fastboot setelah `fastboot`.");
        if ("devices".equalsIgnoreCase(command) || "device".equalsIgnoreCase(command)) {
            return deviceSummary(fastbootUsb.findFastbootDevice(), "fastboot");
        }

        String[] parts = command.split("\\s+");
        if ("flash".equals(parts[0])) {
            if (parts.length < 2) throw new Exception("Format: fastboot flash <partition>; pilih file .img.");
            if (imageUri == null) throw new Exception("Pilih file .img terlebih dahulu untuk perintah flash.");
            File imageFile = copyImageToCache(imageUri);
            try {
                appendOutput("Menjalankan: fastboot flash " + parts[1] + " " + getDisplayName(imageUri));
                appendOutput("Mengirim file (" + imageFile.length() + " byte)");
                return fastbootUsb.flashFile(parts[1], imageFile, null);
            } finally {
                imageFile.delete();
            }
        }
        if ("getvar".equals(parts[0]) && parts.length >= 2) {
            return fastbootUsb.sendCommand("getvar:" + parts[1]);
        }
        if ("set_active".equals(parts[0]) && parts.length >= 2) {
            return fastbootUsb.sendCommand("set_active:" + parts[1]);
        }
        if ("reboot".equals(parts[0]) && parts.length > 1) {
            return fastbootUsb.sendCommand("reboot-" + parts[1]);
        }
        if (command.length() > 64 || command.indexOf('\n') >= 0 || command.indexOf('\r') >= 0) {
            throw new Exception("Perintah Fastboot harus satu baris dan maksimal 64 karakter.");
        }
        return fastbootUsb.sendCommand(command);
    }

    private String executeAdb(UsbDevice device, String rawCommand) throws Exception {
        String command = rawCommand.trim();
        boolean fullAdbCommand = command.toLowerCase(Locale.US).startsWith("adb ");
        if (fullAdbCommand) {
            command = command.substring(4).trim();
        }
        if ("devices".equalsIgnoreCase(command) || "device".equalsIgnoreCase(command)) {
            return deviceSummary(device, "device");
        }
        if ("reboot-bootloader".equals(command)) {
            command = "reboot bootloader";
        }
        if (command.startsWith("reboot")) {
            String target = command.length() > 6 ? command.substring(6).trim() : "";
            if (!adbUsb.open(device)) throw new Exception("Gagal membuka koneksi ADB USB.");
            adbUsb.reboot(target, null);
            return "Perintah ADB reboot berhasil dikirim.";
        }
        if (command.startsWith("shell ")) {
            command = command.substring(6).trim();
        } else if (fullAdbCommand) {
            throw new Exception("Perintah ADB host ini tidak didukung via USB langsung. Gunakan `adb shell <perintah>` atau perintah shell saja.");
        }
        if ("shell".equals(command)) throw new Exception("Format: adb shell <perintah>.");
        if (command.isEmpty()) throw new Exception("Masukkan perintah shell setelah `adb shell`.");
        if (!adbUsb.open(device)) throw new Exception("Gagal membuka koneksi ADB USB.");
        String output = adbUsb.runShell(command, null);
        return output.isEmpty() ? "(Tidak ada output)" : output;
    }

    private String deviceSummary(UsbDevice device, String state) {
        if (device == null) return "List of devices attached\n\n";
        return "List of devices attached\n" + device.getDeviceName() + "\t" + state + "\n";
    }

    private File copyImageToCache(Uri uri) throws Exception {
        File out = new File(getCacheDir(), "cmd_image.img");
        InputStream input = getContentResolver().openInputStream(uri);
        if (input == null) throw new Exception("Tidak dapat membaca file yang dipilih.");
        FileOutputStream output = new FileOutputStream(out);
        try {
            byte[] buffer = new byte[65536];
            int read;
            while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
        } finally {
            input.close();
            output.close();
        }
        if (out.length() == 0) {
            out.delete();
            throw new Exception("File image kosong.");
        }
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

    private void appendOutput(final String message) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                tvOutput.append(message + "\n");
            }
        });
    }

    @Override
    protected void onDestroy() {
        unregisterReceiver(usbReceiver);
        fastbootUsb.close();
        adbUsb.close();
        super.onDestroy();
    }
}
