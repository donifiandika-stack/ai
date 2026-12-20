package com.dt17.miunlock;

import android.content.Context;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;

import javax.crypto.Cipher;

public class AdbUsb {

    public interface LogCallback {
        void onLog(String msg);
    }

    private static final int A_CNXN = 0x4e584e43;
    private static final int A_AUTH = 0x48545541;
    private static final int A_OPEN = 0x4e45504f;
    private static final int A_OKAY = 0x59414b4f;
    private static final int A_CLSE = 0x45534c43;
    private static final int A_WRTE = 0x45545257;

    private static final int AUTH_TOKEN = 1;
    private static final int AUTH_SIGNATURE = 2;
    private static final int AUTH_RSAPUBLICKEY = 3;

    private static final int ADB_VERSION = 0x01000000;
    private static final int ADB_MAX_DATA = 4096;

    private final Context context;
    private final UsbManager usbManager;
    private UsbDeviceConnection connection;
    private UsbInterface usbInterface;
    private UsbEndpoint epIn;
    private UsbEndpoint epOut;
    private int nextLocalId = 1;
    private boolean connected = false;

    public AdbUsb(Context context, UsbManager usbManager) {
        this.context = context;
        this.usbManager = usbManager;
    }

    public UsbDevice findAdbDevice() {
        for (UsbDevice device : usbManager.getDeviceList().values()) {
            for (int i = 0; i < device.getInterfaceCount(); i++) {
                UsbInterface intf = device.getInterface(i);
                // ADB interface: Class 0xFF, SubClass 0x42, Protocol 0x01
                if (intf.getInterfaceClass() == 0xFF &&
                    intf.getInterfaceSubclass() == 0x42 &&
                    intf.getInterfaceProtocol() == 0x01) {
                    return device;
                }
            }
        }
        return null;
    }

