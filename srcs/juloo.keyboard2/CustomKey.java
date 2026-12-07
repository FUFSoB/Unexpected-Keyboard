package juloo.keyboard2;

import java.util.Iterator;
import java.util.Map;
import java.util.TreeMap;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** A key added by the user to every layouts where it makes sense, see
    [CustomKeysActivity]. The key is inserted into a row and the other keys
    of the row move to make room for it. Where it goes is described by a
    [Placement], which is resolved on each layout: next to a key if the
    layout has it, or at a row and a position. What happens when the layout
    already has the key, when the key it goes next to is missing and how room
    is made is chosen by the user. Inserted by [CustomKeyInserter]. Stored
    with the other changes of [LayoutOverrides]. */
public final class CustomKey
{
  /** What to do when the layout already has the key. */
  public static final int EXISTING_SKIP_IF_KEY = 0; // Don't add it if it's the tap of a key.
  public static final int EXISTING_SKIP = 1; // Don't add it if it's anywhere.
  public static final int EXISTING_ADD = 2; // Add it anyway.
  public static final int EXISTING_MOVE = 3; // Remove it from where it is.

  /** What to do when the key to put it next to is not on the layout. */
  public static final int NO_ANCHOR_POSITION = 0; // Use the row and position.
  public static final int NO_ANCHOR_SKIP = 1; // Don't add it.

  /** How room is made in the row. */
  public static final int FIT_WIDE_FIRST = 0; // Narrow the wide keys first.
  public static final int FIT_SHRINK = 1; // Narrow every keys of the row.
  public static final int FIT_GROW = 2; // The row gets longer.

  /** Where the key goes. */
  public static final class Placement
  {
    /** In the bottom row: the row added to every layouts or the last row
        of the layouts that have their own. */
    public boolean bottom = false;
    /** Index of the row, when not in the bottom row. Counted from the top
        or, if [from_bottom], from the last row above the bottom row. */
    public int row = 0;
    public boolean from_bottom = true;
    /** Number of keys before the key, or after it if [from_end]. */
    public int index = 0;
    public boolean from_end = true;
    /** Key definition of the key to put it next to, before it or [after]
        it. Has priority over the row and position. [null] if none. */
    public String anchor = null;
    public boolean after = true;

    public Placement copy()
    {
      Placement p = new Placement();
      p.bottom = bottom; p.row = row; p.from_bottom = from_bottom;
      p.index = index; p.from_end = from_end; p.anchor = anchor;
      p.after = after;
      return p;
    }

    @Override
    public boolean equals(Object o)
    {
      if (!(o instanceof Placement))
        return false;
      Placement p = (Placement)o;
      return bottom == p.bottom && row == p.row && from_bottom == p.from_bottom
        && index == p.index && from_end == p.from_end && after == p.after
        && (anchor == null ? p.anchor == null : anchor.equals(p.anchor));
    }

    @Override
    public int hashCode()
    {
      return (anchor == null ? 0 : anchor.hashCode()) + row * 31 + index * 7;
    }

    JSONObject to_json() throws JSONException
    {
      JSONObject o = new JSONObject()
        .put("bottom", bottom).put("row", row).put("from_bottom", from_bottom)
        .put("index", index).put("from_end", from_end).put("after", after);
      if (anchor != null)
        o.put("anchor", anchor);
      return o;
    }

    static Placement of_json(JSONObject o)
    {
      Placement p = new Placement();
      if (o == null)
        return p;
      p.bottom = o.optBoolean("bottom", false);
      p.row = Math.max(0, o.optInt("row", 0));
      p.from_bottom = o.optBoolean("from_bottom", true);
      p.index = Math.max(0, o.optInt("index", 0));
      p.from_end = o.optBoolean("from_end", true);
      p.after = o.optBoolean("after", true);
      String a = o.optString("anchor", "");
      p.anchor = a.equals("") ? null : a;
      return p;
    }
  }

  /** Identifies the key, to keep track of it in the editor. */
  public final String id;
  /** Key definitions, as in layout files, possibly starting with "loc ",
      by direction, see [KeyboardData.Key.keys]. [null] for an empty
      position. */
  public final String[] specs = new String[9];
  public float width = 1f;
  public Placement place = new Placement();
  /** Placement on some layouts, instead of [place]. By [layout_id]. */
  public final Map<String, Placement> place_on = new TreeMap<String, Placement>();
  /** Layouts on which the key is added or not, chosen by the user. Other
      layouts get it if it makes sense, see [enabled_by_default]. */
  public final Map<String, Boolean> layouts = new TreeMap<String, Boolean>();
  public int on_existing = EXISTING_SKIP_IF_KEY;
  public int on_no_anchor = NO_ANCHOR_POSITION;
  public int fit = FIT_WIDE_FIRST;

  public CustomKey(String id_)
  {
    id = id_;
  }

  static int _id_counter = 0;

  /** A new key with a unique id. */
  public static CustomKey create()
  {
    String id = Long.toString(System.currentTimeMillis(), 36)
      + Integer.toString(_id_counter++, 36);
    return new CustomKey(id);
  }

  public CustomKey copy()
  {
    CustomKey k = new CustomKey(id);
    System.arraycopy(specs, 0, k.specs, 0, 9);
    k.width = width;
    k.place = place.copy();
    for (Map.Entry<String, Placement> e : place_on.entrySet())
      k.place_on.put(e.getKey(), e.getValue().copy());
    k.layouts.putAll(layouts);
    k.on_existing = on_existing;
    k.on_no_anchor = on_no_anchor;
    k.fit = fit;
    return k;
  }

