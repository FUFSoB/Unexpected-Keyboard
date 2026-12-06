package juloo.keyboard2.ja;

import java.util.HashMap;
import java.util.HashSet;

/** Romaji to hiragana conversion, following the usual rules of Japanese input
    methods: "nn" and "n'" for "ん", "n" followed by a consonant, doubled
    consonants for "っ", "x" and "l" for small kana. */
public final class Romaji
{
  private Romaji() {}

  /** Convert the beginning of [pending] to kana. The letters that can still
      become a kana stay in [pending], the rest is removed and returned. */
  public static String feed(StringBuilder pending)
  {
    StringBuilder out = new StringBuilder();
    while (pending.length() > 0)
    {
      String p = pending.toString();
      String kana = TABLE.get(p);
      if (kana != null && !PREFIXES.contains(p))
      {
        out.append(kana);
        pending.setLength(0);
        break;
      }
      if (PREFIXES.contains(p))
        break;
      // [p] can't become a kana, its first letter is resolved alone.
      char c0 = p.charAt(0);
      if (p.length() >= 2)
      {
        char c1 = p.charAt(1);
        if (c0 == 'n' && !is_vowel(c1) && c1 != 'y')
          out.append('ん');
        else if (is_consonant(c0) && (c0 == c1 || (c0 == 't' && c1 == 'c')))
          out.append('っ');
        else
          out.append(c0);
      }
      else
        out.append(c0);
      pending.deleteCharAt(0);
    }
    return out.toString();
  }

  /** The text that [pending] stands for when no more letters will be typed.
      [pending] is emptied. */
  public static String finish(StringBuilder pending)
  {
    String p = pending.toString();
    pending.setLength(0);
    if (p.equals("n"))
      return "ん";
    String kana = TABLE.get(p);
    return (kana != null) ? kana : p;
  }

  /** Whether [c] is converted when typed in romaji. Upper case letters are not
      and are kept as they are typed. */
  public static boolean is_romaji_char(char c)
  {
    return (c >= 'a' && c <= 'z') || PUNCTUATION.indexOf(c) >= 0;
  }

  /** The punctuation typed in romaji that gives [c], for example ',' for
      '、', or the half-width form of a full-width symbol, or 0. */
  public static char ascii_of(char c)
  {
    if (c >= 0xFF01 && c <= 0xFF5E)
      return (char)(c - 0xFEE0);
    if (c == '”')
      return '"';
    for (int i = 0; i < PUNCTUATION.length(); i++)
    {
      String k = TABLE.get(String.valueOf(PUNCTUATION.charAt(i)));
      if (k != null && k.length() == 1 && k.charAt(0) == c)
        return PUNCTUATION.charAt(i);
    }
    return 0;
  }

  static boolean is_vowel(char c)
  {
    return c == 'a' || c == 'i' || c == 'u' || c == 'e' || c == 'o';
  }

  static boolean is_consonant(char c)
  {
    return c >= 'a' && c <= 'z' && !is_vowel(c) && c != 'n';
  }

  static final String PUNCTUATION = "-,.[]/~?!'";

  /** Romaji to kana. */
  static final HashMap<String, String> TABLE = new HashMap<String, String>();
  /** Strict prefixes of the keys in [TABLE]. */
  static final HashSet<String> PREFIXES = new HashSet<String>();

  /** Add the 5 syllables of a row. [kana] is 5 space-separated kana, in the
      order a i u e o. */
  static void row(String consonant, String kana)
  {
    String[] k = kana.split(" ");
    String vowels = "aiueo";
    for (int i = 0; i < 5; i++)
      add(consonant + vowels.charAt(i), k[i]);
  }

  /** Add a row of syllables made of [base] followed by a small vowel or a
      small ya, yu, yo. */
  static void yoon(String consonant, String base)
  {
    row(consonant, base + "ゃ " + base + "ぃ " + base + "ゅ " + base + "ぇ "
        + base + "ょ");
  }

  static void add(String romaji, String kana)
  {
    TABLE.put(romaji, kana);
    for (int i = 1; i < romaji.length(); i++)
      PREFIXES.add(romaji.substring(0, i));
  }

  static
  {
    row("", "あ い う え お");
    row("k", "か き く け こ");
    row("s", "さ し す せ そ");
    row("t", "た ち つ て と");
    row("n", "な に ぬ ね の");
    row("h", "は ひ ふ へ ほ");
    row("m", "ま み む め も");
    row("y", "や い ゆ いぇ よ");
    row("r", "ら り る れ ろ");
    row("w", "わ うぃ う うぇ を");
    row("g", "が ぎ ぐ げ ご");
    row("z", "ざ じ ず ぜ ぞ");
    row("d", "だ ぢ づ で ど");
    row("b", "ば び ぶ べ ぼ");
    row("p", "ぱ ぴ ぷ ぺ ぽ");
    row("v", "ゔぁ ゔぃ ゔ ゔぇ ゔぉ");
    row("f", "ふぁ ふぃ ふ ふぇ ふぉ");
    row("j", "じゃ じ じゅ じぇ じょ");
    row("q", "くぁ くぃ く くぇ くぉ");
    row("c", "か し く せ こ");
    row("x", "ぁ ぃ ぅ ぇ ぉ");
    row("l", "ぁ ぃ ぅ ぇ ぉ");
    row("sh", "しゃ し しゅ しぇ しょ");
    row("ch", "ちゃ ち ちゅ ちぇ ちょ");
    row("ts", "つぁ つぃ つ つぇ つぉ");
    row("th", "てゃ てぃ てゅ てぇ てょ");
    row("dh", "でゃ でぃ でゅ でぇ でょ");
    row("tw", "とぁ とぃ とぅ とぇ とぉ");
    row("dw", "どぁ どぃ どぅ どぇ どぉ");
    row("wh", "うぁ うぃ う うぇ うぉ");
    row("kw", "くぁ くぃ くぅ くぇ くぉ");
    row("gw", "ぐぁ ぐぃ ぐぅ ぐぇ ぐぉ");
    row("xy", "ゃ ぃ ゅ ぇ ょ");
    row("ly", "ゃ ぃ ゅ ぇ ょ");
    yoon("ky", "き");
    yoon("gy", "ぎ");
    yoon("sy", "し");
    yoon("zy", "じ");
    yoon("jy", "じ");
    yoon("ty", "ち");
    yoon("cy", "ち");
    yoon("dy", "ぢ");
    yoon("ny", "に");
    yoon("hy", "ひ");
    yoon("by", "び");
    yoon("py", "ぴ");
    yoon("my", "み");
    yoon("ry", "り");
    yoon("fy", "ふ");
    yoon("vy", "ゔ");
    yoon("qy", "く");
    add("nn", "ん");
    add("n'", "ん");
    add("xn", "ん");
    add("xtu", "っ");
    add("ltu", "っ");
    add("xtsu", "っ");
    add("ltsu", "っ");
    add("xwa", "ゎ");
    add("lwa", "ゎ");
    add("xka", "ゕ");
    add("lka", "ゕ");
    add("xke", "ゖ");
    add("lke", "ゖ");
    add("wyi", "ゐ");
    add("wye", "ゑ");
    add("-", "ー");
    add(",", "、");
    add(".", "。");
    add("[", "「");
    add("]", "」");
    add("/", "・");
    add("~", "〜");
    add("?", "？");
    add("!", "！");
    // After 'n', see "n'".
    add("'", "’");
  }
}
