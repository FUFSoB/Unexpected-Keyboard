package juloo.keyboard2;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class ProfilesTest
{
  public ProfilesTest() {}

  static Profiles.Profile profile(String id, String auto, String... apps)
  {
    Profiles.Profile p = new Profiles.Profile(id, id, "",
        new HashMap<String, Object>());
    p.auto = auto;
    for (String a : apps)
      p.apps.add(a);
    return p;
  }

  @Test
  public void automatic_apps_first()
  {
    List<Profiles.Profile> ps = new ArrayList<Profiles.Profile>();
    ps.add(profile("land", Profiles.AUTO_LANDSCAPE));
    ps.add(profile("app", Profiles.AUTO_NEVER, "org.app"));
    assertEquals("app", Profiles.automatic(ps, "org.app", true, false).id);
    assertEquals("land", Profiles.automatic(ps, "org.other", true, false).id);
    assertNull(Profiles.automatic(ps, "org.other", false, false));
    assertNull(Profiles.automatic(ps, null, false, false));
  }

  @Test
  public void automatic_orientation_and_fold()
  {
    List<Profiles.Profile> ps = new ArrayList<Profiles.Profile>();
    ps.add(profile("port", Profiles.AUTO_PORTRAIT));
    ps.add(profile("unfolded", Profiles.AUTO_UNFOLDED));
    assertEquals("port", Profiles.automatic(ps, null, false, true).id);
    assertEquals("unfolded", Profiles.automatic(ps, null, true, true).id);
    assertNull(Profiles.automatic(ps, null, true, false));
  }

  @Test
  public void copy_is_independent()
  {
    Profiles.Profile p = profile("a", Profiles.AUTO_LANDSCAPE, "org.app");
    p.overrides.put("key_snap", true);
    Profiles.Profile c = p.copy("b", "B");
    c.overrides.put("key_snap", false);
    c.apps.clear();
    assertEquals(true, p.overrides.get("key_snap"));
    assertEquals(1, p.apps.size());
    assertEquals("b", c.id);
    assertEquals(Profiles.AUTO_LANDSCAPE, c.auto);
  }
}
