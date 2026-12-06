package juloo.keyboard2.suggestions;

import java.io.BufferedReader;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class EmojiKeywordsTest
{
  public EmojiKeywordsTest() {}

  static EmojiKeywords parse(String s) throws Exception
  {
    return EmojiKeywords.parse(new BufferedReader(new StringReader(s)));
  }

  static List<String> l(String... s) { return Arrays.asList(s); }

  @Test
  public void query() throws Exception
  {
    EmojiKeywords k = parse(
        "sleep\t😪 😴 🥱 💤\n"
        + "sleeping\t😴 🛌\n"
        + "sleepy\t😪 🫩\n"
        + "zzz\t💤 😴 🥱\n"
        + "спать\t😴 💤\n"
        + "café\t☕\n");
    List<String> exact = new ArrayList<String>();
    List<String> prefixed = new ArrayList<String>();
    k.query("zzz", exact, prefixed, 24);
    assertEquals(l("💤", "😴", "🥱"), exact);
    assertEquals(l(), prefixed);

    exact.clear();
    k.query("sleep", exact, prefixed, 24);
    assertEquals(l("😪", "😴", "🥱", "💤"), exact);
    assertEquals(l("🛌", "🫩"), prefixed);

    exact.clear();
    prefixed.clear();
    k.query("sle", exact, prefixed, 3);
    assertEquals(l(), exact);
    assertEquals(l("😪", "😴", "🥱"), prefixed);

    // Keywords are normalized like the typed word.
    exact.clear();
    prefixed.clear();
    k.query(WordSearch.normalize("Спать"), exact, prefixed, 24);
    assertEquals(l("😴", "💤"), exact);
    exact.clear();
    k.query(WordSearch.normalize("cafe"), exact, prefixed, 24);
    assertEquals(l("☕"), exact);
  }

  @Test
  public void rank_without_usage()
  {
    assertEquals(l("😴", "💤", "🛌"),
        Suggestions.rank_emojis("zzz", l("😴", "💤"), l("💤", "🛌"), null));
  }
}
