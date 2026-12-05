package juloo.keyboard2;

import java.util.Arrays;
import juloo.keyboard2.dict.UserHistory;
import juloo.keyboard2.suggestions.WordSearch;
import org.junit.Test;
import static org.junit.Assert.*;

public class UserHistoryTest
{
  public UserHistoryTest() {}

  @Test
  public void known_after_typed_twice()
  {
    UserHistory h = UserHistory.in_memory();
    h.learn("кринж");
    assertNull(h.find(WordSearch.normalize("кринж")));
    h.learn("кринж");
    assertEquals("кринж", h.find(WordSearch.normalize("кринж")));
    assertEquals(2, h.count("Кринж"));
  }

  @Test
  public void empty_does_not_learn()
  {
    UserHistory.EMPTY.learn("abc");
    UserHistory.EMPTY.learn("abc");
    assertNull(UserHistory.EMPTY.find(WordSearch.normalize("abc")));
  }

  @Test
  public void suffixes_most_used_first()
  {
    UserHistory h = UserHistory.in_memory();
    for (int i = 0; i < 2; i++) h.learn("кринжовый");
    for (int i = 0; i < 5; i++) h.learn("кринжатина");
    h.learn("кринжик"); // Typed once, not suggested
    assertEquals(Arrays.asList("кринжатина", "кринжовый"), h.suffixes(WordSearch.normalize("кринж"), 5));
  }

  @Test
  public void keeps_lower_case()
  {
    UserHistory h = UserHistory.in_memory();
    h.learn("кринж");
    h.learn("Кринж"); // Beginning of a sentence
    assertEquals("кринж", h.find(WordSearch.normalize("кринж")));
    UserHistory h2 = UserHistory.in_memory();
    h2.learn("Хабр");
    h2.learn("Хабр");
    assertEquals("Хабр", h2.find(WordSearch.normalize("хабр")));
  }

  @Test
  public void unlearn_and_forget()
  {
    UserHistory h = UserHistory.in_memory();
    h.learn("abcd"); h.learn("abcd"); h.unlearn("abcd");
    assertNull(h.find(WordSearch.normalize("abcd")));
    h.learn("abcd");
    assertTrue(h.forget("abcd"));
    assertEquals(0, h.count("abcd"));
    assertFalse(h.forget("abcd"));
  }

  @Test
  public void learnable()
  {
    assertTrue(UserHistory.is_learnable("что-то"));
    assertTrue(UserHistory.is_learnable("don't"));
    assertFalse(UserHistory.is_learnable("a"));
    assertFalse(UserHistory.is_learnable("123"));
    assertFalse(UserHistory.is_learnable("abc1"));
    assertFalse(UserHistory.is_learnable("http://x"));
    assertFalse(UserHistory.is_learnable("a@b.c"));
  }
}