  /** The placement used on a layout. */
  public Placement placement(String layout_id)
  {
    Placement p = (layout_id == null) ? null : place_on.get(layout_id);
    return (p != null) ? p : place;
  }

  /** Whether the key is added to a text layout. */
  public boolean enabled_on(KeyboardData kw)
  {
    Boolean b = (kw.layout_id == null) ? null : layouts.get(kw.layout_id);
    return (b != null) ? b : enabled_by_default(kw);
  }

  /** The layouts that type kana with flicks have a grid of keys that
      doesn't have room for other keys. */
  public static boolean enabled_by_default(KeyboardData kw)
  {
    return kw.modifiers;
  }

  /** The key, [null] if it has no valid value. */
  public KeyboardData.Key to_key()
  {
    KeyValue[] kvs = new KeyValue[9];
    boolean[] locs = new boolean[9];
    boolean any = false;
    for (int d = 0; d < 9; d++)
    {
      String s = specs[d];
      if (s == null || s.equals(""))
        continue;
      locs[d] = s.startsWith("loc ");
      try { kvs[d] = KeyValue.getKeyByName(locs[d] ? s.substring(4) : s); }
      catch (Exception e) { continue; }
      any = true;
    }
    if (!any)
      return null;
    KeyboardData.Key.Role role = KeyboardData.Key.Role.Normal;
    if (kvs[0] != null)
      switch (kvs[0].getKind())
      {
        case Char: case String: case Placeholder: break;
        default: role = KeyboardData.Key.Role.Action; break;
      }
    KeyboardData.Key k = KeyboardData.Key.of_values(kvs, Math.max(0.2f, width),
        role);
    for (int d = 0; d < 9; d++)
      if (locs[d] && kvs[d] != null)
        k = k.withKeyValue(d, kvs[d], true);
    return k.as_added();
  }

  /** The value of the tap, [null] if empty or invalid. */
  public KeyValue center()
  {
    String s = specs[0];
    if (s == null || s.equals(""))
      return null;
    try { return KeyValue.getKeyByName(s.startsWith("loc ") ? s.substring(4) : s); }
    catch (Exception e) { return null; }
  }

  /** Serialization, see [LayoutOverrides.serialize]. */

  static final String[] EXISTING_NAMES = { "skip_if_key", "skip", "add", "move" };
  static final String[] NO_ANCHOR_NAMES = { "position", "skip" };
  static final String[] FIT_NAMES = { "wide_first", "shrink", "grow" };

  JSONObject to_json() throws JSONException
  {
    JSONArray keys = new JSONArray();
    for (int d = 0; d < 9; d++)
      keys.put(specs[d] == null ? JSONObject.NULL : specs[d]);
    JSONObject o = new JSONObject()
      .put("id", id).put("keys", keys).put("width", (double)width)
      .put("place", place.to_json())
      .put("existing", EXISTING_NAMES[on_existing])
      .put("no_anchor", NO_ANCHOR_NAMES[on_no_anchor])
      .put("fit", FIT_NAMES[fit]);
    if (!place_on.isEmpty())
    {
      JSONObject po = new JSONObject();
      for (Map.Entry<String, Placement> e : place_on.entrySet())
        po.put(e.getKey(), e.getValue().to_json());
      o.put("place_on", po);
    }
    if (!layouts.isEmpty())
    {
      JSONObject lo = new JSONObject();
      for (Map.Entry<String, Boolean> e : layouts.entrySet())
        lo.put(e.getKey(), (boolean)e.getValue());
      o.put("layouts", lo);
    }
    return o;
  }

  /** [null] if invalid. */
  static CustomKey of_json(JSONObject o)
  {
    if (o == null)
      return null;
    String id = o.optString("id", "");
    JSONArray keys = o.optJSONArray("keys");
    if (id.equals("") || keys == null)
      return null;
    CustomKey k = new CustomKey(id);
    for (int d = 0; d < 9 && d < keys.length(); d++)
      if (!keys.isNull(d))
      {
        String s = keys.optString(d, "");
        k.specs[d] = s.equals("") ? null : s;
      }
    k.width = (float)o.optDouble("width", 1.0);
    if (!(k.width >= 0.2f && k.width <= 10f))
      k.width = 1f;
    k.place = Placement.of_json(o.optJSONObject("place"));
    k.on_existing = index_of(EXISTING_NAMES, o.optString("existing", ""), 0);
    k.on_no_anchor = index_of(NO_ANCHOR_NAMES, o.optString("no_anchor", ""), 0);
    k.fit = index_of(FIT_NAMES, o.optString("fit", ""), 0);
    JSONObject po = o.optJSONObject("place_on");
    if (po != null)
    {
      Iterator<String> it = po.keys();
      while (it.hasNext())
      {
        String l = it.next();
        JSONObject p = po.optJSONObject(l);
        if (p != null)
          k.place_on.put(l, Placement.of_json(p));
      }
    }
    JSONObject lo = o.optJSONObject("layouts");
    if (lo != null)
    {
      Iterator<String> it = lo.keys();
      while (it.hasNext())
      {
        String l = it.next();
        k.layouts.put(l, lo.optBoolean(l, true));
      }
    }
    return k;
  }

  static int index_of(String[] names, String n, int def)
  {
    for (int i = 0; i < names.length; i++)
      if (names[i].equals(n))
        return i;
    return def;
  }
}
