package com.dt17.miunlock;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

public class FastbootFlasher {

    public interface FlashCallback {
        void onLog(String message);
        void onProgress(String status);
    }

    public static class ScriptOption {
        public final File scriptFile;
        public final String label;

        public ScriptOption(File scriptFile, String label) {
            this.scriptFile = scriptFile;
            this.label = label;
        }
    }

    // Hanya 3 opsi aman tanpa lock bootloader (flash_all_lock.sh diblokir)
    public static List<ScriptOption> getSafeScripts(File romDir) {
        Map<String, String> allowed = new LinkedHashMap<String, String>();
        allowed.put("flash_all.sh", "Clean All (Hapus Data, Tanpa Lock Bootloader)");
        allowed.put("flash_all_except_data_storage.sh", "Save User Data (Simpan Data & Internal, Tanpa Lock)");
        allowed.put("flash_all_except_storage.sh", "Keep Storage Only (Simpan Internal, Tanpa Lock)");

        List<ScriptOption> list = new ArrayList<ScriptOption>();
        if (romDir == null || !romDir.isDirectory()) return list;

        for (Map.Entry<String, String> entry : allowed.entrySet()) {
            File f = new File(romDir, entry.getKey());
            if (f.exists() && f.isFile()) {
                list.add(new ScriptOption(f, entry.getValue()));
            }
        }
        return list;
    }

    public static boolean isValidRomDir(File dir) {
        if (dir == null || !dir.isDirectory()) return false;
        File imagesDir = new File(dir, "images");
        return imagesDir.exists() && imagesDir.isDirectory() && !getSafeScripts(dir).isEmpty();
    }

    public static File resolveRomInput(File inputFile, FlashCallback cb) throws Exception {
        if (inputFile == null || !inputFile.exists()) {
            throw new Exception("Path ROM tidak ditemukan: " + (inputFile != null ? inputFile.getAbsolutePath() : "null"));
        }
        if (inputFile.isDirectory()) {
            if (!isValidRomDir(inputFile)) {
                throw new Exception("Folder tidak valid. Pastikan berisi folder 'images' dan file flash_all*.sh");
            }
            return inputFile;
        }

        String name = inputFile.getName().toLowerCase();
        if (!name.endsWith(".tgz") && !name.endsWith(".tar.gz")) {
            throw new Exception("Format tidak didukung. Pilih folder ROM atau file .tgz");
        }

        String baseName = inputFile.getName().replaceAll("(?i)\\.(tgz|tar\\.gz)$", "");
        File outDir = new File(inputFile.getParentFile(), baseName + "_extracted");
        if (isValidRomDir(outDir)) {
            cb.onLog("Menggunakan folder hasil ekstrak yang sudah ada: " + outDir.getName());
            return outDir;
        }

        cb.onLog("Mengekstrak " + inputFile.getName() + " (proses ini memakan waktu beberapa menit)...");
        extractTgz(inputFile, outDir, cb);

        if (!isValidRomDir(outDir)) {
            throw new Exception("Arsip .tgz selesai diekstrak tetapi tidak berisi struktur Fastboot ROM yang valid.");
        }
        cb.onLog("Ekstrak ROM selesai: " + outDir.getAbsolutePath());
        return outDir;
    }

