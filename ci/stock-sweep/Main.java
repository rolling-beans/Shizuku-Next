package org.example.sweep;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;

public class Main extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        handle(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handle(intent);
    }

    private void handle(Intent intent) {
        if (intent.getBooleanExtra("exit", false)) {
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                finishAndRemoveTask();
                Process.killProcess(Process.myPid());
            }, 500);
        }
    }
}
