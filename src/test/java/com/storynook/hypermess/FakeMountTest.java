package com.storynook.hypermess;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import org.junit.jupiter.api.Test;

class FakeMountTest {
    @Test
    void packetBodyIsVarints() {
        // vehicle 5, two passengers 300 and 1: 300 = 0xAC 0x02 as a varint
        assertArrayEquals(new byte[] {5, 2, (byte) 0xAC, 2, 1}, FakeMount.body(5, new int[] {300, 1}));
        assertArrayEquals(new byte[] {(byte) 0x80, 1, 0}, FakeMount.body(128, new int[0]));
    }
}
