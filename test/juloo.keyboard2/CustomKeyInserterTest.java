package juloo.keyboard2;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

/** Keys added to every layouts, see [CustomKey] and [CustomKeyInserter]. */
public class CustomKeyInserterTest
{
  static final float EPS = 0.001f;

  /** q w e r
      shift(1.5) z x backspace(1.5)   (width 5 in both rows) */
  static KeyboardData layout(String id)
  {
    List<KeyboardData.Row> rows = new ArrayList<KeyboardData.Row>();
    rows.add(row(key("q", 1f), key("w", 1f), key("e", 1f), key("r", 1f, "1")));
    rows.add(row(key("shift", 1.5f), key("z", 1f), key("x", 1f),
          key("backspace", 1.5f)));
    return new KeyboardData(rows, 5f, null, null, null, "Test",
        true, false, true, null, true, null, false, true, id);
  }

  /** ctrl(1) space(3) enter(1) */
  static KeyboardData.Row bottom()
  {
    return row(key("ctrl", 1f), key("space", 3f), key("enter", 1f));
  }

  static List<CustomKey> keys(CustomKey... ks)
  {
    return new ArrayList<CustomKey>(Arrays.asList(ks));
  }

  static CustomKey ck(String spec)
  {
    CustomKey k = new CustomKey("k_" + spec);
    k.specs[0] = spec;
    return k;
  }

  static String names(KeyboardData.Row r)
  {
    StringBuilder b = new StringBuilder();
    for (KeyboardData.Key k : r.keys)
      b.append(name_of(k.keys[0])).append(' ');
    return b.toString().trim();
  }

  static final String[] NAMED = { "shift", "backspace", "ctrl", "space",
    "enter", "tab", "compose" };

  /** The symbols of the named keys are not readable. */
  static String name_of(KeyValue kv)
  {
    if (kv == null)
      return "_";
    for (String n : NAMED)
      if (kv.equals(KeyValue.getKeyByName(n)))
        return n;
    return kv.getString();
  }

  static float width(KeyboardData.Row r)
  {
    float w = 0f;
    for (KeyboardData.Key k : r.keys)
      w += k.width + k.shift;
    return w;
  }

  @Test
  public void inserted_next_to_the_anchor()
  {
    CustomKey k = ck("ё");
    k.place.anchor = "w";
    k.place.after = true;
    CustomKeyInserter.Result r = CustomKeyInserter.insert(keys(k),
        layout("a"), bottom());
    assertEquals("q w ё e r", names(r.layout.rows.get(0)));
    assertTrue(r.status(k).added());
    assertTrue(r.status(k).by_anchor);
    assertArrayEquals(new int[]{ 0, 1, -1, 2, 3 }, r.layout_cols[0]);
    // Before.
    k.place.after = false;
    r = CustomKeyInserter.insert(keys(k), layout("a"), bottom());
    assertEquals("q ё w e r", names(r.layout.rows.get(0)));
  }

  @Test
  public void row_keeps_its_width_by_narrowing_wide_keys()
  {
    CustomKey k = ck("ё");
    k.place.anchor = "x";
    CustomKeyInserter.Result r = CustomKeyInserter.insert(keys(k),
        layout("a"), bottom());
    KeyboardData.Row row = r.layout.rows.get(1);
    assertEquals("shift z x ё backspace", names(row));
    assertEquals(5f, width(row), EPS);
    // Shift and backspace gave their extra width, the letters are as wide.
    assertEquals(1f, row.keys.get(0).width, EPS);
    assertEquals(1f, row.keys.get(1).width, EPS);
    assertEquals(1f, row.keys.get(4).width, EPS);
  }

  @Test
  public void fit_policies()
  {
    CustomKey k = ck("ё");
    k.place.anchor = "w";
    // No wide keys: every keys are narrowed.
    CustomKeyInserter.Result r = CustomKeyInserter.insert(keys(k),
        layout("a"), bottom());
    assertEquals(4f, width(r.layout.rows.get(0)), EPS);
    assertEquals(0.8f, r.layout.rows.get(0).keys.get(0).width, EPS);
    k.fit = CustomKey.FIT_GROW;
    r = CustomKeyInserter.insert(keys(k), layout("a"), bottom());
    assertEquals(5f, width(r.layout.rows.get(0)), EPS);
    k.fit = CustomKey.FIT_SHRINK;
    k.place.anchor = "x";
    r = CustomKeyInserter.insert(keys(k), layout("a"), bottom());
    KeyboardData.Row row = r.layout.rows.get(1);
    assertEquals(5f, width(row), EPS);
    assertEquals(1.5f * 5f / 6f, row.keys.get(0).width, EPS);
  }

