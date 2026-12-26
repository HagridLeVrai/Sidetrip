package io.github.hagridlevrai.sidetrip.demo;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import io.github.hagridlevrai.sidetrip.probe.Probe;

/** The smallest app that can be reported from: a counter, a report button and a crash. */
public class DemoActivity extends Activity {
    private int count;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER);
        int margin = (int) (24 * getResources().getDisplayMetrics().density);
        column.setPadding(margin, margin, margin, margin);

        TextView hint = new TextView(this);
        hint.setText(R.string.hint);
        hint.setGravity(Gravity.CENTER);
        column.addView(hint);

        TextView counter = new TextView(this);
        counter.setTextSize(32);
        counter.setGravity(Gravity.CENTER);
        counter.setText(getString(R.string.count, count));
        column.addView(counter);

        column.addView(button(R.string.tap, () -> {
            count++;
            counter.setText(getString(R.string.count, count));
            Probe.log("compteur " + count);
            Probe.put("Compteur", count);
        }));
        column.addView(button(R.string.report, Probe::report));
        column.addView(button(R.string.crash, () -> {
            throw new IllegalStateException("Plantage demandé, compteur à " + count);
        }));
        setContentView(column);
    }

    private Button button(int text, Runnable action) {
        Button button = new Button(this);
        button.setText(text);
        button.setOnClickListener(view -> action.run());
        return button;
    }
}
