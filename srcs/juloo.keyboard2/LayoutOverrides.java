package juloo.keyboard2;

import android.content.res.Resources;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Changes made by the user to the keys of existing layouts, to put the keys
    where they are more convenient. They are edited in [LayoutEditorActivity]
    and stored in the [PREF] preference.

    A change sets the value of a position on a key, the center or one of the
    swipes, to another key, to the value at another position (when keys are
    moved) or to nothing. The changes apply to the layout as it is defined,
    before the bottom row, the number row, the extra keys and the split are
    added. Layouts are identified by [KeyboardData.layout_id], the rows that
    are added to every layouts, like the bottom row, are separate targets
    and their changes apply to all the layouts.

    Positions remember the key in the center of the key that they are on
    ([Slot.anchor]), so that changes still apply to the right key if the
    layout changes in an update.

    Keys can also be added to every text layouts, see [CustomKey]. They are
    inserted after the positions are changed. */
public final class LayoutOverrides
{
  public static final String PREF = "layout_overrides";

  /** Targets for the rows and panes that are not text layouts. Same as the
      names of their resources. */
  public static final String BOTTOM_ROW = "bottom_row";
  public static final String NUMBER_ROW = "number_row";
  public static final String NUMBER_ROW_NO_SYMBOLS = "number_row_no_symbols";
  public static final String NUMPAD = "numpad";

  /** Prefix of the [layout_id] of named custom layouts. */
  public static final String CUSTOM_PREFIX = "custom:";

  /** Whether a target is a text layout, to which the [CustomKey]s are
      added. */
  public static boolean is_text_layout(String target)
  {
    if (target == null || is_shared_row(target))
      return false;
    switch (target)
    {
      case "numeric":
      case "numeric_landscape":
      case "greekmath":
      case "ja_12key_latin":
      case "ja_12key_number":
      case "pin":
      case "pin_landscape":
      case "emoji_bottom_row":
      case "clipboard_bottom_row":
        return false;
      default:
        return true;
    }
  }

  /** Targets that are rows added to every text layouts. */
  public static boolean is_shared_row(String target)
  {
    return BOTTOM_ROW.equals(target) || NUMBER_ROW.equals(target)
      || NUMBER_ROW_NO_SYMBOLS.equals(target) || NUMPAD.equals(target);
  }

  /** A position on the original layout of a target. */
  public static final class Slot
  {
    public final String target;
    public final int row;
    public final int col;
    /** Index in [KeyboardData.Key.keys]: 0 is the center, see the diagram
        there for the swipes. */
    public final int dir;
    /** [anchor_of()] the key at [row] and [col] on the original layout. */
    public final String anchor;

    public Slot(String t, int r, int c, int d, String a)
    {
      target = t; row = r; col = c; dir = d; anchor = (a == null) ? "" : a;
    }

    /** The same position on another key. */
    public Slot with_dir(int d)
    {
      return new Slot(target, row, col, d, anchor);
    }

    @Override
    public boolean equals(Object o)
    {
      if (!(o instanceof Slot))
        return false;
      Slot s = (Slot)o;
      return target.equals(s.target) && row == s.row && col == s.col
        && dir == s.dir && anchor.equals(s.anchor);
    }

    @Override
    public int hashCode()
    {
      return ((target.hashCode() * 31 + row) * 31 + col) * 31 + dir
        + anchor.hashCode() * 7;
    }

    @Override
    public String toString()
    {
      return target + "[" + row + "," + col + "," + dir + "]";
    }
  }

  /** The value of a changed position. */
  public static final class Value
  {
    /** A key definition, as in layout files, possibly starting with "loc ".
        [null] if [ref] is set or if the value is empty. */
    public final String spec;
    /** The original value at another position, for moved keys. */
    public final Slot ref;
    /** Changes whether the value is a "loc" key, shown only if it's
        enabled. [null] keeps the "loc" flag of [ref]. */
    public final Boolean loc;

    public static final Value EMPTY = new Value(null, null, null);

    private Value(String s, Slot r, Boolean l) { spec = s; ref = r; loc = l; }

    public static Value of_spec(String spec)
    {
      return (spec == null || spec.equals("")) ? EMPTY
        : new Value(spec, null, null);
    }

    public static Value of_ref(Slot ref, Boolean loc)
    {
      return new Value(null, ref, loc);
    }

