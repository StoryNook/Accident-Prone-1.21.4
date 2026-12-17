package com.storynook.pack;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.ByteArrayInputStream;
import org.junit.jupiter.api.Test;

public class PackOfferTest {
    private static final String SHA = "a9993e364706816aba3e25717850c26c9cd0d89d";

    @Test
    public void fingerprintOfKnownBytes() throws Exception {
        assertEquals(SHA, PackOffer.sha1Hex(new ByteArrayInputStream("abc".getBytes("UTF-8"))));
        assertArrayEquals(new byte[] {(byte) 0xa9, (byte) 0x99, 0x3e}, java.util.Arrays.copyOf(PackOffer.hexToBytes(SHA), 3));
    }

    @Test
    public void fileNameFollowsThePack() {
        assertEquals("storynook-a9993e364706.zip", PackOffer.fileName(SHA));
    }

    @Test
    public void hostsAreCleaned() {
        assertEquals("play.example.com", PackOffer.cleanHost("Play.Example.com:25565"));
        assertEquals("play.example.com", PackOffer.cleanHost("play.example.com."));
        assertEquals("play.example.com", PackOffer.cleanHost("play.example.com\0FML3\0"));
        assertEquals("192.168.1.5", PackOffer.cleanHost(" 192.168.1.5 "));
        assertEquals("fe80::1", PackOffer.cleanHost("[fe80::1]:25565"));
        assertNull(PackOffer.cleanHost(null));
        assertNull(PackOffer.cleanHost("  "));
        assertNull(PackOffer.cleanHost("evil.com/path"));
    }

    @Test
    public void addressUsesTheOwnersChoiceFirst() {
        assertEquals("https://cdn.example.com/p.zip", PackOffer.url(" https://cdn.example.com/p.zip ", "a.com", "b.com", 8163, SHA));
        assertEquals("http://a.com:8163/storynook-a9993e364706.zip", PackOffer.url("", "a.com", "b.com", 8163, SHA));
        assertEquals("http://b.com:8163/storynook-a9993e364706.zip", PackOffer.url(null, "", "b.com:25565", 8163, SHA));
        assertEquals("http://[fe80::1]:9000/storynook-a9993e364706.zip", PackOffer.url("", "", "[fe80::1]:25565", 9000, SHA));
        assertNull(PackOffer.url("", "", null, 8163, SHA));
    }

    @Test
    public void publishedPackFollowsThePluginVersion() {
        assertEquals("https://github.com/StoryNook/Accident-Prone-1.21.4/releases/download/v1.2.5/StoryNook-resource-pack.zip",
                PackOffer.releaseUrl("1.2.5"));
        assertNull(PackOffer.releaseUrl(null));
        assertNull(PackOffer.releaseUrl(" "));
        assertNull(PackOffer.releaseUrl("1.2/../x"));
    }
}
