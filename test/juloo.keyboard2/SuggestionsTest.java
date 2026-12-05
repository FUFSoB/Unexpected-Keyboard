package juloo.keyboard2.suggestions;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import juloo.keyboard2.dict.Dictionaries;
import juloo.keyboard2.dict.PersonalWords;
import juloo.keyboard2.dict.UserHistory;
import org.junit.Test;
import static org.junit.Assert.*;

public class SuggestionsTest
{
  public SuggestionsTest() {}

  @Test
  public void normalize()
  {
    assertEquals("hello", WordSearch.normalize("Hello"));
    assertEquals("ete", WordSearch.normalize("Été"));
    assertEquals("хорошіј", WordSearch.normalize("хороший"));
    // The substitutes are above U+7FFF and are encoded differently
    assertEquals("ꙗ", WordSearch.normalize("я"));
    assertEquals("ꙑ", WordSearch.normalize("Ы"));
    assertEquals("семъꙗ", WordSearch.normalize("семья"));
  }

  @Test
  public void is_same_word()
  {
    assertTrue(Suggestions.is_same_word("ещё", "еще"));
    assertTrue(Suggestions.is_same_word("Été", "ete"));
    assertFalse(Suggestions.is_same_word("рубль", "руб"));
  }

  @Test
  public void match_case()
  {
    assertEquals("привет", WordSearch.match_case("привет", "прив"));
    assertEquals("Привет", WordSearch.match_case("привет", "Прив"));
    assertEquals("ПРИВЕТ", WordSearch.match_case("привет", "ПРИВ"));
    assertEquals("Москва", WordSearch.match_case("Москва", "моск"));
    assertEquals("I'm", WordSearch.match_case("I'm", "im"));
    assertEquals("It", WordSearch.match_case("it", "I"));
    assertEquals("I'll", WordSearch.match_case("I'll", "I'"));
  }

  @Test
  public void ranking()
  {
    WordSearch.Ranking r = new WordSearch.Ranking("te");
    r.add("a", 10);
    r.add("b", 20);
    r.add("a", 5);
    r.add("c", 15);
    r.add("a", 30);
    assertEquals(Arrays.asList("a", "b"), r.best(2));
    assertEquals(Arrays.asList("a", "b", "c"), r.best(5));
    r = new WordSearch.Ranking("Te");
    r.add("Rosa", 10);
    r.add("rosa", 20);
    assertEquals(Arrays.asList("Rosa"), r.best(3));
  }

  @Test
  public void ranking_history()
  {
    UserHistory h = UserHistory.in_memory();
    for (int i = 0; i < 4; i++)
      h.learn("tea");
    WordSearch.Ranking r = new WordSearch.Ranking("te", h);
    r.add("ten", 100);
    r.add("tea", 80);
    r.add("tell", 95);
    assertEquals(Arrays.asList("tea", "ten", "tell"), r.best(3));
    // Exact matches don't overflow.
    r.add("tea", Integer.MAX_VALUE);
    assertEquals("tea", r.best(1).get(0));
    assertEquals(0, WordSearch.history_bonus(0));
    assertEquals(10, WordSearch.history_bonus(1));
    assertEquals(30, WordSearch.history_bonus(4));
    assertEquals(50, WordSearch.history_bonus(1000));
  }

  @Test
  public void personal_words()
  {
    PersonalWords p =
      new PersonalWords(Arrays.asList("нейросеть", "нейрон", "GitHub", "", null));
    assertEquals("нейросеть", p.find(WordSearch.normalize("Нейросеть")));
    assertEquals("GitHub", p.find(WordSearch.normalize("github")));
    assertNull(p.find(WordSearch.normalize("нейро")));
    assertEquals(Arrays.asList("нейрон", "нейросеть"),
        p.suffixes(WordSearch.normalize("нейро"), 3));
    assertEquals(new ArrayList<String>(),
        p.suffixes(WordSearch.normalize("github"), 3));
  }

  @Test
  public void variants()
  {
    assertEquals('ё', Corrections.paired_letter(Corrections.VARIANTS, 'е'));
    assertEquals('е', Corrections.paired_letter(Corrections.VARIANTS, 'ё'));
    assertEquals(0, Corrections.paired_letter(Corrections.VARIANTS, 'а'));
  }

  @Test
  public void default_dictionary()
  {
    // Matches the locale and the layout
    assertEquals("ru", choose("ru", "cyrillic", "cyrillic", "ru en_US"));
    // The layout is in an other script than the locale
    assertEquals("en_US", choose("ru", "cyrillic", "latin", "ru en_US"));
    assertEquals("ru", choose("en_US", "latin", "cyrillic", "ru en_US"));
    assertEquals("en_GB", choose("ru", "cyrillic", "latin", "ru en_US en_GB fr", "en_GB"));
    // Ambiguous
    assertEquals("ru", choose("ru", "cyrillic", "latin", "ru en_US fr"));
    // An other variant is installed
    assertEquals("en_US", choose("en_GB", "latin", "latin", "en_US ru"));
    // Not installed, do not use an unrelated language
    assertEquals("fr", choose("fr", "latin", "latin", "en_US ru"));
    assertEquals("hi", choose("hi", "devanagari", "devanagari", "hi_ZZ"));
    assertEquals("ru", choose("ru", "cyrillic", "latin", ""));
    // Unknown scripts and locales
    assertEquals("ru", choose("ru", "cyrillic", null, "ru en_US"));
    assertNull(choose(null, null, "latin", "ru"));
  }

  static String choose(String locale_dict, String locale_script,
      String layout_script, String installed, String... preferred)
  {
    Map<String, String> scripts = new HashMap<String, String>();
    for (String d : Arrays.asList("en_US", "en_GB", "fr", "hi_ZZ"))
      scripts.put(d, "latin");
    scripts.put("ru", "cyrillic");
    scripts.put("hi", "devanagari");
    Set<String> inst = new HashSet<String>(Arrays.asList(installed.split(" ")));
    return Dictionaries.choose_default(locale_dict, locale_script,
        layout_script, Arrays.asList(preferred), inst, scripts);
  }

  @Test
  public void ranking_context()
  {
    juloo.keyboard2.dict.NextWords n = juloo.keyboard2.dict.NextWords.in_memory();
    for (int i = 0; i < 4; i++)
      n.learn(juloo.keyboard2.dict.NextWords.context("good "), "tea");
    Map<String, juloo.keyboard2.dict.NextWords.Prediction> f =
      new HashMap<String, juloo.keyboard2.dict.NextWords.Prediction>();
    for (juloo.keyboard2.dict.NextWords.Prediction p :
        n.predict(juloo.keyboard2.dict.NextWords.context("good "), 5))
      f.put(WordSearch.normalize(p.word), p);
    WordSearch.Ranking r = new WordSearch.Ranking("te", UserHistory.EMPTY, f);
    r.add("ten", 100);
    r.add("tea", 80);
    r.add("tell", 95);
    assertEquals(Arrays.asList("tea", "ten", "tell"), r.best(3));
    // Exact matches don't overflow.
    r.add("te", Integer.MAX_VALUE);
    r.add("tea", Integer.MAX_VALUE - 1);
    assertEquals(Arrays.asList("te", "tea"), r.best(2));
  }
}
