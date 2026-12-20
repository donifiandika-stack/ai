package com.dt17.miunlock;

import android.util.Base64;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

public class XiaomiUnlockApi {

    private static final String DEFAULT_IV = "0102030405060708";
    private static final String CLIENT_VERSION = "5.5.224.55";
    private static final String SID = "miui_unlocktool_client";
    private String userId;
    private String passToken;
    private String deviceId;
    private String pcId;

    private String ssecurity;
    private String serviceToken;
    private String slhKey;
    private String phKey;

    public interface LogCallback {
        void onLog(String msg);
    }

    public static String getHostForRegion(String region) {
        switch (region.toLowerCase(Locale.US)) {
            case "india": return "https://in-unlock.update.intl.miui.com";
            case "china": return "https://unlock.update.miui.com";
            case "russia": return "https://ru-unlock.update.intl.miui.com";
            case "europe": return "https://eu-unlock.update.intl.miui.com";
            case "global":
            default: return "https://unlock.update.intl.miui.com";
        }
    }

    public void parseLoginData(String hexData) throws Exception {
        byte[] raw = hexToBytes(hexData.trim());
        String jsonStr = new String(raw, "UTF-8");
        JSONObject json = new JSONObject(jsonStr);

        this.passToken = json.getString("passToken");
        this.userId = json.getString("userId");
        this.deviceId = json.optString("deviceId", "");
        if (this.deviceId == null || this.deviceId.isEmpty()) {
            this.deviceId = "wb_" + UUID.randomUUID().toString();
        }
        this.pcId = md5Hex(this.deviceId);
    }

    public String requestUnlockToken(String region, String product, String deviceToken, LogCallback log) throws Exception {
        String host = getHostForRegion(region);
        log.onLog("Login akun Xiaomi (UID: " + userId + ")...");
        loginUnlockApi();

        try {
            log.onLog("Mengecek status akun (userinfo)...");
            Map<String, String> ppUser = new LinkedHashMap<>();
            ppUser.put("clientId", "1");
            ppUser.put("clientVersion", CLIENT_VERSION);
            ppUser.put("language", "en");
            ppUser.put("pcId", pcId);
            ppUser.put("region", "");
            ppUser.put("uid", userId);

            Map<String, String> paramsUser = new LinkedHashMap<>();
            paramsUser.put("data", Base64.encodeToString(new JSONObject(ppUser).toString(3).getBytes("UTF-8"), Base64.NO_WRAP));
            paramsUser.put("nonce", fetchNonce(host));
            paramsUser.put("sid", SID);
            execUnlockRequest(host, "/api/v3/unlock/userinfo", paramsUser);

            log.onLog("Mengecek kapabilitas perangkat (device/clear)...");
            Map<String, String> ppClear = new LinkedHashMap<>();
            ppClear.put("clientId", "1");
            ppClear.put("clientVersion", CLIENT_VERSION);
            ppClear.put("language", "en");
            ppClear.put("pcId", pcId);
            ppClear.put("product", product);
            ppClear.put("region", "");

            Map<String, String> paramsClear = new LinkedHashMap<>();
            paramsClear.put("appId", "1");
            paramsClear.put("data", Base64.encodeToString(new JSONObject(ppClear).toString(3).getBytes("UTF-8"), Base64.NO_WRAP));
            paramsClear.put("nonce", fetchNonce(host));
            paramsClear.put("sid", SID);
            execUnlockRequest(host, "/api/v2/unlock/device/clear", paramsClear);
        } catch (Exception e) {
            log.onLog("Info pre-check: " + e.getMessage());
        }

        log.onLog("Meminta unlock token ke server (" + region + ")...");
        JSONObject deviceInfo = new JSONObject();
        deviceInfo.put("boardVersion", "");
        deviceInfo.put("deviceName", "");
        deviceInfo.put("product", product);
        deviceInfo.put("socId", "");

        JSONObject ppUnlock = new JSONObject();
        ppUnlock.put("clientId", "2");
        ppUnlock.put("clientVersion", CLIENT_VERSION);
        ppUnlock.put("deviceInfo", deviceInfo);
        ppUnlock.put("deviceToken", deviceToken);
        ppUnlock.put("language", "en");
        ppUnlock.put("operate", "unlock");
        ppUnlock.put("pcId", pcId);
        ppUnlock.put("region", "");
        ppUnlock.put("uid", userId);

        Map<String, String> paramsUnlock = new LinkedHashMap<>();
        paramsUnlock.put("appId", "1");
        paramsUnlock.put("data", Base64.encodeToString(ppUnlock.toString(3).getBytes("UTF-8"), Base64.NO_WRAP));
        paramsUnlock.put("nonce", fetchNonce(host));
        paramsUnlock.put("sid", SID);

        String respStr = execUnlockRequest(host, "/api/v3/ahaUnlock", paramsUnlock);
        JSONObject resJson = new JSONObject(respStr);
        int code = resJson.optInt("code", -100);
        String descEN = resJson.optString("descEN", "");
        String encryptData = resJson.optString("encryptData", null);

        if (code != 0 && (encryptData == null || encryptData.trim().isEmpty())) {
            String meaning = getErrorMeaning(code, resJson);
            throw new Exception("Server Error " + code + ":\n" + meaning + "\n(" + descEN + ")");
        }

        return encryptData;
    }

