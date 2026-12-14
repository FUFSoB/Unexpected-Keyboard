package juloo.keyboard2;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.inputmethodservice.InputMethodService;
import java.util.List;

/** Choose the active profile from the keyboard, see [Profiles]. Opened by
    holding the layout switching key or the [profile] key. Also splits or joins
    the keyboard, which has no key of its own by default. */
public final class ProfileChooser
{
  /** [on_change] is called when the keyboard must be refreshed, see
      [Config.set_profile]. */
  public static void choose(final InputMethodService ims,
      final SharedPreferences prefs, final Runnable on_change)
  {
    final Config config = Config.globalConfig();
    final List<Profiles.Profile> ps = Profiles.load(prefs, ims.getResources());
    String current = (config.active_profile == null) ? ""
      : config.active_profile.id;
    String[] labels = new String[ps.size() + 1];
    labels[0] = ims.getString(R.string.profile_none);
    int checked = 0;
    for (int i = 0; i < ps.size(); i++)
    {
      labels[i + 1] = ps.get(i).label();
      if (ps.get(i).id.equals(current))
        checked = i + 1;
    }
    AlertDialog dialog = Utils.ime_dialog_builder(ims)
      .setTitle(R.string.profiles_title)
      .setSingleChoiceItems(labels, checked, new DialogInterface.OnClickListener()
          {
            public void onClick(DialogInterface d, int which)
            {
              d.dismiss();
              if (!config.set_profile((which == 0) ? null
                    : ps.get(which - 1).id))
                on_change.run();
            }
          })
      .setNeutralButton(config.split_layout ? R.string.split_join
          : R.string.split_split, new DialogInterface.OnClickListener()
          {
            public void onClick(DialogInterface _d, int _w)
            {
              config.toggle_split_layout(ims.getResources());
            }
          })
      .setPositiveButton(R.string.profiles_settings,
          new DialogInterface.OnClickListener()
          {
            public void onClick(DialogInterface _d, int _w)
            {
              ims.startActivity(new Intent(ims, ProfilesActivity.class)
                  .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            }
          })
      .create();
    Utils.show_dialog_on_ime(dialog, ims);
  }
}
