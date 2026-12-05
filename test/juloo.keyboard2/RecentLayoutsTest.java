package juloo.keyboard2;

import org.junit.Test;
import static org.junit.Assert.*;

public class RecentLayoutsTest
{
  /** Layouts are numbered from 1 in the comments, from 0 in the code. */
  @Test
  public void like_gboard()
  {
    RecentLayouts r = new RecentLayouts();
    int cur = 0;
    // Typed on 1, pressing twice goes to 2 then 3.
    r.used(cur);
    cur = r.next(cur, 3); assertEquals(1, cur);
    cur = r.next(cur, 3); assertEquals(2, cur);
    // Typed on 3, goes back to 1.
    r.used(cur);
    cur = r.next(cur, 3); assertEquals(0, cur);
    // Typed on 1, goes to 3 then 2.
    r.used(cur);
    cur = r.next(cur, 3); assertEquals(2, cur);
    cur = r.next(cur, 3); assertEquals(1, cur);
    // Typed on 2, goes to 1.
    r.used(cur);
    cur = r.next(cur, 3); assertEquals(0, cur);
    // Typed on 1, goes to 2.
    r.used(cur);
    cur = r.next(cur, 3); assertEquals(1, cur);
  }

  @Test
  public void wraps_around()
  {
    RecentLayouts r = new RecentLayouts();
    r.used(0);
    assertEquals(1, r.next(0, 3));
    assertEquals(2, r.next(1, 3));
    assertEquals(0, r.next(2, 3));
  }

  @Test
  public void layout_changed_otherwise()
  {
    RecentLayouts r = new RecentLayouts();
    r.used(1);
    r.used(0);
    // Switched to 3 without the key (eg. the space bar), without typing.
    // The most recently used comes first.
    assertEquals(0, r.next(2, 3));
  }

  @Test
  public void two_layouts()
  {
    RecentLayouts r = new RecentLayouts();
    assertEquals(1, r.next(0, 2));
    assertEquals(0, r.next(1, 2));
    assertEquals(0, r.next(0, 1));
  }

  @Test
  public void serialize()
  {
    RecentLayouts r = new RecentLayouts();
    r.used(2);
    r.used(0);
    assertFalse(r.used(0));
    assertEquals("0,2", r.serialize());
    RecentLayouts r2 = RecentLayouts.parse("0,2,x,2");
    assertEquals("0,2", r2.serialize());
    assertEquals(2, r2.next(0, 3));
    // Layouts that were removed are ignored.
    assertEquals(1, RecentLayouts.parse("5,1").next(0, 2));
  }
}
