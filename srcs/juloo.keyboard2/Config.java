package juloo.keyboard2;

import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import juloo.cdict.Cdict;
import juloo.keyboard2.dict.Dictionaries;
import juloo.keyboard2.prefs.AppsInputModePreference;
import juloo.keyboard2.prefs.AppsPrivateModePreference;
import juloo.keyboard2.prefs.CustomExtraKeysPreference;
import juloo.keyboard2.prefs.ExtraKeysPreference;
import juloo.keyboard2.prefs.LayoutsPreference;
import juloo.keyboard2.suggestions.KeyNeighbors;

public final class Config
{
  /**
   * Width of the Android phones is around 300-600dp in portrait, 600-1400dp in landscape,
   * depending on the user's size settings.
   *
   * 600 dp seems a reasonable midpoint to determine whether the current orientation of the device is "wide"
   * (landsacpe, tablet, unfolded foldable etc.) or not, to switch to a different layout.
   */
  public static final int WIDE_DEVICE_THRESHOLD = 600;

  /** The settings. Written by the keyboard too. */
  private final SharedPreferences _base_prefs;
  /** The settings as they are read: the active profile's values take
      precedence, see [Profiles]. Writes go to [_base_prefs]. */
  private ProfilePrefs _prefs;

  // From resources
  public final float marginTop;
  public final float keyPadding;

  public final float labelTextSize;
  public final float sublabelTextSize;

  // From preferences
  /** [null] represent the [system] layout. */
  public List<KeyboardData> layouts;
  public boolean show_numpad = false;
  // From the 'numpad_layout' option, also apply to the numeric pane.
  public boolean inverse_numpad = false;
  public boolean add_number_row;
  public boolean number_row_symbols;
  public float swipe_dist_px;
  public float slide_step_px;
  public boolean suggestions_enabled;
  /** The setting, [suggestions_enabled] is also [false] in private mode. */
  public boolean suggestions_pref;
  public boolean suggestions_add_space;
  /** Percentage of the height of a keyboard row. */
  public int suggestions_height;
  /** Whether the words typed by the user are remembered to improve the
      suggestions. */
  public boolean learn_words;
  /** Private mode in the current app, one of the [PRIVATE_*] levels: the
      one set by the user, raised or replaced by the rule for the app.
      [suggestions_enabled] is [false] at [PRIVATE_FULL]. Editors can ask for
      a level too, see [EditorConfig.private_mode]. */
  public int private_mode;
  /** Private mode set from the keyboard and kept until turned off. */
  public int private_mode_user;
  /** The rule set for the current app in the settings, [null] if none. */
  public AppsPrivateModePreference.Rule private_mode_app;
  /** Keys are sent like a physical keyboard's: characters as key events when
      the system's virtual key map has them, Caps Lock reaches the app.
      Otherwise characters are typed as text. Suggestions are off. Set with
      "input_mode", apps can override it, see [AppsInputModePreference]. */
  public boolean input_physical;
  /** Words are suggested and learned. */
  public static final int PRIVATE_OFF = 0;
  /** Words are suggested but what's typed is not remembered. */
  public static final int PRIVATE_NO_LEARNING = 1;
  /** No suggestions and nothing is remembered. */
  public static final int PRIVATE_FULL = 2;
  // Let the system handle vibration when false.
  public boolean vibrate_custom;
  // Control the vibration if [vibrate_custom] is true.
  public long vibrate_duration;
  public long longPressTimeout;
  public long longPressInterval;
  public boolean keyrepeat_enabled;
  public float margin_bottom;
  public int keyboard_rows_height_pixels;
  public int screenHeightPixels;
  public float horizontal_margin;
  public float key_vertical_margin;
  public float key_horizontal_margin;
  public int labelBrightness; // 0 - 255
  public int keyboardOpacity; // 0 - 255
  /** Blur what's behind the keyboard. */
  public boolean background_blur;
  public float customBorderRadius; // 0 - 1
  public float customBorderLineWidth; // dp
  public int keyOpacity; // 0 - 255
  public int keyActivatedOpacity; // 0 - 255
  public boolean double_tap_lock_shift;
  public float characterSize; // Ratio
  public int theme; // Values are R.style.*
  public boolean autocapitalisation;
  public KeyValue change_method_key_replacement;
  public NumberLayout selected_number_layout;
  public boolean borderConfig;
  /** Show the Latin key used for shortcuts on non-Latin layouts. */
  public boolean latin_hints;
  public int circle_sensitivity;
  public boolean clipboard_history_enabled;
  public int clipboard_history_duration;
  /** Suggest pasting the screenshot just taken, see [ScreenshotWatcher]. */
  public boolean suggest_screenshots;
  public boolean space_bar_auto_complete;
  public boolean physical_keyboard_hide;
  /** With a physical keyboard, only the suggestion bar: conversion candidates
      while typing Japanese, the layout's name when switched. */
  public boolean physical_keyboard_strip;
  /** The layout in the status bar while a physical keyboard is there. */
  public boolean physical_keyboard_status;
  /** The layout's name over other apps when switched, see [LayoutNotice]. */
  public boolean physical_keyboard_overlay;
  /** The physical keyboard's shortcut to the next layout (and with it the
      system's language, see [Keyboard2.report_subtype]): "ctrl_space",
      "shift_space", "alt_space", "meta_space", "alt_shift", "ctrl_shift" or
      "off". */
  public String physical_keyboard_switch;

