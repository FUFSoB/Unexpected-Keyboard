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
    /** The key added to all layouts that this position is on, [null] if
        it's not one. */
    final CustomKey custom;

    SlotInfo(LayoutOverrides.Slot s, KeyValue b, boolean bl, KeyValue c,
        boolean cl, KeyValue sh, boolean o)
    {
      this(s, b, bl, c, cl, sh, o, null);
    }

    SlotInfo(LayoutOverrides.Slot s, KeyValue b, boolean bl, KeyValue c,
        boolean cl, KeyValue sh, boolean o, CustomKey ck)
    {
      slot = s; base = b; base_loc = bl; current = c; current_loc = cl;
      shown = sh; overridden = o; custom = ck;
    }

    /** Added automatically from the "Add keys to the keyboard" option. */
    boolean is_auto() { return shown != null && current == null && custom == null; }

    /** On the layout but not shown, for example a "loc" key that is not
        enabled. */
    boolean is_hidden() { return current != null && shown == null; }

    /** What to show for this position, [null] if empty. */
    KeyValue visible() { return (shown != null) ? shown : current; }
  }

  final Context _ctx;
  final Resources _res;
  final SharedPreferences _prefs;
  String target;
  final LayoutOverrides.Bases bases;
  final Config _cfg;
  LayoutOverrides overrides;
  /** Name of the keys that can be added, to pin the extra keys. */
  final Map<KeyValue, String> _names;
  /** Previous states, for undo. Serialized. */
  final ArrayList<String> undo_stack = new ArrayList<String>();
  /** States undone, for redo. Serialized. */
  final ArrayList<String> redo_stack = new ArrayList<String>();

  /** Layout shown, [null] if the layout couldn't be loaded. */
  KeyboardData shown;
  /** Indexed by row, column and position. */
  SlotInfo[][][] infos;
  /** Where each row shown comes from: the target and its row. */
  String[] row_targets;
  int[] row_trows;

  LayoutEditorModel(Context ctx, SharedPreferences prefs, String target_)
  {
    _ctx = ctx;
    _res = ctx.getResources();
    _prefs = prefs;
    target = target_;
    _names = new HashMap<KeyValue, String>();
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

  /** Shows another layout with the same changes as [main], which is the
      model that is changed. Call [follow] after a change. */
  LayoutEditorModel(LayoutEditorModel main, String target_)
  {
    _ctx = main._ctx;
    _res = main._res;
    _prefs = main._prefs;
    target = target_;
    bases = main.bases;
    _cfg = main._cfg;
    overrides = main.overrides;
    _names = main._names;
    compose();
  }

  /** Show the changes of [main], see the constructor above. */
  void follow(LayoutEditorModel main)
  {
    overrides = main.overrides;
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

  /** Show another layout. */
  void set_target(String t)
  {
    target = t;
    compose();
  }

  /** The custom keys inserted into the layout shown, [null] if none. */
  CustomKeyInserter.Result insertions()
  {
    if (is_pane(target))
      return null;
    return overrides.insertions(bases.get(target), bases);
  }

  /** Recompute the layout shown after a change. */
  void compose()
  {
    shown = null;
    infos = null;
    KeyboardData base = bases.get(target);
    if (base == null)
      return;
    CustomKeyInserter.Result ins = is_pane(target) ? null
      : overrides.insertions(base, bases);
    KeyboardData cur = (ins != null) ? ins.layout
      : overrides.apply_slots(base, bases);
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
    row_targets = new String[fin.rows.size()];
    row_trows = new int[fin.rows.size()];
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
      row_targets[i] = t;
      row_trows[i] = trow;
      // Columns of the row before the custom keys were inserted.
      int[] cols = null;
      if (ins != null && t.equals(target) && trow < ins.layout_cols.length)
        cols = ins.layout_cols[trow];
      else if (ins != null && t.equals(LayoutOverrides.BOTTOM_ROW))
        cols = ins.bottom_cols;
      for (int c = 0; c < keys.size(); c++)
      {
        String kt = t; int krow = trow, kcol = c;
        KeyboardData tb = bases.get(kt);
        int row_size = (cols != null) ? cols.length
          : (tb == null || krow >= tb.rows.size()) ? 0
          : tb.rows.get(krow).keys.size();
        if (c >= row_size && structured && _cfg.show_numpad)
        {
          // Keys of the numpad are added at the end of the rows.
          kt = LayoutOverrides.NUMPAD;
          krow = i - off;
          kcol = c - row_size;
          tb = bases.get(kt);
        }
        else if (cols != null && c < cols.length)
        {
          if (cols[c] < 0)
          {
            infos[i][c] = custom_infos(
                overrides.custom_keys.get(-1 - cols[c]), keys.get(c));
            continue;
          }
          kcol = cols[c];
        }
        infos[i][c] = slot_infos(kt, tb, krow, kcol, keys.get(c));
      }
    }
  }

  /** Positions of a custom key, they are changed in [CustomKeysActivity].
      */
  SlotInfo[] custom_infos(CustomKey ck, KeyboardData.Key shown_key)
  {
    SlotInfo[] r = new SlotInfo[9];
    for (int d = 0; d < 9; d++)
    {
      KeyValue sh = shown_key.keys[d];
      r[d] = new SlotInfo(null, null, false, sh, false, sh, false, ck);
    }
    return r;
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
      KeyboardData tc = overrides.apply_slots(tb, bases);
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
    String before = overrides.serialize();
    set(si.slot, v);
    changed(before);
  }

  void restore(SlotInfo si)
  {
    String before = overrides.serialize();
    overrides.remove(si.slot);
    changed(before);
  }

  /** Move the value of [src] to [dst]. The value of [dst] goes to [src],
      unless [copy]. Returns [false] if [src] can't be moved. */
  boolean move(SlotInfo src, SlotInfo dst, boolean copy)
  {
    LayoutOverrides.Value vs = value_of(src);
    LayoutOverrides.Value vd = value_of(dst);
    if (vs == null || dst.slot == null || src.slot.equals(dst.slot))
      return false;
    String before = overrides.serialize();
    set(dst.slot, vs);
    // Swap. A key added automatically is not added again once it's placed,
    // its position gets the value of [dst].
    if (!copy && vd != null)
      set(src.slot, vd);
    changed(before);
    return true;
  }

  /** Read the changes again, they might have been changed by another
      activity. Returns whether they changed. The change made by the other
      activity can be undone like the others. */
  boolean reload()
  {
    String cur = overrides.serialize();
    LayoutOverrides o = LayoutOverrides.parse_or_empty(
        _prefs.getString(LayoutOverrides.PREF, null));
    if (o.serialize().equals(cur))
      return false;
    set_overrides(o);
    push_undo(cur);
    compose();
    return true;
  }

  /** Save the undo history with an activity. Only the most recent states
      are saved, the size of the saved state of an activity is limited. */
  void save_history(android.os.Bundle out)
  {
    out.putStringArrayList("undo", recent(undo_stack, true));
    out.putStringArrayList("redo", recent(redo_stack, false));
    out.putString("history_of", overrides.serialize());
  }

  /** Restore the history saved by [save_history], unless the changes were
      modified since, by another activity. */
  void restore_history(android.os.Bundle saved)
  {
    String of = saved.getString("history_of");
    if (of == null || !of.equals(overrides.serialize()))
      return;
    ArrayList<String> undo = saved.getStringArrayList("undo");
    if (undo != null)
      undo_stack.addAll(undo);
    ArrayList<String> redo = saved.getStringArrayList("redo");
    if (redo != null)
      redo_stack.addAll(redo);
  }

  /** At most 100k characters of the states that are the closest to the
      current one, the end of [undo] or the end of [redo]. */
  static ArrayList<String> recent(ArrayList<String> stack, boolean undo)
  {
    ArrayList<String> r = new ArrayList<String>();
    int total = 0;
    for (int i = stack.size() - 1; i >= 0; i--)
    {
      String st = stack.get(i);
      total += st.length();
      if (total > 100000 || r.size() >= 30)
        break;
      r.add(0, st);
    }
    return r;
  }

  /** Save the state before changing the custom keys, then call
      [custom_keys_changed]. */
  void before_change()
  {
    push_undo();
  }

  void custom_keys_changed()
  {
    overrides.invalidate();
    commit();
  }

  void reset_target()
  {
    String before = overrides.serialize();
    overrides.clear(target);
    changed(before);
  }

  boolean undo()
  {
    if (undo_stack.isEmpty())
      return false;
    String prev = undo_stack.remove(undo_stack.size() - 1);
    redo_stack.add(overrides.serialize());
    set_overrides(LayoutOverrides.parse_or_empty(prev));
    save();
    compose();
    return true;
  }

  boolean redo()
  {
    if (redo_stack.isEmpty())
      return false;
    String next = redo_stack.remove(redo_stack.size() - 1);
    undo_stack.add(overrides.serialize());
    set_overrides(LayoutOverrides.parse_or_empty(next));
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
    push_undo(overrides.serialize());
  }

  /** A change was made from the state [before]. Nothing is remembered for
      undo if it didn't change anything, eg. choosing the key that is already
      there. */
  void changed(String before)
  {
    if (before.equals(overrides.serialize()))
      return;
    push_undo(before);
    commit();
  }

  void push_undo(String state)
  {
    undo_stack.add(state);
    redo_stack.clear();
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
