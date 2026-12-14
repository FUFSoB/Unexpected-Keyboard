package juloo.keyboard2;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build.VERSION;
import android.preference.PreferenceManager;
import java.util.Map;
import java.util.Set;

public final class DirectBootAwarePreferences
{
  /* On API >= 24, preferences are read from the device protected storage. This
   * storage is less protected than the default, no personnal or sensitive
   * information is stored there (only the keyboard settings). This storage is
   * accessible during boot and allow the keyboard to read its settings and
   * allow typing the storage password. */
  public static SharedPreferences get_shared_preferences(Context context)
  {
    if (VERSION.SDK_INT < 24)
      return PreferenceManager.getDefaultSharedPreferences(context);
    SharedPreferences prefs = get_protected_prefs(context);
    check_need_migration(context, prefs);
    return prefs;
  }

  /* Copy shared preferences to device protected storage. Not using
   * [Context.moveSharedPreferencesFrom] because the settings activity still
   * use [PreferenceActivity], which can't work on a non-default shared
   * preference file. */
  public static void copy_preferences_to_protected_storage(Context context,
      SharedPreferences src)
  {
    if (VERSION.SDK_INT < 24)
      return;
    // The [KEYBOARD_OWNED] settings might be outdated in [src], they are
    // copied one by one when changed, see [copy_key].
    Map<String, Object> entries = new java.util.HashMap<String, Object>(src.getAll());
    for (String k : KEYBOARD_OWNED)
      entries.remove(k);
    SharedPreferences.Editor e = get_protected_prefs(context).edit();
    put_all(e, entries);
    e.apply();
  }

  /** Copy the setting [key] from [src], the preferences of the settings
      activity, to the keyboard's. Removed if it's not in [src]. */
  public static void copy_key(Context context, SharedPreferences src,
      String key)
  {
    if (VERSION.SDK_INT < 24)
      return;
    SharedPreferences.Editor e = get_protected_prefs(context).edit();
    Object v = src.getAll().get(key);
    if (v == null)
      e.remove(key);
    else
      put(e, key, v);
    e.apply();
  }

  /** Settings that the keyboard changes itself, with its keys. The settings
      activity copies them from the keyboard's preferences when it starts
      ([copy_keyboard_owned]) and copies them back only when they change
      ([copy_key]): a copy of all the settings would revert them. */
  public static final String[] KEYBOARD_OWNED = new String[]{
    "split_layout", "private_mode", Profiles.PREF_LIST, Profiles.PREF_CURRENT
  };

  /** Copy the [KEYBOARD_OWNED] settings from the keyboard's preferences to
      [dst], the preferences of the settings activity. */
  public static void copy_keyboard_owned(Context context, SharedPreferences dst)
  {
    if (VERSION.SDK_INT < 24)
      return; // Same preferences.
    Map<String, ?> src = get_protected_prefs(context).getAll();
    SharedPreferences.Editor e = dst.edit();
    for (String k : KEYBOARD_OWNED)
      put(e, k, src.get(k));
    e.apply();
  }

  /** Copy only the [KEYBOARD_OWNED] setting [key], when the keyboard's
      preferences report that it changed. The change might be the settings
      activity's own, in the middle of a change of several settings copied
      one by one ([copy_key]): the others are still outdated in the keyboard's
      preferences and copying them would revert them. */
  public static void copy_keyboard_owned(Context context, SharedPreferences dst,
      String key)
  {
    if (VERSION.SDK_INT < 24)
      return; // Same preferences.
    SharedPreferences.Editor e = dst.edit();
    put(e, key, get_protected_prefs(context).getAll().get(key));
    e.apply();
  }

  /** Load the default preferences. */
  static SharedPreferences get_protected_prefs(Context context)
  {
    String pref_name =
      PreferenceManager.getDefaultSharedPreferencesName(context);
    return get_protected_prefs(context, pref_name);
  }

  /** Load the specified preferences. */
  public static SharedPreferences get_protected_prefs(Context context,
      String pref_name)
  {
    if (VERSION.SDK_INT >= 24)
      context = context.createDeviceProtectedStorageContext();
    return context.getSharedPreferences(pref_name, Context.MODE_PRIVATE);
  }

  static void check_need_migration(Context app_context,
      SharedPreferences protected_prefs)
  {
    if (!protected_prefs.getBoolean("need_migration", true))
      return;
    SharedPreferences prefs;
    try
    {
      prefs = PreferenceManager.getDefaultSharedPreferences(app_context);
    }
    catch (Exception e)
    {
      // Device is locked, migrate later.
      return;
    }
    prefs.edit().putBoolean("need_migration", false).apply();
    copy_shared_preferences(prefs, protected_prefs);
  }

  static void copy_shared_preferences(SharedPreferences src, SharedPreferences dst)
  {
    SharedPreferences.Editor e = dst.edit();
    put_all(e, src.getAll());
    e.apply();
  }

  /** Make [dst] contain exactly [entries]. Do not use [clear()] to avoid
      notifying the listeners for values that didn't change. */
  static void replace_shared_preferences(Map<String, ?> entries,
      SharedPreferences dst)
  {
    SharedPreferences.Editor e = dst.edit();
    for (String k : dst.getAll().keySet())
      if (!entries.containsKey(k))
        e.remove(k);
    put_all(e, entries);
    e.apply();
  }

  static void put_all(SharedPreferences.Editor e, Map<String, ?> entries)
  {
    for (String k : entries.keySet())
      put(e, k, entries.get(k));
  }

  /** Does nothing if [v] is [null] or has a type that can't be stored. */
  static void put(SharedPreferences.Editor e, String k, Object v)
  {
    if (v instanceof Boolean)
      e.putBoolean(k, (Boolean)v);
    else if (v instanceof Float)
      e.putFloat(k, (Float)v);
    else if (v instanceof Integer)
      e.putInt(k, (Integer)v);
    else if (v instanceof Long)
      e.putLong(k, (Long)v);
    else if (v instanceof String)
      e.putString(k, (String)v);
    else if (v instanceof Set)
      e.putStringSet(k, (Set<String>)v);
  }
}
