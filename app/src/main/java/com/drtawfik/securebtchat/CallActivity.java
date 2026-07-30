package com.drtawfik.securebtchat;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.WindowManager;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

/**
 * Full-screen call UI. Reflects the service call state: outgoing (ringing),
 * incoming (answer/decline), or active (in-call timer + hang up).
 */
public class CallActivity extends AppCompatActivity implements BluetoothChatService.CallListener {

    public static final String EXTRA_INCOMING = "incoming";

    private TextView txtName, txtStatus, txtTimer, txtDetails, lblMute, lblSpeaker;
    private ImageButton btnAnswer, btnHangup, btnMute, btnSpeaker;
    private android.view.View callControls;
    private android.media.AudioManager audioManager;
    private boolean muted = false;
    private boolean speakerOn = false;
    private long callStart = 0;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (callStart > 0) {
                long s = (System.currentTimeMillis() - callStart) / 1000;
                txtTimer.setText(String.format("%02d:%02d", s / 60, s % 60));
                ui.postDelayed(this, 500);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        setContentView(R.layout.activity_call);

        txtName = findViewById(R.id.txtCallName);
        txtStatus = findViewById(R.id.txtCallStatus);
        txtTimer = findViewById(R.id.txtCallTimer);
        txtDetails = findViewById(R.id.txtCallDetails);
        btnAnswer = findViewById(R.id.btnAnswer);
        btnHangup = findViewById(R.id.btnHangup);
        btnMute = findViewById(R.id.btnMute);
        btnSpeaker = findViewById(R.id.btnSpeaker);
        lblMute = findViewById(R.id.lblMute);
        lblSpeaker = findViewById(R.id.lblSpeaker);
        callControls = findViewById(R.id.callControls);

        audioManager = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);

        String code = BluetoothChatService.get().getCallSafetyCode();
        String transport = getString(BluetoothChatService.get().isWifiMode()
                ? R.string.section_wifi : R.string.section_bluetooth);
        txtDetails.setText(getString(R.string.call_details, transport, code));

        btnMute.setOnClickListener(v -> {
            muted = !muted;
            BluetoothChatService.get().setMicMuted(muted);
            btnMute.setImageResource(muted ? R.drawable.ic_mic_off : R.drawable.ic_mic);
            lblMute.setText(muted ? R.string.call_unmute : R.string.call_mute);
        });
        btnSpeaker.setOnClickListener(v -> {
            speakerOn = !speakerOn;
            if (audioManager != null) audioManager.setSpeakerphoneOn(speakerOn);
            btnSpeaker.setAlpha(speakerOn ? 1f : 0.6f);
        });

        btnAnswer.setOnClickListener(v -> {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this,
                        new String[]{Manifest.permission.RECORD_AUDIO}, 1);
                return;
            }
            BluetoothChatService.get().answerCall();
        });
        btnHangup.setOnClickListener(v -> {
            BluetoothChatService.get().hangUp();
            finish();
        });

        render(BluetoothChatService.get().getCallState(),
                BluetoothChatService.get().getCallPeerName());
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            BluetoothChatService.get().answerCall();
        }
    }

    @Override
    public void onCallStateChanged(int state, String peerName) {
        render(state, peerName);
    }

    private void render(int state, String peerName) {
        txtName.setText(peerName != null && !peerName.isEmpty() ? peerName : getString(R.string.call_peer));
        switch (state) {
            case BluetoothChatService.CALL_OUTGOING:
                txtStatus.setText(R.string.call_ringing);
                btnAnswer.setVisibility(android.view.View.GONE);
                txtTimer.setText("");
                break;
            case BluetoothChatService.CALL_INCOMING:
                txtStatus.setText(R.string.call_incoming);
                btnAnswer.setVisibility(android.view.View.VISIBLE);
                txtTimer.setText("");
                break;
            case BluetoothChatService.CALL_ACTIVE:
                txtStatus.setText(R.string.call_connected);
                btnAnswer.setVisibility(android.view.View.GONE);
                callControls.setVisibility(android.view.View.VISIBLE);
                if (audioManager != null) {
                    audioManager.setMode(android.media.AudioManager.MODE_IN_COMMUNICATION);
                }
                if (callStart == 0) {
                    callStart = System.currentTimeMillis();
                    ui.post(ticker);
                }
                break;
            default:
                finish();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        BluetoothChatService.get().setCallListener(this);
        if (BluetoothChatService.get().getCallState() == BluetoothChatService.CALL_IDLE) finish();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        callStart = 0;
        ui.removeCallbacks(ticker);
        if (audioManager != null) {
            audioManager.setSpeakerphoneOn(false);
            audioManager.setMode(android.media.AudioManager.MODE_NORMAL);
        }
        if (BluetoothChatService.get().getCallListener() == this) {
            BluetoothChatService.get().setCallListener(null);
        }
    }
}
