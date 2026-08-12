package np.edu.mangalsingh.routine;

import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;

import androidx.core.app.NotificationCompat;

public class BellReceiver extends BroadcastReceiver {
    private static MediaPlayer player;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!NativeBellPlugin.ACTION_BELL.equals(intent.getAction())) return;

        NativeBellPlugin.ensureChannel(context);

        String title = intent.getStringExtra("title");
        String bellCount = intent.getStringExtra("bellCount");
        if (title == null) title = "विद्यालय घण्टी";
        if (bellCount == null) bellCount = "1";

        fireNow(context, "🔔 " + title,
                bellCount.equals("continuous")
                        ? "लगातार घण्टी — MS Routine"
                        : bellCount + " पटक घण्टी — MS Routine");

        NativeBellPlugin.rescheduleOne(context, intent);
    }

    public static void fireNow(Context context, String title, String body) {
        NativeBellPlugin.ensureChannel(context);
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);

        int notificationId = (int)(System.currentTimeMillis() & 0x7fffffff);
        NotificationCompat.Builder b = new NotificationCompat.Builder(context, NativeBellPlugin.CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(title)
                .setContentText(body)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setAutoCancel(true)
                .setDefaults(0);

        if (nm != null) nm.notify(notificationId, b.build());

        int count = 1;
        if (body.contains("लगातार")) count = 6;
        else {
            try {
                String digits = body.replaceAll("[^0-9]", "");
                if (!digits.isEmpty()) count = Math.max(1, Math.min(10, Integer.parseInt(digits)));
            } catch (Exception ignored) {}
        }
        playBellRepeated(context, count);
    }

    private static void playBellRepeated(Context context, int count) {
        try {
            int resId = context.getResources().getIdentifier("bell", "raw", context.getPackageName());
            if (resId == 0) return;
            final int[] left = {count};
            final Handler handler = new Handler(Looper.getMainLooper());
            Runnable[] r = new Runnable[1];

            r[0] = () -> {
                try {
                    if (left[0] <= 0) return;
                    if (player != null) {
                        try { player.release(); } catch (Exception ignored) {}
                    }
                    player = MediaPlayer.create(context.getApplicationContext(), resId);
                    if (player == null) return;
                    left[0]--;
                    player.setOnCompletionListener(mp -> {
                        try { mp.release(); } catch (Exception ignored) {}
                        player = null;
                        if (left[0] > 0) handler.postDelayed(r[0], 250);
                    });
                    player.start();
                } catch (Exception ignored) {}
            };
            r[0].run();
        } catch (Exception ignored) {}
    }
}
