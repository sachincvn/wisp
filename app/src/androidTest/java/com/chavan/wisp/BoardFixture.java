package com.chavan.wisp;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.widget.Button;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Offline targeting test. Selection changes only pixels, never the cell labels. */
public final class BoardFixture extends Activity {
    private boolean selected;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout page = new LinearLayout(this);
        page.setGravity(Gravity.CENTER);
        page.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setTextSize(20);
        title.setText("Wisp board test\nSelect blue, then tap gold.");
        page.addView(title);
        GridLayout board = new GridLayout(this);
        board.setColumnCount(6);
        int size = getResources().getDisplayMetrics().widthPixels / 7;
        int layout = getIntent().getIntExtra("layout", 0);
        int blue = layout == 1 ? 9 : layout == 2 ? 19 : 26;
        int gold = layout == 1 ? 10 : layout == 2 ? 25 : 20;
        for (int i = 0; i < 36; i++) {
            int cell = i;
            Button tile = new Button(this);
            tile.setBackgroundColor(i == blue ? 0xff198aff : i == gold ? 0xffffc030 : 0xff353844);
            tile.setOnClickListener(v -> {
                Log.i("WispBoard", "cell=" + cell);
                if (cell == blue) {
                    selected = true;
                    tile.setBackgroundColor(0xff77ddff);
                } else if (cell == gold && selected) {
                    tile.setBackgroundColor(0xff198aff);
                    board.getChildAt(blue).setBackgroundColor(0xff353844);
                    title.setText("Wisp board test: solved");
                    Log.i("WispBoard", "solved");
                }
            });
            GridLayout.LayoutParams params = new GridLayout.LayoutParams();
            params.width = params.height = size - 6;
            params.setMargins(3,3,3,3);
            board.addView(tile, params);
        }
        page.addView(board);
        setContentView(page);
    }
}
