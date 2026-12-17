package com.storynook.pack;

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/** Pure helpers for offering the bundled resource pack: its fingerprint, file name and web address. */
public final class PackOffer {
    private PackOffer() {}

    /** SHA-1 of the stream as 40 lower-case hex digits (the fingerprint the game checks a pack by). */
    public static String sha1Hex(InputStream in) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-1");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
        byte[] buffer = new byte[8192];
        int n;
        while ((n = in.read(buffer)) != -1) digest.update(buffer, 0, n);
        StringBuilder hex = new StringBuilder(40);
        for (byte b : digest.digest()) hex.append(String.format("%02x", b));
        return hex.toString();
    }

    public static byte[] hexToBytes(String hex) {
        byte[] out = new byte[hex.length() / 2];
        for (int i = 0; i < out.length; i++) out[i] = (byte) Integer.parseInt(hex.substring(2 * i, 2 * i + 2), 16);
        return out;
    }

    /** The name the pack is handed out under. It changes with the pack, so clients fetch a new pack. */
    public static String fileName(String sha1) {
        return "storynook-" + sha1.substring(0, Math.min(12, sha1.length())) + ".zip";
    }

    /** Where the pack of a released plugin version is published. */
    public static final String RELEASES = "https://github.com/StoryNook/Accident-Prone-1.21.4/releases/download/";
    public static final String RELEASE_FILE = "StoryNook-resource-pack.zip";

    /** The published pack for a plugin version ("1.2.5" gives .../v1.2.5/StoryNook-resource-pack.zip); null without a version. */
    public static String releaseUrl(String version) {
        if (version == null) return null;
        String v = version.trim();
        if (v.isEmpty() || !v.matches("[0-9A-Za-z.+_-]+")) return null;
        return RELEASES + "v" + v + "/" + RELEASE_FILE;
    }

    /**
     * A bare host name or address from what a client or an owner typed: no port, no trailing dot,
     * nothing after a NUL (mod loaders add text there). Null when nothing usable is left.
     */
    public static String cleanHost(String raw) {
        if (raw == null) return null;
        String h = raw;
        int nul = h.indexOf('\0');
        if (nul >= 0) h = h.substring(0, nul);
        h = h.trim();
        if (h.startsWith("[")) {
            int end = h.indexOf(']');
            if (end < 0) return null;
            h = h.substring(1, end);
        } else if (h.indexOf(':') >= 0 && h.indexOf(':') == h.lastIndexOf(':')) {
            h = h.substring(0, h.indexOf(':'));
        }
        while (h.endsWith(".")) h = h.substring(0, h.length() - 1);
        for (int i = 0; i < h.length(); i++) {
            char c = h.charAt(i);
            boolean ok = Character.isLetterOrDigit(c) || c == '.' || c == '-' || c == ':' || c == '_';
            if (!ok) return null;
        }
        return h.isEmpty() ? null : h.toLowerCase(Locale.ROOT);
    }

    /**
     * Where this player downloads the pack. A web address set by the owner wins; otherwise the
     * plugin's own port on the owner's public host, or else on the address the player connected to.
     * Null when there is no usable address.
     */
    public static String url(String configuredUrl, String publicHost, String clientHost, int port, String sha1) {
        if (configuredUrl != null && !configuredUrl.trim().isEmpty()) return configuredUrl.trim();
        String host = cleanHost(publicHost);
        if (host == null) host = cleanHost(clientHost);
        if (host == null) return null;
        if (host.indexOf(':') >= 0) host = "[" + host + "]";
        return "http://" + host + ":" + port + "/" + fileName(sha1);
    }
}
