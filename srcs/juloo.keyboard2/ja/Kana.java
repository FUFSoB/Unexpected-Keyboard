package juloo.keyboard2.ja;

import java.util.HashMap;

/** Operations on kana. */
public final class Kana
{
  private Kana() {}

  public static boolean is_hiragana(char c)
  {
    return c >= 'ぁ' && c <= 'ゖ';
  }

  /** Hiragana are converted to katakana, the rest is unchanged. */
  /** Latin letters, digits and symbols in their full-width form. */
  public static String to_full_width(String s)
  {
    StringBuilder b = new StringBuilder(s.length());
    for (int i = 0; i < s.length(); i++)
    {
      char c = s.charAt(i);
      if (c > 0x20 && c < 0x7F)
        b.append((char)(c + 0xFEE0));
      else if (c == ' ')
        b.append('\u3000');
      else
        b.append(c);
    }
    return b.toString();
  }

  public static String to_katakana(String s)
  {
    StringBuilder b = new StringBuilder(s.length());
    for (int i = 0; i < s.length(); i++)
    {
      char c = s.charAt(i);
      if (is_hiragana(c) || c == 'ゝ' || c == 'ゞ')
        c = (char)(c + 0x60);
      b.append(c);
    }
    return b.toString();
  }

  /** Whether [s] only contains hiragana and the long vowel mark. */
  public static boolean is_all_hiragana(String s)
  {
    for (int i = 0; i < s.length(); i++)
    {
      char c = s.charAt(i);
      if (!is_hiragana(c) && c != 'ー')
        return false;
    }
    return s.length() > 0;
  }

  /** The kana that follows [c] when the key for dakuten, handakuten and small
      kana is pressed, like on 12-key keyboards. For example "は" becomes "ば",
      then "ぱ", then "は" again. Returns [0] if [c] has no variants. */
  public static char next_variant(char c)
  {
    Character n = VARIANTS.get(c);
    return (n == null) ? 0 : n;
  }

  static final HashMap<Character, Character> VARIANTS =
    new HashMap<Character, Character>();

  static void cycle(String kana)
  {
    add_cycle(kana);
    add_cycle(to_katakana(kana));
  }

  static void add_cycle(String c)
  {
    for (int i = 0; i < c.length(); i++)
      VARIANTS.put(c.charAt(i), c.charAt((i + 1) % c.length()));
  }

  static
  {
    String[] cycles = new String[]{
      "あぁ", "いぃ", "うぅゔ", "えぇ", "おぉ",
      "かが", "きぎ", "くぐ", "けげ", "こご",
      "さざ", "しじ", "すず", "せぜ", "そぞ",
      "ただ", "ちぢ", "つっづ", "てで", "とど",
      "はばぱ", "ひびぴ", "ふぶぷ", "へべぺ", "ほぼぽ",
      "やゃ", "ゆゅ", "よょ", "わゎ",
    };
    for (String c : cycles)
      cycle(c);
  }
}