  @Test
  public void position_when_the_anchor_is_missing()
  {
    CustomKey k = ck("ё");
    k.place.anchor = "m";
    k.place.from_bottom = true;
    k.place.row = 0;
    k.place.from_end = true;
    k.place.index = 1;
    CustomKeyInserter.Result r = CustomKeyInserter.insert(keys(k),
        layout("a"), bottom());
    assertEquals("shift z x ё backspace", names(r.layout.rows.get(1)));
    assertFalse(r.status(k).by_anchor);
    // From the top, at the start.
    k.place.from_bottom = false;
    k.place.from_end = false;
    k.place.index = 0;
    r = CustomKeyInserter.insert(keys(k), layout("a"), bottom());
    assertEquals("ё q w e r", names(r.layout.rows.get(0)));
    // Or not added.
    k.on_no_anchor = CustomKey.NO_ANCHOR_SKIP;
    r = CustomKeyInserter.insert(keys(k), layout("a"), bottom());
    assertEquals(CustomKeyInserter.NO_ANCHOR, r.status(k).code);
    assertEquals("q w e r", names(r.layout.rows.get(0)));
  }

  @Test
  public void inserted_into_the_bottom_row()
  {
    CustomKey k = ck("tab");
    k.place.anchor = "ctrl";
    KeyboardData kw = layout("a");
    CustomKeyInserter.Result r = CustomKeyInserter.insert(keys(k), kw,
        bottom());
    assertSame(kw, r.layout);
    assertEquals("ctrl tab space enter", names(r.bottom));
    assertEquals(5f, width(r.bottom), EPS);
    // Space made room.
    assertEquals(2f, r.bottom.keys.get(2).width, EPS);
    assertEquals(-1, r.status(k).row);
    assertArrayEquals(new int[]{ 0, -1, 1, 2 }, r.bottom_cols);
    // By position.
    k.place.anchor = null;
    k.place.bottom = true;
    k.place.from_end = true;
    k.place.index = 1;
    r = CustomKeyInserter.insert(keys(k), kw, bottom());
    assertEquals("ctrl space tab enter", names(r.bottom));
  }

  @Test
  public void key_already_on_the_layout()
  {
    CustomKey k = ck("e");
    k.place.anchor = "q";
    CustomKeyInserter.Result r = CustomKeyInserter.insert(keys(k),
        layout("a"), bottom());
    assertEquals(CustomKeyInserter.EXISTS, r.status(k).code);
    assertTrue(r.status(k).exists_as_key);
    // On a swipe only: added by default, not with [EXISTING_SKIP].
    k = ck("1");
    k.place.anchor = "q";
    r = CustomKeyInserter.insert(keys(k), layout("a"), bottom());
    assertTrue(r.status(k).added());
    k.on_existing = CustomKey.EXISTING_SKIP;
    r = CustomKeyInserter.insert(keys(k), layout("a"), bottom());
    assertEquals(CustomKeyInserter.EXISTS, r.status(k).code);
    assertFalse(r.status(k).exists_as_key);
    // Added anyway.
    k = ck("e");
    k.place.anchor = "q";
    k.on_existing = CustomKey.EXISTING_ADD;
    r = CustomKeyInserter.insert(keys(k), layout("a"), bottom());
    assertEquals("q e w e r", names(r.layout.rows.get(0)));
  }

  @Test
  public void key_moved_from_where_it_is()
  {
    // The key "e" is removed and the new one is at the start of the row.
    CustomKey k = ck("e");
    k.place.anchor = "q";
    k.place.after = false;
    k.on_existing = CustomKey.EXISTING_MOVE;
    CustomKeyInserter.Result r = CustomKeyInserter.insert(keys(k),
        layout("a"), bottom());
    KeyboardData.Row row = r.layout.rows.get(0);
    assertEquals("e q w r", names(row));
    assertEquals(4f, width(row), EPS);
    assertArrayEquals(new int[]{ -1, 0, 1, 3 }, r.layout_cols[0]);
    // A swipe is cleared but the key stays.
    k = ck("1");
    k.place.anchor = "z";
    k.on_existing = CustomKey.EXISTING_MOVE;
    r = CustomKeyInserter.insert(keys(k), layout("a"), bottom());
    assertNull(r.layout.rows.get(0).keys.get(3).keys[2]);
    assertEquals("q w e r", names(r.layout.rows.get(0)));
  }

