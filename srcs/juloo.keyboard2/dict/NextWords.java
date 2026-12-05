package juloo.keyboard2.dict;

import android.content.Context;
import android.os.Handler;
import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import juloo.keyboard2.suggestions.WordSearch;

/** Which words and emojis the user types after which words, to predict the
    next one. Remembers what follows the last word (bigrams) and the last two
    words (trigrams). The beginning of a sentence counts as a word, [START].
    Stored in a private file like [UserHistory]. Must be used from the main
    thread. */
public final class NextWords extends LearnedStore
{
  public static final NextWords EMPTY = new NextWords();

  /** The token for the beginning of a sentence or of the text. Can't be
      confused with a word or an emoji. */
  public static final String START = "<s>";
  /** Number of words before the cursor used for predicting. */
  public static final int CONTEXT_SIZE = 2;
  /** The least used pairs are forgotten above this number. */
  static final int MAX_ENTRIES = 20000;
  static final int MAX_COUNT = 1000;
  /** What follows two words is a better prediction than what follows one. */
  static final int TRIGRAM_WEIGHT = 3;
  static final String FILE_NAME = "learned_next_words.txt";

  static final class Entry
  {
    String word;
    int count;
    /** Increasing number, the higher the more recent. */
    long last_use;
    Entry(String w, int c, long l) { word = w; count = c; last_use = l; }
  }

  /** A possible next word. */
  public static final class Prediction
  {
    /** As it should be inserted. */
    public final String word;
    /** Higher is better, comparable between predictions for the same context. */
    public final int score;
    /** Highest number of times it followed the context. */
    public final int count;
    final long last_use;
    Prediction(String w, int s, int c, long l)
    { word = w; score = s; count = c; last_use = l; }
  }

  /** Indexed by the context: one normalized token or two separated by a
      space, then by the normalized next word. */
  final HashMap<String, HashMap<String, Entry>> _contexts =
    new HashMap<String, HashMap<String, Entry>>();
  int _size = 0;
  long _clock = 0;

  NextWords() { super(); }

  /** Not stored, for testing. */
  public static NextWords in_memory()
  {
    NextWords n = new NextWords();
    n._loaded = true;
    return n;
  }

  /** The instance used by the keyboard, if it's running. */
  static NextWords _running = null;

  public NextWords(Context ctx, Handler handler)
  {
    super(ctx, handler, FILE_NAME);
    _running = this;
  }

  /** Called from the settings, which runs in the same process as the
      keyboard. */
  public static void forget_all(Context ctx)
  {
    if (_running != null)
      _running.forget_all();
    else
      ctx.deleteFile(FILE_NAME);
  }

  @Override
  public void stop()
  {
    super.stop();
    if (_running == this)
      _running = null;
  }

  /** The tokens before the end of [before], the oldest first, normalized. At
      most [CONTEXT_SIZE]. Punctuation that doesn't end a sentence is skipped.
      [before] should start with a newline if it's the beginning of the text,
      otherwise it's not known whether a sentence starts there. Empty if
      nothing usable is found, for example a number. */
  public static List<String> context(CharSequence before)
  {
    List<String> tokens = new ArrayList<String>();
    if (before == null)
      return tokens;
    int i = before.length();
    while (tokens.size() < CONTEXT_SIZE && i > 0)
    {
      int c = Character.codePointBefore(before, i);
      if (is_sentence_end(c))
      {
        tokens.add(0, START);
        break;
      }
      if (Character.isWhitespace(c) || Character.isSpaceChar(c))
      {
        i -= Character.charCount(c);
        continue;
      }
      if (is_word_char(c))
      {
        int end = i;
        while (i > 0)
        {
          int p = Character.codePointBefore(before, i);
          if (!is_word_char(p) && p != '-')
            break;
          i -= Character.charCount(p);
        }
        String w = before.subSequence(i, end).toString();
        if (!UserHistory.is_learnable(w))
          break; // Numbers, etc.
        tokens.add(0, WordSearch.normalize(w));
        continue;
      }
      if (is_emoji_char(c))
      {
        int start = last_grapheme_start(before, i);
        tokens.add(0, before.subSequence(start, i).toString());
        i = start;
        continue;
      }
      // Other punctuation, like commas and quotes.
      i -= Character.charCount(c);
    }
    return tokens;
  }

  /** The user typed [word] after [context], as returned by [context()].
      [context] is updated to be the context of the next word. */
  public void learn(List<String> context, String word)
  {
    boolean can_learn = _loaded && is_token(word);
    if (can_learn && context.size() > 0)
    {
      String next = WordSearch.normalize(word);
      int n = context.size();
      add(context.get(n - 1), next, word);
      if (n >= 2)
        add(context.get(n - 2) + " " + context.get(n - 1), next, word);
      if (_size > MAX_ENTRIES)
        forget_least_used();
      schedule_save();
    }
    push(context, can_learn ? WordSearch.normalize(word) : null);
  }

