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
import java.util.List;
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
  /** The profiles, checked, as [Profiles] stores them. [null] if the document
      has none, the current ones are kept. */
  final String _profiles;
  /** Id of the active profile, might be empty. */
  final String _profile_current;

  SettingsBackup(Map<String, Object> settings, Boolean clipboard_history,
      Map<String, String> dictionary_selection, String profiles,
      String profile_current)
  {
    _settings = settings;
    _clipboard_history = clipboard_history;
    _dictionary_selection = dictionary_selection;
    _profiles = profiles;
    _profile_current = profile_current;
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
    // The profiles are not in the settings screen, see [ProfilesActivity].
    return new JSONObject()
      .put("type", TYPE)
      .put("version", prefs.getInt("version", 0))
      .put("settings", settings)
      .put("dictionary_selection",
          new JSONObject(Dictionaries.instance(ctx).get_selections()))
      .put(Profiles.PREF_LIST, new JSONArray(Profiles.serialize(
              Profiles.load(prefs, ctx.getResources()))))
      .put(Profiles.PREF_CURRENT, prefs.getString(Profiles.PREF_CURRENT, ""))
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
    // Absent from the documents exported by older versions.
    String profiles = null;
    String profile_current = "";
    JSONArray profiles_arr = doc.optJSONArray(Profiles.PREF_LIST);
    if (profiles_arr != null)
    {
      List<Profiles.Profile> ps =
        Profiles.parse(profiles_arr.toString(), ctx.getResources());
      if (ps != null)
      {
        profiles = Profiles.serialize(ps);
        Profiles.Profile current =
          Profiles.find(ps, doc.optString(Profiles.PREF_CURRENT, ""));
        if (current != null)
          profile_current = current.id;
      }
    }
    return new SettingsBackup(settings,
        (clipboard_history instanceof Boolean) ? (Boolean)clipboard_history : null,
        selection, profiles, profile_current);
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
    if (_profiles != null)
    {
      values.put(Profiles.PREF_LIST, _profiles);
      values.put(Profiles.PREF_CURRENT, _profile_current);
    }
    replace(values, prefs);
    if (_clipboard_history != null)
      values.put(PREF_CLIPBOARD_HISTORY, _clipboard_history);
    replace(values, DirectBootAwarePreferences.get_shared_preferences(ctx));
  }

  /** State that is not a setting and is not exported. */
  static final String[] PRESERVED_KEYS = new String[]{
    VoiceImeSwitcher.PREF_LAST_USED, VoiceImeSwitcher.PREF_KNOWN_IMES,
    // Changed from the keyboard, not a setting to restore.
    "private_mode"
  };

  static final String[] PROFILES_KEYS = new String[]{
    Profiles.PREF_LIST, Profiles.PREF_CURRENT
  };

  static void replace(Map<String, Object> values, SharedPreferences prefs)
  {
    Map<String, Object> v = new HashMap<String, Object>(values);
    Map<String, ?> current = prefs.getAll();
    for (String k : PRESERVED_KEYS)
      if (current.containsKey(k))
        v.put(k, current.get(k));
    // The profiles are not removed by a document that has none.
    if (!v.containsKey(Profiles.PREF_LIST))
      for (String k : PROFILES_KEYS)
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