  @Test
  public void moved_key_keeps_its_swipes()
  {
    // "r" has "1" on a swipe, it goes to the moved key.
    CustomKey k = ck("r");
    k.place.anchor = "q";
    k.place.after = false;
    k.on_existing = CustomKey.EXISTING_MOVE;
    CustomKeyInserter.Result r = CustomKeyInserter.insert(keys(k),
        layout("a"), bottom());
    KeyboardData.Row row = r.layout.rows.get(0);
    assertEquals("r q w e", names(row));
    assertEquals(KeyValue.getKeyByName("1"), row.keys.get(0).keys[2]);
    assertEquals(4f, width(row), EPS);
  }

  @Test
  public void moved_key_by_position_is_counted_without_it()
  {
    CustomKey k = ck("q");
    k.on_existing = CustomKey.EXISTING_MOVE;
    k.place.from_bottom = false;
    k.place.row = 0;
    k.place.from_end = false;
    k.place.index = 1;
    CustomKeyInserter.Result r = CustomKeyInserter.insert(keys(k),
        layout("a"), bottom());
    assertEquals("w q e r", names(r.layout.rows.get(0)));
    assertEquals(1, r.status(k).col);
  }

  @Test
  public void keys_of_a_row_get_the_same_width()
  {
    CustomKey a = ck("1");
    a.place.anchor = "r";
    a.on_existing = CustomKey.EXISTING_ADD;
    CustomKey b = ck("2");
    b.place.anchor = "1";
    CustomKey c = ck("3");
    c.place.anchor = "2";
    CustomKeyInserter.Result r = CustomKeyInserter.insert(keys(a, b, c),
        layout("a"), bottom());
    KeyboardData.Row row = r.layout.rows.get(0);
    assertEquals("q w e r 1 2 3", names(row));
    assertEquals(4f, width(row), EPS);
    for (KeyboardData.Key key : row.keys)
      assertEquals(4f / 7f, key.width, EPS);
    // The statuses give the final columns.
    assertEquals(4, r.status(a).col);
    assertEquals(6, r.status(c).col);
  }

  @Test
  public void hidden_loc_keys_dont_count()
  {
    KeyboardData.Key ctrl = key("ctrl", 1f);
    KeyboardData.Key loc_compose = KeyboardData.Key.of_values(new KeyValue[9],
        1f, KeyboardData.Key.Role.Action).withKeyValue(0,
          KeyValue.getKeyByName("compose"), true)
      .withKeyValue(7, KeyValue.getKeyByName("up"));
    KeyboardData.Row bt = row(ctrl, key("space", 3f), loc_compose);
    CustomKey k = ck("compose");
    k.place.anchor = "ctrl";
    CustomKeyInserter.Result r = CustomKeyInserter.insert(keys(k),
        layout("a"), bt);
    assertTrue(r.status(k).added());
    // The hidden one is removed so it can't be shown twice, its swipes stay.
    assertEquals("ctrl compose space _", names(r.bottom));
    assertEquals(KeyValue.getKeyByName("up"), r.bottom.keys.get(3).keys[7]);
  }

  @Test
  public void custom_layouts_without_a_name()
  {
    final KeyboardData kw = layout(null);
    LayoutOverrides.Bases bases = new LayoutOverrides.Bases() {
      public KeyboardData get(String t) { return null; }
    };
    LayoutOverrides o = new LayoutOverrides();
    CustomKey k = ck("ё");
    k.place.anchor = "w";
    o.custom_keys.add(k);
    KeyboardData r = o.apply(kw, bases);
    assertEquals("q w ё e r", names(r.rows.get(0)));
    assertSame(r, o.apply(r, bases));
  }

  @Test
  public void added_keys_without_values_are_removed()
  {
    CustomKey k = ck("1");
    k.place.anchor = "w";
    CustomKeyInserter.Result r = CustomKeyInserter.insert(keys(k),
        layout("a"), bottom());
    // The keyboard removes "1", for example when the number row is shown.
    KeyboardData kw = r.layout.mapKeys(new KeyboardData.MapKeyValues() {
      public KeyValue apply(KeyValue kv, boolean loc)
      {
        return kv.equals(KeyValue.getKeyByName("1")) ? null : kv;
      }
    }).remove_empty_added_keys();
    KeyboardData.Row row = kw.rows.get(0);
    assertEquals("q w e r", names(row));
    assertEquals(4f, width(row), EPS);
  }