  // Dynamically set
  /** Configuration options implied by the connected editor. */
  public EditorConfig editor_config;
  public boolean shouldOfferVoiceTyping;
  public ExtraKeys extra_keys_subtype;
  public Map<KeyValue, KeyboardData.PreferredPos> extra_keys_param;
  public Map<KeyValue, KeyboardData.PreferredPos> extra_keys_custom;
  public DeviceLocales device_locales = null;
  public Cdict current_dictionary = null; // Might be 'null'.
  public Cdict emoji_dictionary = null; // Might be 'null'.
  /** Emojis for the words of the current language. Might be [null]. */
  public juloo.keyboard2.suggestions.EmojiKeywords emoji_keywords = null;
  public String current_dictionary_name = null; // Internal name for the current dictionary
  /** Neighboring letters on the current layout. Used for suggestions. */
  public KeyNeighbors key_neighbors = KeyNeighbors.EMPTY;
  /** Whether to show the dictionary switching button in the candidates view. */
  public boolean should_show_dictionary_switch = false;
  /** The [ime] attribute of the current text layout, for example "ja". */
  public String current_layout_ime = null;
  public IKeyEventHandler handler;
  public boolean orientation_landscape = false;
  public boolean foldable_unfolded = false;
  public boolean wide_screen = false;
  /** Index in 'layouts' of the currently used layout. See
      [get_current_layout()] and [set_current_layout()]. */
  int current_layout_narrow;
  int current_layout_wide;
  /** Order of the layout switching key, see [next_recent_layout()]. */
  RecentLayouts recent_layouts_narrow;
  RecentLayouts recent_layouts_wide;
  /** Whether to automatically split the layout. */
  public boolean split_layout;
  /** Whether to use the [wide_layout] of layouts on wide screens. */
  public boolean use_wide_layouts;
  /** Space types the full-width space when not composing Japanese text. */
  public boolean ja_full_width_space;
  /** The active profile, see [Profiles]. Might be [null]. The settings below
      are read with its values. */
  public Profiles.Profile active_profile;
  /** The profile active by itself in this app, orientation or fold state,
      see [Profiles.automatic]. [null] if there is none. */
  public Profiles.Profile auto_profile;
  /** The profile chosen while [auto_profile] is set: [null] if the user
      didn't choose, empty for none. Forgotten when [_profile_context]
      changes. Not saved, the profile chosen in the settings comes back in
      the other apps. */
  private String _session_profile = null;
  /** The app, the orientation and the fold state, see [_session_profile]. */
  private String _profile_context = null;
  /** Width of each half of the split keyboard, in millimeters. [0] to keep
      the default proportions. See [split_gap]. */
  public float touch_half_width_mm;
  /** Touches that are not on a key, near the edges of the screen or between
      keys, type the closest key. */
  public boolean touch_snap;
  /** The position of the touches in the keys is used to correct typos, see
      [KeyNeighbors.with_touches]. */
  public boolean touch_spatial;
  /** Keys are hit-tested where the user touches them on average, see
      [TouchModel]. */
  public boolean touch_adaptive;
  /** A distinct vibration when the space bar or punctuation autocorrected the
      word. */
  public boolean touch_autocorrect_feedback;
  /** Volume of the key sounds, between [0] (no sounds) and [1]. */
  public float touch_sound_volume;
  /** Space, backspace and enter vibrate differently than letters. */
  public boolean touch_distinct_haptics;
  /** A swipe started sooner than this after the touch is ignored. Typing
      fast, a thumb can slide past the swipe distance during a tap. */
  public int touch_swipe_min_ms;
  /** Show the last touches on the keyboard, to check the geometry. */
  public boolean touch_show_taps;
  /** Where the keys are touched is needed by the options above. */
  public boolean track_touches;
  /** The letters of the word being typed and where they were touched. */
  public final TouchTrail touch_trail = new TouchTrail();
  /** Where the keys are touched on average, set by [Keyboard2]. Might be
      [null]. */
  public TouchModel touch_model = null;
  /** For [split_gap]. */
  float _screen_width_px;
  float _xdpi;
  /** Changes made by the user to the layouts, see [apply_overrides]. */
  public LayoutOverrides layout_overrides = new LayoutOverrides();
  /** The original layouts, for [layout_overrides]. */
  public LayoutOverrides.Bases layout_bases;
  /** The value [layout_overrides] was parsed from. */
  private String _layout_overrides_src = null;

