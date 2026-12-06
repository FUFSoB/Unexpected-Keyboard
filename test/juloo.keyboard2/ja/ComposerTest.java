package juloo.keyboard2.ja;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class ComposerTest
{
  public ComposerTest() {}

  static String romaji(String typed)
  {
    Composer c = new Composer();
    c.type(typed);
    return c.reading();
  }

  @Test
  public void romaji_basic()
  {
    assertEquals("こんにちは", romaji("konnnitiha"));
    assertEquals("こんにちは", romaji("konnnichiha"));
    assertEquals("きょうと", romaji("kyouto"));
    assertEquals("しんぶん", romaji("shinbun"));
    assertEquals("しんぶん", romaji("sinbunn"));
    assertEquals("がっこう", romaji("gakkou"));
    assertEquals("まっちゃ", romaji("matcha"));
    assertEquals("ほんや", romaji("hon'ya"));
    assertEquals("つ", romaji("tsu"));
    assertEquals("ふぁいる", romaji("fairu"));
    assertEquals("てぃー", romaji("thi-"));
    assertEquals("ぁ", romaji("xa"));
    assertEquals("っ", romaji("xtsu"));
    assertEquals("、。「」", romaji(",.[]"));
  }

  @Test
  public void romaji_unconverted()
  {
    // Upper case letters are kept as they are.
    assertEquals("NHKの", romaji("NHKno"));
    // Trailing 'n' is resolved when the reading is needed.
    assertEquals("ほん", romaji("hon"));
    // Consonants that don't make a kana are kept.
    assertEquals("k", romaji("k"));
    assertEquals("kたい", romaji("ktai"));
    assertEquals("123", romaji("123"));
  }

  @Test
  public void japanese_punctuation()
  {
    // The romaji layout shows and types the Japanese punctuation directly, it
    // must give the same reading as the punctuation typed in romaji.
    assertEquals(romaji("hon,"), romaji("hon、"));
    assertEquals(romaji("kan."), romaji("kan。"));
    assertEquals(romaji("[sa]?!~"), romaji("「さ」？！〜"));
    assertEquals(romaji("a/i"), romaji("a・i"));
    // The latin candidate keeps what it is typed from.
    Composer c = new Composer();
    c.type("hello、");
    assertEquals("hello,", c._raw.toString());
    c = new Composer();
    c.type("aあ");
    assertNull(c._raw);
    // The full-width symbols of the layout.
    c = new Composer();
    c.type("a：b＠c”");
    assertEquals("a:b@c\"", c._raw.toString());
    assertEquals("あ：b＠c”", c.reading());
  }

  @Test
  public void apostrophe()
  {
    assertEquals("ほんや", romaji("hon'ya"));
    assertEquals("ほん’", romaji("hon''"));
    assertEquals("あ’", romaji("a'"));
    Composer c = new Composer();
    c.type("it's");
    assertEquals("it's", c._raw.toString());
  }

  @Test
  public void text_shows_pending_letters()
  {
    Composer c = new Composer();
    c.type("kak");
    assertEquals("かk", c.text());
    assertEquals("かk", c.reading());
  }

  @Test
  public void backspace()
  {
    Composer c = new Composer();
    c.type("kak");
    assertTrue(c.backspace());
    assertEquals("か", c.text());
    assertTrue(c.backspace());
    assertTrue(c.is_empty());
    assertFalse(c.backspace());
  }

  @Test
  public void modify_last()
  {
    Composer c = new Composer();
    c.type("は");
    assertTrue(c.modify_last());
    assertEquals("ば", c.text());
    assertTrue(c.modify_last());
    assertEquals("ぱ", c.text());
    assertTrue(c.modify_last());
    assertEquals("は", c.text());
    c.type("つ");
    c.modify_last();
    assertEquals("はっ", c.text());
    c.type("ん");
    assertFalse(c.modify_last());
  }

  @Test
  public void candidates_and_conversion()
  {
    Composer c = new Composer();
    c.type("kanji");
    assertEquals(Arrays.asList("かんじ", "カンジ", "kanji", "ｋａｎｊｉ"),
        c.candidates());
    c.convert(1);
    // The first candidate different from the reading.
    assertEquals("カンジ", c.text());
    c.convert(1);
    assertEquals("kanji", c.text());
    c.convert(1);
    assertEquals("ｋａｎｊｉ", c.text());
    c.convert(1);
    assertEquals("かんじ", c.text());
    c.convert(-1);
    assertEquals("ｋａｎｊｉ", c.text());
    // Backspace goes back to the reading.
    assertTrue(c.backspace());
    assertFalse(c.is_converting());
    assertEquals("かんじ", c.text());
  }

  /** Converts "かんじ" and the beginning of "かんじを". */
  static final class FakeConverter implements Composer.Converter
  {
    List<String> learned = new java.util.ArrayList<String>();

    public List<Composer.Candidate> convert(String reading, int max)
    {
      List<Composer.Candidate> l = new java.util.ArrayList<Composer.Candidate>();
      if (reading.equals("かんじ"))
      {
        l.add(cand("漢字", 3));
        l.add(cand("感じ", 3));
        l.add(cand("幹事", 3));
        l.add(cand("監事", 3));
        l.add(cand("かんじ", 3));
      }
      else if (reading.equals("かんじを"))
      {
        l.add(cand("漢字を", 4));
        l.add(cand("漢字", 3));
        l.add(cand("感", 2));
      }
      return l;
    }

    Composer.Candidate cand(String text, int len)
    {
      return new Composer.Candidate(text, len, new String[]{ "r", text });
    }

    public List<Composer.Candidate> predict(String prefix, int max)
    {
      List<Composer.Candidate> l = new java.util.ArrayList<Composer.Candidate>();
      if (prefix.equals("かん"))
      {
        l.add(cand("簡単", 4));
        l.add(cand("関係", 4));
        l.add(cand("観光", 4));
      }
      return l;
    }

    public void learn(Composer.Candidate c)
    {
      learned.add(c.text);
    }

    public boolean forget(Composer.Candidate c)
    {
      return learned.remove(c.text);
    }
  }

  @Test
  public void converter()
  {
    Composer c = new Composer();
    FakeConverter conv = new FakeConverter();
    c.set_converter(conv);
    c.type("かんじ");
    // The reading as is comes after the 3 best conversions.
    assertEquals(Arrays.asList("漢字", "感じ", "幹事", "かんじ", "カンジ", "監事"),
        c.candidates());
    c.convert(1);
    assertEquals("漢字", c.text());
    assertEquals("漢字", c.commit());
    assertTrue(c.is_empty());
    assertEquals(Arrays.asList("漢字"), conv.learned);
  }

  @Test
  public void accept_partial()
  {
    Composer c = new Composer();
    FakeConverter conv = new FakeConverter();
    c.set_converter(conv);
    c.type("kanjiwo");
    assertEquals(Arrays.asList("漢字を", "かんじを", "カンジヲ", "kanjiwo",
          "ｋａｎｊｉｗｏ", "漢字", "感"), c.candidates());
    // Space only cycles through the conversions of the entire reading.
    c.convert(1);
    assertEquals("漢字を", c.text());
    c.convert(1);
    c.convert(1);
    c.convert(1);
    assertEquals("kanjiwo", c.text());
    c.convert(1);
    assertEquals("ｋａｎｊｉｗｏ", c.text());
    c.convert(1);
    assertEquals("漢字を", c.text());
    // Choosing a conversion of the beginning keeps the rest.
    assertEquals("感", c.accept("感"));
    assertEquals("じを", c.text());
    assertFalse(c.is_converting());
    assertEquals(Arrays.asList("感"), conv.learned);
    assertEquals("じを", c.accept("じを"));
    assertTrue(c.is_empty());
  }

  @Test
  public void predictions()
  {
    Composer c = new Composer();
    FakeConverter conv = new FakeConverter();
    c.set_converter(conv);
    // The pending "j" is replaced by the predictions.
    c.type("kanj");
    assertEquals("かんj", c.text());
    assertEquals(Arrays.asList("簡単", "関係", "かんj", "カンj", "kanj",
          "観光", "ｋａｎｊ"), c.candidates());
    // Space doesn't select predictions.
    c.convert(1);
    assertEquals("カンj", c.text());
    c.backspace();
    assertEquals("簡単", c.accept("簡単"));
    assertTrue(c.is_empty());
    assertEquals(Arrays.asList("簡単"), conv.learned);
    // Forgetting.
    c.type("kanj");
    assertTrue(c.forget("簡単"));
    assertFalse(c.forget("関係"));
    assertTrue(conv.learned.isEmpty());
  }

  @Test
  public void full_width()
  {
    assertEquals("ｋａｎｊｉ１２３！　", Kana.to_full_width("kanji123! "));
    Composer c = new Composer();
    c.type("123");
    assertEquals(Arrays.asList("123", "１２３"), c.candidates());
  }

  @Test
  public void history()
  {
    ConversionHistory h = new ConversionHistory();
    assertEquals(0, h.bonus("きのう", "昨日"));
    h.learn("きのう", "昨日");
    int once = h.bonus("きのう", "昨日");
    assertTrue(once > 0);
    h.learn("きのう", "昨日");
    assertTrue(h.bonus("きのう", "昨日") > once);
    assertEquals(Arrays.asList("昨日"), h.surfaces("きのう"));
    h.learn("きのう", "機能");
    assertTrue(h.forget("きのう", "機能"));
    assertFalse(h.forget("きのう", "機能"));
    assertEquals(0, h.bonus("きのう", "機能"));
    assertEquals(Arrays.asList("昨日"), h.surfaces("きのう"));
    java.io.StringWriter w = new java.io.StringWriter();
    try
    {
      h.save(w);
      ConversionHistory h2 = new ConversionHistory();
      h2.load(new java.io.StringReader(w.toString()));
      assertEquals(h.bonus("きのう", "昨日"), h2.bonus("きのう", "昨日"));
    }
    catch (java.io.IOException e) { fail(e.toString()); }
  }

  @Test
  public void commit_resolves_n()
  {
    Composer c = new Composer();
    c.type("hon");
    assertEquals("ほん", c.commit());
  }

  @Test
  public void kana()
  {
    assertEquals("カタカナヴ", Kana.to_katakana("かたかなゔ"));
    assertEquals('ガ', Kana.next_variant('カ'));
    assertEquals(0, Kana.next_variant('ん'));
  }
}
