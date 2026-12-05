package juloo.keyboard2;

import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.*;

public class CurrentlyTypedWordTest
{
  CurrentlyTypedWord w;

  public CurrentlyTypedWordTest() {}

  @Before
  public void setup()
  {
    w = new CurrentlyTypedWord(null, (_w) -> {});
    w._enabled = true;
  }

  /** The editor contains [before|after]. */
  void set_text(String before, String after)
  {
    w._cursor = before.length();
    w.set_current_word(before, after);
  }

  void check(String expected_word, int expected_cursor_relative)
  {
    assertEquals(expected_word, w.get());
    assertEquals(expected_cursor_relative, w.cursor_relative());
  }

  @Test
  public void typing()
  {
    w.typed("a");
    w.typed("b");
    check("ab", 0);
    w.typed(" ");
    check("", 0);
    w.typed("cd ef");
    check("ef", 0);
    w.remove_surrounding_text(1, 0);
    check("e", 0);
  }

  @Test
  public void typing_in_the_middle()
  {
    set_text("one hel", "lo two");
    check("hello", -2);
    w.typed("p");
    check("helplo", -2);
  }

  @Test
  public void split_word()
  {
    set_text("hello", "world");
    w.typed(" ");
    check("world", -5);
    w.typed("a");
    w.typed("b");
    check("abworld", -5);
  }

  @Test
  public void hyphen()
  {
    w.typed("что");
    w.typed("-");
    check("что-", 0);
    w.typed("нибудь");
    check("что-нибудь", 0);
    w.typed(" - a");
    check("a", 0);
    w.typed(" -b");
    check("b", 0);
    set_text("one что", "-нибудь two");
    check("что-нибудь", -7);
    set_text("one что", "- two");
    check("что", 0);
    set_text("well-kn", "own");
    check("well-known", -3);
  }

  /** The sequence of calls made when a suggestion is entered. */
  @Test
  public void replace_in_the_middle()
  {
    set_text("hel", "lo");
    w.remove_surrounding_text(3, 2);
    check("", 0);
    w.typed("help ");
    check("", 0);
    w.typed("m");
    w.typed("e");
    check("me", 0);
  }

  @Test
  public void char_after()
  {
    set_text("hel", "lo, two");
    assertEquals(',', w.char_after());
    set_text("hel", "");
    assertEquals('\0', w.char_after());
    set_text("hel", " two");
    assertEquals(' ', w.char_after());
    w.typed("p");
    assertEquals(' ', w.char_after());
  }

  @Test
  public void text_before()
  {
    // Short text, it's the beginning.
    set_text("hello wor", "");
    assertEquals("\nhello ", w.text_before());
    assertEquals("\nhello wor", w.text_before_cursor());
    w.typed("ld");
    w.typed(" ");
    assertEquals("\nhello world ", w.text_before());
    w.typed("ab");
    assertEquals("\nhello world ", w.text_before());
    // Removing the space before the word.
    w.remove_surrounding_text(3, 0);
    check("", 0);
    assertEquals("\nhello world", w.text_before());
    w.typed(".");
    assertEquals("\nhello world.", w.text_before());
    // Not known
    w.set_current_word(null, null);
    assertEquals("", w.text_before());
    w.typed("one two ");
    assertEquals("one two ", w.text_before());
    // Limited length
    for (int i = 0; i < 20; i++)
      w.typed("word ");
    assertEquals(CurrentlyTypedWord.TEXT_BEFORE_LENGTH, w.text_before().length());
    assertTrue(w.text_before().endsWith("word word "));
  }
}
