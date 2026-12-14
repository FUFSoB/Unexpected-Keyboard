package juloo.keyboard2;

import android.content.SharedPreferences;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.junit.Test;
import static org.junit.Assert.*;

/** The settings as [Config] reads them while a profile is active, see
    [ProfilePrefs], and the values a profile can hold, see
    [ProfileSettings.parse_value]. The JSON serialization of the profiles uses
    [org.json], which isn't available in unit tests. */
public class ProfilePrefsTest
{
  /** Settings that can only be read. */
  static final class FakePrefs implements SharedPreferences
  {
    final Map<String, Object> m = new HashMap<String, Object>();

    FakePrefs with(String k, Object v) { m.put(k, v); return this; }

    public boolean getBoolean(String k, boolean def)
    {
      return m.containsKey(k) ? (Boolean)m.get(k) : def;
    }
    public int getInt(String k, int def)
    {
      return m.containsKey(k) ? (Integer)m.get(k) : def;
    }
    public float getFloat(String k, float def)
    {
      return m.containsKey(k) ? (Float)m.get(k) : def;
    }
    public long getLong(String k, long def)
    {
      return m.containsKey(k) ? (Long)m.get(k) : def;
    }
    public String getString(String k, String def)
    {
      return m.containsKey(k) ? (String)m.get(k) : def;
    }
    @SuppressWarnings("unchecked")
    public Set<String> getStringSet(String k, Set<String> def)
    {
      return m.containsKey(k) ? (Set<String>)m.get(k) : def;
    }
    public Map<String, ?> getAll() { return m; }
    public boolean contains(String k) { return m.containsKey(k); }
    public SharedPreferences.Editor edit() { return null; }
    public void registerOnSharedPreferenceChangeListener(
        SharedPreferences.OnSharedPreferenceChangeListener l) {}
    public void unregisterOnSharedPreferenceChangeListener(
        SharedPreferences.OnSharedPreferenceChangeListener l) {}
  }

  static FakePrefs base()
  {
    return new FakePrefs()
      .with("key_snap", false)
      .with("swipe_min_ms", 10)
      .with("split_layout", "wide")
      .with("character_size", 1.5f);
  }

  static Map<String, Object> overrides(Object... kvs)
  {
    Map<String, Object> o = new HashMap<String, Object>();
    for (int i = 0; i < kvs.length; i += 2)
      o.put((String)kvs[i], kvs[i + 1]);
    return o;
  }

  @Test
  public void no_profile()
  {
    ProfilePrefs p = new ProfilePrefs(base(), null);
    assertFalse(p.getBoolean("key_snap", true));
    assertEquals(10, p.getInt("swipe_min_ms", 0));
    assertEquals("wide", p.getString("split_layout", "never"));
    assertEquals(7, p.getInt("row_height_mm", 7));
    assertFalse(p.is_overridden("key_snap"));
    assertTrue(p.contains("key_snap"));
    assertFalse(p.contains("row_height_mm"));
  }

  @Test
  public void profile_values_first()
  {
    ProfilePrefs p = new ProfilePrefs(base(), overrides(
          "key_snap", true, "swipe_min_ms", 70, "split_layout", "never",
          "row_height_mm", 12));
    assertTrue(p.getBoolean("key_snap", false));
    assertEquals(70, p.getInt("swipe_min_ms", 0));
    assertEquals("never", p.getString("split_layout", "wide"));
    // Only set in the profile.
    assertEquals(12, p.getInt("row_height_mm", 0));
    assertTrue(p.contains("row_height_mm"));
    assertTrue(p.is_overridden("row_height_mm"));
    // Not in the profile.
    assertEquals(1.5f, p.getFloat("character_size", 1.f), 0.f);
    assertEquals(600, p.getInt("longpress_timeout", 600));
    assertFalse(p.is_overridden("character_size"));
  }

  /** A value of the wrong type is not used, reading it would crash. */
  @Test
  public void wrong_type_ignored()
  {
    ProfilePrefs p = new ProfilePrefs(base(), overrides(
          "key_snap", "yes", "swipe_min_ms", "70", "split_layout", 3));
    assertFalse(p.getBoolean("key_snap", true));
    assertEquals(10, p.getInt("swipe_min_ms", 0));
    assertEquals("wide", p.getString("split_layout", "never"));
  }

  /** Numbers are read as the type that is asked. */
  @Test
  public void numbers()
  {
    ProfilePrefs p = new ProfilePrefs(base(), overrides("swipe_min_ms", 70));
    assertEquals(70.f, p.getFloat("swipe_min_ms", 0.f), 0.f);
    assertEquals(70L, p.getLong("swipe_min_ms", 0L));
  }

  @Test
  public void parse_value()
  {
    // Booleans
    assertEquals(true, ProfileSettings.parse_value("key_snap", true));
    assertNull(ProfileSettings.parse_value("key_snap", 1));
    assertNull(ProfileSettings.parse_value("key_snap", "true"));
    // Integers are clamped, JSON numbers might be of any type.
    assertEquals(70, ProfileSettings.parse_value("swipe_min_ms", 70));
    assertEquals(70, ProfileSettings.parse_value("swipe_min_ms", 70L));
    assertEquals(70, ProfileSettings.parse_value("swipe_min_ms", 70.6));
    assertEquals(200, ProfileSettings.parse_value("swipe_min_ms", 5000));
    assertEquals(0, ProfileSettings.parse_value("swipe_min_ms", -3));
    assertEquals(6, ProfileSettings.parse_value("row_height_mm", 0));
    assertNull(ProfileSettings.parse_value("swipe_min_ms", "70"));
    assertNull(ProfileSettings.parse_value("swipe_min_ms", Double.NaN));
    // Lists
    assertEquals("never", ProfileSettings.parse_value("split_layout", "never"));
    assertNull(ProfileSettings.parse_value("split_layout", true));
    // Not a setting of profiles.
    assertNull(ProfileSettings.parse_value("theme", "dark"));
    assertNull(ProfileSettings.parse_value("key_snap", null));
  }

  /** The values of the default profile are valid and of the type that
      [Config] reads. */
  @Test
  public void settings_consistent()
  {
    for (ProfileSettings.Setting s : ProfileSettings.ALL)
    {
      assertSame(s, ProfileSettings.get(s.key));
      if (s.profile_only)
      {
        assertNull(s.key, s.def);
        continue;
      }
      switch (s.kind)
      {
        case BOOL: assertTrue(s.key, s.def instanceof Boolean); break;
        case LIST: assertTrue(s.key, s.def instanceof String); break;
        case INT:
          assertTrue(s.key, s.def instanceof Integer);
          assertTrue(s.key, (Integer)s.def >= s.min && (Integer)s.def <= s.max);
          break;
      }
      assertEquals(s.key, s.def, ProfileSettings.parse_value(s.key, s.def));
    }
  }
}
