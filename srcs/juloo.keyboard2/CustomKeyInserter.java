package juloo.keyboard2;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Inserts the [CustomKey]s into a layout and its bottom row. The keys are
    inserted in order, so a key can be placed next to a key inserted before
    it. The keys of the row move to make room for the new key and the row
    keeps its width, unless the key says otherwise. */
public final class CustomKeyInserter
{
  /** Why a key is or isn't on a layout. */
  public static final int ADDED = 0;
  public static final int NOT_SUITABLE = 1; // Not added by default.
  public static final int DISABLED = 2; // Turned off by the user.
  public static final int EXISTS = 3; // The layout already has the key.
  public static final int NO_ANCHOR = 4; // The key to put it next to is missing.
  public static final int INVALID = 5; // The key has no values.

  public static final class Status
  {
    public final int code;
    /** Where the key is, when [ADDED]: the row of the layout, or [-1] for
        the bottom row added to the layouts, and the column. */
    public final int row;
    public final int col;
    /** Placed next to the [anchor] of the placement. */
    public final boolean by_anchor;
    /** Where the existing key is, when [EXISTS]. */
    public final boolean exists_as_key;

    Status(int c, int r, int cl, boolean a, boolean k)
    {
      code = c; row = r; col = cl; by_anchor = a; exists_as_key = k;
    }

    Status(int c) { this(c, 0, 0, false, false); }

    public boolean added() { return code == ADDED; }
  }

  public static final class Result
  {
    /** The layout with the keys inserted. */
    public final KeyboardData layout;
    /** The bottom row added to the layout with the keys inserted, [null] if
        the layout doesn't get it. */
    public final KeyboardData.Row bottom;
    /** Where each key comes from, by row and column: its column on the
        layout before the insertion, or [-1 - i] for the [i]th custom key.
        */
    public final int[][] layout_cols;
    public final int[] bottom_cols;
    /** By [CustomKey.id]. */
    public final Map<String, Status> statuses;

    Result(KeyboardData l, KeyboardData.Row b, int[][] lc, int[] bc,
        Map<String, Status> s)
    {
      layout = l; bottom = b; layout_cols = lc; bottom_cols = bc; statuses = s;
    }

    public Status status(CustomKey k) { return statuses.get(k.id); }
  }

  /** A key and its origin, see [Result.layout_cols]. */
  static final class Cell
  {
    KeyboardData.Key key;
    final int origin;
    Cell(KeyboardData.Key k, int o) { key = k; origin = o; }
  }

