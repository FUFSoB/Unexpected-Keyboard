package juloo.keyboard2;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Where the user touches each letter key on average, relative to its center,
    in key width and row height units. Thumbs typically land lower and closer
    to the hand than the center of the keys. In the touch typing mode, the
    keys are hit-tested as if their centers were moved there (see
    [Keyboard2View]), without changing how they are drawn.

    Learned from the words that were typed and kept as they are, and that are
    known, so the letters are likely the ones that were meant. Also from the
    letters that hit a neighbor of the intended key: corrected by an
    autocorrection that was kept or replaced right after with backspace, see
    [KeyNeighbors.offset_to_neighbor]. Learned
    separately for the unsplit keyboard and for each half of the split
    keyboard, see [zone]. Not learned in private mode.

    Stored in its own preference file, which is not exported with the
    settings. */
public final class TouchModel
{
  /** Weight of a new sample in the moving average. */
  static final float ALPHA = 0.05f;
  /** Samples needed before a key is moved. */
  static final int MIN_SAMPLES = 12;
  /** Furthest a key center is moved, in key units. Keeps keys from drifting
      onto their neighbors. */
  public static final float MAX_OFFSET = 0.3f;
  /** Touches further than this from the center are not learned, the letter
      was probably mistyped and corrected later. */
  static final float OUTLIER = 0.75f;
  /** Number of learned samples before the model is saved. */
  static final int SAVE_EVERY = 30;

  /** Where a key is: on the keyboard that is not split or on one of the
      halves of the split keyboard. These are held differently and the halves
      are typed with a different thumb, while some letters are on both. */
  public static final int ZONE_UNSPLIT = 0;
  public static final int ZONE_LEFT = 1;
  public static final int ZONE_RIGHT = 2;

  /** The zone of a key which center is at [x] on a keyboard that is [width]
      wide. [split] is whether the keyboard is split. */
  public static int zone(boolean split, float x, float width)
  {
    if (!split)
      return ZONE_UNSPLIT;
    return (x > width / 2.f) ? ZONE_RIGHT : ZONE_LEFT;
  }

  static final String PREFS_NAME = "touch_model";
  static final String PREF_KEY = "offsets";

  static TouchModel _instance = null;

  /** Shared by the keyboard and the settings, which run in the same process. */
  public static TouchModel get(Context ctx)
  {
    if (_instance == null)
      _instance = new TouchModel(DirectBootAwarePreferences
          .get_protected_prefs(ctx.getApplicationContext(), PREFS_NAME));
    return _instance;
  }

  final SharedPreferences _store;
  /** Indexed by [key()]. Values are [{ dx, dy, samples }]. */
  final Map<String, float[]> _offsets = new HashMap<String, float[]>();
  int _unsaved = 0;

  TouchModel(SharedPreferences store)
  {
    _store = store;
    if (store != null)
      parse(store.getString(PREF_KEY, ""), _offsets);
  }

  /** The learned offset of letter [c] in [zone] or [null] if not learned
      enough. The result is clamped to [MAX_OFFSET]. */
  public float[] offset(int zone, int c)
  {
    float[] o = _offsets.get(key(zone, c));
    if (o == null || o[2] < MIN_SAMPLES)
      return null;
    return new float[]{ clamp(o[0]), clamp(o[1]) };
  }

  /** Learn the touches of the last [length] letters of [trail]. */
  public void learn(TouchTrail trail, int length)
  {
    for (int i = 0; i < length && i < trail.length(); i++)
      learn(trail.zone_from_end(i), trail.char_from_end(i),
          trail.dx_from_end(i), trail.dy_from_end(i));
    if (_unsaved >= SAVE_EVERY)
      save();
  }

  /** Learn one touch of the letter [c], [dx] and [dy] from the center of its
      key. */
  public void learn_touch(int zone, int c, float dx, float dy)
  {
    learn(zone, c, dx, dy);
    if (_unsaved >= SAVE_EVERY)
      save();
  }

  void learn(int zone, int c, float dx, float dy)
  {
    if (Float.isNaN(dx) || Float.isNaN(dy)
        || Math.abs(dx) > OUTLIER || Math.abs(dy) > OUTLIER)
      return;
    String k = key(zone, c);
    float[] o = _offsets.get(k);
    if (o == null)
    {
      o = new float[]{ 0.f, 0.f, 0.f };
      _offsets.put(k, o);
    }
    // A plain average for the first samples, which would otherwise be pulled
    // towards [0].
    float a = Math.max(ALPHA, 1.f / (o[2] + 1.f));
    o[0] += (dx - o[0]) * a;
    o[1] += (dy - o[1]) * a;
    o[2] = Math.min(o[2] + 1.f, 10000.f);
    _unsaved++;
  }

  /** Called when the keyboard is hidden. */
  public void flush()
  {
    if (_unsaved > 0)
      save();
  }

  public void clear()
  {
    _offsets.clear();
    _unsaved = 0;
    if (_store != null)
      _store.edit().remove(PREF_KEY).apply();
  }

  void save()
  {
    _unsaved = 0;
    if (_store != null)
      _store.edit().putString(PREF_KEY, serialize(_offsets)).apply();
  }

  static String key(int zone, int c)
  {
    String z = (zone == ZONE_RIGHT) ? "r" : (zone == ZONE_LEFT) ? "s" : "n";
    return z + Integer.toString(Character.toLowerCase(c));
  }

  static float clamp(float v)
  {
    return Math.max(-MAX_OFFSET, Math.min(MAX_OFFSET, v));
  }

  /** Entries separated by [;], fields by [,]: key, dx, dy, samples. */
  static String serialize(Map<String, float[]> offsets)
  {
    StringBuilder b = new StringBuilder();
    for (Map.Entry<String, float[]> e : offsets.entrySet())
    {
      float[] o = e.getValue();
      if (b.length() > 0)
        b.append(';');
      b.append(e.getKey()).append(',')
        .append(String.format(Locale.ROOT, "%.4f,%.4f,%d", o[0], o[1],
              (int)o[2]));
    }
    return b.toString();
  }

  static void parse(String s, Map<String, float[]> dst)
  {
    if (s == null || s.isEmpty())
      return;
    for (String entry : s.split(";"))
    {
      String[] f = entry.split(",");
      if (f.length != 4)
        continue;
      try
      {
        float dx = Float.parseFloat(f[1]);
        float dy = Float.parseFloat(f[2]);
        float samples = Float.parseFloat(f[3]);
        // "NaN" is a number for [parseFloat]. A key at such an offset is
        // never the closest to a touch and can't be typed anymore.
        float sum = dx + dy + samples;
        if (Float.isNaN(sum) || Float.isInfinite(sum))
          continue;
        dst.put(f[0], new float[]{ dx, dy, samples });
      }
      catch (NumberFormatException _e) {}
    }
  }
}