    public boolean is_empty() { return spec == null && ref == null; }

    /** The same value, shown whether or not it is enabled. */
    public Value with_loc(boolean l)
    {
      if (ref != null)
        return new Value(null, ref, l);
      if (spec == null)
        return this;
      String s = strip_loc(spec);
      return new Value(l ? "loc " + s : s, null, null);
    }

    @Override
    public boolean equals(Object o)
    {
      if (!(o instanceof Value))
        return false;
      Value v = (Value)o;
      return eq(spec, v.spec) && eq(ref, v.ref) && eq(loc, v.loc);
    }

    @Override
    public int hashCode()
    {
      return (spec == null ? 0 : spec.hashCode())
        + (ref == null ? 0 : ref.hashCode() * 3)
        + (loc == null ? 0 : loc.hashCode() * 5);
    }

    static boolean eq(Object a, Object b)
    {
      return (a == null) ? b == null : a.equals(b);
    }
  }

  /** Finds the original layout of a target, to resolve the values of moved
      keys. */
  public interface Bases
  {
    /** Returns [null] if the target is unknown. */
    KeyboardData get(String target);
  }

  /** A value resolved against the original layouts. */
  public static final class Resolved
  {
    public final KeyValue kv; // [null] for an empty position.
    public final boolean loc;
    Resolved(KeyValue k, boolean l) { kv = k; loc = l; }
  }

  /** Changes of each target. */
  final Map<String, LinkedHashMap<Slot, Value>> _targets =
    new HashMap<String, LinkedHashMap<Slot, Value>>();

  /** Keys added to every text layouts, in the order they are inserted. */
  public final List<CustomKey> custom_keys = new ArrayList<CustomKey>();

  /** A layout with the changes applied. */
  static final class Applied
  {
    /** The original layout. */
    KeyboardData src;
    /** With the changed positions. */
    KeyboardData slots;
    /** The custom keys inserted, [null] if none. */
    CustomKeyInserter.Result ins;
    /** The result of [apply]. */
    KeyboardData out;
  }

  /** Layouts already modified, by [layout_id] (the empty string for the
      custom layouts without a name). Only the last version of each layout
      is kept: custom layouts are parsed again when the config changes. */
  final Map<String, Applied> _applied = new HashMap<String, Applied>();
  final Map<KeyboardData.Row, KeyboardData.Row> _applied_rows =
    new IdentityHashMap<KeyboardData.Row, KeyboardData.Row>();

  public LayoutOverrides() {}

  public LayoutOverrides copy()
  {
    LayoutOverrides o = new LayoutOverrides();
    for (Map.Entry<String, LinkedHashMap<Slot, Value>> e : _targets.entrySet())
      o._targets.put(e.getKey(), new LinkedHashMap<Slot, Value>(e.getValue()));
    for (CustomKey k : custom_keys)
      o.custom_keys.add(k.copy());
    return o;
  }

  public boolean is_empty() { return _targets.isEmpty() && custom_keys.isEmpty(); }

  /** The custom key with this id, [null] if not found. */
  public CustomKey custom_key(String id)
  {
    for (CustomKey k : custom_keys)
      if (k.id.equals(id))
        return k;
    return null;
  }

  /** Targets that have changes, sorted. */
  public Set<String> targets() { return new TreeSet<String>(_targets.keySet()); }

  /** Number of changed positions of a target. */
  public int count(String target)
  {
    Map<Slot, Value> m = _targets.get(target);
    return (m == null) ? 0 : m.size();
  }

  /** Total number of changed positions and custom keys. */
  public int count()
  {
    int n = custom_keys.size();
    for (Map<Slot, Value> m : _targets.values())
      n += m.size();
    return n;
  }

  /** [null] if the position is not changed. */
  public Value get(Slot s)
  {
    Map<Slot, Value> m = _targets.get(s.target);
    return (m == null) ? null : m.get(s);
  }

  /** The changes of a target, in the order they were made. */
  public Map<Slot, Value> entries(String target)
  {
    Map<Slot, Value> m = _targets.get(target);
    return (m == null) ? new LinkedHashMap<Slot, Value>() : m;
  }