  /** [kw] is the layout and [shared_bottom] the bottom row added to it,
      [null] if the layout has its own bottom row or if it's not known. */
  public static Result insert(List<CustomKey> custom_keys, KeyboardData kw,
      KeyboardData.Row shared_bottom)
  {
    if (!kw.bottom_row)
      shared_bottom = null;
    List<List<Cell>> rows = new ArrayList<List<Cell>>();
    for (KeyboardData.Row r : kw.rows)
      rows.add(cells_of(r));
    if (shared_bottom != null)
      rows.add(cells_of(shared_bottom));
    // The bottom row, either added or the layout's own, and the rows above.
    int bottom_idx = (shared_bottom != null || !kw.bottom_row)
      ? rows.size() - 1 : -1;
    int n_body = (bottom_idx < 0) ? rows.size() : bottom_idx;
    Rows st = new Rows(rows);
    Map<String, Status> statuses = new HashMap<String, Status>();
    int[] added_rows = new int[custom_keys.size()];
    for (int i = 0; i < custom_keys.size(); i++)
    {
      CustomKey ck = custom_keys.get(i);
      Status s = insert_key(ck, -1 - i, kw, st, bottom_idx, n_body);
      statuses.put(ck.id, s);
      added_rows[i] = s.row;
    }
    // Make room, once per row so that every key of the same width is as
    // wide.
    for (int r = 0; r < rows.size(); r++)
      if (st.changed[r] && st.widths[r] > 0f)
        fit(rows.get(r), st.widths[r] + st.extra[r],
            st.wide_first[r] ? CustomKey.FIT_WIDE_FIRST : CustomKey.FIT_SHRINK);
    // Where the keys ended up, other keys might have been inserted before
    // them.
    for (int i = 0; i < custom_keys.size(); i++)
    {
      CustomKey ck = custom_keys.get(i);
      Status s = statuses.get(ck.id);
      if (!s.added())
        continue;
      int r = added_rows[i];
      int c = rows.get(r).size();
      List<Cell> cells = rows.get(r);
      for (int k = 0; k < cells.size(); k++)
        if (cells.get(k).origin == -1 - i)
          c = k;
      statuses.put(ck.id, new Status(ADDED,
            (r == bottom_idx && kw.bottom_row) ? -1 : r, c, s.by_anchor, false));
    }
    // Build the result.
    List<KeyboardData.Row> out_rows = new ArrayList<KeyboardData.Row>();
    int[][] layout_cols = new int[kw.rows.size()][];
    for (int r = 0; r < kw.rows.size(); r++)
    {
      KeyboardData.Row orig = kw.rows.get(r);
      out_rows.add(st.changed[r] ? orig.with_keys(keys_of(rows.get(r))) : orig);
      layout_cols[r] = origins_of(rows.get(r));
    }
    KeyboardData.Row bottom = null;
    int[] bottom_cols = null;
    if (shared_bottom != null)
    {
      int b = rows.size() - 1;
      bottom = st.changed[b] ? shared_bottom.with_keys(keys_of(rows.get(b)))
        : shared_bottom;
      bottom_cols = origins_of(rows.get(b));
    }
    boolean any = false;
    for (int r = 0; r < kw.rows.size(); r++)
      any |= st.changed[r];
    KeyboardData layout = any ? kw.with_rows(out_rows) : kw;
    return new Result(layout, bottom, layout_cols, bottom_cols, statuses);
  }

  /** The rows being changed. */
  static final class Rows
  {
    final List<List<Cell>> rows;
    final boolean[] changed;
    /** Width of each row before any change. */
    final float[] widths;
    /** Width added to the rows by the keys that make them longer. */
    final float[] extra;
    /** Whether a key inserted in the row narrows the wide keys first. */
    final boolean[] wide_first;

    Rows(List<List<Cell>> rows_)
    {
      rows = rows_;
      int n = rows.size();
      changed = new boolean[n];
      widths = new float[n];
      extra = new float[n];
      wide_first = new boolean[n];
      for (int r = 0; r < n; r++)
        widths[r] = width_of(rows.get(r));
    }
  }