    private static void extractTgz(File tgzFile, File destDir, FlashCallback cb) throws Exception {
        if (!destDir.exists() && !destDir.mkdirs()) {
            throw new Exception("Gagal membuat folder tujuan ekstrak: " + destDir.getAbsolutePath());
        }

        InputStream fis = new BufferedInputStream(new FileInputStream(tgzFile), 65536);
        GZIPInputStream gzis = new GZIPInputStream(fis, 65536);
        byte[] header = new byte[512];
        byte[] buffer = new byte[65536];

        try {
            while (true) {
                int bytesRead = readFully(gzis, header, 0, 512);
                if (bytesRead < 512 || isZeroBlock(header)) {
                    break;
                }

                String rawName = extractTarString(header, 0, 100);
                String prefix = extractTarString(header, 345, 155);
                if (!prefix.isEmpty()) {
                    rawName = prefix + "/" + rawName;
                }

                long fileSize = parseOctal(header, 124, 12);
                byte typeFlag = header[156];

                String cleanPath = stripRootFolder(rawName);

                if (cleanPath != null && !cleanPath.isEmpty()) {
                    File target = new File(destDir, cleanPath);
                    String canonicalDest = destDir.getCanonicalPath();
                    String canonicalTarget = target.getCanonicalPath();
                    if (!canonicalTarget.startsWith(canonicalDest + File.separator) && !canonicalTarget.equals(canonicalDest)) {
                        throw new Exception("Path traversal terdeteksi pada arsip: " + rawName);
                    }

                    if (typeFlag == '5' || rawName.endsWith("/")) {
                        target.mkdirs();
                    } else if (typeFlag == '0' || typeFlag == 0) {
                        File parent = target.getParentFile();
                        if (parent != null && !parent.exists()) parent.mkdirs();

                        cb.onProgress("Ekstrak: " + target.getName() + " (" + (fileSize / (1024 * 1024)) + " MB)");
                        BufferedOutputStream bos = new BufferedOutputStream(new FileOutputStream(target), 65536);
                        long remaining = fileSize;
                        try {
                            while (remaining > 0) {
                                int toRead = (int) Math.min(buffer.length, remaining);
                                int n = gzis.read(buffer, 0, toRead);
                                if (n < 0) throw new Exception("EOF tak terduga saat ekstrak " + target.getName());
                                bos.write(buffer, 0, n);
                                remaining -= n;
                            }
                        } finally {
                            bos.close();
                        }

                        long padding = (512 - (fileSize % 512)) % 512;
                        skipFully(gzis, padding);
                        continue;
                    }
                }

                long totalSkip = fileSize + ((512 - (fileSize % 512)) % 512);
                skipFully(gzis, totalSkip);
            }
        } finally {
            gzis.close();
        }
    }

    public static void executeScript(FastbootUsb fastboot, File scriptFile, final FlashCallback cb) throws Exception {
        File romDir = scriptFile.getParentFile();
        List<String> commands = new ArrayList<String>();

        BufferedReader reader = new BufferedReader(new FileReader(scriptFile));
        try {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                if (line.contains("fastboot ")) {
                    commands.add(line);
                }
            }
        } finally {
            reader.close();
        }

        if (commands.isEmpty()) {
            throw new Exception("Tidak ada perintah fastboot ditemukan di " + scriptFile.getName());
        }

        cb.onLog("Memulai flashing (" + commands.size() + " langkah) menggunakan " + scriptFile.getName() + "...");

