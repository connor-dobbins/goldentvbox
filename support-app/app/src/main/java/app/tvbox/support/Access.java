package app.tvbox.support;

import android.Manifest;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;

/**
 * Keeps the remote way in open. The owner and their bot reach this box with ADB; if debugging were switched
 * off, or Android forgot the approved computers after a quiet week, nobody could help without a visit.
 *
 * Needs a permission that only ADB can give, once:
 *   adb shell pm grant app.tvbox.support android.permission.WRITE_SECURE_SETTINGS
 * Without it this class changes nothing and says so in the log.
 */
final class Access {
    private static final String TAG = "TvSupport";
    private static final int JOB_ID = 7;
    /** One check after a restart, run as soon as a network is up (see schedule()). */
    private static final int JOB_ID_AFTER_BOOT = 8;
    /** Wireless debugging (Android 11+). Not in the public Settings.Global constants. */
    static final String ADB_WIFI_ENABLED = "adb_wifi_enabled";
    /** JobScheduler's minimum period. Wireless debugging also goes off when the Wi-Fi reconnects. */
    private static final long PERIOD_MS = 15 * 60 * 1000L;

    private Access() {}

    /** True when this app may write the settings below. */
    static boolean permitted(Context context) {
        return context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS)
                == PackageManager.PERMISSION_GRANTED;
    }

    /** Whether debugging is on right now, for the report sent with a help request. */
    static boolean adbOn(Context context) {
        return Settings.Global.getInt(context.getContentResolver(), Settings.Global.ADB_ENABLED, 0) == 1;
    }

    /** Whether Wireless debugging is on right now (always false before Android 11). */
    static boolean adbWifiOn(Context context) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                && Settings.Global.getInt(context.getContentResolver(), ADB_WIFI_ENABLED, 0) == 1;
    }

    /** Puts the settings back if something changed them. Safe to call often. */
    static void ensure(Context context) {
        if (!permitted(context)) {
            Log.w(TAG, "cannot guard debugging: WRITE_SECURE_SETTINGS not granted");
            return;
        }
        ContentResolver r = context.getContentResolver();
        try {
            // Developer options on, or the debugging switch below is ignored on some builds.
            set(r, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 1);
            // Debugging itself (the same switch as Developer options > USB debugging).
            set(r, Settings.Global.ADB_ENABLED, 1);
            // 0 = never forget an approved computer. The default forgets one unused for 7 days.
            set(r, "adb_allowed_connection_time", 0);
            // Wireless debugging: boxes with no fixed port 5555 (Chromecast with Google TV) switch it
            // off at every restart and Wi-Fi reconnect. Turning it back on picks a new random port;
            // the bot finds it by probing (hermes/scripts/find-adb-port.py), so nothing is reported.
            // Android only keeps it on while Wi-Fi is connected to a network marked "Always allow".
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) set(r, ADB_WIFI_ENABLED, 1);
        } catch (RuntimeException e) {
            Log.w(TAG, "could not guard debugging: " + e);
        }
    }

    private static final String TAILSCALE = "com.tailscale.ipn";

    /**
     * Asks Tailscale to connect when no VPN is up. Always-on VPN starts it at boot, but when Wi-Fi drops
     * and comes back Tailscale can stay off (seen on a Chromecast HD, Android 14), and then the box is
     * out of reach until the next restart. Tailscale ignores the request while it is connected, and it
     * is only sent when no VPN network exists, so an owner's deliberate Disconnect lasts at most until
     * the next check.
     */
    static void keepTailscale(Context context) {
        try {
            context.getPackageManager().getPackageInfo(TAILSCALE, 0);
        } catch (PackageManager.NameNotFoundException e) {
            return;
        }
        ConnectivityManager cm = context.getSystemService(ConnectivityManager.class);
        if (cm == null) return;
        for (Network n : cm.getAllNetworks()) {
            NetworkCapabilities c = cm.getNetworkCapabilities(n);
            if (c != null && c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return;
        }
        Intent i = new Intent(TAILSCALE + ".CONNECT_VPN");
        i.setClassName(TAILSCALE, TAILSCALE + ".IPNReceiver");
        context.sendBroadcast(i);
        Log.i(TAG, "no VPN up: asked Tailscale to connect");
    }

    private static void set(ContentResolver r, String key, int want) {
        if (Settings.Global.getInt(r, key, -1) == want) return;
        Settings.Global.putInt(r, key, want);
        Log.i(TAG, "restored " + key + "=" + want);
    }

    /** Checks again every 15 minutes, and after a restart: debugging settings and the Tailscale link. */
    static void schedule(Context context) {
        JobScheduler js = context.getSystemService(JobScheduler.class);
        if (js == null) return;
        JobInfo pending = js.getPendingJob(JOB_ID);
        // Replace the job an older version scheduled every six hours.
        if (pending != null && pending.getIntervalMillis() == PERIOD_MS) return;
        js.schedule(new JobInfo.Builder(JOB_ID, new ComponentName(context, Check.class))
                .setPeriodic(PERIOD_MS).setPersisted(true).build());
    }

    /** At boot Wi-Fi is usually not up yet, and Android refuses Wireless debugging without it. */
    static void scheduleAfterBoot(Context context) {
        JobScheduler js = context.getSystemService(JobScheduler.class);
        if (js == null) return;
        js.schedule(new JobInfo.Builder(JOB_ID_AFTER_BOOT, new ComponentName(context, Check.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setOverrideDeadline(10 * 60 * 1000L).build());
    }

    public static class Check extends JobService {
        @Override public boolean onStartJob(JobParameters params) {
            ensure(this);
            keepTailscale(this);
            return false;
        }
        @Override public boolean onStopJob(JobParameters params) {
            return false;
        }
    }

    public static class Boot extends BroadcastReceiver {
        @Override public void onReceive(Context context, Intent intent) {
            ensure(context);
            schedule(context);
            scheduleAfterBoot(context);
        }
    }
}
