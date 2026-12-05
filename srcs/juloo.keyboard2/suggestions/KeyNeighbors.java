package juloo.keyboard2.suggestions;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import juloo.keyboard2.KeyValue;
import juloo.keyboard2.KeyboardData;

/** Letters that are close to each others on a layout. Hitting the key next to
    the intended one is the most common kind of typing mistake. */
public final class KeyNeighbors
{
  public static final KeyNeighbors EMPTY =
    new KeyNeighbors(new HashMap<Character, String>());

  /** Maximum number of neighbors for each letters. */
  public static final int MAX = 8;

  /** Distance between the center of two keys that are considered neighbors, in
      key width or height unit. Includes diagonals but excludes keys two
      columns away. */
  static final float MAX_DISTANCE = 1.45f;

  final Map<Character, String> _neighbors;

  KeyNeighbors(Map<Character, String> n) { _neighbors = n; }

  /** Neighbors of the lower case letter [c]. Might be empty. The length of the
      returned string is at most [MAX]. */
  public String get(char c)
  {
    String n = _neighbors.get(c);
    return (n == null) ? "" : n;
  }

  public static KeyNeighbors of_layout(KeyboardData kw)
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
          letters.add(new Pos(Character.toLowerCase(kv.getChar()),
                x + key.width / 2.f, y + row.height / 2.f));
        x += key.width;
      }
      y += row.height;
    }
    Map<Character, String> neighbors = new HashMap<Character, String>();
    for (Pos a : letters)
    {
      StringBuilder b = new StringBuilder();
      for (Pos p : letters)
        if (p.c != a.c && b.length() < MAX
            && Math.hypot(p.x - a.x, p.y - a.y) < MAX_DISTANCE)
          b.append(p.c);
      neighbors.put(a.c, b.toString());
    }
    return new KeyNeighbors(neighbors);
  }

  static final class Pos
  {
    final char c;
    final float x;
    final float y;
    Pos(char c_, float x_, float y_) { c = c_; x = x_; y = y_; }
  }
}
