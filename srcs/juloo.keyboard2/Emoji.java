package juloo.keyboard2;

import android.content.res.Resources;
import android.graphics.Paint;
import android.os.Build.VERSION;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.IOException;
import java.io.BufferedReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.HashMap;
import java.util.List;

public class Emoji
{
  private final KeyValue _kv;

  protected Emoji(String bytecode)
  {
    this._kv = new KeyValue(bytecode, KeyValue.Kind.String, 0, 0);
  }

  public KeyValue kv()
  {
    return _kv;
  }


  private final static List<List<Emoji>> _groups = new ArrayList<>();
  private final static HashMap<String, Emoji> _stringMap = new HashMap<>();
  /** The skin tone variants of the emojis that have some. */
  private final static HashMap<Emoji, List<Emoji>> _variants = new HashMap<>();
  /** The emoji without skin tone of each variant. */
  private final static HashMap<Emoji, Emoji> _base_of = new HashMap<>();

  /** The skin tone variants are not in the groups, they are listed after the
      emoji without skin tone in the file. */
  public static void init(Resources res)
  {
    if (!_groups.isEmpty())
      return;

    try
    {
      InputStream inputStream = res.openRawResource(R.raw.emojis);
      BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream));
      List<String> lines = new ArrayList<>();
      String line;

      // Read emoji (until empty line)
      while (!(line = reader.readLine()).isEmpty())
        lines.add(line);

      // Read group indices
      HashSet<Integer> group_starts = new HashSet<>();
      if ((line = reader.readLine()) != null)
        for (String t : line.split(" "))
          group_starts.add(Integer.parseInt(t));

      List<Emoji> group = new ArrayList<>();
      Emoji base = null;
      // Whether [base] can be drawn, its variants are skipped otherwise.
      boolean base_supported = false;
      Paint paint = new Paint();
      for (int i = 0; i < lines.size(); i++)
      {
        if (group_starts.contains(i) && !group.isEmpty())
        {
          _groups.add(group);
          group = new ArrayList<>();
        }
        String s = lines.get(i);
        Emoji e = new Emoji(s);
        _stringMap.put(s, e);
        boolean variant = base != null && has_skin_tone(s);
        // The newest emojis are not drawn properly on older versions of
        // Android.
        boolean supported = is_supported(paint, s);
        if (!variant)
          base_supported = supported;
        if (!supported || (variant && !base_supported))
          continue;
        if (variant)
        {
          List<Emoji> vs = _variants.get(base);
          if (vs == null)
          {
            vs = new ArrayList<>();
            _variants.put(base, vs);
          }
          vs.add(e);
          _base_of.put(e, base);
        }
        else
        {
          group.add(e);
          base = e;
        }
      }
      if (!group.isEmpty())
        _groups.add(group);
    }
    catch (IOException e) { Logs.exn("Emoji.init() failed", e); }
  }

  /** Whether [s] can be drawn by the font, as a single glyph. */
  static boolean is_supported(Paint paint, String s)
  {
    return VERSION.SDK_INT < 23 || paint.hasGlyph(s);
  }

  /** Whether [s] contains a skin tone modifier. */
  static boolean has_skin_tone(String s)
  {
    for (int i = 0; i < s.length(); )
    {
      int c = s.codePointAt(i);
      if (c >= 0x1F3FB && c <= 0x1F3FF)
        return true;
      i += Character.charCount(c);
    }
    return false;
  }

  /** The skin tone variants of [e], empty if it has none. */
  public static List<Emoji> getVariants(Emoji e)
  {
    List<Emoji> vs = _variants.get(e);
    return (vs == null) ? Collections.<Emoji>emptyList() : vs;
  }

  /** The emoji without skin tone if [e] is a variant, [e] otherwise. */
  public static Emoji getBase(Emoji e)
  {
    Emoji b = _base_of.get(e);
    return (b == null) ? e : b;
  }

  public static int getNumGroups()
  {
    return _groups.size();
  }

  public static List<Emoji> getEmojisByGroup(int groupIndex)
  {
    return _groups.get(groupIndex);
  }

  public static Emoji getEmojiByString(String value)
  {
    return _stringMap.get(value);
  }
}
