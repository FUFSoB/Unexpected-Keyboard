package juloo.keyboard2.prefs;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.AttributeSet;
import juloo.keyboard2.R;

/** How keys are sent in some apps, overriding the "input_mode" setting, see
    [Config.input_physical]. */
public class AppsInputModePreference extends AppsPreference
{
  public static final String PREF = "input_mode_apps";

  static final AppRules RULES = new AppRules(
      new String[]{ "text", "physical" },
      new int[]{
        R.string.pref_input_mode_text,
        R.string.pref_input_mode_physical,
      },
      new int[]{
        R.string.pref_input_mode_text_short,
        R.string.pref_input_mode_physical_short,
      },
      R.string.pref_input_mode_apps_default);

  public AppsInputModePreference(Context ctx, AttributeSet attrs)
  {
    super(ctx, attrs);
  }

  @Override
  protected boolean rules() { return true; }

  /** The mode for [pkg], "text" or "physical", or [null] to use the setting. */
  public static String get(SharedPreferences prefs, String pkg)
  {
    return RULES.get(prefs.getStringSet(PREF, null), pkg);
  }
}