  /** Change a position. A value equal to the original value removes the
      change, see [is_original]. */
  public void set(Slot s, Value v, KeyboardData.Key original_key)
  {
    if (is_original(s, v, original_key))
    {
      remove(s);
      return;
    }
    LinkedHashMap<Slot, Value> m = _targets.get(s.target);
    if (m == null)
    {
      m = new LinkedHashMap<Slot, Value>();
      _targets.put(s.target, m);
    }
    m.remove(s); // The latest change is last.
    m.put(s, v);
    invalidate();
  }

  /** Must be called after [custom_keys] are changed. */
  public void invalidate()
  {
    _applied.clear();
    _applied_rows.clear();
  }

  /** Restore the original value of a position. */
  public void remove(Slot s)
  {
    Map<Slot, Value> m = _targets.get(s.target);
    if (m == null || m.remove(s) == null)
      return;
    if (m.isEmpty())
      _targets.remove(s.target);
    invalidate();
  }

  /** Restore every positions of a target. Keys moved from [target] to the
      shared rows are restored too, they would otherwise be on the layout and
      on the shared row. */
  public void clear(String target)
  {
    boolean changed = _targets.remove(target) != null;
    Iterator<Map.Entry<String, LinkedHashMap<Slot, Value>>> it =
      _targets.entrySet().iterator();
    while (it.hasNext())
    {
      Map.Entry<String, LinkedHashMap<Slot, Value>> e = it.next();
      if (!is_shared_row(e.getKey()))
        continue;
      Iterator<Value> vs = e.getValue().values().iterator();
      while (vs.hasNext())
      {
        Value v = vs.next();
        if (v.ref != null && v.ref.target.equals(target))
        {
          vs.remove();
          changed = true;
        }
      }
      if (e.getValue().isEmpty())
        it.remove();
    }
    if (changed)
      invalidate();
  }

  /** Number of positions of the shared rows that contain a key moved from
      [target]. */
  public int shared_refs(String target)
  {
    int n = 0;
    for (Map.Entry<String, LinkedHashMap<Slot, Value>> e : _targets.entrySet())
      if (is_shared_row(e.getKey()))
        for (Value v : e.getValue().values())
          if (v.ref != null && v.ref.target.equals(target))
            n++;
    return n;
  }

  /** Whether [v] is what's at [s] on the original layout, [original_key] is
      the key at [s] on the original layout, might be [null]. */
  static boolean is_original(Slot s, Value v, KeyboardData.Key original_key)
  {
    KeyValue orig = (original_key == null) ? null : original_key.keys[s.dir];
    if (v.is_empty())
      return orig == null;
    if (v.ref != null)
      return v.ref.equals(s) && (v.loc == null || orig == null
          || v.loc == original_key.keyHasFlag(s.dir, KeyboardData.Key.F_LOC));
    if (orig == null)
      return false;
    String spec = strip_loc(v.spec);
    KeyValue kv;
    try { kv = KeyValue.getKeyByName(spec); }
    catch (Exception e) { return false; }
    return orig.equals(kv) && v.spec.startsWith("loc ")
      == original_key.keyHasFlag(s.dir, KeyboardData.Key.F_LOC);
  }

  /** Apply the changes of the layout's target, [kw.layout_id], and insert
      the custom keys. The result is cached until the changes are modified.
      A layout already modified is returned as it is. */
  public KeyboardData apply(KeyboardData kw, Bases bases)
  {
    if (kw == null)
      return kw;
    Applied a = applied(kw, bases);
    return (a.src == kw) ? a.out : kw;
  }

  /** The custom keys inserted into a layout, [null] if there are none or if
      it's not a text layout. [kw] is the original layout or the result of
      [apply]. The changed positions are applied first. */
  public CustomKeyInserter.Result insertions(KeyboardData kw, Bases bases)
  {
    if (kw == null || !gets_custom_keys(kw))
      return null;
    Applied a = applied(kw, bases);
    return (a.src == kw || a.out == kw) ? a.ins : null;
  }

  /** Text layouts get the custom keys, including the custom layouts without
      a name. */
  boolean gets_custom_keys(KeyboardData kw)
  {
    return !custom_keys.isEmpty()
      && (kw.layout_id == null || is_text_layout(kw.layout_id));
  }

  /** Apply only the changes of the positions, not the custom keys. */
  public KeyboardData apply_slots(KeyboardData kw, Bases bases)
  {
    if (kw == null || kw.layout_id == null
        || !_targets.containsKey(kw.layout_id))
      return kw;
    Applied a = applied(kw, bases);
    return (a.src == kw) ? a.slots : kw;
  }

