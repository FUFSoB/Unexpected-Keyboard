package juloo.keyboard2;

import android.content.SharedPreferences;
import java.util.Collections;
import java.util.Map;
import java.util.Set;

/** The settings as [Config] reads them: the values of the active profile take
    precedence, see [Profiles]. Writes go to the settings themselves. */
public final class ProfilePrefs implements SharedPreferences
{
  final SharedPreferences _base;
  final Map<String, Object> _overrides;

  public ProfilePrefs(SharedPreferences base, Map<String, Object> overrides)
  {
    _base = base;
    _overrides = (overrides == null) ?
      Collections.<String, Object>emptyMap() : overrides;
  }

  @Override
  public boolean getBoolean(String key, boolean def)
  {
    Object o = _overrides.get(key);
    return (o instanceof Boolean) ? (Boolean)o : _base.getBoolean(key, def);
  }

  @Override
  public int getInt(String key, int def)
  {
    Object o = _overrides.get(key);
    return (o instanceof Number) ? ((Number)o).intValue()
      : _base.getInt(key, def);
  }

  @Override
  public float getFloat(String key, float def)
  {
    Object o = _overrides.get(key);
    return (o instanceof Number) ? ((Number)o).floatValue()
      : _base.getFloat(key, def);
  }

  @Override
  public long getLong(String key, long def)
  {
    Object o = _overrides.get(key);
    return (o instanceof Number) ? ((Number)o).longValue()
      : _base.getLong(key, def);
  }

  @Override
  public String getString(String key, String def)
  {
    Object o = _overrides.get(key);
    return (o instanceof String) ? (String)o : _base.getString(key, def);
  }

  @Override
  public Set<String> getStringSet(String key, Set<String> def)
  {
    return _base.getStringSet(key, def);
  }

  @Override
  public Map<String, ?> getAll() { return _base.getAll(); }

  @Override
  public boolean contains(String key)
  {
    return _overrides.containsKey(key) || _base.contains(key);
  }

  /** Whether the active profile sets [key]. */
  public boolean is_overridden(String key)
  {
    return _overrides.containsKey(key);
  }

  @Override
  public SharedPreferences.Editor edit() { return _base.edit(); }

  @Override
  public void registerOnSharedPreferenceChangeListener(
      SharedPreferences.OnSharedPreferenceChangeListener l)
  {
    _base.registerOnSharedPreferenceChangeListener(l);
  }

  @Override
  public void unregisterOnSharedPreferenceChangeListener(
      SharedPreferences.OnSharedPreferenceChangeListener l)
  {
    _base.unregisterOnSharedPreferenceChangeListener(l);
  }
}
