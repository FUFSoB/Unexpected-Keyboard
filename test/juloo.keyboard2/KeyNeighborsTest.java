package juloo.keyboard2.suggestions;

import juloo.keyboard2.TestLayouts;
import juloo.keyboard2.TouchModel;
import org.junit.Test;
import static org.junit.Assert.*;

/** Costs of the neighbors depending on where the keys were touched, see
    [KeyNeighbors.with_touches]. */
public class KeyNeighborsTest
{
  public KeyNeighborsTest() {}

  /** Rows "qwe" and "asd", the second shifted by half a key. */
  static KeyNeighbors layout()
  {
    return KeyNeighbors.of_layout(
        TestLayouts.letters(new float[]{ 0f, 0.5f }, "qwe", "asd"));
  }

  @Test
  public void without_touches()
  {
    KeyNeighbors n = layout();
    assertEquals("wa", n.get('q'));
    assertEquals(KeyNeighbors.COST_NEIGHBOR, n.neighbor_cost(0, 'w', 'e'));
  }

  @Test
  public void touch_near_a_neighbor_is_cheaper()
  {
    KeyNeighbors n = layout();
    // "w" touched on its right edge, then in the center, then on its left.
    KeyNeighbors t = n.with_touches(new float[]{
      0.45f, 0.f, 0.f, 0.f, 0.f, 0.f, -0.45f, 0.f, 0.f });
    int near = t.neighbor_cost(0, 'w', 'e');
    int center = t.neighbor_cost(1, 'w', 'e');
    int far = t.neighbor_cost(2, 'w', 'e');
    assertTrue(near < KeyNeighbors.COST_NEIGHBOR);
    assertTrue(near < center);
    assertTrue(center < far);
    assertEquals(KeyNeighbors.COST_NEIGHBOR_MAX, far);
    // The other side is the mirror.
    assertEquals(near, t.neighbor_cost(2, 'w', 'q'));
  }

  @Test
  public void unknown_positions_use_the_default_cost()
  {
    KeyNeighbors t = layout().with_touches(
        new float[]{ Float.NaN, Float.NaN, 0.f });
    assertEquals(KeyNeighbors.COST_NEIGHBOR, t.neighbor_cost(0, 'w', 'e'));
    // Past the touches.
    assertEquals(KeyNeighbors.COST_NEIGHBOR, t.neighbor_cost(3, 'w', 'e'));
  }

  /** The key in the middle of a row is on both halves of the split layout:
      "g" is next to "f" on the left half and next to "h" on the right one. */
  @Test
  public void letter_on_both_halves()
  {
    KeyNeighbors n = KeyNeighbors.of_layout(TestLayouts.split(
          TestLayouts.letters(new float[]{ 0f, 0.5f }, "qwertyuiop",
            "asdfghjkl"), 9f), true, null);
    String g = n.get('g');
    assertTrue(g, g.indexOf('f') >= 0 && g.indexOf('h') >= 0);
    assertTrue(g, g.indexOf('t') >= 0 && g.indexOf('y') >= 0);
    assertTrue(n.get('f').indexOf('g') >= 0 && n.get('h').indexOf('g') >= 0);
    assertTrue(n.get('f').indexOf('h') < 0);
    float left = TouchModel.ZONE_LEFT, right = TouchModel.ZONE_RIGHT;
    // "g" touched on its right edge on the left half, then on the right half,
    // then "h" touched on its left edge.
    KeyNeighbors t = n.with_touches(new float[]{
      0.45f, 0.f, left, 0.45f, 0.f, right, -0.45f, 0.f, right });
    assertEquals(KeyNeighbors.COST_NEIGHBOR_MAX, t.neighbor_cost(0, 'g', 'h'));
    assertEquals(KeyNeighbors.COST_NEIGHBOR_MAX, t.neighbor_cost(0, 'g', 'f'));
    assertTrue(t.neighbor_cost(1, 'g', 'h') < KeyNeighbors.COST_NEIGHBOR);
    assertEquals(KeyNeighbors.COST_NEIGHBOR_MAX, t.neighbor_cost(1, 'g', 'f'));
    assertEquals(t.neighbor_cost(1, 'g', 'h'), t.neighbor_cost(2, 'h', 'g'));
  }

  /** A touch on the right edge of "w" is learned for "e", from the center
      of "e". */
  @Test
  public void offset_to_neighbor()
  {
    KeyNeighbors n = layout();
    float[] o = n.offset_to_neighbor('w', TouchModel.ZONE_UNSPLIT, 0.4f, 0.1f,
        'e');
    assertNotNull(o);
    assertArrayEquals(new float[]{ -0.6f, 0.1f, TouchModel.ZONE_UNSPLIT }, o,
        1e-5f);
    // "a" is under "q", half a key to the right.
    o = n.offset_to_neighbor('a', TouchModel.ZONE_UNSPLIT, 0.f, -0.4f, 'q');
    assertArrayEquals(new float[]{ 0.5f, 0.6f, TouchModel.ZONE_UNSPLIT }, o,
        1e-5f);
    // Not neighbors, or the same letter.
    assertNull(n.offset_to_neighbor('q', TouchModel.ZONE_UNSPLIT, 0.f, 0.f,
          'e'));
    assertNull(n.offset_to_neighbor('w', TouchModel.ZONE_UNSPLIT, 0.f, 0.f,
          'w'));
  }
}