  /** The status is [ADDED] with the row of the key, its column is computed
      at the end. */
  static Status insert_key(CustomKey ck, int origin, KeyboardData kw,
      Rows st, int bottom_idx, int n_body)
  {
    List<List<Cell>> rows = st.rows;
    if (!ck.enabled_on(kw))
      return new Status(ck.layouts.containsKey(kw.layout_id) ? DISABLED
          : NOT_SUITABLE);
    KeyboardData.Key key = ck.to_key();
    if (key == null || rows.isEmpty())
      return new Status(INVALID);
    KeyValue center = key.keys[0];
    // Is the key already on the layout ? The "loc" keys that are not
    // enabled are not shown.
    if (center != null && ck.on_existing != CustomKey.EXISTING_ADD
        && ck.on_existing != CustomKey.EXISTING_MOVE)
    {
      int found = find(rows, center);
      if (found == 2 || (found == 1 && ck.on_existing == CustomKey.EXISTING_SKIP))
        return new Status(EXISTS, 0, 0, false, found == 2);
    }
    // Remove the key from where it is, before finding where to insert it
    // so that positions are counted without it.
    if (ck.on_existing == CustomKey.EXISTING_MOVE && center != null)
      key = remove_existing(st, key, center);
    // The "loc" keys with the same values would show the key twice if they
    // are enabled.
    remove_loc(st, key);
    // Where to insert it.
    CustomKey.Placement p = ck.placement(kw.layout_id);
    int row = -1, col = -1;
    boolean by_anchor = false;
    if (p.anchor != null)
    {
      KeyValue anchor = null;
      try { anchor = KeyValue.getKeyByName(strip_loc(p.anchor)); }
      catch (Exception e) {}
      int[] pos = (anchor == null) ? null : find_key(rows, anchor);
      if (pos != null)
      {
        row = pos[0];
        col = pos[1] + (p.after ? 1 : 0);
        by_anchor = true;
      }
      else if (ck.on_no_anchor == CustomKey.NO_ANCHOR_SKIP)
        return new Status(NO_ANCHOR);
    }
    if (row < 0)
    {
      if (n_body == 0 || (p.bottom && bottom_idx >= 0))
        row = (bottom_idx >= 0) ? bottom_idx : rows.size() - 1;
      else
      {
        int r = Math.min(p.row, n_body - 1);
        row = p.from_bottom ? n_body - 1 - r : r;
      }
      int size = rows.get(row).size();
      int idx = Math.min(p.index, size);
      col = p.from_end ? size - idx : idx;
    }
    // Insert it. The space before the key that was there is now before the
    // inserted key.
    List<Cell> cells = rows.get(row);
    col = Math.max(0, Math.min(col, cells.size()));
    if (col < cells.size())
    {
      Cell next = cells.get(col);
      if (next.key.shift > 0f)
      {
        key = key.withShift(next.key.shift);
        next.key = next.key.withShift(0f);
      }
    }
    cells.add(col, new Cell(key, origin));
    st.changed[row] = true;
    if (ck.fit == CustomKey.FIT_GROW)
      st.extra[row] += key.width;
    else if (ck.fit == CustomKey.FIT_WIDE_FIRST)
      st.wide_first[row] = true;
    return new Status(ADDED, row, col, by_anchor, false);
  }

  /** The keys of the layout that type [center] are removed, their swipes
      go to the free positions of [key], which is returned. On the other
      keys, the positions that type it are emptied. The keys added before
      are not changed. */
  static KeyboardData.Key remove_existing(Rows st, KeyboardData.Key key,
      KeyValue center)
  {
    for (int r = 0; r < st.rows.size(); r++)
    {
      List<Cell> cells = st.rows.get(r);
      for (int c = 0; c < cells.size(); c++)
      {
        Cell cell = cells.get(c);
        KeyboardData.Key k = cell.key;
        if (cell.origin < 0)
          continue;
        if (center.equals(k.keys[0]))
        {
          for (int d = 1; d < 9; d++)
            if (k.keys[d] != null && key.keys[d] == null && !key.hasValue(k.keys[d]))
              key = key.withKeyValue(d, k.keys[d],
                  k.keyHasFlag(d, KeyboardData.Key.F_LOC));
          remove_cell(cells, c--);
          st.changed[r] = true;
          continue;
        }
        boolean modified = false;
        for (int d = 1; d < 9; d++)
          if (center.equals(k.keys[d]))
          {
            k = k.withKeyValue(d, null);
            modified = true;
          }
        if (modified)
        {
          cell.key = k;
          st.changed[r] = true;
        }
      }
    }
    return key;
  }

  /** Empty the "loc" positions that type a value of [key]. */
  static void remove_loc(Rows st, KeyboardData.Key key)
  {
    for (int r = 0; r < st.rows.size(); r++)
    {
      List<Cell> cells = st.rows.get(r);
      for (int c = 0; c < cells.size(); c++)
      {
        Cell cell = cells.get(c);
        KeyboardData.Key k = cell.key;
        if (cell.origin < 0)
          continue;
        boolean modified = false;
        for (int d = 0; d < 9; d++)
          if (k.keys[d] != null && k.keyHasFlag(d, KeyboardData.Key.F_LOC)
              && key.hasValue(k.keys[d]))
          {
            k = k.withKeyValue(d, null);
            modified = true;
          }
        if (!modified)
          continue;
        st.changed[r] = true;
        if (k.is_empty())
          remove_cell(cells, c--);
        else
          cell.key = k;
      }
    }
  }