  private Config(SharedPreferences prefs, Resources res,
      Boolean foldableUnfolded, Dictionaries dicts)
  {
    _base_prefs = prefs;
    _prefs = new ProfilePrefs(prefs, null);
    editor_config = new EditorConfig();
    // static values
    marginTop = res.getDimension(R.dimen.margin_top);
    keyPadding = res.getDimension(R.dimen.key_padding);
    labelTextSize = 0.33f;
    sublabelTextSize = 0.22f;
    // from prefs
    refresh(res, foldableUnfolded, dicts);
    // initialized later
    shouldOfferVoiceTyping = false;
    extra_keys_subtype = null;
  }

  /*
   ** Reload prefs
   */
  public void refresh(Resources res, Boolean foldableUnfolded, Dictionaries dicts)
  {
    DisplayMetrics dm = res.getDisplayMetrics();
    orientation_landscape = res.getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
    foldable_unfolded = foldableUnfolded;
    refresh_profile(res);
    _prefs = new ProfilePrefs(_base_prefs,
        (active_profile == null) ? null : active_profile.overrides);

    float characterSizeScale = 1.f;
    String show_numpad_s = _prefs.getString("show_numpad", "never");
    show_numpad = "always".equals(show_numpad_s);
    int keyboardHeightPercent;
    if (orientation_landscape)
    {
      if ("landscape".equals(show_numpad_s))
        show_numpad = true;
      keyboardHeightPercent = folded_int("keyboard_height_landscape", 50);
      characterSizeScale = 1.25f;
    }
    else
    {
      keyboardHeightPercent = folded_int("keyboard_height", 35);
    }
    layouts = LayoutsPreference.load_from_preferences(res, _prefs);
    layout_bases = new LayoutOverrides.ResourceBases(res, layouts);
    String overrides_src = _prefs.getString(LayoutOverrides.PREF, null);
    if (_layout_overrides_src == null
        || !_layout_overrides_src.equals(overrides_src))
    {
      layout_overrides = LayoutOverrides.parse_or_empty(overrides_src);
      _layout_overrides_src = overrides_src;
    }
    inverse_numpad = _prefs.getString("numpad_layout", "default").equals("low_first");
    String number_row = _prefs.getString("number_row", "no_number_row");
    add_number_row = !number_row.equals("no_number_row");
    number_row_symbols = number_row.equals("symbols");
    private_mode_user = _prefs.getInt("private_mode", PRIVATE_OFF);
    private_mode_app = AppsPrivateModePreference.get(_prefs,
        editor_config.package_name);
    String input_mode = AppsInputModePreference.get(_prefs,
        editor_config.package_name);
    if (input_mode == null)
      input_mode = _prefs.getString("input_mode", "text");
    input_physical = input_mode.equals("physical");
    update_private_mode();
    suggestions_add_space = _prefs.getBoolean("suggestions_add_space", true);
    suggestions_height = _prefs.getInt("suggestions_height", 60);
    learn_words = _prefs.getBoolean("learn_words", true);
    // The baseline for the swipe distance correspond to approximately the
    // width of a key in portrait mode, as most layouts have 10 columns.
    // Multipled by the DPI ratio because most swipes are made in the diagonals.
    // The option value uses an unnamed scale where the baseline is around 25.
    float dpi_ratio = Math.max(dm.xdpi, dm.ydpi) / Math.min(dm.xdpi, dm.ydpi);
    float swipe_scaling = Math.min(dm.widthPixels, dm.heightPixels) / 10.f * dpi_ratio;
    float swipe_dist_value = Float.valueOf(_prefs.getString("swipe_dist", "15"));
    swipe_dist_px = swipe_dist_value / 25.f * swipe_scaling;
    float slider_sensitivity = Float.valueOf(_prefs.getString("slider_sensitivity", "30")) / 100.f;
    slide_step_px = slider_sensitivity * swipe_scaling;
    vibrate_custom = _prefs.getBoolean("vibrate_custom", false);
    vibrate_duration = _prefs.getInt("vibrate_duration", 20);
    longPressTimeout = _prefs.getInt("longpress_timeout", 600);
    longPressInterval = _prefs.getInt("longpress_interval", 25);
    keyrepeat_enabled = _prefs.getBoolean("keyrepeat_enabled", true);
    margin_bottom = get_dip_pref_oriented(dm, "margin_bottom", 7, 3);
    key_vertical_margin = get_dip_pref(dm, "key_vertical_margin", 1.5f) / 100;
    key_horizontal_margin = get_dip_pref(dm, "key_horizontal_margin", 2) / 100;
    // Label brightness is used as the alpha channel
    labelBrightness = _prefs.getInt("label_brightness", 100) * 255 / 100;
    // Keyboard opacity
    keyboardOpacity = _prefs.getInt("keyboard_opacity", 100) * 255 / 100;
    if (is_app_selected(_prefs, "opaque_apps", editor_config.package_name))
      keyboardOpacity = 255;
    background_blur = keyboardOpacity < 255
      && is_app_selected(_prefs, "blur_apps", editor_config.package_name);
    keyOpacity = _prefs.getInt("key_opacity", 100) * 255 / 100;
    keyActivatedOpacity = _prefs.getInt("key_activated_opacity", 100) * 255 / 100;
    // keyboard border settings
    borderConfig = _prefs.getBoolean("border_config", false);
    latin_hints = _prefs.getBoolean("latin_hints", false);
    customBorderRadius = _prefs.getInt("custom_border_radius", 0) / 100.f;
    customBorderLineWidth = get_dip_pref(dm, "custom_border_line_width", 0);
    screenHeightPixels = dm.heightPixels;
    // Row height is proportional to the screen size.
    // The keyboard is keyboardHeightPercent of the screen height on 16/9
    // screens (or less) and with a 3.95 high layout (in KeyboardData unit)
    float base_height = Math.min(dm.heightPixels, dm.widthPixels * 16.f / 9.f);
    keyboard_rows_height_pixels = (int)(base_height * keyboardHeightPercent / 395);
    horizontal_margin =
      get_dip_pref_oriented(dm, "horizontal_margin", 3, 28);
    double_tap_lock_shift = _prefs.getBoolean("lock_double_tap", false);
    characterSize =
      _prefs.getFloat("character_size", 1.15f)
      * characterSizeScale;
    theme = getThemeId(res, _prefs.getString("theme", ""));
    autocapitalisation = _prefs.getBoolean("autocapitalisation", true);
    change_method_key_replacement = get_change_method_key_replacement(_prefs);
    extra_keys_param = ExtraKeysPreference.get_extra_keys(_prefs);
    extra_keys_custom = CustomExtraKeysPreference.get(_prefs);
    selected_number_layout = NumberLayout.of_string(_prefs.getString("number_entry_layout", "pin"));
    current_layout_narrow = _prefs.getInt("current_layout_portrait", 0);
    current_layout_wide = _prefs.getInt("current_layout_landscape", 0);
    if (recent_layouts_narrow == null)
    {
      recent_layouts_narrow =
        RecentLayouts.parse(_prefs.getString("recent_layouts_portrait", null));
      recent_layouts_wide =
        RecentLayouts.parse(_prefs.getString("recent_layouts_landscape", null));
    }
    circle_sensitivity = Integer.valueOf(_prefs.getString("circle_sensitivity", "2"));
    clipboard_history_enabled = _prefs.getBoolean("clipboard_history_enabled", true);
    clipboard_history_duration = Integer.parseInt(_prefs.getString("clipboard_history_duration", "60"));
    suggest_screenshots = _prefs.getBoolean("suggest_screenshots", false);
    space_bar_auto_complete = _prefs.getBoolean("space_bar_auto_complete", false);
    physical_keyboard_hide = _prefs.getString("physical_keyboard_behavior", "hide").equals("hide");
    physical_keyboard_strip = _prefs.getString("physical_keyboard_behavior", "hide").equals("strip");
    physical_keyboard_status = _prefs.getBoolean("physical_keyboard_status", true);
    physical_keyboard_overlay = _prefs.getBoolean("physical_keyboard_overlay", true);
    physical_keyboard_switch = _prefs.getString("physical_keyboard_switch", "ctrl_space");
    float screen_width_dp = dm.widthPixels / dm.density;
    wide_screen = screen_width_dp >= WIDE_DEVICE_THRESHOLD;
    split_layout = get_split_layout();
    use_wide_layouts = _prefs.getBoolean("use_wide_layouts", true);
    ja_full_width_space = _prefs.getBoolean("ja_full_width_space", false);
    refresh_touches(dm);
  }