    public boolean open(UsbDevice device) {
        close();
        for (int i = 0; i < device.getInterfaceCount(); i++) {
            UsbInterface intf = device.getInterface(i);
            if (intf.getInterfaceClass() == 0xFF &&
                intf.getInterfaceSubclass() == 0x42 &&
                intf.getInterfaceProtocol() == 0x01) {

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
                        this.connected = false;
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public void close() {
        connected = false;
        if (connection != null) {
            if (usbInterface != null) connection.releaseInterface(usbInterface);
            connection.close();
            connection = null;
        }
    }

    private void ensureHandshake(LogCallback cb) throws Exception {
        if (connected) return;

        KeyPair keyPair = getOrCreateKeyPair();
        byte[] banner = "host::dt17-otg\0".getBytes("US-ASCII");
        sendPacket(A_CNXN, ADB_VERSION, ADB_MAX_DATA, banner);

        boolean sentSignature = false;
        long deadline = System.currentTimeMillis() + 30000;

        while (System.currentTimeMillis() < deadline) {
            AdbPacket pkt = readPacket(15000);
            if (pkt == null) continue;

            if (pkt.cmd == A_CNXN) {
                connected = true;
                return;
            } else if (pkt.cmd == A_AUTH && pkt.arg0 == AUTH_TOKEN) {
                if (!sentSignature) {
                    byte[] sig = signAdbToken(pkt.data, keyPair.getPrivate());
                    sendPacket(A_AUTH, AUTH_SIGNATURE, 0, sig);
                    sentSignature = true;
                } else {
                    if (cb != null) cb.onLog("Setujui pop-up 'Izinkan Debugging USB' di layar HP target...");
                    byte[] pubKeyPayload = encodeAdbPublicKey((RSAPublicKey) keyPair.getPublic());
                    sendPacket(A_AUTH, AUTH_RSAPUBLICKEY, 0, pubKeyPayload);
                }
            }
        }
        throw new Exception("Timeout menunggu izin Debugging USB dari HP target.");
    }

    public void rebootToBootloader(LogCallback cb) throws Exception {
        reboot("bootloader", cb);
    }

    public void reboot(String target, LogCallback cb) throws Exception {
        if (cb != null) cb.onLog("Menghubungkan ADB...");
        ensureHandshake(cb);
        int localId = nextLocalId++;
        String service = "reboot:" + (target == null ? "" : target);
        byte[] dst = (service + "\0").getBytes("US-ASCII");
        sendPacket(A_OPEN, localId, 0, dst);
        if (cb != null) cb.onLog("Perintah ADB reboot" +
            (target == null || target.trim().isEmpty() ? "" : " " + target) + " berhasil dikirim.");
    }

    public String runShell(String command, LogCallback cb) throws Exception {
        ensureHandshake(cb);

        int localId = nextLocalId++;
        int remoteId = 0;
        byte[] dst = ("shell:" + command + "\0").getBytes("UTF-8");
        sendPacket(A_OPEN, localId, 0, dst);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        long lastActivity = System.currentTimeMillis();

        while (System.currentTimeMillis() - lastActivity < 20000) {
            AdbPacket pkt = readPacket(5000);
            if (pkt == null) continue;
            if (pkt.arg1 != localId) continue;

            lastActivity = System.currentTimeMillis();

            if (pkt.cmd == A_OKAY) {
                if (remoteId == 0) remoteId = pkt.arg0;
            } else if (pkt.cmd == A_WRTE) {
                if (remoteId == 0) remoteId = pkt.arg0;
                if (pkt.data != null && pkt.data.length > 0) {
                    out.write(pkt.data);
                }
                sendPacket(A_OKAY, localId, remoteId, null);
            } else if (pkt.cmd == A_CLSE) {
                sendPacket(A_CLSE, localId, pkt.arg0, null);
                break;
            }
        }
        return new String(out.toByteArray(), "UTF-8");
    }

    private void sendPacket(int cmd, int arg0, int arg1, byte[] data) throws Exception {
        int len = data != null ? data.length : 0;
        int checksum = 0;
        if (data != null) {
            for (byte b : data) checksum += (b & 0xFF);
        }

        ByteBuffer hdr = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        hdr.putInt(cmd);
        hdr.putInt(arg0);
        hdr.putInt(arg1);
        hdr.putInt(len);
        hdr.putInt(checksum);
        hdr.putInt(cmd ^ 0xFFFFFFFF);

        byte[] hdrBytes = hdr.array();
        int sent = connection.bulkTransfer(epOut, hdrBytes, hdrBytes.length, 5000);
        if (sent < 0) throw new Exception("Gagal mengirim header ADB.");

        if (len > 0) {
            int offset = 0;
            while (offset < len) {
                int chunk = Math.min(16384, len - offset);
                byte[] part = Arrays.copyOfRange(data, offset, offset + chunk);
                int s = connection.bulkTransfer(epOut, part, chunk, 5000);
                if (s < 0) throw new Exception("Gagal mengirim payload ADB.");
                offset += s;
            }
        }
    }

    private AdbPacket readPacket(int timeoutMs) throws Exception {
        byte[] hdrBytes = new byte[24];
        int read = connection.bulkTransfer(epIn, hdrBytes, 24, timeoutMs);
        if (read < 24) return null;

        ByteBuffer hdr = ByteBuffer.wrap(hdrBytes).order(ByteOrder.LITTLE_ENDIAN);
        int cmd = hdr.getInt();
        int arg0 = hdr.getInt();
        int arg1 = hdr.getInt();
        int len = hdr.getInt();
        hdr.getInt(); // checksum
        int magic = hdr.getInt();

        if (magic != (cmd ^ 0xFFFFFFFF)) return null;

        byte[] data = new byte[len];
        int offset = 0;
        while (offset < len) {
            byte[] buf = new byte[Math.min(16384, len - offset)];
            int r = connection.bulkTransfer(epIn, buf, buf.length, timeoutMs);
            if (r <= 0) break;
            System.arraycopy(buf, 0, data, offset, r);
            offset += r;
        }
        return new AdbPacket(cmd, arg0, arg1, data);
    }

    private static class AdbPacket {
        final int cmd, arg0, arg1;
        final byte[] data;

        AdbPacket(int cmd, int arg0, int arg1, byte[] data) {
            this.cmd = cmd;
            this.arg0 = arg0;
            this.arg1 = arg1;
            this.data = data;
        }
    }

    private KeyPair getOrCreateKeyPair() throws Exception {
        File privFile = new File(context.getFilesDir(), "adb_priv.key");
        File pubFile = new File(context.getFilesDir(), "adb_pub.key");

        if (privFile.exists() && pubFile.exists()) {
            byte[] privBytes = readFileBytes(privFile);
            byte[] pubBytes = readFileBytes(pubFile);
            KeyFactory kf = KeyFactory.getInstance("RSA");
            return new KeyPair(
				kf.generatePublic(new X509EncodedKeySpec(pubBytes)),
				kf.generatePrivate(new PKCS8EncodedKeySpec(privBytes))
            );
        }

        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        KeyPair kp = kpg.generateKeyPair();
        writeFileBytes(privFile, kp.getPrivate().getEncoded());
        writeFileBytes(pubFile, kp.getPublic().getEncoded());
        return kp;
    }

    private byte[] signAdbToken(byte[] token, PrivateKey privKey) throws Exception {
        byte[] sha1Prefix = new byte[]{
			0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e,
			0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14
        };
        byte[] payload = new byte[sha1Prefix.length + token.length];
        System.arraycopy(sha1Prefix, 0, payload, 0, sha1Prefix.length);
        System.arraycopy(token, 0, payload, sha1Prefix.length, token.length);

        Cipher c = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        c.init(Cipher.ENCRYPT_MODE, privKey);
        return c.doFinal(payload);
    }

    private byte[] encodeAdbPublicKey(RSAPublicKey pubKey) throws Exception {
        int keyWords = 64; // 2048-bit
        BigInteger r32 = BigInteger.ZERO.setBit(32);
        BigInteger n = pubKey.getModulus();
        BigInteger r = BigInteger.ZERO.setBit(keyWords * 32);
        BigInteger rr = r.modPow(BigInteger.valueOf(2), n);
        BigInteger rem = n.remainder(r32);
        BigInteger n0inv = rem.modInverse(r32).negate().and(r32.subtract(BigInteger.ONE));

        ByteBuffer buf = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN);
        buf.putInt(keyWords);
        buf.putInt(n0inv.intValue());

        BigInteger curN = n;
        for (int i = 0; i < keyWords; i++) {
            buf.putInt(curN.remainder(r32).intValue());
            curN = curN.divide(r32);
        }
        BigInteger curRR = rr;
        for (int i = 0; i < keyWords; i++) {
            buf.putInt(curRR.remainder(r32).intValue());
            curRR = curRR.divide(r32);
        }
        buf.putInt(pubKey.getPublicExponent().intValue());

        String b64 = Base64.encodeToString(buf.array(), Base64.NO_WRAP);
        return (b64 + " dt17@otg\0").getBytes("US-ASCII");
    }

    private byte[] readFileBytes(File f) throws Exception {
        FileInputStream fis = new FileInputStream(f);
        byte[] data = new byte[(int) f.length()];
        try {
            int off = 0;
            while (off < data.length) {
                int r = fis.read(data, off, data.length - off);
                if (r < 0) break;
                off += r;
            }
        } finally {
            fis.close();
        }
        return data;
    }

    private void writeFileBytes(File f, byte[] data) throws Exception {
        FileOutputStream fos = new FileOutputStream(f);
        try {
            fos.write(data);
        } finally {
            fos.close();
        }
    }
}
