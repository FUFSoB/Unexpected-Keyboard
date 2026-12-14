package juloo.keyboard2;

import android.content.res.Resources;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** The settings that a profile can change, see [Profiles]. Those worth
    changing on the go: size and split, feedback, autocorrect, how touches are
    handled. Some only exist in profiles ([profile_only]): the physical sizes,
    which only make sense when typing without looking. */
public final class ProfileSettings
{
  public enum Kind { BOOL, INT, LIST }

  public static final class Setting
  {
    public final String key;
    public final Kind kind;
    /** Title, a string resource. */
    public final int title;
    /** Group shown in the editor, a string resource. */
    public final int group;
    /** For [INT]. */
    public final int min, max;
    /** For [INT], the unit appended to the value, a string resource or [0]. */
    public final int unit;
    /** For [LIST], array resources. */
    public final int entries, values;
    /** The value when the setting is not set, as read by [Config]. */
    public final Object def;
    /** The setting is not in the settings screen. Not set, it's not used. */
    public final boolean profile_only;
    /** Where the slider of a [profile_only] setting starts. */
    public int start;

    Setting(String key_, Kind kind_, int title_, int group_, int min_, int max_,
        int unit_, int entries_, int values_, Object def_, boolean profile_only_)
    {
      key = key_; kind = kind_; title = title_; group = group_; min = min_;
      max = max_; unit = unit_; entries = entries_; values = values_;
      def = def_; profile_only = profile_only_;
    }
  }

  static Setting bool(String key, int title, int group, boolean def)
  {
    return new Setting(key, Kind.BOOL, title, group, 0, 0, 0, 0, 0, def, false);
  }

  static Setting integer(String key, int title, int group, int min, int max,
      int unit, int def)
  {
    return new Setting(key, Kind.INT, title, group, min, max, unit, 0, 0, def,
        false);
  }

  static Setting profile_only(String key, int title, int group, int min,
      int max, int unit, int start)
  {
    Setting s = new Setting(key, Kind.INT, title, group, min, max, unit, 0, 0,
        null, true);
    s.start = start;
    return s;
  }

  static Setting list(String key, int title, int group, int entries,
      int values, String def)
  {
    return new Setting(key, Kind.LIST, title, group, 0, 0, 0, entries, values,
        def, false);
  }

  public static final List<Setting> ALL;

  static
  {
    int g_size = R.string.pref_category_layout;
    int g_typing = R.string.pref_category_typing;
    int g_sugg = R.string.pref_category_suggestions;
    int g_feedback = R.string.profile_group_feedback;
    int mm = R.string.unit_mm, pc = R.string.unit_percent, ms = R.string.unit_ms;
    List<Setting> l = new ArrayList<Setting>();
    l.add(list("split_layout", R.string.pref_split_layout, g_size,
          R.array.pref_split_layout_entries, R.array.pref_split_layout_values,
          "wide"));
    l.add(integer("split_half_width_mm", R.string.pref_split_half_width_title,
          g_size, 0, 120, mm, 0));
    l.add(profile_only("row_height_mm", R.string.pref_row_height_mm_title,
          g_size, 6, 20, mm, 11));
    l.add(profile_only("edge_margin_mm", R.string.pref_edge_margin_mm_title,
          g_size, 0, 30, mm, 4));
    l.add(integer("keyboard_height", R.string.profile_keyboard_height_portrait,
          g_size, 10, 100, pc, 35));
    l.add(integer("keyboard_height_landscape",
          R.string.profile_keyboard_height_landscape, g_size, 20, 65, pc, 50));
    l.add(list("number_row", R.string.pref_number_row_title, g_size,
          R.array.pref_show_number_row_entries,
          R.array.pref_show_number_row_values, "no_number_row"));
    l.add(bool("key_snap", R.string.pref_key_snap_title, g_typing, true));
    l.add(bool("spatial_corrections", R.string.pref_spatial_corrections_title,
          g_typing, true));
    l.add(bool("adaptive_keys", R.string.pref_adaptive_keys_title, g_typing,
          false));
    l.add(integer("swipe_min_ms", R.string.pref_swipe_min_title, g_typing, 0,
          200, ms, 0));
    l.add(list("swipe_dist", R.string.pref_swipe_dist_title, g_typing,
          R.array.pref_swipe_dist_entries, R.array.pref_swipe_dist_values,
          "15"));
    l.add(integer("longpress_timeout", R.string.pref_long_timeout_title,
          g_typing, 50, 2000, ms, 600));
    l.add(bool("show_touches", R.string.pref_show_touches_title, g_typing,
          false));
    l.add(bool("suggestions", R.string.pref_suggestions_title, g_sugg, true));
    l.add(bool("space_bar_auto_complete",
          R.string.pref_space_bar_auto_complete_title, g_sugg, false));
    l.add(bool("autocorrect_vibration", R.string.pref_autocorrect_vibration_title,
          g_sugg, false));
    l.add(bool("vibrate_custom", R.string.pref_vibrate_custom, g_feedback,
          false));
    l.add(integer("vibrate_duration", R.string.pref_vibrate_duration_title,
          g_feedback, 0, 100, ms, 20));
    l.add(bool("distinct_haptics", R.string.pref_distinct_haptics_title,
          g_feedback, false));
    l.add(integer("key_sound_volume", R.string.pref_key_sound_volume_title,
          g_feedback, 0, 100, pc, 0));
    ALL = Collections.unmodifiableList(l);
  }

  public static Setting get(String key)
  {
    for (Setting s : ALL)
      if (s.key.equals(key))
        return s;
    return null;
  }

  /** A value read from JSON, converted to the type of the setting. [null] if
      the setting doesn't exist or the value has the wrong type. */
  public static Object parse_value(String key, Object v)
  {
    return parse_value(key, v, null);
  }

  /** With [res], the value of a [LIST] setting must also be one of its
      choices: [Config] might not expect any other. */
  public static Object parse_value(String key, Object v, Resources res)
  {
    Setting s = get(key);
    if (s == null || v == null)
      return null;
    switch (s.kind)
    {
      case BOOL: return (v instanceof Boolean) ? v : null;
      case INT:
        if (!(v instanceof Number)
            || Double.isNaN(((Number)v).doubleValue()))
          return null;
        int i = ((Number)v).intValue();
        return Math.max(s.min, Math.min(s.max, i));
      case LIST:
        if (!(v instanceof String))
          return null;
        if (res != null
            && !Arrays.asList(res.getStringArray(s.values)).contains(v))
          return null;
        return v;
    }
    return null;
  }
}
