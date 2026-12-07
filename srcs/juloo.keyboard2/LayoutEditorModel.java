package juloo.keyboard2;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Resources;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import juloo.keyboard2.prefs.ExtraKeysPreference;
import juloo.keyboard2.prefs.LayoutsPreference;

/** State of [LayoutEditorActivity]: the layout being edited, shown as it is
    on the keyboard, and the changes made to it. Every position shown is
    traced back to the layout it comes from, which might be a row shared by
    every layouts, like the bottom row. */
final class LayoutEditorModel
{
  /** Panes that are shown as they are defined, without the bottom row and
      the extra keys. */
  static boolean is_pane(String target)
  {
    switch (target)
    {
      case "numeric":
      case "numeric_landscape":
      case "greekmath":
      case LayoutOverrides.NUMPAD:
      case LayoutOverrides.BOTTOM_ROW:
      case LayoutOverrides.NUMBER_ROW:
      case LayoutOverrides.NUMBER_ROW_NO_SYMBOLS:
        return true;
      default:
        return false;
    }
  }

  /** A position on the layout shown. */
  static final class SlotInfo
  {
    /** Where the position is defined. [null] if it can't be changed. */
    final LayoutOverrides.Slot slot;
    /** Value on the layout as it is defined. */
    final KeyValue base;
    final boolean base_loc;
    /** Value after the user's changes. */
    final KeyValue current;
    final boolean current_loc;
    /** Value shown on the keyboard, after the extra keys are added and the
        keys that are not used are removed. */
    final KeyValue shown;
    final boolean overridden;

    SlotInfo(LayoutOverrides.Slot s, KeyValue b, boolean bl, KeyValue c,
        boolean cl, KeyValue sh, boolean o)
    {
      slot = s; base = b; base_loc = bl; current = c; current_loc = cl;
      shown = sh; overridden = o;
    }

    /** Added automatically from the "Add keys to the keyboard" option. */
    boolean is_auto() { return shown != null && current == null; }

    /** On the layout but not shown, for example a "loc" key that is not
        enabled. */
    boolean is_hidden() { return current != null && shown == null; }

    /** What to show for this position, [null] if empty. */
    KeyValue visible() { return (shown != null) ? shown : current; }
  }

  final Context _ctx;
  final Resources _res;
  final SharedPreferences _prefs;
  final String target;
  final LayoutOverrides.Bases bases;
  final Config _cfg;
  LayoutOverrides overrides;
  /** Name of the keys that can be added, to pin the extra keys. */
  final Map<KeyValue, String> _names = new HashMap<KeyValue, String>();
  /** Previous states, for undo. Serialized. */
  final ArrayList<String> undo_stack = new ArrayList<String>();

  /** Layout shown, [null] if the layout couldn't be loaded. */
  KeyboardData shown;
  /** Indexed by row, column and position. */
  SlotInfo[][][] infos;

  LayoutEditorModel(Context ctx, SharedPreferences prefs, String target_)
  {
    _ctx = ctx;
    _res = ctx.getResources();
    _prefs = prefs;
    target = target_;
    List<KeyboardData> layouts =
      LayoutsPreference.load_from_preferences(_res, prefs);
    bases = new LayoutOverrides.ResourceBases(_res,
        (layouts == null) ? new ArrayList<KeyboardData>() : layouts);
    DeviceLocales locales = null;
    try { locales = DeviceLocales.load(ctx); }
    catch (Exception e) { Logs.exn("LayoutEditorModel", e); }
    _cfg = Config.preview(prefs, _res, locales);
    overrides = LayoutOverrides.parse_or_empty(
        prefs.getString(LayoutOverrides.PREF, null));
    _cfg.layout_overrides = overrides;
    _cfg.layout_bases = bases;
    init_names(prefs);
    compose();
  }