        for (int i = 0; i < commands.size(); i++) {
            String rawCmd = commands.get(i);
            final String stepPrefix = "[" + (i + 1) + "/" + commands.size() + "] ";

            String cleaned = rawCmd
				.replace("$*", "")
				.replace("`dirname $0`/", "")
				.replace("$(dirname $0)/", "")
				.trim();

            String[] tokens = cleaned.split("\\s+");
            if (tokens.length < 2) continue;

            int fbIdx = -1;
            for (int t = 0; t < tokens.length; t++) {
                if (tokens[t].endsWith("fastboot")) {
                    fbIdx = t;
                    break;
                }
            }
            if (fbIdx == -1 || fbIdx + 1 >= tokens.length) continue;

            String action = tokens[fbIdx + 1];

            if ("getvar".equals(action) && fbIdx + 2 < tokens.length) {
                String varName = tokens[fbIdx + 2];
                cb.onProgress(stepPrefix + "Cek variabel: " + varName);
                String val = fastboot.sendCommand("getvar:" + varName);
                cb.onLog(stepPrefix + "getvar " + varName + " -> " + val.trim());

                if (rawCmd.contains("grep") && rawCmd.contains("missmatching image and device")) {
                    int grepIdx = rawCmd.indexOf("grep");
                    String afterGrep = rawCmd.substring(grepIdx);
                    int q1 = afterGrep.indexOf('"');
                    int q2 = q1 >= 0 ? afterGrep.indexOf('"', q1 + 1) : -1;
                    if (q1 >= 0 && q2 > q1) {
                        String expected = afterGrep.substring(q1 + 1, q2).replace("^", "").replace("$", "");
                        if (!val.trim().contains(expected)) {
                            throw new Exception("Mismatching image and device! HP: " + val.trim() + ", ROM: " + expected);
                        }
                    }
                }

            } else if ("erase".equals(action) && fbIdx + 2 < tokens.length) {
                String partition = tokens[fbIdx + 2];
                cb.onProgress(stepPrefix + "Menghapus partisi: " + partition);
                String res = fastboot.sendCommand("erase:" + partition);
                cb.onLog(stepPrefix + "erase " + partition + " -> OK (" + res.trim() + ")");

            } else if ("flash".equals(action) && fbIdx + 3 < tokens.length) {
                final String partition = tokens[fbIdx + 2];
                String relImgPath = tokens[fbIdx + 3];
                File imgFile = new File(romDir, relImgPath);

                if (!imgFile.exists()) {
                    throw new Exception("File image tidak ditemukan: " + relImgPath);
                }

                cb.onLog(stepPrefix + "Flashing " + partition + " (" + imgFile.getName() + ")...");
                String res = fastboot.flashFile(partition, imgFile, new FastbootUsb.TransferCallback() {
						@Override
						public void onTransferProgress(long sentBytes, long totalBytes) {
							int pct = totalBytes > 0 ? (int) ((sentBytes * 100L) / totalBytes) : 100;
							cb.onProgress(stepPrefix + "Kirim " + partition + ": " + pct + "% (" + (sentBytes / (1024 * 1024)) + "/" + (totalBytes / (1024 * 1024)) + " MB)");
						}
					});
                cb.onLog(stepPrefix + "flash " + partition + " -> OK (" + res.trim() + ")");

            } else if ("oem".equals(action) && fbIdx + 2 < tokens.length) {
                StringBuilder oemCmd = new StringBuilder("oem");
                for (int k = fbIdx + 2; k < tokens.length; k++) {
                    if (tokens[k].equals("||") || tokens[k].equals("&&") || tokens[k].equals(";")) break;
                    if (tokens[k].equalsIgnoreCase("lock")) {
                        throw new Exception("Perintah 'oem lock' diblokir demi keamanan perangkat!");
                    }
                    oemCmd.append(" ").append(tokens[k]);
                }
                cb.onProgress(stepPrefix + "Menjalankan: " + oemCmd);
                String res = fastboot.sendCommand(oemCmd.toString());
                cb.onLog(stepPrefix + oemCmd + " -> " + res.trim());

            } else if ("set_active".equals(action) && fbIdx + 2 < tokens.length) {
                String slot = tokens[fbIdx + 2];
                cb.onProgress(stepPrefix + "Set active slot: " + slot);
                String res = fastboot.sendCommand("set_active:" + slot);
                cb.onLog(stepPrefix + "set_active " + slot + " -> " + res.trim());

            } else if ("reboot".equals(action)) {
                String target = (fbIdx + 2 < tokens.length && !tokens[fbIdx + 2].startsWith("|") && !tokens[fbIdx + 2].startsWith("&"))
					? "reboot-" + tokens[fbIdx + 2] : "reboot";
                cb.onProgress(stepPrefix + "Reboot perangkat...");
                String res = fastboot.sendCommand(target);
                cb.onLog(stepPrefix + target + " -> " + res.trim());
            }
        }
    }

    private static String stripRootFolder(String path) {
        String norm = path.replace('\\', '/');
        while (norm.startsWith("./")) norm = norm.substring(2);
        while (norm.startsWith("/")) norm = norm.substring(1);
        int slash = norm.indexOf('/');
        if (slash < 0 || slash == norm.length() - 1) return null;
        return norm.substring(slash + 1);
    }

    private static int readFully(InputStream in, byte[] buf, int off, int len) throws Exception {
        int total = 0;
        while (total < len) {
            int n = in.read(buf, off + total, len - total);
            if (n < 0) break;
            total += n;
        }
        return total;
    }

    private static void skipFully(InputStream in, long bytes) throws Exception {
        long remaining = bytes;
        byte[] skipBuf = new byte[8192];
        while (remaining > 0) {
            long skipped = in.skip(remaining);
            if (skipped <= 0) {
                int n = in.read(skipBuf, 0, (int) Math.min(skipBuf.length, remaining));
                if (n < 0) break;
                remaining -= n;
            } else {
                remaining -= skipped;
            }
        }
    }

    private static boolean isZeroBlock(byte[] block) {
        for (byte b : block) {
            if (b != 0) return false;
        }
        return true;
    }

    private static String extractTarString(byte[] buf, int offset, int length) {
        int end = offset;
        int max = offset + length;
        while (end < max && buf[end] != 0) {
            end++;
        }
        return new String(buf, offset, end - offset).trim();
    }

    private static long parseOctal(byte[] buf, int offset, int length) {
        long result = 0;
        int end = offset + length;
        for (int i = offset; i < end; i++) {
            byte b = buf[i];
            if (b == 0 || b == ' ') continue;
            if (b >= '0' && b <= '7') {
                result = (result << 3) + (b - '0');
            }
        }
        return result;
    }
}
