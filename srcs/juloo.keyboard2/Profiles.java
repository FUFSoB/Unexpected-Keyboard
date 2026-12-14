package juloo.keyboard2;

import android.content.SharedPreferences;
import android.content.res.Resources;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Profiles change some settings while they are active, for example the
    touch typing profile, made for typing without looking. Which settings can
    be changed is listed in [ProfileSettings]. One profile is active at a time,
    or none: the settings are then as they are set in the settings.

    Switched with the [profile] key, which goes through the list, by holding
    the layout switching key or from the settings, see [ProfileChooser].
    Created and edited in [ProfilesActivity].

    Stored as JSON in the [PREF_LIST] setting. The keyboard writes it too (the
    [toggle_split] key changes the active profile's value), it is one of
    [DirectBootAwarePreferences.KEYBOARD_OWNED]. */
public final class Profiles
{
  public static final String PREF_LIST = "profiles";
  /** Id of the active profile, empty when none is. */
  public static final String PREF_CURRENT = "profile_current";

  /** The profile made for typing without looking, present until the user
      removes it. */
  public static final String TOUCH_TYPING_ID = "touch_typing";

  public static final class Profile
  {
    public final String id;
    public String name;
    /** An emoji or a few characters. Might be empty. */
    public String icon;
    /** Setting name to value: [Boolean], [Integer] or [String]. See
        [ProfileSettings]. */
    public final Map<String, Object> overrides;
    /** Packages of the apps in which the profile is active, see
        [automatic]. */
    public final List<String> apps;
    /** When the profile is active, see [automatic]: one of the [AUTO_]
        values. */
    public String auto;

    public Profile(String id_, String name_, String icon_,
        Map<String, Object> overrides_)
    {
      this(id_, name_, icon_, overrides_, new ArrayList<String>(), AUTO_NEVER);
    }

    public Profile(String id_, String name_, String icon_,
        Map<String, Object> overrides_, List<String> apps_, String auto_)
    {
      id = id_;
      name = name_;
      icon = icon_;
      overrides = overrides_;
      apps = apps_;
      auto = auto_;
    }

    /** A copy with the id [id_]. */
    public Profile copy(String id_, String name_)
    {
      return new Profile(id_, name_, icon,
          new HashMap<String, Object>(overrides), new ArrayList<String>(apps),
          auto);
    }

    /** The icon and the name, for lists. */
    public String label()
    {
      return (icon == null || icon.isEmpty()) ? name : icon + "  " + name;
    }
  }

  /** Values of [Profile.auto]. */
  public static final String AUTO_NEVER = "";
  public static final String AUTO_LANDSCAPE = "landscape";
  public static final String AUTO_PORTRAIT = "portrait";
  public static final String AUTO_UNFOLDED = "unfolded";

  static boolean is_auto_value(String v)
  {
    return v.equals(AUTO_NEVER) || v.equals(AUTO_LANDSCAPE)
      || v.equals(AUTO_PORTRAIT) || v.equals(AUTO_UNFOLDED);
  }

  /** The profile that is active by itself in the app [pkg] and the
      orientation and fold state given, or [null]. A profile chosen for the
      app comes first, then one chosen for the orientation or fold state, in
      the order of the list. The user can still choose another one, until the
      app or the orientation changes, see [Config.refresh]. */
  public static Profile automatic(List<Profile> ps, String pkg,
      boolean landscape, boolean unfolded)
  {
    if (pkg != null)
      for (Profile p : ps)
        if (p.apps.contains(pkg))
          return p;
    for (Profile p : ps)
    {
      switch (p.auto)
      {
        case AUTO_LANDSCAPE: if (landscape) return p; break;
        case AUTO_PORTRAIT: if (!landscape) return p; break;
        case AUTO_UNFOLDED: if (unfolded) return p; break;
      }
    }
    return null;
  }

  /** The profiles, in the order they are shown. The default profiles if the
      user didn't change them yet. */
  public static List<Profile> load(SharedPreferences prefs, Resources res)
  {
    String s = null;
    try { s = prefs.getString(PREF_LIST, null); }
    catch (ClassCastException _e) {}
    List<Profile> ps = (s == null) ? null : parse(s, res);
    return (ps == null) ? defaults(res) : ps;
  }

  /** Read what [serialize] wrote. Profiles and values that are not valid are
      left out, a keyboard reading an unexpected value might crash. [null] if
      [s] is not a list of profiles. [res] is used to check the values, see
      [ProfileSettings.parse_value], and might be [null]. */
  public static List<Profile> parse(String s, Resources res)
  {
    List<Profile> ps = new ArrayList<Profile>();
    try
    {
      JSONArray a = new JSONArray(s);
      for (int i = 0; i < a.length(); i++)
      {
        JSONObject o = a.optJSONObject(i);
        if (o == null)
          continue;
        String id = o.optString("id", "");
        // An id is used once.
        if (id.isEmpty() || find(ps, id) != null)
          continue;
        Map<String, Object> overrides = new HashMap<String, Object>();
        JSONObject ov = o.optJSONObject("overrides");
        if (ov != null)
        {
          Iterator<String> keys = ov.keys();
          while (keys.hasNext())
          {
            String k = keys.next();
            Object v = ProfileSettings.parse_value(k, ov.opt(k), res);
            if (v != null)
              overrides.put(k, v);
          }
        }
        List<String> apps = new ArrayList<String>();
        JSONArray aa = o.optJSONArray("apps");
        if (aa != null)
          for (int j = 0; j < aa.length(); j++)
          {
            String pkg = aa.optString(j, "");
            if (!pkg.isEmpty() && !apps.contains(pkg))
              apps.add(pkg);
          }
        String auto = o.optString("auto", AUTO_NEVER);
        if (!is_auto_value(auto))
          auto = AUTO_NEVER;
        ps.add(new Profile(id, o.optString("name", ""),
              o.optString("icon", ""), overrides, apps, auto));
      }
    }
    catch (JSONException e)
    {
      Logs.exn("Failed to load the profiles", e);
      return null;
    }
    return ps;
  }

  public static void save(SharedPreferences prefs, List<Profile> ps)
  {
    prefs.edit().putString(PREF_LIST, serialize(ps)).apply();
  }

  /** The settings are written in the same order every time, the result can
      be compared. */
  static String serialize(List<Profile> ps)
  {
    JSONArray a = new JSONArray();
    try
    {
      for (Profile p : ps)
      {
        JSONObject o = new JSONObject();
        o.put("id", p.id);
        o.put("name", p.name);
        o.put("icon", p.icon);
        JSONObject ov = new JSONObject();
        for (Map.Entry<String, Object> e :
            new TreeMap<String, Object>(p.overrides).entrySet())
          ov.put(e.getKey(), e.getValue());
        o.put("overrides", ov);
        if (!p.apps.isEmpty())
        {
          List<String> apps = new ArrayList<String>(p.apps);
          Collections.sort(apps);
          o.put("apps", new JSONArray(apps));
        }
        if (!p.auto.equals(AUTO_NEVER))
          o.put("auto", p.auto);
        a.put(o);
      }
    }
    catch (JSONException e)
    {
      Logs.exn("Failed to save the profiles", e);
    }
    return a.toString();
  }

  public static Profile find(List<Profile> ps, String id)
  {
    if (id == null || id.isEmpty())
      return null;
    for (Profile p : ps)
      if (p.id.equals(id))
        return p;
    return null;
  }

  /** Make [id] the active profile, [null] or empty for none. */
  public static void set_current(SharedPreferences prefs, String id)
  {
    prefs.edit().putString(PREF_CURRENT, (id == null) ? "" : id).apply();
  }

  /** An id that isn't used yet. */
  public static String new_id(List<Profile> ps)
  {
    for (int i = ps.size() + 1; true; i++)
    {
      String id = "p" + i;
      if (find(ps, id) == null)
        return id;
    }
  }

  static List<Profile> defaults(Resources res)
  {
    List<Profile> ps = new ArrayList<Profile>();
    ps.add(touch_typing_profile(res));
    return ps;
  }

  /** Physical sizes for the muscle memory, autocorrect, feedback that can
      be told apart without looking and keys that adapt to the touches. */
  static Profile touch_typing_profile(Resources res)
  {
    Map<String, Object> o = new HashMap<String, Object>();
    // About the size of a laptop keyboard, which the fingers know. The edges
    // are not easy to reach precisely with the thumbs.
    o.put("split_half_width_mm", 60);
    o.put("row_height_mm", 11);
    o.put("edge_margin_mm", 5);
    o.put("space_bar_auto_complete", true);
    o.put("key_snap", true);
    o.put("spatial_corrections", true);
    o.put("adaptive_keys", true);
    o.put("distinct_haptics", true);
    o.put("autocorrect_vibration", true);
    o.put("swipe_min_ms", 70);
    return new Profile(TOUCH_TYPING_ID,
        res.getString(R.string.profile_touch_typing_name), "👁", o);
  }
}
