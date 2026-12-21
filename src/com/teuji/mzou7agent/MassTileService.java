package com.teuji.mzou7agent;

import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/**
 * v15 (MASS): quick-settings tile that launches the platform.
 * Double-press power is reserved by Android/Samsung for the camera
 * and cannot be taken by a normal app, so the tile (plus bubble
 * double-tap, long-press back, volume keys, wake-by-name) is the
 * practical launch path. Toggleable in Settings > Launch methods.
 */
public class MassTileService extends TileService {

    @Override
    public void onStartListening() {
        super.onStartListening();
        Tile tile = getQsTile();
        if (tile == null) return;
        boolean on = PlatformSettings.launchEnabled(this, "tile");
        tile.setState(on ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.setLabel("MZOU/7 AI");
        if (Build.VERSION.SDK_INT >= 29) {
            tile.setSubtitle(on ? "MASS" : "MASS · مطفأة من الإعدادات");
        }
        tile.updateTile();
    }

    @Override
    public void onClick() {
        super.onClick();
        if (!PlatformSettings.launchEnabled(this, "tile")) return;
        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (Build.VERSION.SDK_INT >= 34) {
            android.app.PendingIntent pending =
                    android.app.PendingIntent.getActivity(this, 0,
                            intent,
                            android.app.PendingIntent.FLAG_UPDATE_CURRENT
                                    | android.app.PendingIntent
                                            .FLAG_IMMUTABLE);
            startActivityAndCollapse(pending);
        } else {
            startActivityAndCollapse(intent);
        }
    }
}
