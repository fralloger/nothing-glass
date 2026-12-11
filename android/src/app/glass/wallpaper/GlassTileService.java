package app.glass.wallpaper;

import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** The toggle in the notification shade. */
public class GlassTileService extends TileService {
    @Override
    public void onStartListening() {
        show();
    }

    @Override
    public void onClick() {
        Prefs.setEnabled(this, !Prefs.enabled(this));
        show();
    }

    private void show() {
        Tile tile = getQsTile();
        if (tile == null) return;
        boolean on = Prefs.enabled(this);
        tile.setState(on ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.setSubtitle(on ? "Вкл" : "Выкл");
        tile.updateTile();
    }
}
