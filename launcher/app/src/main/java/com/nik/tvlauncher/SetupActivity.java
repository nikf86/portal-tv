package com.nik.tvlauncher;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** Simple on-TV form to connect Home Assistant (base URL + long-lived token + room map). */
public class SetupActivity extends Activity {

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        float d = getResources().getDisplayMetrics().density;
        int pad = (int) (40 * d);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.parseColor("#0B0D11"));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        sv.addView(root);

        root.addView(title("Connect Home Assistant", 26, true, d));
        root.addView(hint("Reached over Tailscale — no public IP needed.", d));

        root.addView(title("HA base URL", 15, false, d));
        final EditText base = field(d);
        base.setHint("http://100.x.x.x:8123");
        base.setText(Prefs.base(this));
        root.addView(base);

        root.addView(title("Long-lived access token", 15, false, d));
        final EditText token = field(d);
        token.setHint("paste token (stored only on this TV)");
        token.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        token.setText(Prefs.token(this));
        root.addView(token);

        root.addView(title("Rooms  (Name=temp_entity,humidity_entity)", 15, false, d));
        final EditText rooms = field(d);
        rooms.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        rooms.setMinLines(4);
        rooms.setGravity(Gravity.TOP | Gravity.START);
        rooms.setText(Prefs.roomsRaw(this));
        root.addView(rooms);

        root.addView(title("Γρήγορα  (Label|bulb/heat/scene/power|domain.service|entity)", 15, false, d));
        final EditText quick = field(d);
        quick.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        quick.setMinLines(4);
        quick.setGravity(Gravity.TOP | Gravity.START);
        quick.setText(Prefs.quickRaw(this));
        root.addView(quick);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setPadding(0, (int) (24 * d), 0, 0);

        Button save = new Button(this);
        save.setText("Save");
        save.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                SharedPreferences.Editor e = Prefs.get(SetupActivity.this).edit();
                e.putString(Prefs.K_BASE, base.getText().toString().trim());
                e.putString(Prefs.K_TOKEN, token.getText().toString().trim());
                e.putString(Prefs.K_ROOMS, rooms.getText().toString());
                e.putString(Prefs.K_QUICK, quick.getText().toString());
                e.apply();
                Toast.makeText(SetupActivity.this, "Saved", Toast.LENGTH_SHORT).show();
                finish();
            }
        });
        btnRow.addView(save);

        Button cancel = new Button(this);
        cancel.setText("Cancel");
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.leftMargin = (int) (16 * d);
        cancel.setLayoutParams(clp);
        cancel.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { finish(); }
        });
        btnRow.addView(cancel);
        root.addView(btnRow);

        setContentView(sv);
        base.requestFocus();
    }

    private TextView title(String t, int sp, boolean bold, float d) {
        TextView tv = new TextView(this);
        tv.setText(t);
        tv.setTextColor(bold ? Color.parseColor("#EDF0F4") : Color.parseColor("#9AA6B2"));
        tv.setTextSize(sp);
        tv.setPadding(0, (int) (18 * d), 0, (int) (6 * d));
        if (bold) tv.setTypeface(tv.getTypeface(), android.graphics.Typeface.BOLD);
        return tv;
    }

    private TextView hint(String t, float d) {
        TextView tv = new TextView(this);
        tv.setText(t);
        tv.setTextColor(Color.parseColor("#6E7A88"));
        tv.setTextSize(12);
        return tv;
    }

    private EditText field(float d) {
        EditText e = new EditText(this);
        e.setTextColor(Color.parseColor("#EDF0F4"));
        e.setHintTextColor(Color.parseColor("#5E6772"));
        e.setTextSize(15);
        e.setPadding((int) (14 * d), (int) (12 * d), (int) (14 * d), (int) (12 * d));
        e.setBackgroundColor(Color.parseColor("#1A1F28"));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                (int) (640 * d > getResources().getDisplayMetrics().widthPixels
                        ? ViewGroup.LayoutParams.MATCH_PARENT : 640 * d),
                ViewGroup.LayoutParams.WRAP_CONTENT);
        e.setLayoutParams(lp);
        return e;
    }
}
