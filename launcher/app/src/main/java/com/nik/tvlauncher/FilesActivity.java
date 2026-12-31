package com.nik.tvlauncher;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public class FilesActivity extends Activity {

    private float d;
    private File dir;
    private LinearLayout list;
    private TextView pathTv;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        d = getResources().getDisplayMetrics().density;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0C1016"));
        root.setPadding(pad(40), pad(28), pad(40), pad(24));

        TextView title = new TextView(this);
        title.setText("Αρχεία");
        title.setTextColor(Color.parseColor("#EDF0F4"));
        title.setTextSize(22);
        root.addView(title);

        pathTv = new TextView(this);
        pathTv.setTextColor(Color.parseColor("#8C97A6"));
        pathTv.setTextSize(12);
        pathTv.setPadding(0, pad(4), 0, pad(12));
        root.addView(pathTv);

        ScrollView sv = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);

        File start = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        if (start == null || !start.exists()) start = Environment.getExternalStorageDirectory();
        show(start);
    }

    private void show(File f) {
        if (f == null || !f.isDirectory()) return;
        dir = f;
        pathTv.setText(f.getAbsolutePath());
        list.removeAllViews();

        File parent = f.getParentFile();
        File ext = Environment.getExternalStorageDirectory();
        if (parent != null && isUnder(parent, ext)) list.addView(row("⬆  ..", true, null, () -> show(parent)));

        File[] kids = f.listFiles();
        if (kids == null) { list.addView(info("Δεν είναι δυνατή η ανάγνωση αυτού του φακέλου.")); return; }
        List<File> dirs = new ArrayList<>(), files = new ArrayList<>();
        for (File k : kids) { if (k.isHidden()) continue; (k.isDirectory() ? dirs : files).add(k); }
        Comparator<File> byName = new Comparator<File>() {
            public int compare(File a, File b) { return a.getName().compareToIgnoreCase(b.getName()); }
        };
        Collections.sort(dirs, byName); Collections.sort(files, byName);
        if (dirs.isEmpty() && files.isEmpty()) { list.addView(info("Άδειος φάκελος.")); return; }
        for (File k : dirs) { final File fk = k; list.addView(row("📁  " + k.getName(), true, fk, () -> show(fk))); }
        for (File k : files) { final File fk = k; list.addView(row("📄  " + k.getName() + "   " + human(k.length()), false, fk, () -> open(fk))); }
    }

    private boolean isUnder(File child, File root) {
        try { return child.getCanonicalPath().startsWith(root.getCanonicalPath()); }
        catch (Exception e) { return false; }
    }

    private void open(File f) {
        if (f.getName().toLowerCase(java.util.Locale.US).endsWith(".apk")) { installApk(f); return; }
        try {
            Uri uri = new Uri.Builder().scheme("content")
                    .authority(getPackageName() + ".files")
                    .encodedPath(Uri.encode(f.getAbsolutePath(), "/")).build();
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, mimeOf(f.getName()));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(Intent.createChooser(i, f.getName()));
        } catch (Exception e) {
            Toast.makeText(this, "Καμία εφαρμογή για το άνοιγμα αυτού του αρχείου", Toast.LENGTH_SHORT).show();
        }
    }

    private void installApk(File f) {
        // On Android 8+ the installer silently refuses unless THIS app holds the
        // "install unknown apps" permission. Send the user to grant it, then retry.
        if (android.os.Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(this, "Επίτρεψε «Εγκατάσταση άγνωστων εφαρμογών» για το My Launcher, μετά άνοιξε ξανά το APK.",
                    Toast.LENGTH_LONG).show();
            try {
                Intent s = new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getPackageName()));
                s.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(s);
            } catch (Exception e) {
                try {
                    startActivity(new Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Exception ignored) { }
            }
            return;
        }
        try {
            Uri uri = new Uri.Builder().scheme("content")
                    .authority(getPackageName() + ".files")
                    .encodedPath(Uri.encode(f.getAbsolutePath(), "/")).build();
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "Αποτυχία εγκατάστασης: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private TextView info(String s) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextColor(Color.parseColor("#8C97A6")); t.setTextSize(14);
        t.setPadding(pad(6), pad(16), 0, 0);
        return t;
    }

    private View row(String label, boolean isDir, final File target, final Runnable onClick) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(Color.parseColor(isDir ? "#EDF0F4" : "#C8D1DE"));
        t.setTextSize(15);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        t.setPadding(pad(14), pad(13), pad(14), pad(13));
        t.setBackgroundResource(R.drawable.app_tile_bg);
        t.setFocusable(true); t.setClickable(true); t.setLongClickable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = pad(6);
        t.setLayoutParams(lp);
        t.setOnClickListener(v -> onClick.run());
        t.setOnLongClickListener(v -> { if (target != null) confirmDelete(target, isDir); return true; });
        return t;
    }

    private void confirmDelete(final File f, final boolean isDir) {
        String msg = (isDir ? "Διαγραφή φακέλου και όλων των περιεχομένων;\n\n" : "Διαγραφή αρχείου;\n\n") + f.getName();
        new android.app.AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog)
                .setTitle("Διαγραφή")
                .setMessage(msg)
                .setNegativeButton("Άκυρο", null)
                .setPositiveButton("Διαγραφή", (d, w) -> {
                    boolean ok = deleteRecursive(f);
                    Toast.makeText(this, ok ? "Διαγράφηκε" : "Αποτυχία διαγραφής", Toast.LENGTH_SHORT).show();
                    if (dir != null) show(dir);
                })
                .show();
    }

    private boolean deleteRecursive(File f) {
        try {
            if (f.isDirectory()) {
                File[] kids = f.listFiles();
                if (kids != null) for (File k : kids) deleteRecursive(k);
            }
            return f.delete();
        } catch (Exception e) { return false; }
    }

    private static String human(long b) {
        if (b >= 1073741824L) return String.format(java.util.Locale.US, "%.1f GB", b / 1073741824.0);
        if (b >= 1048576L) return String.format(java.util.Locale.US, "%.0f MB", b / 1048576.0);
        if (b >= 1024L) return String.format(java.util.Locale.US, "%.0f KB", b / 1024.0);
        return b + " B";
    }

    private static String mimeOf(String n) {
        String ext = "";
        int dot = n.lastIndexOf('.');
        if (dot >= 0) ext = n.substring(dot + 1).toLowerCase();
        String m = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
        return m != null ? m : "*/*";
    }

    private int pad(int dps) { return (int) (dps * d); }

    @Override public void onBackPressed() {
        File parent = dir != null ? dir.getParentFile() : null;
        if (parent != null && isUnder(parent, Environment.getExternalStorageDirectory())) show(parent);
        else super.onBackPressed();
    }
}
