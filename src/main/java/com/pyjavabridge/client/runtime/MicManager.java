package com.pyjavabridge.client.runtime;

import com.pyjavabridge.client.PjbClientMod;

import javax.sound.sampled.*;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class MicManager {
    private final ClientRuntime runtime;
    private final Map<String, MicrophoneCapture> microphoneCaptures = new ConcurrentHashMap<>();
    private volatile boolean microphoneMuted = false;
    private final Map<String, Integer> micLevelSubscribers = new ConcurrentHashMap<>();
    private final Map<String, Long> micLevelLastEmitAt = new ConcurrentHashMap<>();

    // VAD config
    private volatile boolean vadEnabled = false;
    private volatile double vadThreshold = 0.02;
    private volatile int vadMinSpeechMs = 200;

    public MicManager(ClientRuntime runtime) {
        this.runtime = runtime;
    }

    public boolean startMicrophone(String streamId, int sampleRate, int channels, int chunkSize) {
        if (streamId == null || streamId.isBlank()) return false;
        MicrophoneCapture c = new MicrophoneCapture(streamId, sampleRate <= 0 ? 16000 : sampleRate, Math.max(1, channels), Math.max(128, chunkSize));
        MicrophoneCapture existing = microphoneCaptures.putIfAbsent(streamId, c);
        if (existing != null) return false;
        try {
            c.start();

            Map<String, Object> ctrl = new LinkedHashMap<>();
            ctrl.put("cmd", "start");
            ctrl.put("stream_id", streamId);
            ctrl.put("sample_rate", c.sampleRate);
            ctrl.put("channels", c.channels);
            runtime.enqueueOutbound(Map.of("channel", "microphone_control", "payload", ctrl));

            return true;
        } catch (Throwable t) {
            microphoneCaptures.remove(streamId, c);
            try { c.stop(); } catch (Throwable ignored) {}
            PjbClientMod.LOGGER.warn("Failed to start microphone {}: {}", streamId, t.getMessage());
            return false;
        }
    }

    public boolean stopMicrophone(String streamId) {
        MicrophoneCapture c = microphoneCaptures.remove(streamId);
        if (c == null) return false;
        c.stop();
        Map<String, Object> ctrl = new LinkedHashMap<>();
        ctrl.put("cmd", "stop");
        ctrl.put("stream_id", streamId);
        runtime.enqueueOutbound(Map.of("channel", "microphone_control", "payload", ctrl));
        return true;
    }

    public void setMicrophoneMuted(boolean muted) { this.microphoneMuted = muted; }
    public boolean isMicrophoneMuted() { return this.microphoneMuted; }

    public boolean subscribeMicrophoneLevel(String streamId, int intervalMs) {
        if (streamId == null || streamId.isBlank()) return false;
        micLevelSubscribers.put(streamId, Math.max(10, intervalMs));
        micLevelLastEmitAt.putIfAbsent(streamId, 0L);
        return true;
    }

    public boolean unsubscribeMicrophoneLevel(String streamId) {
        if (streamId == null || streamId.isBlank()) return false;
        boolean removed = micLevelSubscribers.remove(streamId) != null;
        micLevelLastEmitAt.remove(streamId);
        return removed;
    }

    public Map<String, Object> getMicrophoneState() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("running", !microphoneCaptures.isEmpty());
        out.put("muted", microphoneMuted);
        if (!microphoneCaptures.isEmpty()) {
            MicrophoneCapture c = microphoneCaptures.values().iterator().next();
            out.put("stream_id", c.streamId);
            out.put("sample_rate", c.sampleRate);
            out.put("channels", c.channels);
        }
        return out;
    }

    public void setVadConfig(boolean enabled, double threshold, int minSpeechMs) {
        this.vadEnabled = enabled;
        this.vadThreshold = Math.max(0.0, Math.min(1.0, threshold));
        this.vadMinSpeechMs = Math.max(0, minSpeechMs);
    }

    public boolean isVadEnabled() { return this.vadEnabled; }
    public double vadThreshold() { return this.vadThreshold; }
    public int vadMinSpeechMs() { return this.vadMinSpeechMs; }

    private final class MicrophoneCapture {
        final String streamId;
        final int sampleRate;
        final int channels;
        final int chunkSize;
        private volatile boolean running = false;
        private Thread thread = null;
        private TargetDataLine line = null;
        // VAD runtime state for this capture
        private boolean vadSpeechActive = false;
        private boolean vadInSpeech = false;
        private long vadSpeechStartMs = 0L;

        MicrophoneCapture(String streamId, int sampleRate, int channels, int chunkSize) {
            this.streamId = streamId;
            this.sampleRate = Math.max(8000, sampleRate);
            this.channels = Math.max(1, Math.min(2, channels));
            this.chunkSize = Math.max(128, chunkSize);
        }

        void start() {
            if (running) return;
            AudioFormat format = new AudioFormat((float) sampleRate, 16, channels, true, false);
            DataLine.Info info = new DataLine.Info(TargetDataLine.class, format);
            try {
                line = (TargetDataLine) AudioSystem.getLine(info);
                int buf = Math.max(4096, (sampleRate * channels * 2) / 4);
                line.open(format, buf);
                line.start();
            } catch (Throwable t) {
                try { if (line != null) { line.close(); } } catch (Throwable ignored) {}
                try { PjbClientMod.LOGGER.warn("Failed to initialize microphone line for {}: {}", streamId, t.getMessage()); } catch (Throwable ignored) {}
                throw new RuntimeException("Failed to open microphone line: " + t.getMessage(), t);
            }

            running = true;
            thread = new Thread(() -> {
                try {
                    byte[] buffer = new byte[chunkSize];
                    while (running) {
                        int n = line.read(buffer, 0, buffer.length);
                        if (n <= 0) continue;
                        byte[] out = buffer;
                        if (n != buffer.length) {
                            out = new byte[n];
                            System.arraycopy(buffer, 0, out, 0, n);
                        }

                        // Compute RMS over 16-bit little-endian samples
                        int samples = n / 2;
                        double sumSq = 0.0;
                        for (int i = 0; i + 1 < n; i += 2) {
                            int lo = buffer[i] & 0xFF;
                            int hi = buffer[i + 1];
                            int sample = (hi << 8) | lo;
                            short s = (short) sample;
                            double v = (double) s;
                            sumSq += v * v;
                        }
                        double rms = 0.0;
                        if (samples > 0) rms = Math.sqrt(sumSq / samples) / 32768.0;
                        double db = rms <= 0.0 ? -100.0 : 20.0 * Math.log10(rms);

                        // Determine whether to send chunk based on VAD and mute
                        boolean shouldSend = false;
                        if (isVadEnabled()) {
                            long now = System.currentTimeMillis();
                            boolean voiceNow = rms >= vadThreshold();
                            if (voiceNow) {
                                if (!vadSpeechActive) {
                                    vadSpeechActive = true;
                                    vadSpeechStartMs = now;
                                }
                                if (now - vadSpeechStartMs >= vadMinSpeechMs()) {
                                    shouldSend = true;
                                }
                            } else {
                                if (vadSpeechActive) {
                                    vadSpeechActive = false;
                                    vadSpeechStartMs = 0L;
                                }
                                shouldSend = false;
                            }

                            // emit VAD start/stop events when state changes
                            if (shouldSend != vadInSpeech) {
                                Map<String, Object> ev = new LinkedHashMap<>();
                                ev.put("stream_id", streamId);
                                ev.put("event", shouldSend ? "start" : "stop");
                                runtime.enqueueOutbound(Map.of("channel", "microphone_vad", "payload", ev));
                                vadInSpeech = shouldSend;
                            }
                        } else {
                            shouldSend = true;
                        }

                        if (shouldSend && !microphoneMuted) {
                            Map<String, Object> payload = new LinkedHashMap<>();
                            payload.put("stream_id", streamId);
                            payload.put("data_b64", java.util.Base64.getEncoder().encodeToString(out));
                            runtime.enqueueOutbound(Map.of("channel", "microphone_chunk", "payload", payload));
                        }

                        // Emit level events for subscribers at requested interval
                        Integer interval = micLevelSubscribers.get(streamId);
                        if (interval != null) {
                            long now = System.currentTimeMillis();
                            final boolean[] shouldEmit = new boolean[] {false};
                            micLevelLastEmitAt.compute(streamId, (k, old) -> {
                                long previous = old == null ? 0L : old;
                                if (now - previous >= interval) {
                                    shouldEmit[0] = true;
                                    return now;
                                }
                                return previous;
                            });
                            if (shouldEmit[0]) {
                                Map<String, Object> lvl = new LinkedHashMap<>();
                                lvl.put("stream_id", streamId);
                                lvl.put("rms", rms);
                                lvl.put("db", db);
                                runtime.enqueueOutbound(Map.of("channel", "microphone_level", "payload", lvl));
                            }
                        }
                    }
                } catch (Throwable t) {
                    if (running) {
                        try { PjbClientMod.LOGGER.warn("MicrophoneCapture failed: {}", t.getMessage()); } catch (Throwable ignored) {}
                    }
                } finally {
                    try { if (line != null) { line.stop(); line.close(); } } catch (Throwable ignored) {}
                }
            }, "pjb-mic-capture");
            thread.setDaemon(true);
            thread.start();
        }

        void stop() {
            running = false;
            try { if (line != null) { line.stop(); line.close(); } } catch (Throwable ignored) {}
            try {
                if (thread != null) {
                    thread.join(1000);
                    if (thread.isAlive()) {
                        PjbClientMod.LOGGER.warn("Microphone thread {} did not terminate within timeout", streamId);
                        thread.interrupt();
                    }
                }
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
