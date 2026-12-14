package juloo.keyboard2.suggestions;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import juloo.keyboard2.KeyValue;
import juloo.keyboard2.KeyboardData;
import juloo.keyboard2.TouchModel;
import juloo.keyboard2.TouchTrail;

/** Letters that are close to each others on a layout. Hitting the key next to
    the intended one is the most common kind of typing mistake. */
public final class KeyNeighbors
{
  public static final KeyNeighbors EMPTY =
    new KeyNeighbors(new HashMap<Character, String>(),
        new HashMap<Character, List<Pos>>(), null);

  /** Maximum number of neighbors for each letters. */
  public static final int MAX = 8;

  /** Distance between the center of two keys that are considered neighbors, in
      key width or height unit. Includes diagonals but excludes keys two
      columns away. */
  static final float MAX_DISTANCE = 1.45f;

  /** Cost of replacing a letter by a neighbor, when where the key was
      touched is not known. Same as [COST_NEIGHBOR] in
      [srcs/jni/corrections.c]. */
  public static final int COST_NEIGHBOR = 60;
  /** Lowest and highest costs for a neighbor depending on where the key was
      touched, see [neighbor_cost]. The highest is the cost of replacing a
      letter by any other. */
  static final int COST_NEIGHBOR_MIN = 30;
  static final int COST_NEIGHBOR_MAX = 95;
  /** How fast the cost increases with the distance to the neighbor. */
  static final float COST_PER_DISTANCE = 35.f;

  final Map<Character, String> _neighbors;
  /** Center of the keys, in key width and row height units. A letter is
      twice on the split layout when its key is in the middle. */
  final Map<Character, List<Pos>> _positions;
  /** Where each letter of the queried word was touched, see [with_touches].
      Might be [null]. */
  final float[] _touches;

  KeyNeighbors(Map<Character, String> n, Map<Character, List<Pos>> p,
      float[] t)
  {
    _neighbors = n;
    _positions = p;
    _touches = t;
  }

  /** The same neighbors, with where the letters of the word that is going to
      be queried were touched. [touches] is [TouchTrail.offsets_for]. */
  public KeyNeighbors with_touches(float[] touches)
  {
    if (touches == _touches)
      return this;
    return new KeyNeighbors(_neighbors, _positions, touches);
  }

  /** Cost of replacing the letter [c] at index [i] in the queried word by its
      neighbor [n]. Lower when the touch was close to the neighbor, higher
      when it was close to the center of the key or on the other side. The
      keys are where the user touches them on average, see [of_layout]. */
  public int neighbor_cost(int i, char c, char n)
  {
    if (_touches == null || (i + 1) * TouchTrail.VALUES > _touches.length)
      return COST_NEIGHBOR;
    float dx = _touches[i * TouchTrail.VALUES];
    float dy = _touches[i * TouchTrail.VALUES + 1];
    if (Float.isNaN(dx) || Float.isNaN(dy))
      return COST_NEIGHBOR;
    Pos pc = touched_key(c, (int)_touches[i * TouchTrail.VALUES + 2]);
    Pos pn = (pc == null) ? null : closest_key(n, pc);
    if (pn == null)
      return COST_NEIGHBOR;
    // Compare the squared distances from the touch to the two keys, the
    // difference is [0] on the border between them.
    float tx = pc.x + dx, ty = pc.y + dy;
    float d_n = sq(tx - pn.x - pn.dx) + sq(ty - pn.y - pn.dy);
    float d_c = sq(dx - pc.dx) + sq(dy - pc.dy);
    int cost = COST_NEIGHBOR_MIN + (int)(COST_PER_DISTANCE * (d_n - d_c));
    return Math.max(COST_NEIGHBOR_MIN, Math.min(COST_NEIGHBOR_MAX, cost));
  }

  /** Where a touch on the key of [typed] in [zone], at [dx], [dy] from its
      center, is from the center of the key of [intended]: [{ dx, dy, zone }]
      in key units, the zone is the intended key's. [null] if [intended] is
      not a neighbor of [typed] or if the keys are not on this layout. For
      learning the touches that hit the wrong key, see [TouchModel]. */
  public float[] offset_to_neighbor(char typed, int zone, float dx, float dy,
      char intended)
  {
    if (typed == intended || get(typed).indexOf(intended) < 0)
      return null;
    Pos pc = touched_key(typed, zone);
    Pos pn = (pc == null) ? null : closest_key(intended, pc);
    if (pn == null)
      return null;
    return new float[]{ pc.x + dx - pn.x, pc.y + dy - pn.y, pn.zone };
  }