  /** The settings about the touches and the feedback, see [ProfileSettings]
      for their names. */
  void refresh_touches(DisplayMetrics dm)
  {
    _screen_width_px = dm.widthPixels;
    _xdpi = sane_dpi(dm.xdpi, dm);
    touch_half_width_mm = _prefs.getInt("split_half_width_mm", 0);
    touch_snap = _prefs.getBoolean("key_snap", true);
    touch_spatial = _prefs.getBoolean("spatial_corrections", true);
    touch_adaptive = _prefs.getBoolean("adaptive_keys", false);
    touch_autocorrect_feedback =
      _prefs.getBoolean("autocorrect_vibration", false);
    touch_sound_volume = _prefs.getInt("key_sound_volume", 0) / 100.f;
    touch_distinct_haptics = _prefs.getBoolean("distinct_haptics", false);
    touch_swipe_min_ms = _prefs.getInt("swipe_min_ms", 0);
    touch_show_taps = _prefs.getBoolean("show_touches", false);
    track_touches = touch_snap || touch_spatial || touch_adaptive
      || touch_show_taps;
    // Only set in profiles. The same physical size on every screen, for the
    // muscle memory.
    int row_mm = _prefs.getInt("row_height_mm", 0);
    if (row_mm > 0)
      keyboard_rows_height_pixels =
        (int)mm_to_px(row_mm, sane_dpi(dm.ydpi, dm));
    // The halves of the split keyboard reach the edges of the screen, where
    // the hands hold it.
    int edge_mm = _prefs.getInt("edge_margin_mm", -1);
    if (edge_mm >= 0)
      horizontal_margin = mm_to_px(edge_mm, _xdpi);
  }