  /** The next key takes the space before the key removed. */
  static void remove_cell(List<Cell> cells, int c)
  {
    Cell cell = cells.get(c);
    if (c + 1 < cells.size() && cell.key.shift > 0f)
    {
      Cell next = cells.get(c + 1);
      next.key = next.key.withShift(next.key.shift + cell.key.shift);
    }
    cells.remove(c);
  }

  /** Bring the row back to [width]. */
  static void fit(List<Cell> cells, float width, int policy)
  {
    float total = width_of(cells);
    float need = total - width;
    if (Math.abs(need) < 0.001f || cells.isEmpty())
      return;
    if (need > 0f && policy == CustomKey.FIT_GROW)
      return;
    if (need > 0f && policy == CustomKey.FIT_WIDE_FIRST)
    {
      // Narrow the keys wider than 1, down to 1, in proportion.
      float avail = 0f;
      for (Cell c : cells)
        if (c.origin >= 0 && c.key.width > 1f)
          avail += c.key.width - 1f;
      if (avail > 0f)
      {
        float take = Math.min(need, avail);
        for (Cell c : cells)
          if (c.origin >= 0 && c.key.width > 1f)
            c.key = c.key.withWidth(c.key.width
                - (c.key.width - 1f) / avail * take);
        need -= take;
      }
      if (need < 0.001f)
        return;
    }
    // Scale every keys.
    float keys_w = 0f;
    for (Cell c : cells)
      keys_w += c.key.width;
    if (keys_w <= 0f)
      return;
    float s = Math.max(0.1f, (keys_w - need) / keys_w);
    for (Cell c : cells)
      c.key = c.key.withWidth(c.key.width * s);
  }

  /** [2] if [kv] is the tap of a key, [1] if it's elsewhere on a key, [0] if
      it's not on the layout. The "loc" positions are not counted, they are
      shown only if enabled. */
  static int find(List<List<Cell>> rows, KeyValue kv)
  {
    int found = 0;
    for (List<Cell> cells : rows)
      for (Cell c : cells)
        for (int d = 0; d < 9; d++)
          if (kv.equals(c.key.keys[d])
              && !c.key.keyHasFlag(d, KeyboardData.Key.F_LOC))
          {
            if (d == 0)
              return 2;
            found = 1;
          }
    return found;
  }

  /** [{row, col}] of the first key that types [kv] on tap. */
  static int[] find_key(List<List<Cell>> rows, KeyValue kv)
  {
    for (int r = 0; r < rows.size(); r++)
    {
      List<Cell> cells = rows.get(r);
      for (int c = 0; c < cells.size(); c++)
        if (kv.equals(cells.get(c).key.keys[0]))
          return new int[]{ r, c };
    }
    return null;
  }

  static List<Cell> cells_of(KeyboardData.Row r)
  {
    List<Cell> cells = new ArrayList<Cell>();
    for (int c = 0; c < r.keys.size(); c++)
      cells.add(new Cell(r.keys.get(c), c));
    return cells;
  }

  static List<KeyboardData.Key> keys_of(List<Cell> cells)
  {
    List<KeyboardData.Key> keys = new ArrayList<KeyboardData.Key>();
    for (Cell c : cells)
      keys.add(c.key);
    return keys;
  }

  static int[] origins_of(List<Cell> cells)
  {
    int[] r = new int[cells.size()];
    for (int i = 0; i < r.length; i++)
      r[i] = cells.get(i).origin;
    return r;
  }

  static float width_of(List<Cell> cells)
  {
    float w = 0f;
    for (Cell c : cells)
      w += c.key.width + c.key.shift;
    return w;
  }

  static String strip_loc(String s)
  {
    return s.startsWith("loc ") ? s.substring(4) : s;
  }
}
