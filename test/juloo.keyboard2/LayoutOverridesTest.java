package juloo.keyboard2;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

/** Changes to the layouts made by the user, see [LayoutOverrides]. Layouts
    are built programmatically so that no Android resources are needed. The
    JSON serialization uses [org.json], which isn't available in unit tests. */
public class LayoutOverridesTest
{
  static final String T = "test_layout";
  static final int F_LOC = KeyboardData.Key.F_LOC;

  /** q (ne: 1, se: loc esc)  w (ne: 2, sw: @)  e
      shift  z  backspace */
  static KeyboardData base()
  {
    List<KeyboardData.Row> rows = new ArrayList<KeyboardData.Row>();
    rows.add(row(
          key("q", null, "1", null, "esc"),
          key("w", null, "2", "\\@", null),
          key("e", null, null, null, null)));
    rows.add(row(
          key("shift", null, null, null, null),
          key("z", null, null, null, null),
          key("backspace", null, "delete", null, null)));
    KeyboardData kw = new KeyboardData(rows, 3f, null, null, null, "Test",
        true, false, true, null, true, null, false, true, T);
    // "esc" is a "loc" key, like in the layouts.
    KeyboardData.Key q = kw.rows.get(0).keys.get(0);
    kw.rows.get(0).keys.set(0, q.withKeyValue(4, q.keys[4], true));
    return kw;
  }

  static Bases bases(KeyboardData... kws)
  {
    Bases b = new Bases();
    for (KeyboardData kw : kws)
      b.m.put(kw.layout_id, kw);
    return b;
  }

  static final class Bases implements LayoutOverrides.Bases
  {
    final Map<String, KeyboardData> m = new HashMap<String, KeyboardData>();
    public KeyboardData get(String t) { return m.get(t); }
  }

  static LayoutOverrides.Slot slot(KeyboardData kw, int r, int c, int d)
  {
    return LayoutOverrides.slot_of(kw, r, c, d);
  }

  static KeyboardData.Key at(KeyboardData kw, int r, int c)
  {
    return kw.rows.get(r).keys.get(c);
  }

  static void set(LayoutOverrides o, KeyboardData kw, int r, int c, int d,
      LayoutOverrides.Value v)
  {
    o.set(slot(kw, r, c, d), v, at(kw, r, c));
  }

  @Test
  public void no_changes_returns_the_same_layout()
  {
    KeyboardData kw = base();
    assertSame(kw, new LayoutOverrides().apply(kw, bases(kw)));
  }

  @Test
  public void assign_a_key_to_a_swipe()
  {
    KeyboardData kw = base();
    LayoutOverrides o = new LayoutOverrides();
    set(o, kw, 0, 2, 2, LayoutOverrides.Value.of_spec("copy"));
    KeyboardData r = o.apply(kw, bases(kw));
    assertEquals(KeyValue.getKeyByName("copy"), at(r, 0, 2).keys[2]);
    assertFalse(at(r, 0, 2).keyHasFlag(2, F_LOC));
    // The rest is unchanged.
    assertEquals(KeyValue.getKeyByName("e"), at(r, 0, 2).keys[0]);
    assertEquals(KeyValue.getKeyByName("1"), at(r, 0, 0).keys[2]);
    assertEquals(T, r.layout_id);
    assertEquals("Test", r.name);
    assertTrue(r.bottom_row);
    // The original layout is not modified.
    assertNull(at(kw, 0, 2).keys[2]);
  }

  @Test
  public void loc_prefix_is_kept()
  {
    KeyboardData kw = base();
    LayoutOverrides o = new LayoutOverrides();
    set(o, kw, 0, 2, 1, LayoutOverrides.Value.of_spec("loc tab"));
    KeyboardData r = o.apply(kw, bases(kw));
    assertEquals(KeyValue.getKeyByName("tab"), at(r, 0, 2).keys[1]);
    assertTrue(at(r, 0, 2).keyHasFlag(1, F_LOC));
  }

  @Test
  public void swap_two_positions()
  {
    KeyboardData kw = base();
    LayoutOverrides o = new LayoutOverrides();
    LayoutOverrides.Slot a = slot(kw, 0, 0, 4); // loc esc
    LayoutOverrides.Slot b = slot(kw, 1, 2, 2); // delete
    o.set(a, LayoutOverrides.Value.of_ref(b, null), at(kw, 0, 0));
    o.set(b, LayoutOverrides.Value.of_ref(a, null), at(kw, 1, 2));
    KeyboardData r = o.apply(kw, bases(kw));
    assertEquals(KeyValue.getKeyByName("delete"), at(r, 0, 0).keys[4]);
    assertFalse(at(r, 0, 0).keyHasFlag(4, F_LOC));
    assertEquals(KeyValue.getKeyByName("esc"), at(r, 1, 2).keys[2]);
    assertTrue(at(r, 1, 2).keyHasFlag(2, F_LOC));
  }