  /** Some devices report wrong values for [xdpi] and [ydpi]. */
  static float sane_dpi(float dpi, DisplayMetrics dm)
  {
    if (dpi < 72.f || dpi > 1000.f)
      return dm.densityDpi;
    return dpi;
  }

  static float mm_to_px(float mm, float dpi)
  {
    return mm * dpi / 25.4f;
  }

  /** The smallest space in the middle of the split keyboard, in key width
      unit. The middle column is 3 keys wide, see [split_middle_column.xml]. */
  static final float MIN_SPLIT_GAP = 4.f;

  /** Width of the space in the middle of the split keyboard, in key width
      unit, for a layout [layout_width] keys wide, next to a numpad
      [numpad_width] keys wide or [0]. The keys are sized for each half to be
      [touch_half_width_mm] wide. */
  public float split_gap(float layout_width, float numpad_width)
  {
    if (touch_half_width_mm <= 0.f || layout_width <= 0.f || _xdpi <= 0.f)
      return LayoutLandscapeModifier.ADDED_WIDTH;
    float key_px = mm_to_px(touch_half_width_mm, _xdpi) / (layout_width / 2.f);
    float available = _screen_width_px - 2.f * horizontal_margin;
    return Math.max(MIN_SPLIT_GAP,
        available / key_px - layout_width - numpad_width);
  }

