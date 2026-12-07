package juloo.keyboard2;

import android.content.Context;
import android.content.SharedPreferences;
import android.preference.TwoStatePreference;
import android.preference.ListPreference;
import android.preference.MultiSelectListPreference;
import android.preference.Preference;
import android.preference.PreferenceGroup;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.TreeSet;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeMap;
import juloo.keyboard2.dict.Dictionaries;
import juloo.keyboard2.prefs.ExtraKeysPreference;
import juloo.keyboard2.prefs.IntSlideBarPreference;
import juloo.keyboard2.prefs.LayoutOverridesPreference;
import juloo.keyboard2.prefs.ListGroupPreference;
import juloo.keyboard2.prefs.SlideBarPreference;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Export the settings to a JSON document and import them back.
    The options that are exported and the values that are accepted are those of
    the settings screen, new options do not need to be declared here.
    Data that are not settings are not exported: the clipboard (history and
    pinned), the emoji usage and the content of the dictionaries. */
public final class SettingsBackup
{
  static final String TYPE = "unexpected-keyboard-settings";
  /** Set from the clipboard pane and not present in the settings screen. It is
      stored in the keyboard's preferences only. */
  static final String PREF_CLIPBOARD_HISTORY = "clipboard_history_enabled";

  /** Checked settings, ready to be applied. */
  final Map<String, Object> _settings;
  /** Might be [null]. */
  final Boolean _clipboard_history;
  final Map<String, String> _dictionary_selection;

  SettingsBackup(Map<String, Object> settings, Boolean clipboard_history,
      Map<String, String> dictionary_selection)
  {
    _settings = settings;
    _clipboard_history = clipboard_history;
    _dictionary_selection = dictionary_selection;
  }

  /** [screen] is the root of the settings screen. */
  public static String export(Context ctx, PreferenceGroup screen)
    throws JSONException
  {
    SharedPreferences prefs = screen.getSharedPreferences();
    Map<String, Object> values = filter_settings(screen, prefs.getAll());
    // Sets are written as JSON arrays.
    for (Map.Entry<String, Object> e : values.entrySet())
      if (e.getValue() instanceof Set)
        e.setValue(new JSONArray(new TreeSet<Object>((Set<?>)e.getValue())));
    JSONObject settings = new JSONObject(values);
    settings.put(PREF_CLIPBOARD_HISTORY,
        DirectBootAwarePreferences.get_shared_preferences(ctx)
        .getBoolean(PREF_CLIPBOARD_HISTORY, true));
    return new JSONObject()
      .put("type", TYPE)
      .put("version", prefs.getInt("version", 0))
      .put("settings", settings)
      .put("dictionary_selection",
          new JSONObject(Dictionaries.instance(ctx).get_selections()))
      .toString(2);
  }

  /** Read an exported document without changing the current settings. Throws an
      exception if [text] is not an exported document. Options that are unknown
      or have an invalid value are ignored. */
  public static SettingsBackup parse(Context ctx, PreferenceGroup screen,
      String text) throws Exception
  {
    JSONObject doc = new JSONObject(text);
    if (!TYPE.equals(doc.optString("type")))
      throw new Exception("Unknown file type");
    JSONObject settings_obj = doc.getJSONObject("settings");
    Map<String, Object> settings = filter_settings(screen,
        migrate(ctx, doc.getInt("version"), map_of_json(settings_obj)));
    if (!settings.containsKey("layouts"))
      throw new Exception("Invalid layouts");
    Object clipboard_history = settings_obj.opt(PREF_CLIPBOARD_HISTORY);
    Map<String, String> selection = new HashMap<String, String>();
    JSONObject selection_obj = doc.optJSONObject("dictionary_selection");
    if (selection_obj != null)
      for (Map.Entry<String, Object> e : map_of_json(selection_obj).entrySet())
        if (e.getValue() instanceof String)
          selection.put(e.getKey(), (String)e.getValue());
    return new SettingsBackup(settings,
        (clipboard_history instanceof Boolean) ? (Boolean)clipboard_history : null,
        selection);
  }

  /** Replace the current settings. Options that are not in the document are
      reset to their default value. */
  public void apply(Context ctx, SharedPreferences prefs)
  {
    Dictionaries.instance(ctx).set_selections(_dictionary_selection);
    Map<String, Object> values = new HashMap<String, Object>(_settings);
    // Already migrated by [parse].
    values.put("version", Config.CONFIG_VERSION);
    values.put("need_migration", false);
    replace(values, prefs);
    if (_clipboard_history != null)
      values.put(PREF_CLIPBOARD_HISTORY, _clipboard_history);
    replace(values, DirectBootAwarePreferences.get_shared_preferences(ctx));
  }

