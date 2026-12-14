package juloo.keyboard2;

import android.content.res.Resources;
import android.view.KeyEvent;
import java.util.TreeMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

public final class LayoutModifier
{
  static Config globalConfig;
  static KeyboardData.Row bottom_row;
  static KeyboardData.Row number_row_no_symbols;
  static KeyboardData.Row number_row_symbols;
  static KeyboardData num_pad;
  // Not used in this file but defined here for convenience.
  public static KeyboardData.Row split_middle_column;

  /** Update the layout according to the configuration.
   *  - Remove the switching key if it isn't needed
   *  - Remove "localized" keys from other locales (not in 'extra_keys')
   *  - Replace the action key to show the right label
   *  - Swap the enter and action keys
   *  - Add the optional numpad and number row
   *  - Add the extra keys
   */
  public static KeyboardData modify_layout(KeyboardData kw)
  {
    return modify_layout(globalConfig, kw);
  }

  /** [modify_layout] with another config than the keyboard's, see
      [Config.preview()]. */
  public static KeyboardData modify_layout(final Config globalConfig,
      KeyboardData kw)
  {
    // Extra keys are removed from the set as they are encountered during the
    // first iteration then automatically added.
    final TreeMap<KeyValue, KeyboardData.PreferredPos> extra_keys = new TreeMap<KeyValue, KeyboardData.PreferredPos>();
    final Set<KeyValue> remove_keys = new HashSet<KeyValue>();
    // Make sure the config key is accessible to avoid being locked in a custom
    // layout.
    extra_keys.put(KeyValue.CONFIG, KeyboardData.PreferredPos.ANYWHERE);
    extra_keys.putAll(globalConfig.extra_keys_param);
    extra_keys.putAll(globalConfig.extra_keys_custom);
    // Number row and numpads are added after the modification pass to allow
    // removing the number keys from the main layout.
    KeyboardData.Row added_number_row = null;
    KeyboardData added_numpad = null;
    if (globalConfig.show_numpad)
    {
      added_numpad = modify_numpad(globalConfig,
          globalConfig.apply_overrides(num_pad), kw);
    }
    // The same for every row, from the width of the layout before the rows
    // are added. The numpad takes some of the width.
    float split_gap = globalConfig.split_gap(kw.keysWidth,
        (added_numpad == null) ? 0.f : added_numpad.keysWidth);
    // The numpad removes the number row
    if (added_numpad == null && globalConfig.add_number_row
        && !kw.embedded_number_row)
    {
      added_number_row = modify_number_row(globalConfig.number_row_symbols ?
          globalConfig.apply_overrides(LayoutOverrides.NUMBER_ROW, number_row_symbols, kw)
          : globalConfig.apply_overrides(LayoutOverrides.NUMBER_ROW_NO_SYMBOLS, number_row_no_symbols, kw),
          kw);
      if (globalConfig.split_layout && kw.splittable)
        added_number_row = LayoutLandscapeModifier.transform_number_row(
            added_number_row, split_gap);
      remove_keys.addAll(added_number_row.getKeys(0).keySet());
    }
    // Add the bottom row before computing the extra keys
    if (kw.bottom_row)
      kw = kw.insert_row(
          globalConfig.apply_overrides(LayoutOverrides.BOTTOM_ROW, bottom_row,
              kw),
          kw.rows.size());
    // Split the layout in landscape orientation
    if (globalConfig.split_layout && kw.splittable)
      kw = LayoutLandscapeModifier.transform_to_landscape(kw, split_gap);
    // Compose keys to add to the layout
    // 'extra_keys_keyset' reflects changes made to 'extra_keys'
    Set<KeyValue> extra_keys_keyset = extra_keys.keySet();
    // 'kw_keys' contains the keys present on the layout without any extra keys
    Set<KeyValue> kw_keys = kw.getKeys().keySet();
    if (globalConfig.extra_keys_subtype != null && kw.locale_extra_keys)
    {
      Set<KeyValue> present = new HashSet<KeyValue>(kw_keys);
      present.addAll(extra_keys_keyset);
      globalConfig.extra_keys_subtype.compute(extra_keys,
          new ExtraKeys.Query(kw.script, present));
    }
    if (!kw.modifiers)
    {
      Iterator<KeyValue> it = extra_keys.keySet().iterator();
      while (it.hasNext())
      {
        KeyValue.Kind k = it.next().getKind();
        if (k == KeyValue.Kind.Modifier || k == KeyValue.Kind.Compose_pending)
          it.remove();
      }
    }
    kw = kw.mapKeys(new KeyboardData.MapKeyValues() {
      public KeyValue apply(KeyValue key, boolean localized)
      {
        if (localized && !extra_keys.containsKey(key))
          return null;
        if (remove_keys.contains(key))
          return null;
        return modify_key(globalConfig, key);
      }
    });
    // Keys added by the user with only values that are not shown.
    kw = kw.remove_empty_added_keys();
    if (added_numpad != null)
      kw = kw.addNumPad(added_numpad);
    // Add extra keys that are not on the layout (including 'loc' keys)
    extra_keys_keyset.removeAll(kw_keys);
    if (extra_keys.size() > 0)
      kw = kw.addExtraKeys(extra_keys.entrySet().iterator());
    // Avoid adding extra keys to the number row
    if (added_number_row != null)
      kw = kw.insert_row(added_number_row, 0);
    if (kw.standard_height)
    {
      // As high as a usual layout would be with the same settings, so that
      // the keyboard doesn't change height when switching layout.
      float h = 3f + bottom_row.height;
      if (globalConfig.add_number_row && !globalConfig.show_numpad)
        h += (globalConfig.number_row_symbols ? number_row_symbols
            : number_row_no_symbols).height;
      kw = kw.with_height(h);
    }
    return kw;
  }

