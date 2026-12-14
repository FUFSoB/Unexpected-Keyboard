package juloo.keyboard2;

import android.annotation.TargetApi;
import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build.VERSION;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Quick Settings tile that shows the keyboard over whatever is on screen,
    even where there is no text field. Keys go to the app as key events, for
    its shortcuts. See [ShowKeyboardActivity]. */
@TargetApi(24)
public class KeyboardTileService extends TileService
{
  @Override
  public void onStartListening()
  {
    Tile tile = getQsTile();
    if (tile == null)
      return;
    tile.setState(Tile.STATE_INACTIVE);
    tile.updateTile();
  }

  @Override
  public void onClick()
  {
    if (isLocked())
      unlockAndRun(new Runnable() {
        public void run() { open(); }
      });
    else
      open();
  }

  void open()
  {
    Intent intent = new Intent(this, ShowKeyboardActivity.class)
      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    // Starting an activity from an Intent is refused from API 34.
    if (VERSION.SDK_INT >= 34)
      startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent,
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
    else
      startActivityAndCollapse(intent);
  }
}
