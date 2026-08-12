package np.edu.mangalsingh.routine;

import android.Manifest;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Calendar;

@CapacitorPlugin(name = "NativeBell")
public class NativeBellPlugin extends Plugin {
    public static final String CHANNEL_ID = "school-bell-channel-v2";
    public static final String PREFS = "ms_routine_native_bell";
    public static final String KEY_ENABLED = "enabled";
    public static final String KEY_SCHEDULE = "schedule";
    public static final String KEY_DISMISSAL = "dismissal";
    public static final int REQ_BASE = 5000;
    public static final int REQ_DISMISSAL = 5999;
    public static final String ACTION_BELL = "np.edu.mangalsingh.routine.BELL";

    @PluginMethod
    public void enable(PluginCall call) {
        Context ctx = getContext();
        ensureChannel(ctx);

        requestNotificationPermissionIfNeeded();
        requestExactAlarmAccessIfNeeded();

        JSONArray periods = call.getArray("periods", new JSArray()).toJSONArray();
        int dismissalHour = call.getInt("dismissalHour", 16);
        int dismissalMinute = call.getInt("dismissalMinute", 0);

        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_ENABLED, true)
                .putString(KEY_SCHEDULE, periods.toString())
                .putString(KEY_DISMISSAL, dismissalHour + ":" + dismissalMinute)
                .apply();

        if (canScheduleExactAlarms(ctx)) {
            scheduleFromJson(ctx, periods, dismissalHour, dismissalMinute);
            requestBatteryOptimizationExemptionIfPossible(ctx);
        }