  /** Undo [learn], for example when the word was an autocorrection that was
      not wanted. */
  public void unlearn(List<String> context, String word)
  {
    if (_loaded && is_token(word) && context.size() > 0)
    {
      String next = WordSearch.normalize(word);
      int n = context.size();
      remove(context.get(n - 1), next);
      if (n >= 2)
        remove(context.get(n - 2) + " " + context.get(n - 1), next);
      schedule_save();
    }
    push(context, is_token(word) ? WordSearch.normalize(word) : null);
  }

  /** The words and emojis that followed [context], the best first. Words are as
      they were last typed, not capitalized for the beginning of a sentence. */
  public List<Prediction> predict(List<String> context, int count)
  {
    List<Prediction> r = new ArrayList<Prediction>();
    int n = context.size();
    if (n == 0)
      return r;
    HashMap<String, Prediction> found = new HashMap<String, Prediction>();
    if (n >= 2)
      collect(found, context.get(n - 2) + " " + context.get(n - 1),
          TRIGRAM_WEIGHT);
    collect(found, context.get(n - 1), 1);
    r.addAll(found.values());
    Collections.sort(r, new Comparator<Prediction>()
        {
          public int compare(Prediction a, Prediction b)
          {
            if (a.score != b.score)
              return b.score - a.score;
            return Long.compare(b.last_use, a.last_use);
          }
        });
    return (r.size() > count) ? new ArrayList<Prediction>(r.subList(0, count))
      : r;
  }

  /** Forget [word] after any context. Returns whether it was known. */
  public boolean forget(String word)
  {
    if (!_loaded)
      return false;
    String key = WordSearch.normalize(word);
    boolean found = false;
    Iterator<HashMap<String, Entry>> it = _contexts.values().iterator();
    while (it.hasNext())
    {
      HashMap<String, Entry> m = it.next();
      if (m.remove(key) != null)
      {
        found = true;
        _size--;
        if (m.isEmpty())
          it.remove();
      }
    }
    if (found)
      schedule_save();
    return found;
  }

  /** Whether [s] is a word or an emoji that can be learned. */
  public static boolean is_token(String s)
  {
    return UserHistory.is_learnable(s) || is_emoji(s);
  }

  /** Whether [s] is made of emoji characters only, eg. one emoji. */
  public static boolean is_emoji(String s)
  {
    int len = s.length();
    if (len == 0 || len > 32)
      return false;
    boolean symbol = false;
    for (int i = 0; i < len;)
    {
      int c = s.codePointAt(i);
      if (!is_emoji_char(c))
        return false;
      if (Character.getType(c) == Character.OTHER_SYMBOL)
        symbol = true;
      i += Character.charCount(c);
    }
    return symbol;
  }

  /** Characters that are part of emojis, including the modifiers and the
      joiners. */
  static boolean is_emoji_char(int c)
  {
    switch (c)
    {
      case 0x200D: // Zero width joiner
      case 0xFE0F: // Variation selector
      case 0x20E3: // Keycap
        return true;
    }
    return Character.getType(c) == Character.OTHER_SYMBOL
      || (c >= 0x1F3FB && c <= 0x1F3FF) // Skin tones
      || (c >= 0xE0020 && c <= 0xE007F); // Tags, in flags
  }

  static boolean is_word_char(int c)
  {
    return Character.isLetterOrDigit(c) || c == '\'' || c == '’'
      || Character.getType(c) == Character.NON_SPACING_MARK;
  }

  static boolean is_sentence_end(int c)
  {
    switch (c)
    {
      case '.': case '!': case '?': case '\n': case '…':
      case '。': case '！': case '？': case '¡': case '¿':
        return true;
      default: return false;
    }
  }

  /** The start of the last emoji before [end]. Emojis are sequences of code
      points. */
  static int last_grapheme_start(CharSequence s, int end)
  {
    int start = end - Character.charCount(Character.codePointBefore(s, end));
    try
    {
      BreakIterator it = BreakIterator.getCharacterInstance();
      it.setText(s.toString());
      int b = it.preceding(end);
      if (b != BreakIterator.DONE && b < start)
        start = b;
    }
    catch (Exception _e) {}
    // Extend backward over joined emojis that the iterator didn't group.
    while (start > 0)
    {
      int p = Character.codePointBefore(s, start);
      int c = Character.codePointAt(s, start);
      if (p == 0x200D || c == 0x200D || c == 0xFE0F
          || (c >= 0x1F3FB && c <= 0x1F3FF) || (c >= 0xE0020 && c <= 0xE007F))
        start -= Character.charCount(p);
      else
        break;
    }
    return start;
  }

