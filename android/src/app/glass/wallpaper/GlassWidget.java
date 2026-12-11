package app.glass.wallpaper;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

/** Round on/off button for the home screen. */
public class GlassWidget extends AppWidgetProvider {
    private static final String ACTION_TOGGLE = "app.glass.wallpaper.TOGGLE";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (ACTION_TOGGLE.equals(intent.getAction())) {
            Prefs.setEnabled(context, !Prefs.enabled(context));
        } else {
            super.onReceive(context, intent);
        }
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        updateAll(context);
    }

    static void updateAll(Context context) {
        boolean on = Prefs.enabled(context);
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget);
        views.setInt(R.id.button, "setBackgroundResource", on ? R.drawable.widget_on : R.drawable.widget_off);
        views.setInt(R.id.button, "setColorFilter", on ? 0xFF000000 : 0xFFFFFFFF);
        views.setOnClickPendingIntent(R.id.button, PendingIntent.getBroadcast(context, 0,
                new Intent(context, GlassWidget.class).setAction(ACTION_TOGGLE),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        AppWidgetManager.getInstance(context)
                .updateAppWidget(new ComponentName(context, GlassWidget.class), views);
    }
}
