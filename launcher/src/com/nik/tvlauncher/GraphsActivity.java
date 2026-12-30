package com.nik.tvlauncher;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.json.JSONObject;

/**
 * Full-screen window that shows the Home Assistant dashboard (the Chania graphs)
 * inside a WebView. Authentication reuses the long-lived token the launcher already
 * stores in Prefs; it is injected into the HA page's localStorage at runtime so no
 * secret is ever written into the app source or the repo.
 */
public class GraphsActivity extends Activity {

    private WebView web;
    private boolean redirected = false;
    private String dashUrl = "";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#0B0D10"));

        final String base = Prefs.base(this).trim();
        final String token = Prefs.token(this).trim();
        dashUrl = Prefs.dashUrl(this);

        if (base.isEmpty() || token.isEmpty()) {
            root.addView(message("Συνδέστε πρώτα το Home Assistant\n(κρατήστε πατημένο το \u2699 για ρυθμίσεις)"));
            setContentView(root);
            return;
        }

        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#0B0D10"));
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);

        final String baseNoSlash = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;

        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                // First load lands us on the HA origin (login or default dashboard).
                // Set the auth token there, then navigate to the target dashboard once.
                if (!redirected) {
                    redirected = true;
                    String js = "try{localStorage.setItem('hassTokens',JSON.stringify({"
                            + "access_token:" + JSONObject.quote(token) + ","
                            + "token_type:'Bearer',"
                            + "expires_in:315360000,"
                            + "hassUrl:" + JSONObject.quote(baseNoSlash) + ","
                            + "clientId:null,"
                            + "expires:9999999999999}));}catch(e){}";
                    view.evaluateJavascript(js, value -> {
                        if (!dashUrl.isEmpty()) view.loadUrl(dashUrl);
                    });
                }
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest req, WebResourceError err) {
                if (req != null && req.isForMainFrame()) {
                    runOnUiThread(() -> {
                        FrameLayout r = new FrameLayout(GraphsActivity.this);
                        r.setBackgroundColor(Color.parseColor("#0B0D10"));
                        r.addView(message("Αδύνατη σύνδεση στο Home Assistant\n\u0394\u03bf\u03ba\u03b9\u03bc\u03ac\u03c3\u03c4\u03b5 \u03be\u03b1\u03bd\u03ac \u03cc\u03c4\u03b1\u03bd \u03b5\u03af\u03bd\u03b1\u03b9 \u03b4\u03b9\u03b1\u03b8\u03ad\u03c3\u03b9\u03bc\u03bf"));
                        setContentView(r);
                    });
                }
            }
        });

        root.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);

        // Load the HA root first so we're on the HA origin to seed localStorage.
        web.loadUrl(baseNoSlash);
    }

    private TextView message(String msg) {
        TextView t = new TextView(this);
        t.setText(msg);
        t.setTextColor(Color.parseColor("#EDF0F4"));
        t.setTextSize(18);
        t.setGravity(Gravity.CENTER);
        t.setPadding(60, 60, 60, 60);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        lp.gravity = Gravity.CENTER;
        t.setLayoutParams(lp);
        return t;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent e) {
        // BACK closes the window; let the dashboard keep internal back navigation if it can.
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (web != null && web.canGoBack() && !isAtDashboardRoot()) {
                web.goBack();
                return true;
            }
            finish();
            return true;
        }
        return super.onKeyDown(keyCode, e);
    }

    private boolean isAtDashboardRoot() {
        if (web == null) return true;
        String u = web.getUrl();
        return u == null || u.equals(dashUrl);
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            web.stopLoading();
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }
}