  /** Handle the numpad layout. The [main_kw] is used to adapt the numpad to
      the main layout's script. */
  public static KeyboardData modify_numpad(KeyboardData kw, KeyboardData main_kw)
  {
    return modify_numpad(globalConfig, kw, main_kw);
  }

  static KeyboardData modify_numpad(final Config globalConfig,
      KeyboardData kw, KeyboardData main_kw)
  {
    final int map_digit = KeyModifier.modify_numpad_script(main_kw.numpad_script);
    return kw.mapKeys(new KeyboardData.MapKeyValues() {
      public KeyValue apply(KeyValue key, boolean localized)
      {
        switch (key.getKind())
        {
          case Char:
            char prev_c = key.getChar();
            char c = prev_c;
            if (globalConfig.inverse_numpad)
              c = inverse_numpad_char(c);
            if (map_digit != -1)
            {
              KeyValue modified = ComposeKey.apply(map_digit, c);
              if (modified != null) // Was modified by script
                return modified;
            }
            if (prev_c != c) // Was inverted
              return key.withChar(c);
            return key; // Don't fallback into [modify_key]
        }
        return modify_key(globalConfig, key);
      }
    });
  }

  /** Modify the pin entry layout. [main_kw] is used to map the digits into the
      same script. */
  public static KeyboardData modify_pinentry(KeyboardData kw, KeyboardData main_kw)
  {
    KeyboardData.MapKeyValues m = numpad_script_map(main_kw.numpad_script);
    return m == null ? kw : kw.mapKeys(m);
  }

  /** Modify the number row according to [main_kw]'s script. */
  static KeyboardData.Row modify_number_row(KeyboardData.Row row,
      KeyboardData main_kw)
  {
    KeyboardData.MapKeyValues m = numpad_script_map(main_kw.numpad_script);
    return m == null ? row : row.mapKeys(m);
  }

  static KeyboardData.MapKeyValues numpad_script_map(String numpad_script)
  {
    final int map_digit = KeyModifier.modify_numpad_script(numpad_script);
    if (map_digit == -1)
      return null;
    return new KeyboardData.MapKeyValues() {
      public KeyValue apply(KeyValue key, boolean localized)
      {
        KeyValue modified = ComposeKey.apply(map_digit, key);
        return (modified != null) ? modified : key;
      }
    };
  }

  /** Modify keys on the main layout and on the numpad according to the config.
   */
  static KeyValue modify_key(Config globalConfig, KeyValue orig)
  {
    EditorConfig ec = globalConfig.editor_config;
    switch (orig.getKind())
    {
      case Event:
        switch (orig.getEvent())
        {
          case CHANGE_METHOD_PICKER:
            return globalConfig.change_method_key_replacement;
          case ACTION:
            return ec.action_key_replacement;
          case SWITCH_FORWARD:
            return (globalConfig.layouts.size() > 1) ? orig : null;
          case SWITCH_RECENT:
            return (globalConfig.layouts.size() > 1) ? orig : null;
          case SWITCH_BACKWARD:
            return (globalConfig.layouts.size() > 2) ? orig : null;
          case SWITCH_VOICE_TYPING:
          case SWITCH_VOICE_TYPING_CHOOSER:
            return globalConfig.shouldOfferVoiceTyping ? orig : null;
          case PROFILE:
            // The icon of the active profile.
            Profiles.Profile p = globalConfig.active_profile;
            if (p != null && p.icon != null && !p.icon.isEmpty())
              return orig.withSymbol(p.icon);
            return orig;
        }
        break;
      case Keyevent:
        switch (orig.getKeyevent())
        {
          case KeyEvent.KEYCODE_ENTER:
            if (ec.enter_key_replacement != null)
              return ec.enter_key_replacement;
            break;
        }
        break;
    }
    return orig;
  }

  static char inverse_numpad_char(char c)
  {
    switch (c)
    {
      case '7': return '1';
      case '8': return '2';
      case '9': return '3';
      case '1': return '7';
      case '2': return '8';
      case '3': return '9';
      default: return c;
    }
  }

  public static void init(Config globalConfig_, Resources res)
  {
    globalConfig = globalConfig_;
    load_rows(res);
  }

  /** Load the rows that are added to the layouts. Does nothing if they are
      already loaded. */
  public static void load_rows(Resources res)
  {
    if (bottom_row != null)
      return;
    try
    {
      number_row_no_symbols = KeyboardData.load_row(res, R.xml.number_row_no_symbols);
      number_row_symbols = KeyboardData.load_row(res, R.xml.number_row);
      bottom_row = KeyboardData.load_row(res, R.xml.bottom_row);
      num_pad = KeyboardData.load_num_pad(res)
        .with_layout_id(LayoutOverrides.NUMPAD);
      split_middle_column = KeyboardData.load_row(res, R.xml.split_middle_column);
    }
    catch (Exception e)
    {
      throw new RuntimeException(e.getMessage()); // Not recoverable
    }
  }
}