  /** Called from the [toggle_split] key. Changes the setting to the value
      that splits the keyboard on the current screen or that never does. The
      active profile's value if it has one. */
  public void toggle_split_layout(Resources res)
  {
    String v = split_layout ? "never"
      : wide_screen ? "wide" : orientation_landscape ? "landscape" : "always";
    if (active_profile != null && _prefs.is_overridden("split_layout"))
    {
      java.util.List<Profiles.Profile> ps = Profiles.load(_base_prefs, res);
      Profiles.Profile p = Profiles.find(ps, active_profile.id);
      if (p != null)
      {
        p.overrides.put("split_layout", v);
        Profiles.save(_base_prefs, ps);
        return;
      }
    }
    _base_prefs.edit().putString("split_layout", v).apply();
  }

  /** Set [active_profile] and [auto_profile]. */
  void refresh_profile(Resources res)
  {
    java.util.List<Profiles.Profile> ps = Profiles.load(_base_prefs, res);
    String pkg = editor_config.package_name;
    String context = pkg + "|" + orientation_landscape + "|" + foldable_unfolded;
    if (!context.equals(_profile_context))
    {
      _profile_context = context;
      _session_profile = null;
    }
    auto_profile = Profiles.automatic(ps, pkg, orientation_landscape,
        foldable_unfolded);
    if (auto_profile == null)
      active_profile = Profiles.find(ps,
          _base_prefs.getString(Profiles.PREF_CURRENT, ""));
    else if (_session_profile == null)
      active_profile = auto_profile;
    else if (_session_profile.isEmpty())
      active_profile = null;
    else
    {
      // The chosen profile might have been removed since.
      active_profile = Profiles.find(ps, _session_profile);
      if (active_profile == null)
        active_profile = auto_profile;
    }
  }

  /** The setting [key], or [key]_unfolded on an unfolded foldable unless the
      active profile sets [key]: the profiles don't have the unfolded
      variants. */
  int folded_int(String key, int def)
  {
    if (foldable_unfolded && !_prefs.is_overridden(key))
      return _prefs.getInt(key + "_unfolded", def);
    return _prefs.getInt(key, def);
  }

  /** Activate a profile, [null] for none. While a profile is active by
      itself ([auto_profile]), the choice lasts until the app or the
      orientation changes and is not saved: returns [false] and the caller
      must refresh the keyboard. Returns [true] if the choice is saved, which
      refreshes the keyboard. */
  public boolean set_profile(String id)
  {
    if (auto_profile == null)
    {
      Profiles.set_current(_base_prefs, id);
      return true;
    }
    _session_profile = (id == null) ? "" : id;
    return false;
  }

  /** The settings, without the active profile's values. */
  public SharedPreferences base_prefs() { return _base_prefs; }

  /** Apply the user's changes to a layout, see [LayoutOverrides]. Must be
      called on layouts that are not already modified. */
  public KeyboardData apply_overrides(KeyboardData kw)
  {
    return layout_overrides.apply(kw, layout_bases);
  }

  /** Apply the user's changes to one of the rows added to [layout], which
      was returned by [apply_overrides]. */
  public KeyboardData.Row apply_overrides(String target, KeyboardData.Row row,
      KeyboardData layout)
  {
    return layout_overrides.apply_row(target, row, layout_bases, layout);
  }

  /** A config that is not the keyboard's, used to show the layouts in the
      settings as they are on the keyboard. The layouts are not split. */
  public static Config preview(SharedPreferences prefs, Resources res,
      DeviceLocales locales)
  {
    Config c = new Config(prefs, res, false, null);
    c.split_layout = false;
    c.shouldOfferVoiceTyping = true;
    if (locales != null)
    {
      c.device_locales = locales;
      c.extra_keys_subtype = locales.extra_keys();
    }
    LayoutModifier.load_rows(res);
    return c;
  }

  public int get_current_layout()
  {
    return (wide_screen)
            ? current_layout_wide : current_layout_narrow;
  }

  public RecentLayouts recent_layouts()
  {
    return (wide_screen) ? recent_layouts_wide : recent_layouts_narrow;
  }

  /** The layout the layout switching key switches to. */
  public int next_recent_layout()
  {
    return recent_layouts().next(get_current_layout(), layouts.size());
  }

