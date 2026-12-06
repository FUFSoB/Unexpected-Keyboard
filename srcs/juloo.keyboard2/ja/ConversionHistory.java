package juloo.keyboard2.ja;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The words chosen by the user when converting, by reading. They are
    preferred in the next conversions. The least recently chosen are forgotten
    first. */
public final class ConversionHistory implements Lattice.History
{
  /** Number of times a word was chosen, by [key(reading, surface)]. */
  final HashMap<String, Integer> _counts = new HashMap<String, Integer>();
  /** The keys of [_counts] in order of use, the least recent first. */
  final LinkedHashMap<String, Boolean> _order;
  /** Words chosen for each reading. */
  final HashMap<String, List<String>> _by_reading =
    new HashMap<String, List<String>>();
  boolean _modified = false;
  /** Called when the history is modified. */
  Runnable _on_modified = null;

  public static final int MAX_SIZE = 5000;
  /** Cost bonus of a word chosen once and for each other time, in units of
      [JaDictionary.COST_SCALE]. */
  static final int BONUS = 60;
  static final int BONUS_REPEAT = 15;
  static final int MAX_REPEAT = 4;

  public ConversionHistory()
  {
    _order = new LinkedHashMap<String, Boolean>(256, 0.75f, true) {
      @Override
      protected boolean removeEldestEntry(Map.Entry<String, Boolean> e)
      {
        if (size() <= MAX_SIZE)
          return false;
        forget_key(e.getKey());
        return true;
      }
    };
  }

  static String key(String reading, String surface)
  {
    return reading + "\t" + surface;
  }

  /** The user chose to write [reading] as [surface]. */
  public void learn(String reading, String surface)
  {
    if (reading.isEmpty() || surface.isEmpty()
        || reading.indexOf('\t') >= 0 || surface.indexOf('\t') >= 0
        || reading.indexOf('\n') >= 0 || surface.indexOf('\n') >= 0)
      return;
    add(reading, surface, 1);
    modified();
  }

  void add(String reading, String surface, int n)
  {
    String k = key(reading, surface);
    Integer c = _counts.get(k);
    if (c == null)
    {
      List<String> l = _by_reading.get(reading);
      if (l == null)
      {
        l = new ArrayList<String>(1);
        _by_reading.put(reading, l);
      }
      l.add(surface);
      _counts.put(k, n);
    }
    else
      _counts.put(k, c + n);
    // Insert or move to the end, may evict the least recent.
    _order.put(k, Boolean.TRUE);
  }

  void forget_key(String k)
  {
    _counts.remove(k);
    int tab = k.indexOf('\t');
    String reading = k.substring(0, tab);
    List<String> l = _by_reading.get(reading);
    if (l == null)
      return;
    l.remove(k.substring(tab + 1));
    if (l.isEmpty())
      _by_reading.remove(reading);
  }

  @Override
  public int bonus(String reading, String surface)
  {
    if (!_by_reading.containsKey(reading))
      return 0;
    Integer c = _counts.get(key(reading, surface));
    if (c == null)
      return 0;
    return BONUS + BONUS_REPEAT * Math.min(c - 1, MAX_REPEAT);
  }

  @Override
  public List<String> surfaces(String reading)
  {
    return _by_reading.get(reading);
  }

  @Override
  public Set<String> readings()
  {
    return _by_reading.keySet();
  }

  @Override
  public boolean forget(String reading, String surface)
  {
    String k = key(reading, surface);
    if (!_counts.containsKey(k))
      return false;
    _order.remove(k);
    forget_key(k);
    modified();
    return true;
  }

  /** Forget every choice. Not saved: the caller deletes the file. */
  public void clear()
  {
    _counts.clear();
    _order.clear();
    _by_reading.clear();
    _modified = false;
  }

  public void set_on_modified(Runnable r)
  {
    _on_modified = r;
  }

  void modified()
  {
    _modified = true;
    if (_on_modified != null)
      _on_modified.run();
  }

  /** Whether there are changes that are not saved. */
  public boolean is_modified()
  {
    return _modified;
  }

  /** One line per word: reading, surface and count separated by tabs, the
      least recently used first. */
  public void save(Writer out) throws IOException
  {
    for (String k : _order.keySet())
      out.write(k + "\t" + _counts.get(k) + "\n");
    _modified = false;
  }

  public void load(Reader inp) throws IOException
  {
    BufferedReader r = new BufferedReader(inp);
    String line;
    while ((line = r.readLine()) != null)
    {
      String[] f = line.split("\t");
      if (f.length != 3)
        continue;
      try { add(f[0], f[1], Integer.parseInt(f[2])); }
      catch (NumberFormatException e) {}
    }
  }
}
