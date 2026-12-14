package juloo.keyboard2.prefs;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.AttributeSet;
import juloo.keyboard2.Config;
import juloo.keyboard2.R;

/** The private mode in some apps, see [Config.private_mode]: the lowest
    level, which the private mode key can raise, or the only one, which the key
    can't change. Saved as a set of "package=rule" strings. */
public class AppsPrivateModePreference extends AppsPreference
{
  public static final String PREF = "private_mode_apps";

  /** The rule for an app. */
  public static final class Rule
  {
    /** One of [Config.PRIVATE_*]. */
    public final int level;
    /** Whether the level is the only one, otherwise it's the lowest. */
    public final boolean forced;

    Rule(int l, boolean f) { level = l; forced = f; }
  }

  /** The rules that can be chosen. */
  static final AppRules RULES = new AppRules(
      new String[]{ "min1", "min2", "only0", "only1", "only2" },
      new int[]{
        R.string.pref_private_mode_apps_min_no_learning,
        R.string.pref_private_mode_apps_min_full,
        R.string.pref_private_mode_apps_only_off,
        R.string.pref_private_mode_apps_only_no_learning,
        R.string.pref_private_mode_apps_only_full,
      },
      new int[]{
        R.string.pref_private_mode_apps_min_no_learning_short,
        R.string.pref_private_mode_apps_min_full_short,
        R.string.pref_private_mode_apps_only_off_short,
        R.string.pref_private_mode_apps_only_no_learning_short,
        R.string.pref_private_mode_apps_only_full_short,
      },
      R.string.pref_private_mode_apps_default);

  public AppsPrivateModePreference(Context ctx, AttributeSet attrs)
  {
    super(ctx, attrs);
  }

  @Override
  protected boolean rules() { return true; }

  /** The rule for [pkg] or [null]. */
  public static Rule get(SharedPreferences prefs, String pkg)
  {
    String code = RULES.get(prefs.getStringSet(PREF, null), pkg);
    if (code == null)
      return null;
    int level = code.charAt(code.length() - 1) - '0';
    if (level < Config.PRIVATE_OFF || level > Config.PRIVATE_FULL)
      return null;
    return new Rule(level, code.startsWith("only"));
  }
}