  /** The user typed on the current layout. */
  public void current_layout_used()
  {
    if (!recent_layouts().used(get_current_layout()))
      return;
    SharedPreferences.Editor e = _prefs.edit();
    e.putString("recent_layouts_portrait", recent_layouts_narrow.serialize());
    e.putString("recent_layouts_landscape", recent_layouts_wide.serialize());
    e.apply();
  }

  public void set_current_layout(int l)
  {
    if (wide_screen)
      current_layout_wide = l;
    else
      current_layout_narrow = l;

    SharedPreferences.Editor e = _prefs.edit();
    e.putInt("current_layout_portrait", current_layout_narrow);
    e.putInt("current_layout_landscape", current_layout_wide);
    e.apply();
  }

  /** See [private_mode_user]. The keyboard is refreshed by the preference
      listener. */
  public void set_private_mode(int level)
  {
    _prefs.edit().putInt("private_mode", level).apply();
    private_mode_user = level;
    update_private_mode();
  }

  /** Whether the private mode in the current app is set in the settings and
      can't be changed from the keyboard. */
  public boolean private_mode_forced()
  {
    return private_mode_app != null && private_mode_app.forced;
  }

  /** What is copied and the screenshots are not saved, like in Gboard's
      incognito mode. What was saved before stays usable. In private tabs, see
      [EditorConfig.is_incognito], and at [PRIVATE_FULL], where nothing is
      remembered. Not at [PRIVATE_NO_LEARNING], which only concerns the typed
      words. Stays so after the keyboard is hidden: what is copied then likely
      comes from the same app. */
  public boolean clipboard_private()
  {
    return private_mode >= PRIVATE_FULL || editor_config.incognito;
  }

  void update_private_mode()
  {
    if (private_mode_app == null)
      private_mode = private_mode_user;
    else if (private_mode_app.forced)
      private_mode = private_mode_app.level;
    else
      private_mode = Math.max(private_mode_user, private_mode_app.level);
    suggestions_pref = _prefs.getBoolean("suggestions", true);
    suggestions_enabled = suggestions_pref && private_mode < PRIVATE_FULL
      && !input_physical;
  }

  public void set_clipboard_history_enabled(boolean e)
  {
    clipboard_history_enabled = e;
    _prefs.edit().putBoolean("clipboard_history_enabled", e).apply();
  }

