package com.dt17.miunlock;

import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.Arrays;

public class FastbootUsb {

    public interface TransferCallback {
        void onTransferProgress(long sentBytes, long totalBytes);
    }

    private final UsbManager usbManager;
    private UsbDeviceConnection connection;
    private UsbInterface usbInterface;
    private UsbEndpoint epIn;
    private UsbEndpoint epOut;

    public FastbootUsb(UsbManager usbManager) {
        this.usbManager = usbManager;
    }

    public UsbDevice findFastbootDevice() {
        for (UsbDevice device : usbManager.getDeviceList().values()) {
            for (int i = 0; i < device.getInterfaceCount(); i++) {
                UsbInterface intf = device.getInterface(i);
                if (intf.getInterfaceClass() == 0xFF &&
                    intf.getInterfaceSubclass() == 0x42 &&
                    intf.getInterfaceProtocol() == 0x03) {
                    return device;
                }
            }
        }
        return null;
    }

    public boolean open(UsbDevice device) {
        for (int i = 0; i < device.getInterfaceCount(); i++) {
            UsbInterface intf = device.getInterface(i);
            if (intf.getInterfaceClass() == 0xFF &&
                intf.getInterfaceSubclass() == 0x42 &&
                intf.getInterfaceProtocol() == 0x03) {

                UsbEndpoint in = null, out = null;
                for (int j = 0; j < intf.getEndpointCount(); j++) {
                    UsbEndpoint ep = intf.getEndpoint(j);
                    if (ep.getType() == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                        if (ep.getDirection() == UsbConstants.USB_DIR_IN) in = ep;
                        else out = ep;
                    }
                }
                if (in != null && out != null) {
                    UsbDeviceConnection conn = usbManager.openDevice(device);
                    if (conn != null && conn.claimInterface(intf, true)) {
                        this.connection = conn;
                        this.usbInterface = intf;
                        this.epIn = in;
                        this.epOut = out;
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public String sendCommand(String cmd) throws Exception {
        byte[] outBytes = cmd.getBytes("US-ASCII");
        int sent = connection.bulkTransfer(epOut, outBytes, outBytes.length, 5000);
        if (sent < 0) throw new Exception("Gagal mengirim perintah USB: " + cmd);

        StringBuilder infoBuilder = new StringBuilder();
        byte[] buf = new byte[256];

        while (true) {
            int read = connection.bulkTransfer(epIn, buf, buf.length, 120000);
            if (read < 4) throw new Exception("Timeout membaca balasan fastboot untuk: " + cmd);

            String resp = new String(buf, 0, read, "US-ASCII");
            String header = resp.substring(0, 4);
            String payload = resp.substring(4);

            if ("INFO".equals(header)) {
                infoBuilder.append(payload).append("\n");
            } else if ("OKAY".equals(header)) {
                return infoBuilder.length() > 0 ? infoBuilder.toString() + payload : payload;
            } else if ("DATA".equals(header)) {
                return "DATA:" + payload;
            } else if ("FAIL".equals(header)) {
                throw new Exception("Fastboot FAIL (" + cmd + "): " + payload);
            }
        }
    }

    public String stageData(byte[] data) throws Exception {
        String cmd = String.format("download:%08x", data.length);
        String resp = sendCommand(cmd);
        if (!resp.startsWith("DATA:")) {
            throw new Exception("Perangkat menolak download stage: " + resp);
        }

        int offset = 0;
        int chunkSize = 16384;
        while (offset < data.length) {
            int len = Math.min(chunkSize, data.length - offset);
            byte[] chunk = Arrays.copyOfRange(data, offset, offset + len);
            int sent = connection.bulkTransfer(epOut, chunk, len, 10000);
            if (sent < 0) throw new Exception("Gagal transfer data token pada offset " + offset);
            offset += sent;
        }

        byte[] buf = new byte[256];
        while (true) {
            int read = connection.bulkTransfer(epIn, buf, buf.length, 10000);
            if (read < 4) throw new Exception("Timeout konfirmasi stage");
            String finalResp = new String(buf, 0, read, "US-ASCII");
            if (finalResp.startsWith("OKAY")) return finalResp.substring(4);
            if (finalResp.startsWith("FAIL")) throw new Exception("Stage FAIL: " + finalResp.substring(4));
        }
    }

    public String flashFile(String partition, File imageFile, TransferCallback cb) throws Exception {
        long fileSize = imageFile.length();
        if (fileSize <= 0) {
            throw new Exception("File image kosong: " + imageFile.getName());
        }

        String dlCmd = String.format("download:%08x", fileSize);
        String resp = sendCommand(dlCmd);
        if (!resp.startsWith("DATA:")) {
            throw new Exception("Perangkat menolak download partisi " + partition + ": " + resp);
        }

        InputStream in = new BufferedInputStream(new FileInputStream(imageFile), 65536);
        byte[] buffer = new byte[16384];
        long totalSent = 0;
        long lastReport = 0;

        try {
            int read;
            while ((read = in.read(buffer)) != -1) {
                int offset = 0;
                while (offset < read) {
                    int toSend = read - offset;
                    byte[] packet = (offset == 0 && toSend == buffer.length)
						? buffer : Arrays.copyOfRange(buffer, offset, read);
                    int sent = connection.bulkTransfer(epOut, packet, toSend, 15000);
                    if (sent < 0) {
                        throw new Exception("Koneksi USB terputus saat mengirim " + partition + " di byte " + totalSent);
                    }
                    offset += sent;
                    totalSent += sent;
                }

                if (cb != null && (totalSent - lastReport >= 1048576 || totalSent == fileSize)) {
                    lastReport = totalSent;
                    cb.onTransferProgress(totalSent, fileSize);
                }
            }
        } finally {
            in.close();
        }

        byte[] statusBuf = new byte[256];
        while (true) {
            int r = connection.bulkTransfer(epIn, statusBuf, statusBuf.length, 30000);
            if (r < 4) throw new Exception("Timeout konfirmasi download " + partition);
            String dlStatus = new String(statusBuf, 0, r, "US-ASCII");
            if (dlStatus.startsWith("OKAY")) break;
            if (dlStatus.startsWith("FAIL")) throw new Exception("Download FAIL (" + partition + "): " + dlStatus.substring(4));
        }

        return sendCommand("flash:" + partition);
    }

    public void close() {
        if (connection != null) {
            if (usbInterface != null) connection.releaseInterface(usbInterface);
            connection.close();
            connection = null;
        }
    }
}
