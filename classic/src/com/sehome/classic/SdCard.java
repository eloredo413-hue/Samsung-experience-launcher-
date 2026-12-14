package com.sehome.classic;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;

/** Makes an empty FAT32 SD card image, like the SDK's mksdcard tool. The file is sparse. */
final class SdCard {
    static final int[] SIZES_MB = {64, 128, 256, 512, 1024, 2048};

    static void create(File f, int megabytes) throws IOException {
        final int bps = 512;
        long totalSec = (long) megabytes * 1024 * 1024 / bps;
        int spc = megabytes <= 256 ? 1 : megabytes <= 1024 ? 4 : 8;
        final int reserved = 32, fats = 2;
        long tmp1 = totalSec - reserved;
        long tmp2 = (256L * spc + fats) / 2;
        long fatSz = (tmp1 + tmp2 - 1) / tmp2;
        long dataStart = reserved + fats * fatSz;
        long clusters = (totalSec - dataStart) / spc;

        f.getParentFile().mkdirs();
        RandomAccessFile r = new RandomAccessFile(f, "rw");
        try {
            r.setLength(0);
            r.setLength(totalSec * bps);

            byte[] bs = new byte[bps];
            bs[0] = (byte) 0xEB; bs[1] = 0x58; bs[2] = (byte) 0x90;
            put(bs, 3, "MSWIN4.1");
            le16(bs, 11, bps);
            bs[13] = (byte) spc;
            le16(bs, 14, reserved);
            bs[16] = (byte) fats;
            bs[21] = (byte) 0xF8;
            le16(bs, 24, 63);
            le16(bs, 26, 255);
            le32(bs, 32, totalSec);
            le32(bs, 36, fatSz);
            le32(bs, 44, 2);       // root directory cluster
            le16(bs, 48, 1);       // FSInfo sector
            le16(bs, 50, 6);       // backup boot sector
            bs[64] = (byte) 0x80;
            bs[66] = 0x29;
            le32(bs, 67, (int) (System.currentTimeMillis() / 1000));
            put(bs, 71, "SDCARD     ");
            put(bs, 82, "FAT32   ");
            bs[510] = 0x55; bs[511] = (byte) 0xAA;

            byte[] fsi = new byte[bps];
            le32(fsi, 0, 0x41615252);
            le32(fsi, 484, 0x61417272);
            le32(fsi, 488, clusters - 1);
            le32(fsi, 492, 3);
            fsi[510] = 0x55; fsi[511] = (byte) 0xAA;

            write(r, 0, bs);
            write(r, 1, fsi);
            write(r, 6, bs);
            write(r, 7, fsi);

            byte[] fat = new byte[12];
            le32(fat, 0, 0x0FFFFFF8);
            le32(fat, 4, 0x0FFFFFFF);
            le32(fat, 8, 0x0FFFFFFF); // root directory: end of chain
            for (int i = 0; i < fats; i++) {
                r.seek((reserved + i * fatSz) * bps);
                r.write(fat);
            }
            // Root directory with a volume label entry.
            byte[] root = new byte[32];
            put(root, 0, "SDCARD     ");
            root[11] = 0x08;
            r.seek(dataStart * bps);
            r.write(root);
        } finally {
            r.close();
        }
    }

    private static void write(RandomAccessFile r, long sector, byte[] b) throws IOException {
        r.seek(sector * 512);
        r.write(b);
    }

    private static void put(byte[] b, int o, String s) {
        for (int i = 0; i < s.length(); i++) b[o + i] = (byte) s.charAt(i);
    }

    private static void le16(byte[] b, int o, int v) { b[o] = (byte) v; b[o + 1] = (byte) (v >> 8); }

    private static void le32(byte[] b, int o, long v) {
        for (int i = 0; i < 4; i++) b[o + i] = (byte) (v >> (8 * i));
    }

    private SdCard() {}
}