  private float get_dip_pref(DisplayMetrics dm, String pref_name, float def)
  {
    float value;
    try { value = _prefs.getInt(pref_name, -1); }
    catch (Exception e) { value = _prefs.getFloat(pref_name, -1f); }
    if (value < 0f)
      value = def;
    return (TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, dm));
  }

  /** [get_dip_pref] depending on orientation. */
  float get_dip_pref_oriented(DisplayMetrics dm, String pref_base_name, float def_port, float def_land)
  {
    final String suffix;
    if (foldable_unfolded) {
      suffix = orientation_landscape ? "_landscape_unfolded" : "_portrait_unfolded";
    } else {
      suffix = orientation_landscape ? "_landscape" : "_portrait";
    }

    float def = orientation_landscape ? def_land : def_port;
    return get_dip_pref(dm, pref_base_name + suffix, def);
  }

  private int getThemeId(Resources res, String theme_name)
  {
    int night_mode = res.getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
    switch (theme_name)
    {
      case "light": return R.style.Light;
      case "black": return R.style.Black;
      case "altblack": return R.style.AltBlack;
      case "dark": return R.style.Dark;
      case "white": return R.style.White;
      case "epaper": return R.style.ePaper;
      case "desert": return R.style.Desert;
      case "jungle": return R.style.Jungle;
      case "monetlight": return R.style.MonetLight;
      case "monetdark": return R.style.MonetDark;
      case "monet":
        if ((night_mode & Configuration.UI_MODE_NIGHT_NO) != 0)
          return R.style.MonetLight;
        return R.style.MonetDark;
      case "rosepine": return R.style.RosePine;
      case "everforestlight": return R.style.EverforestLight;
      case "cobalt": return R.style.Cobalt;
      case "pine": return R.style.Pine;
      case "epaperblack": return R.style.ePaperBlack;
      case "dracula": return R.style.Dracula;
      case "gradientpurplepink": return R.style.GradientPurplePink;
      default:
      case "system":
        if ((night_mode & Configuration.UI_MODE_NIGHT_NO) != 0)
          return R.style.Light;
        return R.style.Dark;
    }
  }

  private static KeyValue get_change_method_key_replacement(SharedPreferences prefs)
  {
    switch (prefs.getString("change_method_key_replacement", "prev"))
    {
      case "prev": return KeyValue.CHANGE_METHOD_PREV;
      case "next": return KeyValue.CHANGE_METHOD_NEXT;
      default:
      case "picker": return KeyValue.CHANGE_METHOD;
    }
  }

  final boolean get_split_layout()
  {
    switch (_prefs.getString("split_layout", "wide"))
    {
      case "wide": return wide_screen;
      case "landscape": return orientation_landscape;
      case "always": return true;
      default: return false;
    }
  }

  private static Config _globalConfig = null;

  public static void initGlobalConfig(SharedPreferences prefs, Resources res,
      Boolean foldableUnfolded, Dictionaries dicts)
  {
    migrate(prefs);
    _globalConfig = new Config(prefs, res, foldableUnfolded, dicts);
    LayoutModifier.init(_globalConfig, res);
  }

  public static Config globalConfig()
  {
    return _globalConfig;
  }

  /** Whether [pkg] is selected in an [AppsPreference]. Some apps change what's
      drawn behind the keyboard while typing, which flickers through a
      transparent background. The background can be made opaque or blurred in
      these apps. */
  static boolean is_app_selected(SharedPreferences prefs, String key, String pkg)
  {
    if (pkg == null)
      return false;
    Set<String> apps = prefs.getStringSet(key, null);
    return apps != null && apps.contains(pkg);
  }

  public static SharedPreferences globalPrefs()
  {
    return _globalConfig._base_prefs;
  }

  public static interface IKeyEventHandler
  {
    public void key_down(KeyValue value, boolean is_swipe);
    public void key_up(KeyValue value, Pointers.Modifiers mods);
    public void mods_changed(Pointers.Modifiers mods);
    public void suggestion_entered(String text);
    /** Whether the first suggestion will replace the typed word if the space bar
        is pressed next. */
    public boolean will_autocorrect();
    /** Forget a learned word. Returns whether it was learned. */
    public boolean suggestion_long_pressed(String text);
  }

  /** Config migrations. */

  static final int CONFIG_VERSION = 4;

  public static void migrate(SharedPreferences prefs)
  {
    int saved_version = prefs.getInt("version", 0);
    Logs.debug_config_migration(saved_version, CONFIG_VERSION);
    if (saved_version == CONFIG_VERSION)
      return;
    SharedPreferences.Editor e = prefs.edit();
    e.putInt("version", CONFIG_VERSION);
    // Migrations might run on an empty [prefs] for new installs, in this case
    // they set the default values of complex options.
    switch (saved_version)
    {
      case 0:
        // Primary, secondary and custom layout options are merged into the new
        // Layouts option. This also sets the default value.
        List<LayoutsPreference.Layout> l = new ArrayList<LayoutsPreference.Layout>();
        l.add(migrate_layout(prefs.getString("layout", "system")));
        String snd_layout = prefs.getString("second_layout", "none");
        if (snd_layout != null && !snd_layout.equals("none"))
          l.add(migrate_layout(snd_layout));
        String custom_layout = prefs.getString("custom_layout", "");
        if (custom_layout != null && !custom_layout.equals(""))
          l.add(LayoutsPreference.CustomLayout.parse(custom_layout));
        LayoutsPreference.save_to_preferences(e, l);
        // Fallthrough
      case 1:
        boolean add_number_row = prefs.getBoolean("number_row", false);
        e.putString("number_row", add_number_row ? "no_symbols" : "no_number_row");
        // Fallthrough
      case 2:
        if (!prefs.contains("number_entry_layout")) {
          e.putString("number_entry_layout", prefs.getBoolean("pin_entry_enabled", true) ? "pin" : "number");
        }
        // Fallthrough
      case 3:
        e.putString("change_method_key_replacement",
            prefs.getBoolean("switch_input_immediate", false) ? "prev" : "picker");
        // Fallthrough
      case 4:
      default: break;
    }
    e.apply();
  }

  private static LayoutsPreference.Layout migrate_layout(String name)
  {
    if (name == null || name.equals("system"))
      return new LayoutsPreference.SystemLayout();
    return new LayoutsPreference.NamedLayout(name);
  }
}
