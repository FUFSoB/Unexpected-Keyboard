package juloo.keyboard2.prefs;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** The rules that can be chosen for each app in an [AppsPreference] whose
    [rules()] is true. Saved as a set of "package=code" strings. */
public final class AppRules
{
  /** Saved codes, in the order shown. */
  public final String[] codes;
  /** Shown in the dialog, for each code. */
  public final int[] entries;
  /** Shown next to the app in the list, for each code. */
  public final int[] short_entries;
  /** The entry that removes the rule. */
  public final int default_entry;

  public AppRules(String[] c, int[] e, int[] s, int d)
  {
    codes = c; entries = e; short_entries = s; default_entry = d;
  }

  /** The rules of the preference [key], [null] if it has none. */
  public static AppRules of_key(String key)
  {
    switch (key)
    {
      case AppsPrivateModePreference.PREF: return AppsPrivateModePreference.RULES;
      case AppsInputModePreference.PREF: return AppsInputModePreference.RULES;
      default: return null;
    }
  }

  /** The code of each app. Unknown codes are dropped. */
  public Map<String, String> parse(Set<String> entries)
  {
    Map<String, String> rules = new HashMap<String, String>();
    if (entries == null)
      return rules;
    for (String e : entries)
    {
      int sep = e.lastIndexOf('=');
      if (sep <= 0 || index_of_code(e.substring(sep + 1)) < 0)
        continue;
      rules.put(e.substring(0, sep), e.substring(sep + 1));
    }
    return rules;
  }

  /** The code for [pkg] in [entries] or [null]. */
  public String get(Set<String> entries, String pkg)
  {
    if (pkg == null || entries == null)
      return null;
    return parse(entries).get(pkg);
  }

  public int index_of_code(String code)
  {
    for (int i = 0; i < codes.length; i++)
      if (codes[i].equals(code))
        return i;
    return -1;
  }
}