  /** The cached result for [kw], computed if [kw] is a new layout. */
  Applied applied(KeyboardData kw, Bases bases)
  {
    String k = (kw.layout_id == null) ? "" : kw.layout_id;
    Applied a = _applied.get(k);
    if (a != null && (a.src == kw || a.slots == kw || a.out == kw))
      return a;
    a = new Applied();
    a.src = kw;
    a.slots = (kw.layout_id != null && _targets.containsKey(kw.layout_id))
      ? apply_uncached(kw, bases) : kw;
    if (gets_custom_keys(kw))
      a.ins = CustomKeyInserter.insert(custom_keys, a.slots,
          kw.bottom_row ? shared_bottom_row(bases) : null);
    a.out = (a.ins != null) ? a.ins.layout : a.slots;
    _applied.put(k, a);
    return a;
  }

  /** The bottom row added to the layouts, with its changed positions. The
      keyboard's copy is used if loaded, it's not parsed again. */
  KeyboardData.Row shared_bottom_row(Bases bases)
  {
    KeyboardData.Row row = LayoutModifier.bottom_row;
    if (row == null)
    {
      KeyboardData b = bases.get(BOTTOM_ROW);
      if (b == null || b.rows.isEmpty())
        return null;
      row = b.rows.get(0);
    }
    return apply_row(BOTTOM_ROW, row, bases);
  }

  /** Apply the changes of [target] to a row that is added to every layouts
      and, for the bottom row, insert the custom keys that go there on
      [layout], the result of [apply]. */
  public KeyboardData.Row apply_row(String target, KeyboardData.Row row,
      Bases bases, KeyboardData layout)
  {
    if (BOTTOM_ROW.equals(target) && layout != null
        && gets_custom_keys(layout))
    {
      Applied a = applied(layout, bases);
      if (a.ins != null && a.ins.bottom != null)
        return a.ins.bottom;
    }
    return apply_row(target, row, bases);
  }

  /** Apply the changes of [target] to a row that is added to every layouts.
      */
  public KeyboardData.Row apply_row(String target, KeyboardData.Row row,
      Bases bases)
  {
    if (row == null || !_targets.containsKey(target))
      return row;
    KeyboardData.Row r = _applied_rows.get(row);
    if (r == null)
    {
      r = apply_uncached(KeyboardData.of_row(row, target), bases).rows.get(0);
      // The rows loaded by the editor are not kept.
      if (_applied_rows.size() > 16)
        _applied_rows.clear();
      _applied_rows.put(row, r);
    }
    return r;
  }

  KeyboardData apply_uncached(KeyboardData kw, Bases bases)
  {
    List<KeyboardData.Row> rows = new ArrayList<KeyboardData.Row>();
    for (KeyboardData.Row r : kw.rows)
      rows.add(r.copy());
    for (Map.Entry<Slot, Value> e : entries(kw.layout_id).entrySet())
    {
      Slot s = e.getKey();
      if (s.dir < 0 || s.dir > 8)
        continue;
      int[] pos = locate(kw, s);
      if (pos == null)
        continue;
      Resolved v = resolve(e.getValue(), bases);
      if (v == null)
        continue;
      List<KeyboardData.Key> keys = rows.get(pos[0]).keys;
      keys.set(pos[1], keys.get(pos[1]).withKeyValue(s.dir, v.kv, v.loc));
    }
    return kw.with_rows(rows);
  }

  /** Resolve a value. Returns [null] if it can't be resolved, for example
      if the layout of a moved key changed in an update. */
  public static Resolved resolve(Value v, Bases bases)
  {
    if (v.ref != null)
    {
      KeyboardData base = bases.get(v.ref.target);
      if (base == null)
        return null;
      int[] pos = locate(base, v.ref);
      if (pos == null)
        return null;
      KeyboardData.Key k = base.rows.get(pos[0]).keys.get(pos[1]);
      KeyValue kv = k.keys[v.ref.dir];
      boolean loc = (v.loc != null) ? v.loc
        : k.keyHasFlag(v.ref.dir, KeyboardData.Key.F_LOC);
      return new Resolved(kv, loc);
    }
    if (v.spec == null)
      return new Resolved(null, false);
    String s = strip_loc(v.spec);
    KeyValue kv;
    try { kv = KeyValue.getKeyByName(s); }
    catch (Exception e) { return null; }
    return new Resolved(kv, v.spec.startsWith("loc "));
  }

