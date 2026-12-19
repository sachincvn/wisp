package com.chavan.wisp;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.view.Gravity;

/** Isolated, offline chat-shaped fixture. The only button changes a local count. */
public final class ApprovalFixture extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.BOTTOM);
        int padding = (int) (24 * getResources().getDisplayMetrics().density);
        layout.setPadding(padding, padding * 2, padding, padding * 2);
        TextView title = new TextView(this);
        title.setText("Wisp approval test\nOffline mock chat. No messages leave this fixture.");
        title.setTextSize(20);
        layout.addView(title, new LinearLayout.LayoutParams(-1, 0, 1));
        TextView count = new TextView(this);
        count.setTextSize(20);
        count.setText("Button presses: 0");
        layout.addView(count);
        EditText draft = new EditText(this);
        draft.setText("Test draft");
        layout.addView(draft);
        Button button = new Button(this);
        button.setText("Send");
        button.setOnClickListener(v -> {
            count.setText("Button presses: 1");
            button.setEnabled(false);
            button.setText("Complete");
            Log.i("WispFixture", "button pressed once");
        });
        layout.addView(button);
        setContentView(layout);
        draft.requestFocus();
    }
}