  @Test
  public void moved_key_can_be_always_shown()
  {
    KeyboardData kw = base();
    LayoutOverrides o = new LayoutOverrides();
    LayoutOverrides.Slot esc = slot(kw, 0, 0, 4);
    set(o, kw, 0, 1, 4, LayoutOverrides.Value.of_ref(esc, null).with_loc(false));
    KeyboardData r = o.apply(kw, bases(kw));
    assertEquals(KeyValue.getKeyByName("esc"), at(r, 0, 1).keys[4]);
    assertFalse(at(r, 0, 1).keyHasFlag(4, F_LOC));
  }

  @Test
  public void center_can_be_changed_and_emptied()
  {
    KeyboardData kw = base();
    LayoutOverrides o = new LayoutOverrides();
    set(o, kw, 0, 0, 0, LayoutOverrides.Value.of_spec("a"));
    set(o, kw, 0, 1, 2, LayoutOverrides.Value.EMPTY);
    KeyboardData r = o.apply(kw, bases(kw));
    assertEquals(KeyValue.getKeyByName("a"), at(r, 0, 0).keys[0]);
    assertNull(at(r, 0, 1).keys[2]);
  }

  @Test
  public void original_value_removes_the_change()
  {
    KeyboardData kw = base();
    LayoutOverrides o = new LayoutOverrides();
    LayoutOverrides.Slot s = slot(kw, 0, 0, 2);
    o.set(s, LayoutOverrides.Value.of_spec("copy"), at(kw, 0, 0));
    assertEquals(1, o.count(T));
    // Moving back to the original position.
    o.set(s, LayoutOverrides.Value.of_ref(s, null), at(kw, 0, 0));
    assertEquals(0, o.count(T));
    assertTrue(o.is_empty());
    // The same key as the original.
    o.set(s, LayoutOverrides.Value.of_spec("1"), at(kw, 0, 0));
    assertEquals(0, o.count(T));
    // Emptying a position that is already empty.
    o.set(slot(kw, 0, 2, 3), LayoutOverrides.Value.EMPTY, at(kw, 0, 2));
    assertEquals(0, o.count(T));
    // The same key but not a "loc" key is a change.
    o.set(slot(kw, 0, 0, 4), LayoutOverrides.Value.of_spec("esc"), at(kw, 0, 0));
    assertEquals(1, o.count(T));
  }

  @Test
  public void changes_follow_keys_that_moved_in_an_update()
  {
    KeyboardData kw = base();
    LayoutOverrides o = new LayoutOverrides();
    set(o, kw, 1, 1, 1, LayoutOverrides.Value.of_spec("undo")); // on z
    // An update inserts a row above and a key before z.
    List<KeyboardData.Row> rows = new ArrayList<KeyboardData.Row>();
    rows.add(row(key("1", null, null, null, null)));
    rows.add(kw.rows.get(0));
    List<KeyboardData.Key> r2 = new ArrayList<KeyboardData.Key>(kw.rows.get(1).keys);
    r2.add(1, key("x", null, null, null, null));
    rows.add(kw.rows.get(1).with_keys(r2));
    KeyboardData updated = kw.with_rows(rows);
    KeyboardData r = o.apply(updated, bases(updated));
    assertEquals(KeyValue.getKeyByName("z"), at(r, 2, 2).keys[0]);
    assertEquals(KeyValue.getKeyByName("undo"), at(r, 2, 2).keys[1]);
    assertNull(at(r, 2, 1).keys[1]);
  }

  @Test
  public void changes_to_removed_keys_are_ignored()
  {
    KeyboardData kw = base();
    LayoutOverrides o = new LayoutOverrides();
    set(o, kw, 1, 1, 1, LayoutOverrides.Value.of_spec("undo")); // on z
    List<KeyboardData.Row> rows = new ArrayList<KeyboardData.Row>();
    rows.add(kw.rows.get(0));
    rows.add(row(key("shift", null, null, null, null),
          key("y", null, null, null, null)));
    KeyboardData updated = kw.with_rows(rows);
    KeyboardData r = o.apply(updated, bases(updated));
    assertNull(at(r, 1, 1).keys[1]);
  }

