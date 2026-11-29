package com.pyjavabridge.client.runtime;

import com.pyjavabridge.client.PjbClientMod;

import javax.sound.sampled.*;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

public final class AudioPlaybackManager {
    private final java.util.Map<String, AudioStream> audioStreams = new ConcurrentHashMap<>();

    public AudioPlaybackManager() {
    }

    public boolean startAudioStream(String streamId, int sampleRate, int channels) {
        if (streamId == null || streamId.isBlank()) return false;
        AudioStream s = new AudioStream(sampleRate <= 0 ? 48000 : sampleRate, channels <= 0 ? 2 : channels);
        AudioStream existing = audioStreams.putIfAbsent(streamId, s);
        if (existing != null) return false;
        try {
            s.start();
            return true;
        } catch (Throwable t) {
            audioStreams.remove(streamId, s);
            try { s.stop(); } catch (Throwable ignored) {}
            try { PjbClientMod.LOGGER.warn("Failed to start audio stream {}: {}", streamId, t.getMessage()); } catch (Throwable ignored) {}
            return false;
        }
    }

    public boolean stopAudioStream(String streamId) {
        AudioStream s = audioStreams.remove(streamId);
        if (s == null) return false;
        s.stop();
        return true;
    }

    public boolean pushAudioStreamChunk(String streamId, byte[] data) {
        AudioStream s = audioStreams.get(streamId);
        if (s == null) return false;
        return s.pushChunk(data);
    }

    public boolean setAudioStreamVolume(String streamId, float volume) {
        AudioStream s = audioStreams.get(streamId);
        if (s == null) return false;
        s.setVolume(volume);
        return true;
    }

    public boolean pauseAudioStream(String streamId) {
        AudioStream s = audioStreams.get(streamId);
        if (s == null) return false;
        s.setPaused(true);
        return true;
    }

    public boolean resumeAudioStream(String streamId) {
        AudioStream s = audioStreams.get(streamId);
        if (s == null) return false;
        s.setPaused(false);
        return true;
    }

    private static final class AudioStream {
        private final int sampleRate;
        private final int channels;
        private final java.util.concurrent.BlockingQueue<byte[]> queue = new java.util.concurrent.LinkedBlockingQueue<>(512);
        private volatile boolean running = false;
        private Thread thread = null;
        private SourceDataLine line = null;
        private volatile float volume = 1.0f;
        private volatile boolean paused = false;

        AudioStream(int sampleRate, int channels) {
            this.sampleRate = Math.max(8000, sampleRate);
            this.channels = Math.max(1, Math.min(2, channels));
        }

        void start() {
            if (running) return;
            running = true;
            thread = new Thread(() -> {
                AudioFormat format = new AudioFormat((float) sampleRate, 16, channels, true, false);
                DataLine.Info info = new DataLine.Info(SourceDataLine.class, format);
                try {
                    line = (SourceDataLine) javax.sound.sampled.AudioSystem.getLine(info);
                    int buf = Math.max(4096, (sampleRate * channels * 2) / 10);
                    line.open(format, buf);
                    line.start();
                    while (running) {
                        if (paused) {
                            try {
                                Thread.sleep(20L);
                            } catch (InterruptedException ie) {
                                Thread.currentThread().interrupt();
                                break;
                            }
                            continue;
                        }

                        byte[] chunk;
                        try {
                            chunk = queue.poll(200, TimeUnit.MILLISECONDS);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            break;
                        }

                        if (chunk == null) continue;
                        if (chunk.length == 0) break; // sentinel: stop
                        try {
                            byte[] out = chunk;
                            if (volume != 1.0f) {
                                out = applyVolume(chunk, volume);
                            }
                            line.write(out, 0, out.length);
                        } catch (Throwable ignored) {}
                    }
                } catch (Throwable t) {
                    try { PjbClientMod.LOGGER.warn("AudioStream failed: {}", t.getMessage()); } catch (Throwable ignored) {}
                } finally {
                    running = false;
                    try { if (line != null) { line.drain(); line.stop(); line.close(); } } catch (Throwable ignored) {}
                }
            }, "pjb-audio-stream");
            thread.setDaemon(true);
            thread.setUncaughtExceptionHandler((t, e) ->
                PjbClientMod.LOGGER.error("Audio stream thread crashed", e)
            );
            thread.start();
        }

        boolean pushChunk(byte[] data) {
            if (!running) return false;
            if (data == null) return true;
            if (queue.offer(data)) {
                return true;
            }

            // Under sustained backpressure, drop the oldest buffered
            // chunk so new audio can keep latency bounded.
            queue.poll();
            return queue.offer(data);
        }

        void stop() {
            running = false;
            queue.offer(new byte[0]);
            try {
                if (thread != null) {
                    thread.join(500);
                    if (thread.isAlive()) {
                        thread.interrupt();
                        thread.join(200);
                    }
                }
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }

        void setVolume(float v) {
            this.volume = Math.max(0.0f, Math.min(4.0f, v));
        }

        void setPaused(boolean p) {
            this.paused = p;
        }

        private static byte[] applyVolume(byte[] chunk, float vol) {
            byte[] out = new byte[chunk.length];
            for (int i = 0; i + 1 < chunk.length; i += 2) {
                int lo = chunk[i] & 0xFF;
                int hi = chunk[i + 1];
                int sample = (hi << 8) | lo;
                short s = (short) sample;
                int scaled = (int) Math.round(s * vol);
                if (scaled > Short.MAX_VALUE) scaled = Short.MAX_VALUE;
                if (scaled < Short.MIN_VALUE) scaled = Short.MIN_VALUE;
                out[i] = (byte) (scaled & 0xFF);
                out[i + 1] = (byte) ((scaled >> 8) & 0xFF);
            }
            if ((chunk.length & 1) != 0) out[chunk.length - 1] = chunk[chunk.length - 1];
            return out;
        }
    }
}
