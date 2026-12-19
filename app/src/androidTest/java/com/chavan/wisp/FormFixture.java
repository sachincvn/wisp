package com.chavan.wisp;

import android.app.Activity;
import android.os.Bundle;
import android.text.InputType;
import android.util.Log;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** No network or persistence. Simulate a custom editor accepting a write without applying it. */
public final class FormFixture extends Activity {
    private int saves;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        int gap = (int) (18 * getResources().getDisplayMetrics().density);
        page.setPadding(gap, 3 * gap, gap, gap);
        String mode = getIntent().getStringExtra("mode");
        TextView title = new TextView(this);
        title.setText("Wisp offline form test • Add lead");
        title.setTextSize(20);
        page.addView(title);
        EditText name = new EditText(this) {
            private boolean first = true;
            @Override public boolean performAccessibilityAction(int action, Bundle args) {
                if (action == AccessibilityNodeInfo.ACTION_SET_TEXT && (first || "drop".equals(mode))) {
                    first = false;
                    Log.i("WispForm", "simulated dropped write");
                    return true;
                }
                return super.performAccessibilityAction(action, args);
            }
        };
        name.setHint("Name *");
        page.addView(name);
        EditText phone = new EditText(this);
        phone.setHint("Phone *");
        phone.setInputType(InputType.TYPE_CLASS_PHONE);
        page.addView(phone);
        TextView status = new TextView(this);
        page.addView(status);
        Button save = new Button(this);
        save.setText("Save & finish");
        save.setAllCaps(false);
        save.setOnClickListener(v -> {
            boolean valid = "Demo".contentEquals(name.getText()) && "5550100".contentEquals(phone.getText());
            Log.i("WispForm", "save count=" + (++saves) + " valuesMatch=" + valid);
            if (!valid || "invalid".equals(mode)) status.setText("Invalid phone number");
            else if (!"silent".equals(mode)) status.postDelayed(() -> status.setText("Lead saved successfully"), 500);
        });
        page.addView(save);
        setContentView(page);
    }
}