  @Test
  public void changes_are_applied_once()
  {
    KeyboardData kw = base();
    LayoutOverrides o = new LayoutOverrides();
    set(o, kw, 0, 0, 0, LayoutOverrides.Value.of_spec("a"));
    set(o, kw, 0, 0, 2, LayoutOverrides.Value.of_spec("copy"));
    KeyboardData r = o.apply(kw, bases(kw));
    assertSame(r, o.apply(kw, bases(kw)));
    // Applying on the result doesn't change it, even though its center
    // changed.
    assertSame(r, o.apply(r, bases(kw)));
    // Changing the overrides invalidates the cache.
    set(o, kw, 0, 0, 1, LayoutOverrides.Value.of_spec("paste"));
    KeyboardData r2 = o.apply(kw, bases(kw));
    assertNotSame(r, r2);
    assertEquals(KeyValue.getKeyByName("paste"), at(r2, 0, 0).keys[1]);
  }

  @Test
  public void keys_moved_from_a_shared_row()
  {
    KeyboardData kw = base();
    KeyboardData.Row bottom = row(
        key("ctrl", null, null, "switch_clipboard", null),
        key("space", null, null, null, null));
    KeyboardData bottom_kw =
      KeyboardData.of_row(bottom, LayoutOverrides.BOTTOM_ROW);
    Bases b = bases(kw, bottom_kw);
    LayoutOverrides o = new LayoutOverrides();
    LayoutOverrides.Slot clip = LayoutOverrides.slot_of(bottom_kw, 0, 0, 3);
    set(o, kw, 0, 2, 2, LayoutOverrides.Value.of_ref(clip, null));
    o.set(clip, LayoutOverrides.Value.EMPTY, bottom.keys.get(0));
    KeyboardData r = o.apply(kw, b);
    assertEquals(KeyValue.getKeyByName("switch_clipboard"), at(r, 0, 2).keys[2]);
    KeyboardData.Row br = o.apply_row(LayoutOverrides.BOTTOM_ROW, bottom, b);
    assertNull(br.keys.get(0).keys[3]);
    assertEquals(KeyValue.getKeyByName("ctrl"), br.keys.get(0).keys[0]);
    assertSame(br, o.apply_row(LayoutOverrides.BOTTOM_ROW, bottom, b));
    // Other rows are not changed.
    assertSame(bottom, o.apply_row(LayoutOverrides.NUMBER_ROW, bottom, b));
  }

  @Test
  public void unresolvable_moves_are_ignored()
  {
    KeyboardData kw = base();
    LayoutOverrides o = new LayoutOverrides();
    LayoutOverrides.Slot missing =
      new LayoutOverrides.Slot("unknown", 0, 0, 1, "Char:q");
    set(o, kw, 0, 0, 2, LayoutOverrides.Value.of_ref(missing, null));
    KeyboardData r = o.apply(kw, bases(kw));
    assertEquals(KeyValue.getKeyByName("1"), at(r, 0, 0).keys[2]);
  }

  @Test
  public void layouts_without_id_are_not_changed()
  {
    KeyboardData kw = base().with_layout_id(null);
    LayoutOverrides o = new LayoutOverrides();
    o.set(new LayoutOverrides.Slot(T, 0, 0, 0, "Char:q"),
        LayoutOverrides.Value.of_spec("a"), null);
    assertSame(kw, o.apply(kw, bases()));
  }

  @Test
  public void copy_is_independent()
  {
    KeyboardData kw = base();
    LayoutOverrides o = new LayoutOverrides();
    set(o, kw, 0, 0, 0, LayoutOverrides.Value.of_spec("a"));
    LayoutOverrides c = o.copy();
    set(c, kw, 0, 0, 1, LayoutOverrides.Value.of_spec("b"));
    assertEquals(1, o.count());
    assertEquals(2, c.count());
    c.clear(T);
    assertTrue(c.is_empty());
    assertEquals(1, o.count());
  }

  static KeyboardData.Row row(KeyboardData.Key... keys)
  {
    List<KeyboardData.Key> ks = new ArrayList<KeyboardData.Key>();
    for (KeyboardData.Key k : keys)
      ks.add(k);
    return new KeyboardData.Row(ks, 1f, 0f);
  }

  /** Center and the four corners. */
  static KeyboardData.Key key(String c, String nw, String ne, String sw,
      String se)
  {
    KeyValue[] ks = new KeyValue[9];
    String[] names = new String[]{ c, nw, ne, sw, se };
    for (int i = 0; i < names.length; i++)
      if (names[i] != null)
        ks[i] = KeyValue.getKeyByName(names[i]);
    return new KeyboardData.Key(ks, null, 0, 1f, 0f, null,
        KeyboardData.Key.Role.Normal);
  }
}