    private void loginUnlockApi() throws Exception {
        String urlStr = "https://account.xiaomi.com/pass/serviceLogin?sid=unlockApi&_json=true&passive=true&hidden=false";
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod("GET");
        conn.setRequestProperty("Cookie", "passToken=" + passToken + "; userId=" + userId + "; deviceId=" + deviceId);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(15000);

        String body = readStream(conn.getInputStream());
        int idx = body.indexOf('{');
        if (idx < 0) throw new Exception("Gagal membaca JSON serviceLogin");

        JSONObject json = new JSONObject(body.substring(idx));
        this.ssecurity = json.getString("ssecurity");
        String nonce = new BigDecimal(json.get("nonce").toString()).toPlainString();
        String location = json.getString("location");

        String clientSign = URLEncoder.encode(sha1Base64("nonce=" + nonce + "&" + ssecurity), "UTF-8");
        String signedLoc = location + "&clientSign=" + clientSign;

        HttpURLConnection conn2 = (HttpURLConnection) new URL(signedLoc).openConnection();
        conn2.setInstanceFollowRedirects(false);
        conn2.setRequestMethod("GET");
        conn2.connect();

        Map<String, String> cookies = new HashMap<>();
        Map<String, List<String>> headers = conn2.getHeaderFields();
        for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
            if (entry.getKey() != null && entry.getKey().equalsIgnoreCase("Set-Cookie")) {
                for (String c : entry.getValue()) {
                    String[] parts = c.split(";")[0].split("=", 2);
                    if (parts.length == 2) cookies.put(parts[0].trim(), parts[1].trim());
                }
            }
        }

        this.serviceToken = cookies.get("serviceToken");
        this.slhKey = cookies.get("unlockApi_slh");
        this.phKey = cookies.get("unlockApi_ph");

