package juloo.keyboard2.dict;

import android.content.Context;
import android.os.Handler;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import juloo.keyboard2.suggestions.WordSearch;

/** Words typed by the user and how many times. Words that are used often are
    suggested first and the words that are not in the dictionary are suggested
    once they have been typed [KNOWN_COUNT] times. Stored in a private file,
    which is not available until the device is unlocked. Must be used from the
    main thread. */
public final class UserHistory extends LearnedStore
{
  public static final UserHistory EMPTY = new UserHistory();

  /** Number of times a word must be typed before it's treated as a known
      word. */
  public static final int KNOWN_COUNT = 2;
  /** The least used words are forgotten above this number of words. */
  static final int MAX_WORDS = 4000;
  static final int MAX_COUNT = 1000;
  static final String FILE_NAME = "learned_words.txt";

  static final class Entry
  {
    String word;
    int count;
    /** Increasing number, the higher the more recent. */
    long last_use;
    Entry(String w, int c, long l) { word = w; count = c; last_use = l; }
  }

  /** Indexed by [WordSearch.normalize]. */
  final TreeMap<String, Entry> _words = new TreeMap<String, Entry>();
  long _clock = 0;

  UserHistory() { super(); }

  /** Not stored, for testing. */
  public static UserHistory in_memory()
  {
    UserHistory h = new UserHistory();
    h._loaded = true;
    return h;
  }

  /** The instance used by the keyboard, if it's running. */
  static UserHistory _running = null;

  public UserHistory(Context ctx, Handler handler)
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

  /** The word as it should be suggested if it was typed enough times, otherwise
      [null]. [normalized] is the result of [WordSearch.normalize]. */
  public String find(String normalized)
  {
    Entry e = _words.get(normalized);
    return (e != null && e.count >= KNOWN_COUNT) ? e.word : null;
  }

  /** The words starting with [normalized], not equal to it, that were typed
      enough times. The most used first. */
  public List<String> suffixes(String normalized, int count)
  {
    List<Entry> found = new ArrayList<Entry>();
    for (Map.Entry<String, Entry> e :
        _words.tailMap(normalized, false).entrySet())
    {
      if (!e.getKey().startsWith(normalized))
        break;
      if (e.getValue().count >= KNOWN_COUNT)
        found.add(e.getValue());
    }
    Collections.sort(found, new Comparator<Entry>()
        {
          public int compare(Entry a, Entry b) { return b.count - a.count; }
        });
    List<String> r = new ArrayList<String>();
    for (int i = 0; i < found.size() && i < count; i++)
      r.add(found.get(i).word);
    return r;
  }

  /** Number of times the word was used, ignoring the case and the
      diacritics. */
  public int count(String word)
  {
    Entry e = _words.get(WordSearch.normalize(word));
    return (e == null) ? 0 : e.count;
  }

  /** The user typed [word] or chose it. */
  public void learn(String word)
  {
    if (!_loaded || !is_learnable(word))
      return;
    String key = WordSearch.normalize(word);
    Entry e = _words.get(key);
    if (e == null)
    {
      e = new Entry(word, 0, 0);
      _words.put(key, e);
    }
    // Keep the case used most recently, unless the word was written in lower
    // case before. Words are capitalized at the beginning of sentences.
    if (!(is_lower_case(e.word) && !is_lower_case(word)
          && e.word.equalsIgnoreCase(word)))
      e.word = word;
    e.count = Math.min(e.count + 1, MAX_COUNT);
    e.last_use = ++_clock;
    if (_words.size() > MAX_WORDS)
      forget_least_used();
    schedule_save();
  }

  /** The word was entered by mistake, for example an autocorrection that was
      undone. */
  public void unlearn(String word)
  {
    if (!_loaded)
      return;
    String key = WordSearch.normalize(word);
    Entry e = _words.get(key);
    if (e == null)
      return;
    if (--e.count <= 0)
      _words.remove(key);
    schedule_save();
  }

  /** Forget a word completely. Returns whether the word was known. */
  public boolean forget(String word)
  {
    if (!_loaded || _words.remove(WordSearch.normalize(word)) == null)
      return false;
    schedule_save();
    return true;
  }

  @Override
  void clear()
  {
    _words.clear();
  }

  /** Whether a word should be remembered. Excludes numbers, URLs, etc.. */
  public static boolean is_learnable(String word)
  {
    int len = word.length();
    if (len < 2 || len > 30)
      return false;
    boolean letters = false;
    for (int i = 0; i < len; i++)
    {
      char c = word.charAt(i);
      if (Character.isLetter(c))
        letters = true;
      else if (c != '-' && c != '\'' && c != '’'
          && Character.getType(c) != Character.NON_SPACING_MARK)
        return false;
    }
    return letters;
  }

  static boolean is_lower_case(String w)
  {
    return w.equals(w.toLowerCase());
  }

  void forget_least_used()
  {
    // Remove the 10% least used, older words first.
    List<Map.Entry<String, Entry>> l =
      new ArrayList<Map.Entry<String, Entry>>(_words.entrySet());
    Collections.sort(l, new Comparator<Map.Entry<String, Entry>>()
        {
          public int compare(Map.Entry<String, Entry> a, Map.Entry<String, Entry> b)
          {
            Entry x = a.getValue(), y = b.getValue();
            if (x.count != y.count)
              return x.count - y.count;
            return Long.compare(x.last_use, y.last_use);
          }
        });
    int n = l.size() - MAX_WORDS * 9 / 10;
    List<String> keys = new ArrayList<String>();
    for (int i = 0; i < n; i++)
      keys.add(l.get(i).getKey());
    for (String k : keys)
      _words.remove(k);
  }

  @Override
  void parse(List<String> lines)
  {
    for (String line : lines)
    {
      String[] p = line.split("\t", 3);
      if (p.length != 3)
        continue;
      try
      {
        int count = Integer.parseInt(p[0]);
        long last_use = Long.parseLong(p[1]);
        if (count <= 0 || !is_learnable(p[2]))
          continue;
        _words.put(WordSearch.normalize(p[2]),
            new Entry(p[2], Math.min(count, MAX_COUNT), last_use));
        _clock = Math.max(_clock, last_use);
      }
      catch (NumberFormatException _e) {}
    }
  }

  @Override
  void serialize(StringBuilder b)
  {
    for (Entry e : _words.values())
      b.append(e.count).append('\t').append(e.last_use).append('\t')
        .append(e.word).append('\n');
  }
}
