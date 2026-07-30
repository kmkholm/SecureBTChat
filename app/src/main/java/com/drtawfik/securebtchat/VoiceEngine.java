package com.drtawfik.securebtchat;

import android.annotation.SuppressLint;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;

/**
 * Real-time voice capture and playback for an active call.
 *
 * Captures 16 kHz mono PCM from the mic, hands each frame to a sink that
 * encrypts and sends it, and plays decrypted frames received from the peer.
 * Audio never leaves the device unencrypted — the sink is the encrypted
 * per-peer channel.
 */
@SuppressLint("MissingPermission")
public class VoiceEngine {

    public interface Sink {
        void onFrame(byte[] pcm);
    }

    private static final int SAMPLE_RATE = 16000;
    private static final int FRAME_BYTES = 640; // 20 ms @ 16 kHz mono 16-bit

    private final Sink sink;
    private AudioRecord record;
    private AudioTrack track;
    private volatile boolean running = false;
    private volatile boolean muted = false;
    private Thread captureThread;

    public void setMuted(boolean m) {
        muted = m;
    }

    public VoiceEngine(Sink sink) {
        this.sink = sink;
    }

    public void start() {
        int inMin = AudioRecord.getMinBufferSize(SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        int outMin = AudioTrack.getMinBufferSize(SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);

        record = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                Math.max(inMin, FRAME_BYTES * 4));

        track = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setSampleRate(SAMPLE_RATE)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build())
                .setBufferSizeInBytes(Math.max(outMin, FRAME_BYTES * 8))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build();

        running = true;
        try {
            track.play();
            record.startRecording();
        } catch (Exception e) {
            stop();
            return;
        }

        captureThread = new Thread(() -> {
            byte[] buf = new byte[FRAME_BYTES];
            while (running) {
                int n = record.read(buf, 0, buf.length);
                if (n > 0 && running && !muted) {
                    byte[] frame = n == buf.length ? buf.clone() : java.util.Arrays.copyOf(buf, n);
                    sink.onFrame(frame);
                }
            }
        }, "voice-capture");
        captureThread.setPriority(Thread.MAX_PRIORITY);
        captureThread.start();
    }

    /** Play a decrypted PCM frame from the peer. */
    public void play(byte[] pcm) {
        AudioTrack t = track;
        if (t != null && running) {
            try {
                t.write(pcm, 0, pcm.length);
            } catch (Exception ignored) {
            }
        }
    }

    public void stop() {
        running = false;
        if (captureThread != null) {
            try {
                captureThread.join(200);
            } catch (InterruptedException ignored) {
            }
            captureThread = null;
        }
        if (record != null) {
            try {
                record.stop();
            } catch (Exception ignored) {
            }
            try {
                record.release();
            } catch (Exception ignored) {
            }
            record = null;
        }
        if (track != null) {
            try {
                track.stop();
            } catch (Exception ignored) {
            }
            try {
                track.release();
            } catch (Exception ignored) {
            }
            track = null;
        }
    }
}
