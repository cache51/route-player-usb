package dev.routelab.direct;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

import org.json.JSONException;
import org.json.JSONObject;

/** User-initiated actions only. The player service never starts an update check. */
final class ProjectLinks {
    private static final String SUPPORT = "https://cache51.github.io/route-player-usb/#support";
    private static final String RELEASES = "https://github.com/cache51/route-player-usb/releases/latest";
    private static final String API = "https://api.github.com/repos/cache51/route-player-usb/releases/latest";

    static void support(Activity activity) {
        open(activity, SUPPORT);
    }

    private static void open(Activity activity, String url) {
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    .addCategory(Intent.CATEGORY_BROWSABLE));
        } catch (ActivityNotFoundException | SecurityException e) {
            new AlertDialog.Builder(activity).setTitle("Open in a browser")
                    .setMessage("Visit this page on another device.\n\n" + url)
                    .setPositiveButton("Close", null).show();
        }
    }

    static void check(Activity activity) {
        AlertDialog progress = new AlertDialog.Builder(activity)
                .setTitle("Check for updates")
                .setMessage("Checking GitHub for the latest stable release…")
                .setNegativeButton("Cancel", null).show();

        Thread worker = new Thread(() -> {
            String title;
            String message;
            String installed = BuildConfig.VERSION_NAME;
            try {
                String tag = latestTag();
                boolean newer = ReleaseVersion.isNewer(installed, tag);
                title = newer ? "Update available" : "You’re up to date";
                message = newer ? "Route Player USB " + tag.substring(1)
                        + " is available. You have " + installed
                        + ". Open GitHub to review the release and download the APK."
                        : "You’re running Route Player USB " + installed
                        + ". No newer stable version is available on GitHub.";
            } catch (IOException | JSONException | IllegalArgumentException | SecurityException e) {
                title = "Couldn’t check for updates";
                message = "Installed version " + installed
                        + ". Check your connection and try again, or view releases on GitHub.";
            }
            String heading = title, body = message;
            activity.runOnUiThread(() -> {
                if (activity.isFinishing() || activity.isDestroyed() || !progress.isShowing()) return;
                progress.dismiss();
                new AlertDialog.Builder(activity).setTitle(heading).setMessage(body)
                        .setNegativeButton("Close", null)
                        .setPositiveButton("View on GitHub", (dialog, which) -> open(activity, RELEASES))
                        .show();
            });
        }, "release-check");
        progress.setOnCancelListener(dialog -> worker.interrupt());
        worker.start();
    }

    private static String latestTag() throws IOException, JSONException {
        HttpURLConnection request = (HttpURLConnection) new URL(API).openConnection();
        request.setInstanceFollowRedirects(false);
        request.setUseCaches(false);
        request.setConnectTimeout(6000);
        request.setReadTimeout(7500);
        request.setRequestProperty("Accept", "application/vnd.github+json");
        request.setRequestProperty("User-Agent", "RoutePlayerUSB");
        try {
            if (request.getResponseCode() != HttpURLConnection.HTTP_OK) throw new IOException();
            try (InputStream in = request.getInputStream()) {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                for (int n; (n = in.read(buffer)) != -1;) {
                    if (bytes.size() + n > 512 * 1024 || Thread.currentThread().isInterrupted())
                        throw new IOException();
                    bytes.write(buffer, 0, n);
                }
                JSONObject release = new JSONObject(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
                if (release.getBoolean("draft") || release.getBoolean("prerelease")) throw new IOException();
                return release.getString("tag_name");
            }
        } finally {
            request.disconnect();
        }
    }

    private ProjectLinks() {}
}
