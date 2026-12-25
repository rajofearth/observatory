package dev.observatory.probe;
import android.content.SharedPreferences;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/** Probe only: does not inspect extras, contents, sender, title, or any non-WhatsApp notification. */
public final class SignalListener extends NotificationListenerService {
    static final String PREFS = "probe_state";
    static volatile boolean connected = false;
    private SharedPreferences prefs() { return getSharedPreferences(PREFS, MODE_PRIVATE); }
    @Override public void onListenerConnected() { connected = true; prefs().edit().putLong("listener_connected_ms", System.currentTimeMillis()).apply(); }
    @Override public void onListenerDisconnected() { connected = false; prefs().edit().putLong("listener_disconnected_ms", System.currentTimeMillis()).apply(); }
    @Override public void onNotificationPosted(StatusBarNotification n) {
        if (n == null) return;
        String pkg=n.getPackageName();
        if (!ProbePolicy.isWhatsApp(pkg)) return;
        // Android can update one notification repeatedly; count callback events, not presumed messages.
        if (!prefs().getBoolean("signal_test_active", false)) return;
        long now = System.currentTimeMillis(), end = prefs().getLong("signal_test_end_ms", 0);
        if (!ProbePolicy.isActiveSignal(pkg,true,now,end)) { prefs().edit().putBoolean("signal_test_active", false).apply(); return; }
        prefs().edit().putLong("signal_callbacks", prefs().getLong("signal_callbacks", 0) + 1)
                .putLong("signal_last_ms", now).apply();
    }
}
