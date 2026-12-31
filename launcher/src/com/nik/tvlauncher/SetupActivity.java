package com.nik.tvlauncher;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.widget.CheckBox;
import android.text.Editable;
import android.text.TextWatcher;
import android.content.ClipboardManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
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

    private float d;

    // palette
    private static final int BG_TOP   = 0xFF0B0D11;
    private static final int BG_BOT   = 0xFF11161E;
    private static final int TXT      = 0xFFEDF0F4;
    private static final int TXT_SUB  = 0xFF9AA6B2;
    private static final int TXT_HINT = 0xFF77828F;
    private static final int ACCENT   = 0xFF5B9BFF;
    private static final int FIELD_BG = 0xFF151A22;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        d = getResources().getDisplayMetrics().density;

        ScrollView sv = new ScrollView(this);
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM, new int[]{BG_TOP, BG_BOT});
        sv.setBackground(bg);
        sv.setFillViewport(true);

        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setGravity(Gravity.CENTER_HORIZONTAL);
        wrap.setPadding(px(28), px(28), px(28), px(40));
        sv.addView(wrap);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int colW = Math.min(getResources().getDisplayMetrics().widthPixels - px(56), px(880));
        wrap.addView(col, new LinearLayout.LayoutParams(colW, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ---- Header ----
        TextView h1 = new TextView(this);
        h1.setText("Ρυθμίσεις");
        h1.setTextColor(TXT);
        h1.setTextSize(30);
        h1.setTypeface(h1.getTypeface(), Typeface.BOLD);
        col.addView(h1);
        TextView h2 = new TextView(this);
        h2.setText("My Launcher · σύνδεση, δωμάτια και επιλογές");
        h2.setTextColor(TXT_SUB);
        h2.setTextSize(14);
        h2.setPadding(0, px(4), 0, px(18));
        col.addView(h2);

        // ================= Home Assistant =================
        LinearLayout haCard = card(col, "🏠  Home Assistant", "Μέσω Tailscale — δεν χρειάζεται δημόσια IP.");

        haCard.addView(label("Διεύθυνση HA (base URL)"));
        final EditText base = field();
        base.setHint("http://100.x.x.x:8123");
        base.setText(Prefs.base(this));
        haCard.addView(base);

        haCard.addView(label("Long-lived access token"));
        final EditText token = field();
        token.setHint("επικόλλησε το token (μένει μόνο σε αυτή την TV)");
        token.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        token.setText(Prefs.token(this));
        haCard.addView(token);

        final TextView lenLabel = hint("");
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
        tokRow.setPadding(0, px(10), 0, 0);
        Button paste = btn("Επικόλληση", false);
        paste.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence t = cm.getPrimaryClip().getItemAt(0).coerceToText(SetupActivity.this);
                if (t != null && t.length() > 0) {
                    token.setText(t.toString().trim());
                    toast("Επικολλήθηκε");
                } else toast("Κενό πρόχειρο");
            } else toast("Κενό πρόχειρο");
        });
        tokRow.addView(paste);
        Button clearBtn = btn("Καθαρισμός", false);
        ((LinearLayout.LayoutParams) clearBtn.getLayoutParams()).leftMargin = px(10);
        ((LinearLayout.LayoutParams) clearBtn.getLayoutParams()).rightMargin = px(14);
        clearBtn.setOnClickListener(v -> token.setText(""));
        tokRow.addView(clearBtn);
        tokRow.addView(lenLabel);
        haCard.addView(tokRow);
        haCard.addView(hint("Δύσκολη πληκτρολόγηση; άνοιξε το εικονίδιο φακέλου στην αρχική και μπες από κινητό/υπολογιστή σε  http://"
                + FileServer.localIp() + ":" + FileServer.PORT + "/setup  για επικόλληση."));

        // ================= Rooms =================
        LinearLayout roomCard = card(col, "🌡️  Δωμάτια", "Μορφή:  Όνομα=temp_entity,humidity_entity  (ένα ανά γραμμή)");
        final EditText rooms = field();
        rooms.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        rooms.setMinLines(4);
        rooms.setGravity(Gravity.TOP | Gravity.START);
        rooms.setText(Prefs.roomsRaw(this));
        roomCard.addView(rooms);

        // ================= Launcher options =================
        LinearLayout optCard = card(col, "⚙️  Launcher", null);
        final CheckBox lite = check(optCard, "Λειτουργία χαμηλής μνήμης (απόκρυψη εξερεύνησης αρχείων)", Prefs.lite(this), null);
        final CheckBox homeOv = check(optCard, "Παράκαμψη κουμπιού Home (για Google TV)", Prefs.homeOverride(this),
                "Χρειάζεται την υπηρεσία προσβασιμότητας (πιο κάτω). Δεν απενεργοποιεί το εργοστασιακό launcher.");
        final CheckBox watchTimer = check(optCard, "Καταγραφή χρόνου (Disney+/YouTube)", Prefs.watchTimer(this),
                "Αθροίζει τον ημερήσιο χρόνο και τον δείχνει στο launcher (μηδενίζεται κάθε μέρα).");
        final CheckBox watchOverlay = check(optCard, "Εμφάνιση χρόνου πάνω από τις εφαρμογές", Prefs.watchOverlay(this),
                "Στο Disney+ ίσως κρυφτεί κατά την αναπαραγωγή — όριο του συστήματος.");
        Button resetWatch = btn("Μηδενισμός χρόνου παρακολούθησης", false);
        ((LinearLayout.LayoutParams) resetWatch.getLayoutParams()).topMargin = px(12);
        resetWatch.setOnClickListener(v -> { Prefs.watchReset(this); toast("Ο χρόνος παρακολούθησης μηδενίστηκε"); });
        optCard.addView(resetWatch);

        // ================= Accessibility =================
        LinearLayout accCard = card(col, "♿  Προσβασιμότητα", null);
        final TextView accStatus = hint("");
        accCard.addView(accStatus);
        final Button accBtn = btn("", false);
        ((LinearLayout.LayoutParams) accBtn.getLayoutParams()).topMargin = px(10);
        final Runnable refreshAcc = () -> {
            boolean on = Accessibility.isEnabled(this);
            boolean canSelf = Accessibility.hasWriteSecure(this);
            accStatus.setText("Υπηρεσία: " + (on ? "Ενεργή ✓" : "Ανενεργή")
                    + (canSelf ? "  ·  αυτόματη διαχείριση" : "  ·  χειροκίνητη"));
            accBtn.setText(on ? "Απενεργοποίηση υπηρεσίας" : "Ενεργοποίηση υπηρεσίας");
        };
        refreshAcc.run();

        // Persist the service-backed toggles the moment they change (no Save needed),
        // and auto-enable the accessibility service when turned on — otherwise the
        // Home override silently does nothing. This is read live by the service.
        homeOv.setOnCheckedChangeListener((bv, checked) -> {
            Prefs.setHomeOverride(this, checked);
            if (checked && Accessibility.hasWriteSecure(this)) Accessibility.enable(this);
            refreshAcc.run();
            toast(checked ? "Μόνιμο launcher: ενεργό" : "Μόνιμο launcher: ανενεργό");
        });
        watchTimer.setOnCheckedChangeListener((bv, checked) -> {
            Prefs.setWatchTimer(this, checked);
            if (checked && Accessibility.hasWriteSecure(this)) Accessibility.enable(this);
            refreshAcc.run();
        });

        accBtn.setOnClickListener(v -> {
            boolean on = Accessibility.isEnabled(this);
            boolean done = on ? Accessibility.disable(this) : Accessibility.enable(this);
            if (!done) {
                try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); }
                catch (Exception e1) { try { startActivity(new Intent(Settings.ACTION_SETTINGS)); } catch (Exception e2) {} }
                toast("Ενεργοποίησε/απενεργοποίησε χειροκίνητα: My Launcher");
            } else toast(on ? "Απενεργοποιήθηκε" : "Ενεργοποιήθηκε");
            refreshAcc.run();
        });
        accCard.addView(accBtn);
        accCard.addView(hint("Για αυτόματη διαχείριση δώσε μία φορά με adb:  pm grant com.nik.tvlauncher android.permission.WRITE_SECURE_SETTINGS. Ενεργοποιεί επίσης το κουμπί επανεκκίνησης."));

        // ================= Default launcher =================
        LinearLayout defCard = card(col, "🏡  Προεπιλεγμένος launcher", null);
        Button defBtn = btn("Ορισμός ως προεπιλεγμένος", false);
        defBtn.setOnClickListener(v -> {
            try { startActivity(new Intent(Settings.ACTION_HOME_SETTINGS)); }
            catch (Exception e1) {
                try { startActivity(new Intent(Settings.ACTION_SETTINGS)); } catch (Exception e2) {}
                toast("Settings → Apps → Default apps → Home app → My Launcher");
            }
        });
        defCard.addView(defBtn);
        defCard.addView(hint("Η επιλογή προεπιλογής γίνεται από τον διάλογο της τηλεόρασης, για ασφάλεια."));

        // ================= Wireless Debugging (ADB) =================
        LinearLayout adbCard = card(col, "📡  Wireless Debugging (ADB)", null);
        final TextView adbStatus = hint("");
        updateAdbStatus(adbStatus);
        adbCard.addView(adbStatus);
        Button adbBtn = btn("Επανεκκίνηση wireless debugging", false);
        ((LinearLayout.LayoutParams) adbBtn.getLayoutParams()).topMargin = px(10);
        adbBtn.setOnClickListener(v -> {
            if (!AdbTools.hasPermission(this)) {
                toast("Λείπει WRITE_SECURE_SETTINGS. Δώσε με adb: pm grant com.nik.tvlauncher android.permission.WRITE_SECURE_SETTINGS");
                return;
            }
            toast("Επανεκκίνηση wireless debugging…");
            AdbTools.restart(this,
                    () -> { toast("Έτοιμο. Η θύρα άλλαξε — σύνδεσε ξανά (adb connect IP:θύρα)."); updateAdbStatus(adbStatus); },
                    () -> toast("Αποτυχία — έλεγξε το WRITE_SECURE_SETTINGS."));
        });
        adbCard.addView(adbBtn);
        adbCard.addView(hint("Επανεκκινεί το ADB over Wi-Fi χωρίς root. Χρήσιμο όταν το adb connect απορρίπτεται. Μετά αλλάζει η θύρα· ίσως χρειαστεί νέο pair. Ενεργοποιείται ξανά σε κάθε boot."));

        // ================= Save / Cancel =================
        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setPadding(0, px(22), 0, 0);
        Button save = btn("Αποθήκευση", true);
        save.setOnClickListener(v -> {
            SharedPreferences.Editor e = Prefs.get(SetupActivity.this).edit();
            e.putString(Prefs.K_BASE, base.getText().toString().trim());
            e.putString(Prefs.K_TOKEN, token.getText().toString().trim());
            e.putString(Prefs.K_ROOMS, rooms.getText().toString());
            e.putBoolean(Prefs.K_LITE, lite.isChecked());
            e.putBoolean(Prefs.K_HOME_OVERRIDE, homeOv.isChecked());
            e.putBoolean(Prefs.K_WATCH_TIMER, watchTimer.isChecked());
            e.putBoolean(Prefs.K_WATCH_OVERLAY, watchOverlay.isChecked());
            e.apply();
            toast("Αποθηκεύτηκε");
            finish();
        });
        btnRow.addView(save);
        Button cancel = btn("Άκυρο", false);
        ((LinearLayout.LayoutParams) cancel.getLayoutParams()).leftMargin = px(14);
        cancel.setOnClickListener(v -> finish());
        btnRow.addView(cancel);
        col.addView(btnRow);

        setContentView(sv);
        base.requestFocus();
    }

    // ---------- styled building blocks ----------

    private LinearLayout card(LinearLayout parent, String titleText, String subText) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(0x14FFFFFF);               // subtle frosted panel
        g.setCornerRadius(px(18));
        g.setStroke(px(1), 0x1FFFFFFF);
        c.setBackground(g);
        c.setPadding(px(20), px(16), px(20), px(18));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = px(16);
        parent.addView(c, lp);

        TextView t = new TextView(this);
        t.setText(titleText);
        t.setTextColor(TXT);
        t.setTextSize(17);
        t.setTypeface(t.getTypeface(), Typeface.BOLD);
        c.addView(t);
        if (subText != null) {
            TextView s = new TextView(this);
            s.setText(subText);
            s.setTextColor(TXT_SUB);
            s.setTextSize(12);
            s.setPadding(0, px(3), 0, px(4));
            c.addView(s);
        }
        return c;
    }

    private TextView label(String t) {
        TextView tv = new TextView(this);
        tv.setText(t);
        tv.setTextColor(TXT_SUB);
        tv.setTextSize(13);
        tv.setPadding(0, px(14), 0, px(6));
        return tv;
    }

    private TextView hint(String t) {
        TextView tv = new TextView(this);
        tv.setText(t);
        tv.setTextColor(TXT_HINT);
        tv.setTextSize(12);
        tv.setPadding(0, px(8), 0, 0);
        tv.setLineSpacing(px(2), 1f);
        return tv;
    }

    private EditText field() {
        EditText e = new EditText(this);
        e.setTextColor(TXT);
        e.setHintTextColor(0xFF5E6772);
        e.setTextSize(15);
        e.setPadding(px(14), px(12), px(14), px(12));
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(FIELD_BG);
        g.setCornerRadius(px(10));
        g.setStroke(px(1), 0x22FFFFFF);
        GradientDrawable gf = new GradientDrawable();
        gf.setShape(GradientDrawable.RECTANGLE);
        gf.setColor(FIELD_BG);
        gf.setCornerRadius(px(10));
        gf.setStroke(px(2), ACCENT);
        StateListDrawable sl = new StateListDrawable();
        sl.addState(new int[]{android.R.attr.state_focused}, gf);
        sl.addState(new int[]{}, g);
        e.setBackground(sl);
        e.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return e;
    }

    private CheckBox check(LinearLayout parent, String text, boolean checked, String hintText) {
        final CheckBox cb = new CheckBox(this);
        cb.setText(text);
        cb.setTextColor(0xFFD2DAE4);
        cb.setTextSize(14);
        cb.setChecked(checked);
        cb.setPadding(px(8), px(8), px(8), px(8));
        cb.setButtonTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = px(4);
        cb.setLayoutParams(lp);
        // visible focus highlight on TV
        GradientDrawable f = new GradientDrawable();
        f.setShape(GradientDrawable.RECTANGLE);
        f.setColor(0x225B9BFF);
        f.setCornerRadius(px(8));
        StateListDrawable sl = new StateListDrawable();
        sl.addState(new int[]{android.R.attr.state_focused}, f);
        sl.addState(new int[]{}, new android.graphics.drawable.ColorDrawable(0x00000000));
        cb.setBackground(sl);
        parent.addView(cb);
        if (hintText != null) parent.addView(hint(hintText));
        return cb;
    }

    private Button btn(String text, boolean primary) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTextColor(primary ? 0xFFFFFFFF : 0xFFD2DAE4);
        b.setPadding(px(22), px(12), px(22), px(12));
        int base    = primary ? 0xFF2E6AD6 : 0xFF1B2330;
        int focus   = primary ? 0xFF4C8DFF : 0xFF26324A;
        int press   = primary ? 0xFF234F9E : 0xFF141A24;
        int r = px(12);
        StateListDrawable sl = new StateListDrawable();
        sl.addState(new int[]{android.R.attr.state_focused}, roundFill(focus, r, ACCENT, px(2)));
        sl.addState(new int[]{android.R.attr.state_pressed}, roundFill(press, r, 0, 0));
        sl.addState(new int[]{}, roundFill(base, r, primary ? 0 : 0x33FFFFFF, primary ? 0 : px(1)));
        b.setBackground(sl);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = px(2);
        b.setLayoutParams(lp);
        return b;
    }

    private GradientDrawable roundFill(int fill, int radius, int stroke, int strokeW) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(fill);
        g.setCornerRadius(radius);
        if (strokeW > 0) g.setStroke(strokeW, stroke);
        return g;
    }

    private void updateAdbStatus(TextView tv) {
        boolean perm = AdbTools.hasPermission(this);
        boolean on = AdbTools.wifiDebugOn(this);
        tv.setText(!perm
                ? "Κατάσταση: δεν δόθηκε WRITE_SECURE_SETTINGS (η επανεκκίνηση δεν θα δουλέψει)."
                : "Κατάσταση: wireless debugging " + (on ? "ΕΝΕΡΓΟ ✓" : "ΑΝΕΝΕΡΓΟ") + ".");
    }

    private int px(int dp) { return (int) (dp * d); }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