  void init_names(SharedPreferences prefs)
  {
    List<String> names = new ArrayList<String>(KeyPicker.all_names());
    for (String n : ExtraKeysPreference.extra_keys)
      names.add(n);
    for (String n : names)
    {
      try
      {
        KeyValue kv = KeyValue.getKeyByName(n);
        if (_names.get(kv) == null)
          _names.put(kv, n);
      }
      catch (Exception e) {}
    }
    // Custom extra keys are found from their definitions.
    try
    {
      String s = prefs.getString("custom_extra_keys", null);
      if (s != null)
      {
        org.json.JSONArray a = new org.json.JSONArray(s);
        for (int i = 0; i < a.length(); i++)
        {
          String n = a.optString(i, null);
          if (n == null)
            continue;
          KeyValue kv = KeyValue.getKeyByName(n);
          if (_names.get(kv) == null)
            _names.put(kv, n);
        }
      }
    }
    catch (Exception e) {}
  }

  /** The name of a key, [null] if unknown. */
  String name_of(KeyValue kv)
  {
    return (kv == null) ? null : _names.get(kv);
  }

  /** A key definition that gives [kv], [null] if there's none. */
  String spec_of(KeyValue kv)
  {
    if (kv == null)
      return null;
    String n = _names.get(kv);
    if (n != null)
      return n;
    switch (kv.getKind())
    {
      case Char:
      case String:
        String s = kv.getString();
        try
        {
          if (!s.equals("") && kv.equals(KeyValue.getKeyByName(s)))
            return s;
        }
        catch (Exception e) {}
    }
    return null;
  }

  /** Recompute the layout shown after a change. */
  void compose()
  {
    shown = null;
    infos = null;
    KeyboardData base = bases.get(target);
    if (base == null)
      return;
    KeyboardData cur = overrides.apply(base, bases);
    KeyboardData fin = cur;
    int off = 0;
    boolean structured = false;
    if (!is_pane(target))
    {
      try
      {
        fin = LayoutModifier.modify_layout(_cfg, cur);
        off = fin.rows.size() - cur.rows.size() - (cur.bottom_row ? 1 : 0);
        structured = (off == 0 || off == 1);
      }
      catch (Exception e)
      {
        Logs.exn("LayoutEditorModel.compose", e);
      }
      if (!structured)
      {
        fin = cur;
        off = 0;
      }
    }
    shown = fin;
    infos = new SlotInfo[fin.rows.size()][][];
    for (int i = 0; i < fin.rows.size(); i++)
    {
      List<KeyboardData.Key> keys = fin.rows.get(i).keys;
      infos[i] = new SlotInfo[keys.size()][];
      String t; int trow;
      if (!structured || is_pane(target))
      { t = target; trow = i; }
      else if (i < off)
      {
        t = _cfg.number_row_symbols ? LayoutOverrides.NUMBER_ROW
          : LayoutOverrides.NUMBER_ROW_NO_SYMBOLS;
        trow = 0;
      }
      else if (i - off < cur.rows.size())
      { t = target; trow = i - off; }
      else
      { t = LayoutOverrides.BOTTOM_ROW; trow = 0; }
      for (int c = 0; c < keys.size(); c++)
      {
        String kt = t; int krow = trow, kcol = c;
        KeyboardData tb = bases.get(kt);
        int row_size = (tb == null || krow >= tb.rows.size()) ? 0
          : tb.rows.get(krow).keys.size();
        if (c >= row_size && structured && _cfg.show_numpad)
        {
          // Keys of the numpad are added at the end of the rows.
          kt = LayoutOverrides.NUMPAD;
          krow = i - off;
          kcol = c - row_size;
          tb = bases.get(kt);
        }
        infos[i][c] = slot_infos(kt, tb, krow, kcol, keys.get(c));
      }
    }
  }

  SlotInfo[] slot_infos(String t, KeyboardData tb, int row, int col,
      KeyboardData.Key shown_key)
  {
    SlotInfo[] r = new SlotInfo[9];
    KeyboardData.Key bk = null, ck = null;
    if (tb != null && row >= 0 && row < tb.rows.size()
        && col >= 0 && col < tb.rows.get(row).keys.size())
    {
      bk = tb.rows.get(row).keys.get(col);
      KeyboardData tc = overrides.apply(tb, bases);
      ck = tc.rows.get(row).keys.get(col);
    }
    for (int d = 0; d < 9; d++)
    {
      KeyValue sh = shown_key.keys[d];
      if (bk == null)
      {
        r[d] = new SlotInfo(null, null, false, sh, false, sh, false);
        continue;
      }
      LayoutOverrides.Slot s = new LayoutOverrides.Slot(t, row, col, d,
          LayoutOverrides.anchor_of(bk));
      r[d] = new SlotInfo(s, bk.keys[d],
          bk.keyHasFlag(d, KeyboardData.Key.F_LOC), ck.keys[d],
          ck.keyHasFlag(d, KeyboardData.Key.F_LOC), sh,
          overrides.get(s) != null);
    }
    return r;
  }