        if (this.serviceToken == null) {
            throw new Exception("Gagal mendapatkan serviceToken (cek kembali kode DATA)");
        }
    }

    private String fetchNonce(String host) throws Exception {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("r", randomWord(16).toLowerCase(Locale.US));
        params.put("sid", SID);
        String resp = execUnlockRequest(host, "/api/v2/nonce", params);
        JSONObject obj = new JSONObject(resp);
        if (obj.getInt("code") != 0) {
            throw new Exception("Gagal mengambil nonce, code: " + obj.getInt("code"));
        }
        return obj.getString("nonce");
    }

    private String execUnlockRequest(String host, String path, Map<String, String> rawParams) throws Exception {
        TreeMap<String, String> sorted = new TreeMap<>(rawParams);
        String hmacSign = signHmac(hexToBytes(BuildConfig.XIAOMI_HMAC_KEY_HEX), "POST", path, buildQueryString(sorted, false));
        sorted.put("sign", hmacSign);

        TreeMap<String, String> encrypted = new TreeMap<>();
        for (Map.Entry<String, String> e : sorted.entrySet()) {
            encrypted.put(e.getKey(), aesEncrypt(e.getValue(), ssecurity));
        }

        String shaSign = signSha1(ssecurity, "POST", path, buildQueryString(encrypted, false));
        encrypted.put("signature", shaSign);

        String postBody = buildQueryString(encrypted, true);
        HttpURLConnection conn = (HttpURLConnection) new URL(host + path).openConnection();
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setRequestProperty("User-Agent", "XiaomiPCSuite");
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");

        StringBuilder cookieHeader = new StringBuilder();
        cookieHeader.append("serviceToken=").append(serviceToken).append("; userId=").append(userId);
        if (slhKey != null) cookieHeader.append("; unlockApi_slh=").append(slhKey);
        if (phKey != null) cookieHeader.append("; unlockApi_ph=").append(phKey);
        conn.setRequestProperty("Cookie", cookieHeader.toString());

        OutputStream os = null;
        try {
            os = conn.getOutputStream();
            os.write(postBody.getBytes("UTF-8"));
        } finally {
            if (os != null) os.close();
        }

        int code = conn.getResponseCode();
        InputStream is = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
        String respBody = readStream(is);
        if (code < 200 || code >= 300) {
            throw new Exception("HTTP " + code + ": " + respBody);
        }

        String decrypted = aesDecrypt(respBody, ssecurity);
        try {
            byte[] decoded = Base64.decode(decrypted, Base64.DEFAULT);
            return new String(decoded, "UTF-8");
        } catch (Throwable t) {
            return decrypted;
        }
    }

    private static String buildQueryString(Map<String, String> map, boolean urlEncode) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : map.entrySet()) {
            if (sb.length() > 0) sb.append('&');
            sb.append(e.getKey()).append('=');
            sb.append(urlEncode ? URLEncoder.encode(e.getValue(), "UTF-8") : e.getValue());
        }
        return sb.toString();
    }

    private static String aesEncrypt(String data, String base64Key) throws Exception {
        byte[] keyBytes = Base64.decode(base64Key, Base64.DEFAULT);
        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(keyBytes, "AES"),
					new IvParameterSpec(DEFAULT_IV.getBytes("ISO-8859-1")));
        byte[] out = cipher.doFinal(data.getBytes("UTF-8"));
        return Base64.encodeToString(out, Base64.NO_WRAP);
    }

    private static String aesDecrypt(String base64Data, String base64Key) throws Exception {
        byte[] keyBytes = Base64.decode(base64Key, Base64.DEFAULT);
        byte[] dataBytes = Base64.decode(base64Data, Base64.DEFAULT);
        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(keyBytes, "AES"),
					new IvParameterSpec(DEFAULT_IV.getBytes("ISO-8859-1")));
        return new String(cipher.doFinal(dataBytes), "UTF-8");
    }

    private static String signHmac(byte[] key, String method, String path, String query) throws Exception {
        String msg = method + "\n" + path + "\n" + query;
        Mac mac = Mac.getInstance("HmacSHA1");
        mac.init(new SecretKeySpec(key, "HmacSHA1"));
        byte[] raw = mac.doFinal(msg.getBytes("UTF-8"));
        StringBuilder hex = new StringBuilder();
        for (byte b : raw) hex.append(String.format("%02x", b));
        return hex.toString();
    }

    private static String signSha1(String key, String method, String path, String query) throws Exception {
        return sha1Base64(method + "&" + path + "&" + query + "&" + key);
    }

    private static String sha1Base64(String input) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-1");
        byte[] digest = md.digest(input.getBytes("UTF-8"));
        return Base64.encodeToString(digest, Base64.NO_WRAP);
    }

    private static String md5Hex(String input) throws Exception {
        MessageDigest md = MessageDigest.getInstance("MD5");
        byte[] digest = md.digest(input.getBytes("UTF-8"));
        StringBuilder sb = new StringBuilder();
        for (byte b : digest) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    public static byte[] hexToBytes(String hex) {
        int len = hex.length();
        byte[] out = new byte[len / 2];
        for (int i = 0; i < len; i += 2) {
            out[i / 2] = (byte) ((Character.digit(hex.charAt(i), 16) << 4)
				+ Character.digit(hex.charAt(i + 1), 16));
        }
        return out;
    }

    private static String randomWord(int len) {
        String chars = "abcdefghijklmnopqrstuvwxyz0123456789";
        Random r = new Random();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < len; i++) sb.append(chars.charAt(r.nextInt(chars.length())));
        return sb.toString();
    }

    private static String readStream(InputStream is) throws Exception {
        if (is == null) return "";
        BufferedReader br = new BufferedReader(new InputStreamReader(is, "UTF-8"));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = br.readLine()) != null) sb.append(line);
        br.close();
        return sb.toString();
    }

    private static String getErrorMeaning(int code, JSONObject obj) {
        switch (code) {
            case 10000: return "Parameter error (token atau product tidak valid)";
            case 10001: return "Signature verification failed";
            case 10002: return "Terlalu banyak percobaan dari IP yang sama";
            case 10003: return "Internal server error Xiaomi";
            case 10004: return "Request kedaluwarsa";
            case 10005: return "Invalid Nonce request";
            case 20030: return "Akun baru saja meng-unlock perangkat lain (tunggu 30 hari)";
            case 20031: return "Perangkat belum terikat (bind) ke akun di Opsi Pengembang > Status Mi Unlock";
            case 20033: return "Skor akun terlalu rendah atau diblokir";
            case 20034: return "Akun ini tidak bisa meng-unlock perangkat ini";
            case 20036:
                try {
                    int hours = obj.getJSONObject("data").getInt("waitHour");
                    return "Harus menunggu " + (hours / 24) + " hari " + (hours % 24) + " jam lagi";
                } catch (Exception e) {
                    return "Masih dalam masa tunggu (waitHour)";
                }
            case 20037: return "Batas kuota unlock akun tercapai";
            case 20041: return "Akun Xiaomi belum ditautkan dengan nomor HP";
            default: return "Unknown error: " + code;
        }
    }
}
