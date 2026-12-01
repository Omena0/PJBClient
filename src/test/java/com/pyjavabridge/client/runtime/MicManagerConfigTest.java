package com.pyjavabridge.client.runtime;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MicManagerConfigTest {
    @Test
    void vadConfigIsClampedToValidRanges() {
        MicManager mic = new MicManager(null);
        mic.setVadConfig(true, 5.0, -3);
        assertTrue(mic.isVadEnabled());
        assertEquals(1.0, mic.vadThreshold());
        assertEquals(0, mic.vadMinSpeechMs());
    }

    @Test
    void blankStreamIdsAreRejectedForLevelSubscriptions() {
        MicManager mic = new MicManager(null);
        assertFalse(mic.subscribeMicrophoneLevel("", 250));
        assertFalse(mic.subscribeMicrophoneLevel(null, 250));
        assertTrue(mic.subscribeMicrophoneLevel("mic-1", 1));
        assertTrue(mic.unsubscribeMicrophoneLevel("mic-1"));
        assertFalse(mic.unsubscribeMicrophoneLevel("mic-1"));
    }

    @Test
    void stateReportsIdleWithoutCaptures() {
        MicManager mic = new MicManager(null);
        mic.setMicrophoneMuted(true);
        assertEquals(false, mic.getMicrophoneState().get("running"));
        assertEquals(true, mic.getMicrophoneState().get("muted"));
    }
}