  static void push(List<String> context, String token)
  {
    if (token == null)
    {
      context.clear();
      return;
    }
    context.add(token);
    while (context.size() > CONTEXT_SIZE)
      context.remove(0);
  }

  void collect(HashMap<String, Prediction> found, String ctx, int weight)
  {
    HashMap<String, Entry> m = _contexts.get(ctx);
    if (m == null)
      return;
    for (Map.Entry<String, Entry> me : m.entrySet())
    {
      Entry e = me.getValue();
      Prediction p = found.get(me.getKey());
      int score = e.count * weight;
      if (p == null)
        found.put(me.getKey(), new Prediction(e.word, score, e.count,
              e.last_use));
      else
        found.put(me.getKey(), new Prediction(p.word, p.score + score,
              Math.max(p.count, e.count), Math.max(p.last_use, e.last_use)));
    }
  }

  void add(String ctx, String key, String word)
  {
    HashMap<String, Entry> m = _contexts.get(ctx);
    if (m == null)
    {
      m = new HashMap<String, Entry>();
      _contexts.put(ctx, m);
    }
    Entry e = m.get(key);
    if (e == null)
    {
      e = new Entry(word, 0, 0);
      m.put(key, e);
      _size++;
    }
    // Same as [UserHistory]: keep the case used most recently, unless the
    // word was written in lower case before.
    if (!(UserHistory.is_lower_case(e.word) && !UserHistory.is_lower_case(word)
          && e.word.equalsIgnoreCase(word)))
      e.word = word;
    e.count = Math.min(e.count + 1, MAX_COUNT);
    e.last_use = ++_clock;
  }

  void remove(String ctx, String key)
  {
    HashMap<String, Entry> m = _contexts.get(ctx);
    if (m == null)
      return;
    Entry e = m.get(key);
    if (e == null)
      return;
    if (--e.count <= 0)
    {
      m.remove(key);
      _size--;
      if (m.isEmpty())
        _contexts.remove(ctx);
    }
  }

  static final class Item
  {
    final String ctx, key;
    final Entry e;
    Item(String c, String k, Entry en) { ctx = c; key = k; e = en; }
  }

  void forget_least_used()
  {
    // Remove the 10% least used, older first.
    List<Item> l = new ArrayList<Item>(_size);
    for (Map.Entry<String, HashMap<String, Entry>> c : _contexts.entrySet())
      for (Map.Entry<String, Entry> e : c.getValue().entrySet())
        l.add(new Item(c.getKey(), e.getKey(), e.getValue()));
    Collections.sort(l, new Comparator<Item>()
        {
          public int compare(Item a, Item b)
          {
            if (a.e.count != b.e.count)
              return a.e.count - b.e.count;
            return Long.compare(a.e.last_use, b.e.last_use);
          }
        });
    int n = l.size() - MAX_ENTRIES * 9 / 10;
    for (int i = 0; i < n; i++)
    {
      Item it = l.get(i);
      HashMap<String, Entry> m = _contexts.get(it.ctx);
      m.remove(it.key);
      if (m.isEmpty())
        _contexts.remove(it.ctx);
    }
    _size = 0;
    for (HashMap<String, Entry> m : _contexts.values())
      _size += m.size();
  }

  @Override
  void clear()
  {
    _contexts.clear();
    _size = 0;
  }

  /** Lines are: count, last use, context, word, separated by tabs. */
  @Override
  void parse(List<String> lines)
  {
    for (String line : lines)
    {
      String[] p = line.split("\t", 4);
      if (p.length != 4)
        continue;
      try
      {
        int count = Integer.parseInt(p[0]);
        long last_use = Long.parseLong(p[1]);
        if (count <= 0 || p[2].isEmpty() || !is_token(p[3]))
          continue;
        HashMap<String, Entry> m = _contexts.get(p[2]);
        if (m == null)
        {
          m = new HashMap<String, Entry>();
          _contexts.put(p[2], m);
        }
        if (m.put(WordSearch.normalize(p[3]),
              new Entry(p[3], Math.min(count, MAX_COUNT), last_use)) == null)
          _size++;
        _clock = Math.max(_clock, last_use);
      }
      catch (NumberFormatException _e) {}
    }
  }

  @Override
  void serialize(StringBuilder b)
  {
    for (Map.Entry<String, HashMap<String, Entry>> c : _contexts.entrySet())
      for (Entry e : c.getValue().values())
        b.append(e.count).append('\t').append(e.last_use).append('\t')
          .append(c.getKey()).append('\t').append(e.word).append('\n');
  }
}
