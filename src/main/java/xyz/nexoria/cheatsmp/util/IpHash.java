package xyz.nexoria.cheatsmp.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** One-way, salted hash of an address, so alt checks work without storing real IPs. */
public final class IpHash {
    private IpHash() {}

    public static String of(String salt, String address) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest((salt + ":" + address).getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < 16; i++) out.append(String.format("%02x", digest[i]));
            return out.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
