package juloo.keyboard2;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import juloo.keyboard2.dict.NextWords;
import org.junit.Test;
import static org.junit.Assert.*;

public class NextWordsTest
{
  public NextWordsTest() {}

  static List<String> words(List<NextWords.Prediction> ps)
  {
    List<String> r = new ArrayList<String>();
    for (NextWords.Prediction p : ps)
      r.add(p.word);
    return r;
  }

  /** Learn every word of [text] like typing it. */
  static void type(NextWords n, String before, String text)
  {
    for (String w : text.split(" "))
    {
      n.learn(NextWords.context(before), w);
      before = before + w + " ";
    }
  }

  static List<String> predict(NextWords n, String before)
  {
    return words(n.predict(NextWords.context(before), 5));
  }

  @Test
  public void context()
  {
    assertEquals(Arrays.asList("good", "morning"),
        NextWords.context("Hi. Good morning "));
    assertEquals(Arrays.asList("<s>", "good"), NextWords.context("Hi. Good "));
    assertEquals(Arrays.asList("<s>"), NextWords.context("Hi! "));
    assertEquals(Arrays.asList("<s>"), NextWords.context("\n"));
    assertEquals(Arrays.asList("<s>", "hello"), NextWords.context("\nhello "));
    // The beginning of the text is not known.
    assertEquals(Arrays.asList("hello"), NextWords.context("hello "));
    assertEquals(Arrays.asList(), NextWords.context(""));
    assertEquals(Arrays.asList(), NextWords.context(null));
    // Commas are skipped.
    assertEquals(Arrays.asList("yes", "but"), NextWords.context("yes, but "));
    // Hyphens and apostrophes
    assertEquals(Arrays.asList("well-known", "don't"),
        NextWords.context("a well-known don't "));
    // Numbers stop the context.
    assertEquals(Arrays.asList(), NextWords.context("at 5 "));
    assertEquals(Arrays.asList("minutes"), NextWords.context("5 minutes "));
    // Emojis
    assertEquals(Arrays.asList("lol", "😂"), NextWords.context("lol 😂 "));
    assertEquals(Arrays.asList("😂", "😂"), NextWords.context("😂😂"));
    assertEquals(Arrays.asList("love", "👍🏽"), NextWords.context("love 👍🏽"));
    // Diacritics and case are normalized.
    assertEquals(Arrays.asList("ete"), NextWords.context("Été "));
  }

  @Test
  public void is_emoji()
  {
    assertTrue(NextWords.is_emoji("😂"));
    assertTrue(NextWords.is_emoji("❤️"));
    assertTrue(NextWords.is_emoji("👍🏽"));
    assertTrue(NextWords.is_emoji("👨‍👩‍👧"));
    assertTrue(NextWords.is_emoji("🇫🇷"));
    assertFalse(NextWords.is_emoji("a"));
    assertFalse(NextWords.is_emoji(":)"));
    assertFalse(NextWords.is_emoji(""));
    assertFalse(NextWords.is_emoji("😂a"));
  }

  @Test
  public void predicts_most_frequent()
  {
    NextWords n = NextWords.in_memory();
    type(n, "", "good morning");
    type(n, "", "good morning");
    type(n, "", "good night");
    assertEquals(Arrays.asList("morning", "night"), predict(n, "so good "));
    assertEquals(Arrays.asList(), predict(n, "bad "));
  }

  @Test
  public void trigrams_first()
  {
    NextWords n = NextWords.in_memory();
    type(n, "", "i am here");
    type(n, "", "you are here");
    type(n, "", "we are there");
    type(n, "", "they are there");
    // Bigram "are": there 2, here 1. Trigram "you are": here 1.
    assertEquals(Arrays.asList("there", "here"), predict(n, "they are "));
    assertEquals(Arrays.asList("here", "there"), predict(n, "you are "));
  }

  @Test
  public void sentence_start()
  {
    NextWords n = NextWords.in_memory();
    type(n, "Bye. ", "Thanks");
    assertEquals(Arrays.asList("Thanks"), predict(n, "Ok. "));
    assertEquals(Arrays.asList("Thanks"), predict(n, "\n"));
  }

  @Test
  public void emojis()
  {
    NextWords n = NextWords.in_memory();
    n.learn(NextWords.context("so funny "), "😂");
    n.learn(NextWords.context("so funny "), "😂");
    assertEquals(Arrays.asList("😂"), predict(n, "funny "));
    // What follows an emoji
    n.learn(NextWords.context("😂 "), "lol");
    assertEquals(Arrays.asList("lol"), predict(n, "haha 😂 "));
  }

  @Test
  public void keeps_lower_case()
  {
    NextWords n = NextWords.in_memory();
    type(n, "", "hello world");
    type(n, "", "hello World");
    assertEquals(Arrays.asList("world"), predict(n, "hello "));
  }

  @Test
  public void unlearn_and_forget()
  {
    NextWords n = NextWords.in_memory();
    n.learn(NextWords.context("the "), "cat");
    n.unlearn(NextWords.context("the "), "cat");
    assertEquals(Arrays.asList(), predict(n, "the "));
    type(n, "", "the dog");
    type(n, "", "a dog");
    assertTrue(n.forget("Dog"));
    assertFalse(n.forget("dog"));
    assertEquals(Arrays.asList(), predict(n, "the "));
    assertEquals(Arrays.asList(), predict(n, "a "));
  }

  @Test
  public void empty_does_not_learn()
  {
    NextWords.EMPTY.learn(NextWords.context("hello "), "world");
    assertEquals(Arrays.asList(), predict(NextWords.EMPTY, "hello "));
  }

  @Test
  public void learn_updates_context()
  {
    NextWords n = NextWords.in_memory();
    // Like a suggestion containing a space.
    List<String> ctx = NextWords.context("\n");
    n.learn(ctx, "New");
    n.learn(ctx, "York");
    assertEquals(Arrays.asList("new", "york"), ctx);
    assertEquals(Arrays.asList("York"), predict(n, "new "));
  }
}
