package com.drtawfik.securebtchat;

import android.os.Bundle;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;

/** Passcode gate shown on launch when an app lock is set. */
public class LockActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_lock);

        EditText input = findViewById(R.id.editPasscode);
        MaterialButton btnUnlock = findViewById(R.id.btnUnlock);
        TextView error = findViewById(R.id.txtError);

        Runnable attempt = () -> {
            String code = input.getText().toString();
            if (LockManager.checkAppLock(this, code)) {
                finish();
            } else {
                error.setVisibility(android.view.View.VISIBLE);
                input.setText("");
            }
        };

        btnUnlock.setOnClickListener(v -> attempt.run());
        input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_GO) {
                attempt.run();
                return true;
            }
            return false;
        });
    }

    @Override
    public void onBackPressed() {
        // Don't let Back bypass the lock — send the user to the home screen instead.
        moveTaskToBack(true);
    }
}
