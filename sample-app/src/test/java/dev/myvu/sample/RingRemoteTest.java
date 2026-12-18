package dev.myvu.sample;

import static org.junit.Assert.assertArrayEquals;

import org.junit.Test;

public class RingRemoteTest {
    @Test
    public void touchDisableFrameMatchesR08Protocol() {
        assertArrayEquals(new byte[] {
                0x3b, 0x01, 0x00, 0x01, 0x00,
                0x00, 0x00, 0x00, 0x00, 0x00,
                0x00, 0x00, 0x00, 0x00, 0x00, 0x3d
        }, RingRemote.frame(0x3b, 1, 0, 1, 0));
    }

    @Test
    public void touchEnableFrameKeepsExistingChecksum() {
        assertArrayEquals(new byte[] {
                0x3b, 0x01, 0x00, 0x01, 0x01,
                0x00, 0x00, 0x00, 0x00, 0x00,
                0x00, 0x00, 0x00, 0x00, 0x00, 0x3e
        }, RingRemote.frame(0x3b, 1, 0, 1, 1));
    }
}