        JSObject ret = new JSObject();
        ret.put("enabled", true);
        ret.put("exactAlarmGranted", canScheduleExactAlarms(ctx));
        ret.put("notificationGranted", Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED);
        call.resolve(ret);
    }

    @PluginMethod
    public void disable(PluginCall call) {
        Context ctx = getContext();
        cancelAll(ctx);
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, false).apply();
        call.resolve();
    }

    @PluginMethod
    public void test(PluginCall call) {
        Context ctx = getContext();
        ensureChannel(ctx);
        BellReceiver.fireNow(ctx, "🔔 घण्टी प्रणाली परीक्षण", "MS Routine — पृष्ठभूमि घण्टी परीक्षण");
        call.resolve();
    }

    private void requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(getContext(), Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(getActivity(),
                    new String[]{Manifest.permission.POST_NOTIFICATIONS}, 7301);
        }
    }

    private static boolean canScheduleExactAlarms(Context ctx) {
        if (Build.VERSION.SDK_INT < 31) return true;
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        return am != null && am.canScheduleExactAlarms();
    }

    private void requestExactAlarmAccessIfNeeded() {
        if (Build.VERSION.SDK_INT >= 31 && !canScheduleExactAlarms(getContext())) {
            try {
                Intent intent = new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM);
                intent.setData(Uri.parse("package:" + getContext().getPackageName()));
                getActivity().startActivity(intent);
            } catch (Exception ignored) {}
        }
    }

    private void requestBatteryOptimizationExemptionIfPossible(Context ctx) {
        if (Build.VERSION.SDK_INT >= 23) {
            try {
                android.os.PowerManager pm = (android.os.PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
                if (pm != null && !pm.isIgnoringBatteryOptimizations(ctx.getPackageName())) {
                    Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                    intent.setData(Uri.parse("package:" + ctx.getPackageName()));
                    getActivity().startActivity(intent);
                }
            } catch (Exception ignored) {}
        }
    }

    public static void ensureChannel(Context ctx) {
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null || Build.VERSION.SDK_INT < 26) return;

        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            int resId = ctx.getResources().getIdentifier("bell", "raw", ctx.getPackageName());
            Uri sound = resId == 0 ? null :
                    Uri.parse("android.resource://" + ctx.getPackageName() + "/" + resId);
            android.media.AudioAttributes attrs = new android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_ALARM)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();

            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, "स्कुल घण्टी (School Bell)",
                    NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("MS Routine को ठ्याक्कै समयमा बज्ने विद्यालय घण्टी");
            if (sound != null) ch.setSound(sound, attrs);
            ch.enableVibration(true);
            ch.setVibrationPattern(new long[]{0, 350, 150, 350, 150, 500});
            ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(ch);
        }
    }

    private void scheduleFromJson(Context ctx, JSONArray periods, int dismissalHour, int dismissalMinute) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;

        cancelAll(ctx);

        for (int i = 0; i < periods.length(); i++) {
            try {
                JSONObject p = periods.getJSONObject(i);
                int start = p.getInt("start");
                scheduleDaily(ctx, am, REQ_BASE + i, start / 60, start % 60,
                        p.optString("name", "कक्षा"),
                        p.optString("bellCount", "1"));
            } catch (Exception ignored) {}
        }

        scheduleDaily(ctx, am, REQ_DISMISSAL, dismissalHour, dismissalMinute,
                "विद्यालय समय समाप्त भयो!", "continuous");
    }

    public static void rescheduleFromPrefs(Context ctx) {
        android.content.SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!sp.getBoolean(KEY_ENABLED, false) || !canScheduleExactAlarms(ctx)) return;

        ensureChannel(ctx);
        try {
            JSONArray periods = new JSONArray(sp.getString(KEY_SCHEDULE, "[]"));
            String[] dm = sp.getString(KEY_DISMISSAL, "16:0").split(":");
            int dh = Integer.parseInt(dm[0]), dmin = Integer.parseInt(dm[1]);
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;

            for (int i = 0; i < periods.length(); i++) {
                JSONObject p = periods.getJSONObject(i);
                int start = p.getInt("start");
                scheduleDaily(ctx, am, REQ_BASE + i, start / 60, start % 60,
                        p.optString("name", "कक्षा"),
                        p.optString("bellCount", "1"));
            }
            scheduleDaily(ctx, am, REQ_DISMISSAL, dh, dmin,
                    "विद्यालय समय समाप्त भयो!", "continuous");
        } catch (Exception ignored) {}
    }

    private static void scheduleDaily(Context ctx, AlarmManager am, int requestCode,
                                      int hour, int minute, String title, String bellCount) {
        Intent intent = new Intent(ctx, BellReceiver.class);
        intent.setAction(ACTION_BELL);
        intent.putExtra("title", title);
        intent.putExtra("bellCount", bellCount);
        intent.putExtra("requestCode", requestCode);

        PendingIntent pi = PendingIntent.getBroadcast(ctx, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Calendar now = Calendar.getInstance();
        Calendar next = Calendar.getInstance();
        next.set(Calendar.HOUR_OF_DAY, hour);
        next.set(Calendar.MINUTE, minute);
        next.set(Calendar.SECOND, 0);
        next.set(Calendar.MILLISECOND, 0);
        if (!next.after(now)) next.add(Calendar.DAY_OF_YEAR, 1);

        if (Build.VERSION.SDK_INT >= 23)
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.getTimeInMillis(), pi);
        else
            am.setExact(AlarmManager.RTC_WAKEUP, next.getTimeInMillis(), pi);
    }

    public static void rescheduleOne(Context ctx, Intent received) {
        int requestCode = received.getIntExtra("requestCode", -1);
        if (requestCode < 0) return;

        android.content.SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!sp.getBoolean(KEY_ENABLED, false) || !canScheduleExactAlarms(ctx)) return;

        int hour = 16, minute = 0;
        try {
            if (requestCode == REQ_DISMISSAL) {
                String[] dm = sp.getString(KEY_DISMISSAL, "16:0").split(":");
                hour = Integer.parseInt(dm[0]); minute = Integer.parseInt(dm[1]);
            } else {
                JSONArray arr = new JSONArray(sp.getString(KEY_SCHEDULE, "[]"));
                int idx = requestCode - REQ_BASE;
                if (idx >= 0 && idx < arr.length()) {
                    int start = arr.getJSONObject(idx).getInt("start");
                    hour = start / 60; minute = start % 60;
                }
            }
        } catch (Exception ignored) {}

        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;

        Intent nextIntent = new Intent(ctx, BellReceiver.class);
        nextIntent.setAction(ACTION_BELL);
        nextIntent.putExtra("title", received.getStringExtra("title"));
        nextIntent.putExtra("bellCount", received.getStringExtra("bellCount"));
        nextIntent.putExtra("requestCode", requestCode);

        PendingIntent pi = PendingIntent.getBroadcast(ctx, requestCode, nextIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Calendar target = Calendar.getInstance();
        target.add(Calendar.DAY_OF_YEAR, 1);
        target.set(Calendar.HOUR_OF_DAY, hour);
        target.set(Calendar.MINUTE, minute);
        target.set(Calendar.SECOND, 0);
        target.set(Calendar.MILLISECOND, 0);

        if (Build.VERSION.SDK_INT >= 23)
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, target.getTimeInMillis(), pi);
        else
            am.setExact(AlarmManager.RTC_WAKEUP, target.getTimeInMillis(), pi);
    }

    private void cancelAll(Context ctx) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;

        for (int i = REQ_BASE; i < REQ_BASE + 100; i++) {
            Intent intent = new Intent(ctx, BellReceiver.class).setAction(ACTION_BELL);
            PendingIntent pi = PendingIntent.getBroadcast(ctx, i, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            am.cancel(pi);
            pi.cancel();
        }

        Intent intent = new Intent(ctx, BellReceiver.class).setAction(ACTION_BELL);
        PendingIntent d = PendingIntent.getBroadcast(ctx, REQ_DISMISSAL, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        am.cancel(d);
        d.cancel();
    }
}