  @Test
  public void layouts_chosen_by_the_user()
  {
    CustomKey k = ck("ё");
    k.place.anchor = "w";
    k.layouts.put("a", false);
    CustomKeyInserter.Result r = CustomKeyInserter.insert(keys(k),
        layout("a"), bottom());
    assertEquals(CustomKeyInserter.DISABLED, r.status(k).code);
    assertEquals("q w e r", names(r.layout.rows.get(0)));
    r = CustomKeyInserter.insert(keys(k), layout("b"), bottom());
    assertTrue(r.status(k).added());
    // Own position on a layout.
    CustomKey.Placement p = new CustomKey.Placement();
    p.anchor = "q";
    p.after = false;
    k.place_on.put("b", p);
    r = CustomKeyInserter.insert(keys(k), layout("b"), bottom());
    assertEquals("ё q w e r", names(r.layout.rows.get(0)));
  }

  @Test
  public void next_to_a_key_added_before()
  {
    CustomKey a = ck("ё");
    a.place.anchor = "w";
    CustomKey b = ck("ъ");
    b.place.anchor = "ё";
    CustomKeyInserter.Result r = CustomKeyInserter.insert(keys(a, b),
        layout("a"), bottom());
    assertEquals("q w ё ъ e r", names(r.layout.rows.get(0)));
    assertArrayEquals(new int[]{ 0, 1, -1, -2, 2, 3 }, r.layout_cols[0]);
  }

  @Test
  public void applied_by_the_overrides()
  {
    final KeyboardData kw = layout("a");
    final KeyboardData bt = KeyboardData.of_row(bottom(),
        LayoutOverrides.BOTTOM_ROW);
    LayoutOverrides.Bases bases = new LayoutOverrides.Bases() {
      public KeyboardData get(String t)
      {
        return t.equals("a") ? kw : t.equals(LayoutOverrides.BOTTOM_ROW) ? bt : null;
      }
    };
    LayoutOverrides o = new LayoutOverrides();
    CustomKey k = ck("tab");
    k.place.anchor = "ctrl";
    o.custom_keys.add(k);
    CustomKey l = ck("ё");
    l.place.anchor = "w";
    o.custom_keys.add(l);
    KeyboardData r = o.apply(kw, bases);
    assertEquals("q w ё e r", names(r.rows.get(0)));
    // Not applied twice.
    assertSame(r, o.apply(r, bases));
    KeyboardData.Row b = o.apply_row(LayoutOverrides.BOTTOM_ROW,
        bt.rows.get(0), bases, r);
    assertEquals("ctrl tab space enter", names(b));
    // Not on panes.
    KeyboardData pane = kw.with_layout_id("numeric");
    assertSame(pane, o.apply(pane, bases));
    assertFalse(LayoutOverrides.is_text_layout("numeric"));
    assertFalse(LayoutOverrides.is_text_layout(LayoutOverrides.BOTTOM_ROW));
  }

  @Test
  public void kana_flick_layouts_dont_get_keys_by_default()
  {
    List<KeyboardData.Row> rows = new ArrayList<KeyboardData.Row>();
    rows.add(row(key("q", 1f)));
    KeyboardData flick = new KeyboardData(rows, 1f, null, null, null, "Flick",
        true, false, true, "ja", true, null, true, false, "jpan_flick");
    CustomKey k = ck("ё");
    CustomKeyInserter.Result r = CustomKeyInserter.insert(keys(k), flick,
        bottom());
    assertEquals(CustomKeyInserter.NOT_SUITABLE, r.status(k).code);
    k.layouts.put("jpan_flick", true);
    r = CustomKeyInserter.insert(keys(k), flick, bottom());
    assertTrue(r.status(k).added());
  }

  static KeyboardData.Row row(KeyboardData.Key... keys)
  {
    List<KeyboardData.Key> ks = new ArrayList<KeyboardData.Key>();
    for (KeyboardData.Key k : keys)
      ks.add(k);
    return new KeyboardData.Row(ks, 1f, 0f);
  }

  static KeyboardData.Key key(String c, float w)
  {
    return key(c, w, null);
  }

  /** [ne] is the top right swipe. */
  static KeyboardData.Key key(String c, float w, String ne)
  {
    KeyValue[] ks = new KeyValue[9];
    ks[0] = KeyValue.getKeyByName(c);
    if (ne != null)
      ks[2] = KeyValue.getKeyByName(ne);
    return new KeyboardData.Key(ks, null, 0, w, 0f, null,
        KeyboardData.Key.Role.Normal);
  }
}
