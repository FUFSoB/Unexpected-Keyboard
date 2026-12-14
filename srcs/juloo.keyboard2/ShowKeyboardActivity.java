package juloo.keyboard2;

import android.app.Activity;
import android.content.ComponentName;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Toast;

/** Started by the Quick Settings tile, which can only close the notification
    shade by starting an activity. It finishes at once, which gives the focus
    back to the app below, and the keyboard then shows itself over that
    app. */
public class ShowKeyboardActivity extends Activity
{
  @Override
  public void onCreate(Bundle savedInstanceState)
  {
    super.onCreate(savedInstanceState);
    if (is_keyboard_selected())
      Keyboard2.show_over_next_window();
    else
      Toast.makeText(this, R.string.keyboard_tile_not_selected,
          Toast.LENGTH_LONG).show();
    finish();
    overridePendingTransition(0, 0);
  }

  boolean is_keyboard_selected()
  {
    String id = Settings.Secure.getString(getContentResolver(),
        Settings.Secure.DEFAULT_INPUT_METHOD);
    ComponentName c = (id == null) ? null : ComponentName.unflattenFromString(id);
    return c != null && getPackageName().equals(c.getPackageName());
  }
}
