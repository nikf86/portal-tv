package com.nik.tvlauncher;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.widget.CheckBox;
import android.text.Editable;
import android.text.TextWatcher;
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

        final TextView lenLabel = hint("", d);
        final Runnable updLen = () -> lenLabel.setText("μήκος: " + token.getText().toString().trim().length() + " χαρακτήρες");
        token.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable s) { updLen.run(); }
        });
        updLen.run();

        LinearLayout tokRow = new LinearLayout(this);
        tokRow.setOrientation(LinearLayout.HORIZONTAL);
        tokRow.setGravity(Gravity.CENTER_VERTICAL);
        tokRow.setPadding(0, (int) (8 * d), 0, 0);
        Button paste = new Button(this);
        paste.setText("Επικόλληση");
        paste.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence t = cm.getPrimaryClip().getItemAt(0).coerceToText(SetupActivity.this);
                if (t != null && t.length() > 0) {
                    token.setText(t.toString().trim());
                    Toast.makeText(SetupActivity.this, "Επικολλήθηκε", Toast.LENGTH_SHORT).show();
                } else Toast.makeText(SetupActivity.this, "Κενό πρόχειρο", Toast.LENGTH_SHORT).show();
            } else Toast.makeText(SetupActivity.this, "Κενό πρόχειρο", Toast.LENGTH_SHORT).show();
        });
        tokRow.addView(paste);
        Button clear = new Button(this);
        clear.setText("Καθαρισμός");
        LinearLayout.LayoutParams clp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp2.leftMargin = (int) (12 * d); clp2.rightMargin = (int) (16 * d);
        clear.setLayoutParams(clp2);
        clear.setOnClickListener(v -> token.setText(""));
        tokRow.addView(clear);
        tokRow.addView(lenLabel);
        root.addView(tokRow);
        root.addView(hint("Δύσκολη πληκτρολόγηση; ενεργοποίησε το εικονίδιο φακέλου στην αρχική και άνοιξε  http://"
                + FileServer.localIp() + ":" + FileServer.PORT + "/setup  από κινητό/υπολογιστή για επικόλληση.", d));

        root.addView(title("Rooms  (Name=temp_entity,humidity_entity)", 15, false, d));
        final EditText rooms = field(d);
        rooms.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        rooms.setMinLines(4);
        rooms.setGravity(Gravity.TOP | Gravity.START);
        rooms.setText(Prefs.roomsRaw(this));
        root.addView(rooms);

        root.addView(title("Launcher", 15, false, d));

        final CheckBox lite = new CheckBox(this);
        lite.setText("Λειτουργία χαμηλής μνήμης (απόκρυψη εξερεύνησης αρχείων)");
        lite.setTextColor(Color.parseColor("#C8D1DE"));
        lite.setTextSize(14);
        lite.setChecked(Prefs.lite(this));
        root.addView(lite);

        final CheckBox homeOv = new CheckBox(this);
        homeOv.setText("Παράκαμψη κουμπιού Home (για Google TV)");
        homeOv.setTextColor(Color.parseColor("#C8D1DE"));
        homeOv.setTextSize(14);
        homeOv.setChecked(Prefs.homeOverride(this));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = (int) (6 * d);
        homeOv.setLayoutParams(hlp);
        root.addView(homeOv);
        root.addView(hint("Χρειάζεται ενεργοποίηση της υπηρεσίας στις Ρυθμίσεις → Προσβασιμότητα → My Launcher. Δεν απενεργοποιεί το εργοστασιακό launcher.", d));

        final CheckBox watchTimer = new CheckBox(this);
        watchTimer.setText("Καταγραφή χρόνου παρακολούθησης (Disney+/YouTube)");
        watchTimer.setTextColor(Color.parseColor("#C8D1DE"));
        watchTimer.setTextSize(14);
        watchTimer.setChecked(Prefs.watchTimer(this));
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wlp.topMargin = (int) (6 * d);
        watchTimer.setLayoutParams(wlp);
        root.addView(watchTimer);
        root.addView(hint("Αθροίζει τον ημερήσιο χρόνο σε Disney+ και YouTube και τον δείχνει στο launcher (μηδενίζεται κάθε μέρα). Χρησιμοποιεί την ίδια υπηρεσία προσβασιμότητας.", d));

        final CheckBox watchOverlay = new CheckBox(this);
        watchOverlay.setText("Εμφάνιση χρόνου πάνω από τις εφαρμογές");
        watchOverlay.setTextColor(Color.parseColor("#C8D1DE"));
        watchOverlay.setTextSize(14);
        watchOverlay.setChecked(Prefs.watchOverlay(this));
        LinearLayout.LayoutParams wolp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wolp.topMargin = (int) (6 * d);
        watchOverlay.setLayoutParams(wolp);
        root.addView(watchOverlay);
        root.addView(hint("Δείχνει τον συνολικό χρόνο πάνω δεξιά σε κάθε εφαρμογή (όχι στο launcher). Στο Disney+ ίσως κρυφτεί κατά την αναπαραγωγή — όριο του συστήματος.", d));

        Button resetWatch = new Button(this);
        resetWatch.setText("Μηδενισμός χρόνου παρακολούθησης");
        LinearLayout.LayoutParams rwlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rwlp.topMargin = (int) (10 * d);
        resetWatch.setLayoutParams(rwlp);
        resetWatch.setOnClickListener(v -> {
            Prefs.watchReset(this);
            Toast.makeText(this, "Ο χρόνος παρακολούθησης μηδενίστηκε", Toast.LENGTH_SHORT).show();
        });
        root.addView(resetWatch);

        final TextView accStatus = hint("", d);
        root.addView(accStatus);

        final Button accBtn = new Button(this);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.topMargin = (int) (8 * d);
        accBtn.setLayoutParams(alp);

        final Runnable refreshAcc = () -> {
            boolean on = Accessibility.isEnabled(this);
            boolean canSelf = Accessibility.hasWriteSecure(this);
            accStatus.setText("Υπηρεσία προσβασιμότητας: " + (on ? "Ενεργή" : "Ανενεργή")
                    + (canSelf ? "  ·  αυτόματη διαχείριση ✓" : "  ·  χειροκίνητη"));
            accBtn.setText(on ? "Απενεργοποίηση υπηρεσίας" : "Ενεργοποίηση υπηρεσίας");
        };
        refreshAcc.run();

        accBtn.setOnClickListener(v -> {
            boolean on = Accessibility.isEnabled(this);
            boolean done = on ? Accessibility.disable(this) : Accessibility.enable(this);
            if (!done) {
                try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); }
                catch (Exception e1) { try { startActivity(new Intent(Settings.ACTION_SETTINGS)); } catch (Exception e2) {} }
                Toast.makeText(this, "Ενεργοποίησε/απενεργοποίησε χειροκίνητα: My Launcher", Toast.LENGTH_LONG).show();
            } else {
                Toast.makeText(this, on ? "Απενεργοποιήθηκε" : "Ενεργοποιήθηκε", Toast.LENGTH_SHORT).show();
            }
            refreshAcc.run();
        });
        root.addView(accBtn);
        root.addView(hint("Για αυτόματη ενεργοποίηση μετά από κάθε εγκατάσταση, δώσε μία φορά: adb shell pm grant com.nik.tvlauncher android.permission.WRITE_SECURE_SETTINGS", d));

        Button defBtn = new Button(this);
        defBtn.setText("Ορισμός ως προεπιλεγμένος launcher");
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = (int) (10 * d);
        defBtn.setLayoutParams(dlp);
        defBtn.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Settings.ACTION_HOME_SETTINGS));
            } catch (Exception e1) {
                try { startActivity(new Intent(Settings.ACTION_SETTINGS)); } catch (Exception e2) {}
                Toast.makeText(this, "Settings → Apps → Default apps → Home app → επίλεξε My Launcher",
                        Toast.LENGTH_LONG).show();
            }
        });
        root.addView(defBtn);
        root.addView(hint("Η επιλογή προεπιλογής γίνεται από τον διάλογο της τηλεόρασης, για ασφάλεια.", d));

        root.addView(title("Wireless Debugging (ADB)", 15, false, d));
        final TextView adbStatus = hint("", d);
        updateAdbStatus(adbStatus);
        root.addView(adbStatus);

        Button adbBtn = new Button(this);
        adbBtn.setText("Επανεκκίνηση wireless debugging");
        LinearLayout.LayoutParams adblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        adblp.topMargin = (int) (10 * d);
        adbBtn.setLayoutParams(adblp);
        adbBtn.setOnClickListener(v -> {
            if (!AdbTools.hasPermission(this)) {
                Toast.makeText(this, "Λείπει WRITE_SECURE_SETTINGS. Δώσε μία φορά με adb: pm grant com.nik.tvlauncher android.permission.WRITE_SECURE_SETTINGS",
                        Toast.LENGTH_LONG).show();
                return;
            }
            Toast.makeText(this, "Επανεκκίνηση wireless debugging…", Toast.LENGTH_SHORT).show();
            AdbTools.restart(this,
                    () -> {
                        Toast.makeText(this, "Έτοιμο. Η θύρα άλλαξε — σύνδεσε ξανά (adb connect IP:θύρα). Δες τη νέα θύρα στις Ρυθμίσεις → Developer options → Wireless debugging.",
                                Toast.LENGTH_LONG).show();
                        updateAdbStatus(adbStatus);
                    },
                    () -> Toast.makeText(this, "Αποτυχία — έλεγξε το WRITE_SECURE_SETTINGS.", Toast.LENGTH_LONG).show());
        });
        root.addView(adbBtn);
        root.addView(hint("Επανεκκινεί την υπηρεσία ADB over Wi-Fi χωρίς root (όπως KeepADB/DevSwitch). Χρήσιμο όταν το adb connect απορρίπτεται. Μετά την επανεκκίνηση αλλάζει η θύρα· ίσως χρειαστεί νέο pair. Ενεργοποιείται ξανά και σε κάθε boot.", d));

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
                e.putBoolean(Prefs.K_LITE, lite.isChecked());
                e.putBoolean(Prefs.K_HOME_OVERRIDE, homeOv.isChecked());
                e.putBoolean(Prefs.K_WATCH_TIMER, watchTimer.isChecked());
                e.putBoolean(Prefs.K_WATCH_OVERLAY, watchOverlay.isChecked());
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

    private void updateAdbStatus(TextView tv) {
        boolean perm = AdbTools.hasPermission(this);
        boolean on = AdbTools.wifiDebugOn(this);
        String s;
        if (!perm) s = "Κατάσταση: δεν δόθηκε WRITE_SECURE_SETTINGS (η επανεκκίνηση δεν θα δουλέψει).";
        else s = "Κατάσταση: wireless debugging " + (on ? "ΕΝΕΡΓΟ" : "ΑΝΕΝΕΡΓΟ") + ".";
        tv.setText(s);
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