  /** Find the key of a position on the original layout, as [{row, col}].
      The key is at the remembered row and column if it has the same center,
      otherwise it's searched for, in case the layout changed. */
  public static int[] locate(KeyboardData kw, Slot s)
  {
    if (s.row >= 0 && s.row < kw.rows.size())
    {
      List<KeyboardData.Key> keys = kw.rows.get(s.row).keys;
      if (s.col >= 0 && s.col < keys.size()
          && anchor_of(keys.get(s.col)).equals(s.anchor))
        return new int[]{ s.row, s.col };
    }
    if (s.anchor.equals(""))
      return null;
    for (int r = 0; r < kw.rows.size(); r++)
    {
      List<KeyboardData.Key> keys = kw.rows.get(r).keys;
      for (int c = 0; c < keys.size(); c++)
        if (anchor_of(keys.get(c)).equals(s.anchor))
          return new int[]{ r, c };
    }
    return null;
  }

  /** Identifies a key by its center value. */
  public static String anchor_of(KeyboardData.Key k)
  {
    KeyValue kv = k.keys[0];
    return (kv == null) ? "" : kv.toString();
  }

  /** The position of a key on a layout that is not modified. */
  public static Slot slot_of(KeyboardData kw, int row, int col, int dir)
  {
    return new Slot(kw.layout_id, row, col, dir,
        anchor_of(kw.rows.get(row).keys.get(col)));
  }

  static String strip_loc(String spec)
  {
    return spec.startsWith("loc ") ? spec.substring(4) : spec;
  }

  /** Serialization. The format is:
      {"version": 1, "targets": {"<target>": [<change>, ...], ...}}
      Changes are objects with the fields "row", "col", "dir", "anchor" and
      either "key" (a key definition or null for an empty position) or
      "from" (a position, without "key") and optionally "loc".
      The custom keys are in the "custom_keys" array, see [CustomKey]. */

  static final int VERSION = 1;

  public String serialize()
  {
    try
    {
      JSONObject targets = new JSONObject();
      for (String t : targets())
      {
        JSONArray a = new JSONArray();
        for (Map.Entry<Slot, Value> e : _targets.get(t).entrySet())
        {
          JSONObject o = slot_to_json(e.getKey(), false);
          Value v = e.getValue();
          if (v.ref != null)
          {
            o.put("from", slot_to_json(v.ref, true));
            if (v.loc != null)
              o.put("loc", (boolean)v.loc);
          }
          else
            o.put("key", (v.spec == null) ? JSONObject.NULL : v.spec);
          a.put(o);
        }
        targets.put(t, a);
      }
      JSONObject doc = new JSONObject().put("version", VERSION)
        .put("targets", targets);
      if (!custom_keys.isEmpty())
      {
        JSONArray keys = new JSONArray();
        for (CustomKey k : custom_keys)
          keys.put(k.to_json());
        doc.put("custom_keys", keys);
      }
      return doc.toString();
    }
    catch (JSONException e)
    {
      Logs.exn("LayoutOverrides.serialize", e);
      return "{}";
    }
  }

  /** Parse a value saved by [serialize]. Invalid changes are ignored. Throws
      if the document is not an object. */
  public static LayoutOverrides parse(String s) throws JSONException
  {
    LayoutOverrides o = new LayoutOverrides();
    JSONObject doc = new JSONObject(s);
    JSONArray keys = doc.optJSONArray("custom_keys");
    if (keys != null)
      for (int i = 0; i < keys.length(); i++)
      {
        CustomKey k = CustomKey.of_json(keys.optJSONObject(i));
        if (k != null && o.custom_key(k.id) == null)
          o.custom_keys.add(k);
      }
    JSONObject targets = doc.optJSONObject("targets");
    if (targets == null)
      return o;
    Iterator<String> it = targets.keys();
    while (it.hasNext())
    {
      String t = it.next();
      JSONArray a = targets.optJSONArray(t);
      if (a == null)
        continue;
      for (int i = 0; i < a.length(); i++)
      {
        JSONObject c = a.optJSONObject(i);
        if (c == null)
          continue;
        Slot slot = slot_of_json(c, t);
        Value v = value_of_json(c);
        if (slot == null || v == null)
          continue;
        LinkedHashMap<Slot, Value> m = o._targets.get(t);
        if (m == null)
        {
          m = new LinkedHashMap<Slot, Value>();
          o._targets.put(t, m);
        }
        m.put(slot, v);
      }
    }
    return o;
  }

