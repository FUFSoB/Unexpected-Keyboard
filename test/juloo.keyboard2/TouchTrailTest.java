package juloo.keyboard2;

import juloo.keyboard2.suggestions.KeyNeighbors;
import org.junit.Test;
import static org.junit.Assert.*;

public class TouchTrailTest
{
  public TouchTrailTest() {}

  @Test
  public void offsets_of_the_word()
  {
    TouchTrail t = new TouchTrail();
    t.push('H', 0.1f, 0.2f, TouchModel.ZONE_LEFT);
    t.push('i', 0.3f, -0.1f, TouchModel.ZONE_RIGHT);
    float[] o = t.offsets_for("hi");
    assertNotNull(o);
    assertArrayEquals(new float[]{ 0.1f, 0.2f, TouchModel.ZONE_LEFT,
      0.3f, -0.1f, TouchModel.ZONE_RIGHT }, o, 1e-6f);
    // The trail ends with the word.
    assertNotNull(t.offsets_for("I"));
    assertNull(t.offsets_for("ho"));
    assertNull(t.offsets_for("ahi"));
    t.pop();
    assertNull(t.offsets_for("hi"));
    assertNotNull(t.offsets_for("h"));
    t.clear();
    assertNull(t.offsets_for("h"));
  }

  @Test
  public void unknown_positions()
  {
    TouchTrail t = new TouchTrail();
    t.push('a', Float.NaN, Float.NaN, TouchModel.ZONE_UNSPLIT);
    assertNull(t.offsets_for("a"));
    t.push('b', 0.f, 0.f, TouchModel.ZONE_UNSPLIT);
    float[] o = t.offsets_for("ab");
    assertTrue(Float.isNaN(o[0]));
    assertEquals(0.f, o[TouchTrail.VALUES], 0.f);
  }

  @Test
  public void learned_offsets()
  {
    TouchModel m = new TouchModel(null);
    TouchTrail t = new TouchTrail();
    int left = TouchModel.ZONE_LEFT;
    for (int i = 0; i < TouchModel.MIN_SAMPLES - 1; i++)
    {
      t.clear();
      t.push('a', 0.2f, 0.1f, left);
      m.learn(t, 1);
    }
    assertNull(m.offset(left, 'a'));
    t.clear();
    t.push('a', 0.2f, 0.1f, left);
    // An outlier is ignored.
    t.push('a', 0.9f, 0.f, left);
    m.learn(t, 2);
    float[] o = m.offset(left, 'A');
    assertNotNull(o);
    assertEquals(0.2f, o[0], 1e-4f);
    assertEquals(0.1f, o[1], 1e-4f);
    // The unsplit keyboard and the halves of the split keyboard are learned
    // separately.
    assertNull(m.offset(TouchModel.ZONE_UNSPLIT, 'a'));
    assertNull(m.offset(TouchModel.ZONE_RIGHT, 'a'));
    // Serialized and parsed back.
    java.util.Map<String, float[]> parsed = new java.util.HashMap<String, float[]>();
    TouchModel.parse(TouchModel.serialize(m._offsets), parsed);
    assertEquals(0.2f, parsed.get(TouchModel.key(left, 'a'))[0], 1e-4f);
  }

  /** Offsets that are not numbers would make their keys impossible to type,
      see [Keyboard2View.touch_down]. */
  @Test
  public void parse_ignores_invalid_offsets()
  {
    java.util.Map<String, float[]> parsed = new java.util.HashMap<String, float[]>();
    TouchModel.parse("n97,NaN,0.1,20;n98,0.1,Infinity,20;n99,0.1,x,20;"
        + "n100,0.1;;n101,0.1000,-0.2000,20", parsed);
    assertEquals(1, parsed.size());
    assertArrayEquals(new float[]{ 0.1f, -0.2f, 20f }, parsed.get("n101"),
        1e-6f);
  }

  @Test
  public void zones()
  {
    assertEquals(TouchModel.ZONE_UNSPLIT, TouchModel.zone(false, 8f, 10f));
    assertEquals(TouchModel.ZONE_LEFT, TouchModel.zone(true, 2f, 10f));
    assertEquals(TouchModel.ZONE_RIGHT, TouchModel.zone(true, 8f, 10f));
  }

  /** The touches are compared with where the keys are touched on average:
      touching a key where it is usually touched doesn't make its neighbors
      more likely. */
  @Test
  public void learned_offsets_move_the_neighbors()
  {
    KeyboardData kw = TestLayouts.letters(new float[]{ 0f, 0.5f }, "qwe", "asd");
    TouchModel m = new TouchModel(null);
    for (int i = 0; i < TouchModel.MIN_SAMPLES; i++)
    {
      m.learn(TouchModel.ZONE_UNSPLIT, 'w', 0.2f, 0.f);
      m.learn(TouchModel.ZONE_UNSPLIT, 'e', 0.2f, 0.f);
    }
    KeyNeighbors plain = KeyNeighbors.of_layout(kw);
    KeyNeighbors learned = KeyNeighbors.of_layout(kw, false, m);
    float[] center = new float[]{ 0.f, 0.f, 0.f };
    float[] usual = new float[]{ 0.2f, 0.f, 0.f };
    int cost = plain.with_touches(center).neighbor_cost(0, 'w', 'e');
    // The learned offsets are rounded.
    assertEquals(cost, learned.with_touches(usual).neighbor_cost(0, 'w', 'e'),
        1);
    assertTrue(plain.with_touches(usual).neighbor_cost(0, 'w', 'e') < cost);
    assertTrue(learned.with_touches(center).neighbor_cost(0, 'w', 'e') > cost);
  }

  /** A letter removed with backspace and replaced by another right away. */
  @Test
  public void replacement_after_backspace()
  {
    TouchTrail t = new TouchTrail();
    t.push('a', 0.f, 0.f, TouchModel.ZONE_UNSPLIT);
    t.push('w', 0.4f, 0.1f, TouchModel.ZONE_LEFT);
    t.pop();
    t.push('E', 0.f, 0.f, TouchModel.ZONE_LEFT);
    assertArrayEquals(new float[]{ 'w', 0.4f, 0.1f, TouchModel.ZONE_LEFT, 'e' },
        t.take_replacement(), 1e-6f);
    // Returned once.
    assertNull(t.take_replacement());
    // The same letter typed again.
    t.pop();
    t.push('e', 0.f, 0.f, TouchModel.ZONE_LEFT);
    assertNull(t.take_replacement());
    // Two letters removed.
    t.pop();
    t.pop();
    t.push('s', 0.f, 0.f, TouchModel.ZONE_LEFT);
    assertNull(t.take_replacement());
    // Cleared in between.
    t.push('w', 0.4f, 0.f, TouchModel.ZONE_LEFT);
    t.pop();
    t.clear();
    t.push('e', 0.f, 0.f, TouchModel.ZONE_LEFT);
    assertNull(t.take_replacement());
  }
}