  /** The key of the letter [c] that is in [zone], the first one if there is
      none. Might be [null]. */
  Pos touched_key(char c, int zone)
  {
    List<Pos> ps = _positions.get(c);
    if (ps == null)
      return null;
    for (Pos p : ps)
      if (p.zone == zone)
        return p;
    return ps.get(0);
  }

  /** The key of the letter [c] that is the closest to [to]. Might be
      [null]. */
  Pos closest_key(char c, Pos to)
  {
    List<Pos> ps = _positions.get(c);
    Pos best = null;
    if (ps != null)
      for (Pos p : ps)
        if (best == null || distance(p, to) < distance(best, to))
          best = p;
    return best;
  }

  static double distance(Pos a, Pos b)
  {
    return Math.hypot(a.x - b.x, a.y - b.y);
  }

  static float sq(float x) { return x * x; }

  /** Neighbors of the lower case letter [c]. Might be empty. The length of the
      returned string is at most [MAX]. */
  public String get(char c)
  {
    String n = _neighbors.get(c);
    return (n == null) ? "" : n;
  }

  public static KeyNeighbors of_layout(KeyboardData kw)
  {
    return of_layout(kw, false, null);
  }

  /** [kw] is the layout as it is shown and [split] whether it is split, for
      [neighbor_cost]. The keys are where the user touches them according to
      [model], which might be [null]. */
  public static KeyNeighbors of_layout(KeyboardData kw, boolean split,
      TouchModel model)
  {
    List<Pos> letters = new ArrayList<Pos>();
    float y = 0.f;
    for (KeyboardData.Row row : kw.rows)
    {
      float x = 0.f;
      y += row.shift;
      for (KeyboardData.Key key : row.keys)
      {
        x += key.shift;
        KeyValue kv = key.keys[0];
        if (kv != null && kv.getKind() == KeyValue.Kind.Char
            && Character.isLetter(kv.getChar()))
        {
          char c = Character.toLowerCase(kv.getChar());
          float cx = x + key.width / 2.f;
          int zone = TouchModel.zone(split, cx, kw.keysWidth);
          float[] o = (model == null) ? null : model.offset(zone, c);
          letters.add(new Pos(c, cx, y + row.height / 2.f, zone,
                (o == null) ? 0.f : o[0], (o == null) ? 0.f : o[1]));
        }
        x += key.width;
      }
      y += row.height;
    }
    Map<Character, List<Pos>> positions = new HashMap<Character, List<Pos>>();
    for (Pos a : letters)
    {
      List<Pos> ps = positions.get(a.c);
      if (ps == null)
      {
        ps = new ArrayList<Pos>(1);
        positions.put(a.c, ps);
      }
      ps.add(a);
    }
    Map<Character, String> neighbors = new HashMap<Character, String>();
    for (Map.Entry<Character, List<Pos>> e : positions.entrySet())
      neighbors.put(e.getKey(), neighbors_of(e.getValue(), letters));
    return new KeyNeighbors(neighbors, positions, null);
  }

  /** The letters that are next to any of the [keys] of a letter, the closest
      first. */
  static String neighbors_of(List<Pos> keys, List<Pos> letters)
  {
    final Map<Character, Double> near = new HashMap<Character, Double>();
    for (Pos a : keys)
      for (Pos p : letters)
      {
        double d = distance(p, a);
        Double prev = near.get(p.c);
        if (p.c != a.c && d < MAX_DISTANCE && (prev == null || d < prev))
          near.put(p.c, d);
      }
    List<Character> sorted = new ArrayList<Character>(near.keySet());
    // The order is the same every time for keys at the same distance.
    Collections.sort(sorted, new Comparator<Character>()
        {
          public int compare(Character a, Character b)
          {
            int d = Double.compare(near.get(a), near.get(b));
            return (d != 0) ? d : a.compareTo(b);
          }
        });
    StringBuilder b = new StringBuilder();
    for (int i = 0; i < sorted.size() && i < MAX; i++)
      b.append(sorted.get(i).charValue());
    return b.toString();
  }

  static final class Pos
  {
    final char c;
    final float x;
    final float y;
    /** See [TouchModel.zone]. */
    final int zone;
    /** Where the key is touched on average, from its center. */
    final float dx;
    final float dy;
    Pos(char c_, float x_, float y_, int z, float dx_, float dy_)
    { c = c_; x = x_; y = y_; zone = z; dx = dx_; dy = dy_; }
  }
}