  /** State that is not a setting and is not exported. */
  static final String[] PRESERVED_KEYS = new String[]{
    VoiceImeSwitcher.PREF_LAST_USED, VoiceImeSwitcher.PREF_KNOWN_IMES
  };

  static void replace(Map<String, Object> values, SharedPreferences prefs)
  {
    Map<String, Object> v = new HashMap<String, Object>(values);
    Map<String, ?> current = prefs.getAll();
    for (String k : PRESERVED_KEYS)
      if (current.containsKey(k))
        v.put(k, current.get(k));
    DirectBootAwarePreferences.replace_shared_preferences(v, prefs);
  }

  /** Upgrade settings exported by an older version of the app. */
  static Map<String, ?> migrate(Context ctx, int version,
      Map<String, Object> settings)
  {
    SharedPreferences tmp =
      ctx.getSharedPreferences("settings_import", Context.MODE_PRIVATE);
    settings.put("version", version);
    DirectBootAwarePreferences.replace_shared_preferences(settings, tmp);
    try
    {
      Config.migrate(tmp);
      return new HashMap<String, Object>(tmp.getAll());
    }
    finally
    {
      tmp.edit().clear().apply();
    }
  }

  /** Keep only the options present in the settings screen with a valid value.
      This is important because the keyboard might crash when reading an option
      that has an unexpected type or value. */
  static Map<String, Object> filter_settings(PreferenceGroup screen,
      Map<String, ?> values)
  {
    // Sorted to make the exported files easy to compare.
    Map<String, Object> dst = new TreeMap<String, Object>();
    filter_group(screen, values, dst);
    return dst;
  }

  static void filter_group(PreferenceGroup group, Map<String, ?> values,
      Map<String, Object> dst)
  {
    for (int i = 0; i < group.getPreferenceCount(); i++)
    {
      Preference p = group.getPreference(i);
      if (p instanceof ExtraKeysPreference)
      {
        // The checkboxes are not created until the preference is attached.
        for (String key_name : ExtraKeysPreference.extra_keys)
        {
          String key = ExtraKeysPreference.pref_key_of_key_name(key_name);
          if (values.get(key) instanceof Boolean)
            dst.put(key, values.get(key));
        }
      }
      else if (p instanceof PreferenceGroup && !(p instanceof ListGroupPreference))
        filter_group((PreferenceGroup)p, values, dst);
      else if (p.getKey() != null)
      {
        Object v = check_value(p, values.get(p.getKey()));
        if (v != null)
          dst.put(p.getKey(), v);
      }
    }
  }

  /** Returns a value that can be stored for preference [p] or [null] if [v] is
      not valid. */
  static Object check_value(Preference p, Object v)
  {
    if (p instanceof LayoutOverridesPreference)
      return LayoutOverridesPreference.check_saved_value(v);
    if (p instanceof TwoStatePreference)
      return (v instanceof Boolean) ? v : null;
    if (p instanceof MultiSelectListPreference)
      return (v instanceof Set) ? v : null;
    if (p instanceof ListPreference)
      return (v instanceof String
          && ((ListPreference)p).findIndexOfValue((String)v) >= 0) ? v : null;
    if (p instanceof ListGroupPreference)
      return (v instanceof String) ?
        ((ListGroupPreference)p).check_saved_value((String)v) : null;
    if (!(v instanceof Number) || Double.isNaN(((Number)v).doubleValue()))
      return null;
    if (p instanceof IntSlideBarPreference)
      return ((IntSlideBarPreference)p).clamp(((Number)v).intValue());
    if (p instanceof SlideBarPreference)
      return ((SlideBarPreference)p).clamp(((Number)v).floatValue());
    return null;
  }

  /** Values have the types supported by [SharedPreferences]. */
  static Map<String, Object> map_of_json(JSONObject obj) throws JSONException
  {
    Map<String, Object> dst = new HashMap<String, Object>();
    Iterator<String> keys = obj.keys();
    while (keys.hasNext())
    {
      String k = keys.next();
      Object v = obj.get(k);
      if (v instanceof JSONArray)
      {
        JSONArray a = (JSONArray)v;
        Set<String> set = new HashSet<String>();
        for (int i = 0; i < a.length(); i++)
          if (a.get(i) instanceof String)
            set.add((String)a.get(i));
        v = set;
      }
      dst.put(k, (v instanceof Double) ? (Object)((Double)v).floatValue() : v);
    }
    return dst;
  }
}
