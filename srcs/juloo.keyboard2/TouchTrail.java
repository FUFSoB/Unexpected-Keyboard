package juloo.keyboard2;

/** The letters of the word being typed and where each was touched, relative
    to the center of its key, in key width and row height units. Used in the
    touch typing mode to tell which neighboring key was likely meant (see
    [KeyNeighbors.with_touches]) and to learn where the user touches the keys
    (see [TouchModel]).

    Kept in sync with what's typed by [Keyboard2View]: letters are pushed,
    backspace pops, other keys clear it. It might still not match the word
    being typed, for example after the cursor moved: [offsets_for] then
    returns [null] and the word is looked up without the touches. */
public final class TouchTrail
{
  /** Longer words are not tracked. */
  public static final int MAX = 48;
  /** Number of values for each letter in [offsets_for]. */
  public static final int VALUES = 3;

  final int[] _chars = new int[MAX];
  final float[] _dx = new float[MAX];
  final float[] _dy = new float[MAX];
  final int[] _zones = new int[MAX];
  int _len = 0;

  /** The letter removed by [pop], when it is the only one removed since a
      letter was typed: its index, [-1] otherwise. See [take_replacement]. */
  int _removed_at = -1;
  /** More than one letter was removed since a letter was typed. */
  boolean _removed_many = false;
  int _removed_char;
  float _removed_dx;
  float _removed_dy;
  int _removed_zone;
  /** Set by [push] when the letter replaces the one that was removed. */
  float[] _replacement = null;

  /** [dx] and [dy] are [NaN] when the position is not known, for example for
      a letter typed with a swipe. [c] is lower cased. [zone] is where the key
      is on the keyboard, see [TouchModel.zone]: a letter can be on both
      halves of the split keyboard. */
  public void push(int c, float dx, float dy, int zone)
  {
    if (_len >= MAX)
    {
      clear();
      return;
    }
    int lc = Character.toLowerCase(c);
    _replacement = (_removed_at == _len && !_removed_many
        && _removed_char != lc) ?
      new float[]{ _removed_char, _removed_dx, _removed_dy, _removed_zone, lc }
      : null;
    _removed_at = -1;
    _removed_many = false;
    _chars[_len] = lc;
    _dx[_len] = dx;
    _dy[_len] = dy;
    _zones[_len] = zone;
    _len++;
  }

  public void pop()
  {
    _replacement = null;
    if (_len == 0)
    {
      _removed_at = -1;
      return;
    }
    _len--;
    if (_removed_at >= 0 || _removed_many)
    {
      _removed_at = -1;
      _removed_many = true;
      return;
    }
    _removed_at = _len;
    _removed_char = _chars[_len];
    _removed_dx = _dx[_len];
    _removed_dy = _dy[_len];
    _removed_zone = _zones[_len];
  }

  public void clear()
  {
    _len = 0;
    _removed_at = -1;
    _removed_many = false;
    _replacement = null;
  }

  /** When the last letter typed replaced the one removed just before, and
      only that one, by backspace: [{ removed letter, its dx, its dy, its
      zone, new letter }]. The removed letter was probably a mistake and the
      new one the intended letter. [null] otherwise. Returned once. */
  public float[] take_replacement()
  {
    float[] r = _replacement;
    _replacement = null;
    return r;
  }

  public int length() { return _len; }

  /** Offsets of the letters of [word]: [VALUES * length] values, the
      horizontal then the vertical offset of each letter, counted in code
      points, [NaN] when unknown, then the zone of its key. Returns [null] if
      the trail doesn't end with [word] or if no position is known. */
  public float[] offsets_for(String word)
  {
    int n = word.codePointCount(0, word.length());
    if (n == 0 || n > _len)
      return null;
    float[] offsets = new float[n * VALUES];
    boolean any = false;
    int start = _len - n;
    for (int i = 0, off = 0; i < n; i++)
    {
      int c = word.codePointAt(off);
      off += Character.charCount(c);
      if (Character.toLowerCase(c) != _chars[start + i])
        return null;
      offsets[i * VALUES] = _dx[start + i];
      offsets[i * VALUES + 1] = _dy[start + i];
      offsets[i * VALUES + 2] = _zones[start + i];
      if (!Float.isNaN(_dx[start + i]))
        any = true;
    }
    return any ? offsets : null;
  }

  /** The letter at [i], counted from the end of the word: [0] is the last
      letter. Used by [TouchModel]. */
  int char_from_end(int i) { return _chars[_len - 1 - i]; }
  float dx_from_end(int i) { return _dx[_len - 1 - i]; }
  float dy_from_end(int i) { return _dy[_len - 1 - i]; }
  int zone_from_end(int i) { return _zones[_len - 1 - i]; }
}