  /** The key of a position on its original layout. */
  KeyboardData.Key base_key(LayoutOverrides.Slot s)
  {
    KeyboardData b = bases.get(s.target);
    if (b == null)
      return null;
    int[] pos = LayoutOverrides.locate(b, s);
    return (pos == null) ? null : b.rows.get(pos[0]).keys.get(pos[1]);
  }

  /** The value of a position, to move it. [null] if it can't be moved. */
  LayoutOverrides.Value value_of(SlotInfo si)
  {
    if (si.slot == null)
      return null;
    LayoutOverrides.Value v = overrides.get(si.slot);
    if (v != null)
      return v;
    if (si.is_auto())
    {
      String spec = spec_of(si.shown);
      return (spec == null) ? null : LayoutOverrides.Value.of_spec(spec);
    }
    if (si.base != null)
      return LayoutOverrides.Value.of_ref(si.slot, null);
    return LayoutOverrides.Value.EMPTY;
  }

  /** Changes. Each saves the state for undo and persists the changes. */

  void assign(SlotInfo si, LayoutOverrides.Value v)
  {
    push_undo();
    set(si.slot, v);
    commit();
  }

  void restore(SlotInfo si)
  {
    push_undo();
    overrides.remove(si.slot);
    commit();
  }

  /** Move the value of [src] to [dst]. The value of [dst] goes to [src],
      unless [copy]. Returns [false] if [src] can't be moved. */
  boolean move(SlotInfo src, SlotInfo dst, boolean copy)
  {
    LayoutOverrides.Value vs = value_of(src);
    LayoutOverrides.Value vd = value_of(dst);
    if (vs == null || dst.slot == null || src.slot.equals(dst.slot))
      return false;
    push_undo();
    set(dst.slot, vs);
    // Swap. A key added automatically is not added again once it's placed,
    // its position gets the value of [dst].
    if (!copy && vd != null)
      set(src.slot, vd);
    commit();
    return true;
  }

  void reset_target()
  {
    push_undo();
    overrides.clear(target);
    commit();
  }

  boolean undo()
  {
    if (undo_stack.isEmpty())
      return false;
    String prev = undo_stack.remove(undo_stack.size() - 1);
    set_overrides(LayoutOverrides.parse_or_empty(prev));
    save();
    compose();
    return true;
  }

  void set_overrides(LayoutOverrides o)
  {
    overrides = o;
    _cfg.layout_overrides = o;
  }

  void set(LayoutOverrides.Slot s, LayoutOverrides.Value v)
  {
    overrides.set(s, v, base_key(s));
  }

  void push_undo()
  {
    undo_stack.add(overrides.serialize());
    // Keep the memory bounded.
    if (undo_stack.size() > 200)
      undo_stack.remove(0);
  }

  void commit()
  {
    save();
    compose();
  }

  /** Persist the changes. The keyboard reads its preferences from the
      device protected storage, they are written there too. */
  void save()
  {
    save(_ctx, _prefs, overrides);
  }

  static void save(Context ctx, SharedPreferences prefs, LayoutOverrides o)
  {
    String v = o.is_empty() ? null : o.serialize();
    write(prefs, v);
    if (android.os.Build.VERSION.SDK_INT >= 24)
    {
      SharedPreferences p = DirectBootAwarePreferences.get_shared_preferences(ctx);
      if (p != prefs)
        write(p, v);
    }
  }

  static void write(SharedPreferences prefs, String v)
  {
    SharedPreferences.Editor e = prefs.edit();
    if (v == null)
      e.remove(LayoutOverrides.PREF);
    else
      e.putString(LayoutOverrides.PREF, v);
    e.apply();
  }
}
