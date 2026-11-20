package com.glucovista.app;

import java.security.MessageDigest;

public final class Hash {
    private Hash() {}

    /** SHA-256 en hexadecimal minúsculo. */
    public static String sha256Hex(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest((s == null ? "" : s).getBytes("UTF-8"));
            StringBuilder b = new StringBuilder(64);
            for (byte x : d) {
                b.append(Character.forDigit((x >> 4) & 0xF, 16));
                b.append(Character.forDigit(x & 0xF, 16));
            }
            return b.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
