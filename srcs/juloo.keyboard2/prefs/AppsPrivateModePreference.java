package juloo.keyboard2.prefs;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.AttributeSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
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

  /** The rules that can be chosen, in the order shown. */
  static final String[] CODES =
    { "min1", "min2", "only0", "only1", "only2" };
  static final int[] ENTRIES = {
    R.string.pref_private_mode_apps_min_no_learning,
    R.string.pref_private_mode_apps_min_full,
    R.string.pref_private_mode_apps_only_off,
    R.string.pref_private_mode_apps_only_no_learning,
    R.string.pref_private_mode_apps_only_full,
  };
  static final int[] SHORT_ENTRIES = {
    R.string.pref_private_mode_apps_min_no_learning_short,
    R.string.pref_private_mode_apps_min_full_short,
    R.string.pref_private_mode_apps_only_off_short,
    R.string.pref_private_mode_apps_only_no_learning_short,
    R.string.pref_private_mode_apps_only_full_short,
  };

  public AppsPrivateModePreference(Context ctx, AttributeSet attrs)
  {
    super(ctx, attrs);
  }

  @Override
  protected boolean rules() { return true; }

  /** The rule for [pkg] or [null]. */
  public static Rule get(SharedPreferences prefs, String pkg)
  {
    if (pkg == null)
      return null;
    Set<String> entries = prefs.getStringSet(PREF, null);
    if (entries == null)
      return null;
    String code = parse(entries).get(pkg);
    if (code == null)
      return null;
    int level = code.charAt(code.length() - 1) - '0';
    if (level < Config.PRIVATE_OFF || level > Config.PRIVATE_FULL)
      return null;
    return new Rule(level, code.startsWith("only"));
  }

  static Map<String, String> parse(Set<String> entries)
  {
    Map<String, String> rules = new HashMap<String, String>();
    for (String e : entries)
    {
      int sep = e.lastIndexOf('=');
      if (sep <= 0 || index_of_code(e.substring(sep + 1)) < 0)
        continue;
      rules.put(e.substring(0, sep), e.substring(sep + 1));
    }
    return rules;
  }

  static int index_of_code(String code)
  {
    for (int i = 0; i < CODES.length; i++)
      if (CODES[i].equals(code))
        return i;
    return -1;
  }
}
