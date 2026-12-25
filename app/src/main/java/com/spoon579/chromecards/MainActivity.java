package com.spoon579.chromecards;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.WindowManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import com.spoon579.chromecards.game.Room;
import com.spoon579.chromecards.game.Server;

import java.io.File;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;

/** Runs the game server on the Chromecast and shows the table full screen. */
public class MainActivity extends Activity {

    // Not 8080, which the Trivia app uses. The next few are tried if it is taken.
    private static final int FIRST_PORT = 8090, PORTS = 5;
    private static final long ADDRESS_CHECK_MS = 5000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private WebView webView;
    private Room room;
    private Server server;
    private int port;

    /** Keeps the QR code right if the Wi-Fi address changes. */
    private final Runnable addressCheck = new Runnable() {
        @Override
        public void run() {
            String ip = localIp();
            room.setUrl(ip == null ? "" : "http://" + ip + ":" + port);
            handler.postDelayed(this, ADDRESS_CHECK_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        webView = new WebView(this);
        webView.setBackgroundColor(Color.rgb(0x31, 0x0b, 0x15));
        webView.setFocusable(false);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        webView.setWebViewClient(new WebViewClient());
        setContentView(webView);

        room = new Room(new File(getFilesDir(), "table.bin"));
        for (port = FIRST_PORT; port < FIRST_PORT + PORTS && server == null; port++) {
            Server s = new Server(room, name -> getAssets().open(name));
            try {
                s.start(port);
                server = s;
                break;
            } catch (IOException e) {
                // Taken by another app; try the next one.
            }
        }
        if (server == null) {
            webView.loadData("<body style='background:%23310b15;color:white;font:24px sans-serif;padding:2em'>"
                    + "ChromeCards couldn't start. Restart the Chromecast and open it again.", "text/html", "utf-8");
            return;
        }
        handler.post(addressCheck);
        webView.loadUrl("http://127.0.0.1:" + port + "/tv");
    }

    @Override
    protected void onStop() {
        super.onStop();
        room.save();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(addressCheck);
        if (server != null) server.stop();
        webView.destroy();
        super.onDestroy();
    }

    private static String localIp() {
        try {
            for (NetworkInterface nif : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!nif.isUp() || nif.isLoopback()) continue;
                for (InetAddress addr : Collections.list(nif.getInetAddresses())) {
                    if (addr instanceof Inet4Address && addr.isSiteLocalAddress()) {
                        return addr.getHostAddress();
                    }
                }
            }
        } catch (IOException ignored) {
        }
        return null;
    }
}