  /** Never throws, returns an empty object on error. */
  public static LayoutOverrides parse_or_empty(String s)
  {
    if (s == null || s.equals(""))
      return new LayoutOverrides();
    try { return parse(s); }
    catch (Exception e)
    {
      Logs.exn("LayoutOverrides.parse", e);
      return new LayoutOverrides();
    }
  }

  static JSONObject slot_to_json(Slot s, boolean with_target)
    throws JSONException
  {
    JSONObject o = new JSONObject();
    if (with_target)
      o.put("target", s.target);
    return o.put("row", s.row).put("col", s.col).put("dir", s.dir)
      .put("anchor", s.anchor);
  }

  /** [target] is used if the object doesn't have a "target" field. */
  static Slot slot_of_json(JSONObject o, String target)
  {
    if (!o.has("row") || !o.has("col") || !o.has("dir"))
      return null;
    int dir = o.optInt("dir", -1);
    if (dir < 0 || dir > 8)
      return null;
    return new Slot(o.optString("target", target), o.optInt("row"),
        o.optInt("col"), dir, o.optString("anchor", ""));
  }

  static Value value_of_json(JSONObject o)
  {
    JSONObject from = o.optJSONObject("from");
    if (from != null)
    {
      Slot ref = slot_of_json(from, null);
      if (ref == null || ref.target == null)
        return null;
      Boolean loc = o.has("loc") ? (Boolean)o.optBoolean("loc") : null;
      return Value.of_ref(ref, loc);
    }
    if (!o.has("key"))
      return null;
    if (o.isNull("key"))
      return Value.EMPTY;
    return Value.of_spec(o.optString("key"));
  }

  /** The original layouts, loaded from the resources. Custom layouts are
      found in [layouts], the list of the user's layouts. */
  public static final class ResourceBases implements Bases
  {
    final Resources _res;
    final List<KeyboardData> _layouts;
    final Map<String, KeyboardData> _cache = new HashMap<String, KeyboardData>();

    public ResourceBases(Resources res, List<KeyboardData> layouts)
    {
      _res = res;
      _layouts = layouts;
    }

    public KeyboardData get(String target)
    {
      if (target == null)
        return null;
      if (!_cache.containsKey(target))
        _cache.put(target, load(target));
      return _cache.get(target);
    }

    KeyboardData load(String target)
    {
      if (target.startsWith(CUSTOM_PREFIX))
      {
        if (_layouts != null)
          for (KeyboardData kw : _layouts)
            if (kw != null && target.equals(kw.layout_id))
              return kw;
        return null;
      }
      int row_id = row_resource(target);
      if (row_id != 0)
      {
        try
        {
          return KeyboardData.of_row(KeyboardData.load_row(_res, row_id),
              target);
        }
        catch (Exception e) { return null; }
      }
      int id = layout_resource(_res, target);
      return (id == 0) ? null : KeyboardData.load(_res, id);
    }
  }

  /** Resource of the targets that are rows, [0] for other targets. */
  public static int row_resource(String target)
  {
    switch (target)
    {
      case BOTTOM_ROW: return R.xml.bottom_row;
      case NUMBER_ROW: return R.xml.number_row;
      case NUMBER_ROW_NO_SYMBOLS: return R.xml.number_row_no_symbols;
      default: return 0;
    }
  }

  /** Resource of the targets that are layouts, built-in text layouts or
      panes. [0] if not found. */
  public static int layout_resource(Resources res, String target)
  {
    switch (target)
    {
      case NUMPAD: return R.xml.numpad;
      case "numeric": return R.xml.numeric;
      case "numeric_landscape": return R.xml.numeric_landscape;
      case "greekmath": return R.xml.greekmath;
      case "ja_12key_latin": return R.xml.ja_12key_latin;
      case "ja_12key_number": return R.xml.ja_12key_number;
    }
    if (target.startsWith(CUSTOM_PREFIX))
      return 0;
    int id = juloo.keyboard2.prefs.LayoutsPreference.layout_id_of_name(res,
        target);
    return (id > 0) ? id : 0;
  }
}
