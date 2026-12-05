package juloo.keyboard2.suggestions;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import juloo.cdict.Cdict;
import juloo.keyboard2.ComposeKey;
import juloo.keyboard2.ComposeKeyData;
import juloo.keyboard2.dict.NextWords;
import juloo.keyboard2.dict.PersonalWords;
import juloo.keyboard2.dict.UserHistory;

/** Find and rank the suggestions for a word. */
public final class WordSearch
{
  /** Suggestions, best first. Doesn't contain duplicates. The first suggestion
      is the typed word if [known] is [true]. */
  public final List<String> results;
  /** Whether the typed word is in the dictionary or in the personal words. */
  public final boolean known;
  /** Whether the typed word is the beginning of a known word. */
  public final boolean is_prefix;

  /** Scores are on the same scale as in [srcs/jni/corrections.c]: The
      frequency of the word, weighted, minus the distance with the query. */
  static final int FREQ_WEIGHT = 10;
  static final int COMPLETION_COST = 35;
  static final int COMPLETION_LETTER_COST = 6;
  static final int COMPLETION_MAX_LETTERS = 8;
  static final int COMPLETION_NAME_COST = 15;
  static final int PERSONAL_WORD_FREQ = 13;
  /** Cost of a missing space. High enough to not hide the other corrections. */
  static final int SPLIT_COST = 100;
  /** Words of one or two letters are common in dictionaries but most of them are
      abbreviations. */
  static final int SPLIT_SHORT_WORD_MIN_FREQ = 11;
  /** Bonus for the words that the user typed before, for each doubling of the
      number of times. */
  static final int HISTORY_BONUS = 10;
  static final int HISTORY_MAX_BONUS = 50;
  /** Bonus for the words that the user typed after the same words before, for
      each doubling of the prediction score. */
  static final int CONTEXT_BONUS = 12;
  static final int CONTEXT_MAX_BONUS = 60;
  static final int MAX_BONUS = HISTORY_MAX_BONUS + CONTEXT_MAX_BONUS;
  /** Number of words queried from the dictionary before ranking. */
  static final int QUERY_COUNT = 8;

  WordSearch(List<String> r, boolean k, boolean p)
  { results = r; known = k; is_prefix = p; }

  public static WordSearch search(Cdict dict, PersonalWords personal,
      KeyNeighbors neighbors, String word, int count)
  {
    return search(dict, personal, UserHistory.EMPTY, neighbors, word, count);
  }

  public static WordSearch search(Cdict dict, PersonalWords personal,
      UserHistory history, KeyNeighbors neighbors, String word, int count)
  {
    return search(dict, personal, history,
        Collections.<String, NextWords.Prediction>emptyMap(), neighbors, word,
        count);
  }

  /** [followers] are the words likely to follow the previous words, indexed by
      [normalize]. They are ranked higher. */
  public static WordSearch search(Cdict dict, PersonalWords personal,
      UserHistory history, Map<String, NextWords.Prediction> followers,
      KeyNeighbors neighbors, String word, int count)
  {
    String query = normalize(word);
    int query_len = query.length();
    Ranking ranking = new Ranking(word, history, followers);
    // The word as it was typed, diacritics included, takes precedence over the
    // words that differ by diacritics only.
    Cdict.Result r_exact = dict.find(word.toLowerCase(Locale.ROOT));
    Cdict.Result r = dict.find(query);
    // Names are present in the dictionary with a capital letter only.
    Cdict.Result r_name = dict.find(capitalize(query));
    String personal_word = personal.find(query);
    // Words that are not in the dictionary but the user typed several times.
    if (personal_word == null)
      personal_word = history.find(query);
    boolean found = r_exact.found || r.found;
    // Do not change the case of personal words, these might have been added at
    // the beginning of a sentence.
    if (personal_word != null)
      ranking.add(personal_word.equalsIgnoreCase(word) ? word : personal_word,
          Integer.MAX_VALUE);
    if (r_exact.found)
      ranking.add(dict.word(r_exact.index), Integer.MAX_VALUE - 1);
    if (r.found)
      ranking.add(dict.word(r.index), r_exact.found ?
          dict.freq(r.index) * FREQ_WEIGHT : Integer.MAX_VALUE - 1);
    if (r_name.found)
      ranking.add(dict.word(r_name.index), found ?
          dict.freq(r_name.index) * FREQ_WEIGHT : Integer.MAX_VALUE - 1);
    // Words starting with the query
    List<String> personal_suffixes = personal.suffixes(query, QUERY_COUNT);
    personal_suffixes.addAll(history.suffixes(query, QUERY_COUNT));
    for (String w : personal_suffixes)
      ranking.add(w, completion_score(PERSONAL_WORD_FREQ, w, query_len));
    // Words that usually follow the previous words might not be among the
    // most frequent completions.
    for (Map.Entry<String, NextWords.Prediction> f : followers.entrySet())
      if (f.getKey().length() > query_len && f.getKey().startsWith(query))
        ranking.add(f.getValue().word,
            completion_score(PERSONAL_WORD_FREQ, f.getValue().word, query_len));
    int[] suffixes = dict.suffixes(r, QUERY_COUNT);
    int[] name_suffixes = dict.suffixes(r_name, QUERY_COUNT);
    add_completions(ranking, dict, suffixes, query_len);
    add_completions(ranking, dict, name_suffixes, query_len);
    // Words that are similar to the query
    if (!has_digit(query))
    {
      Corrections c = Corrections.find(dict, word.toLowerCase(Locale.ROOT),
          neighbors, QUERY_COUNT);
      for (int i = 0; i < c.indexes.length; i++)
        ranking.add(dict.word(c.indexes[i]),
            dict.freq(c.indexes[i]) * FREQ_WEIGHT - c.costs[i]);
    }
    boolean known = found || r_name.found || personal_word != null;
    boolean is_prefix = suffixes.length > 0 || name_suffixes.length > 0
      || personal_suffixes.size() > 0;
    if (!known && !is_prefix && !has_digit(query))
      add_split(ranking, dict, query);
    return new WordSearch(ranking.best(count), known, is_prefix);
  }

  /** Find two words that were typed without a space in between. */
  static void add_split(Ranking ranking, Cdict dict, String query)
  {
    String best = null;
    int best_score = Integer.MIN_VALUE;
    for (int i = 1; i < query.length(); i++)
    {
      Cdict.Result left = dict.find(query.substring(0, i));
      if (!left.found)
        continue;
      Cdict.Result right = dict.find(query.substring(i));
      if (!right.found)
        continue;
      int lf = dict.freq(left.index);
      int rf = dict.freq(right.index);
      if ((i <= 2 && lf < SPLIT_SHORT_WORD_MIN_FREQ)
          || (query.length() - i <= 2 && rf < SPLIT_SHORT_WORD_MIN_FREQ))
        continue;
      // The sum is for choosing between several splits.
      int score = Math.min(lf, rf) * FREQ_WEIGHT - SPLIT_COST + (lf + rf) / 4;
      if (score <= best_score)
        continue;
      best_score = score;
      Cdict.Result hyphen =
        dict.find(query.substring(0, i) + "-" + query.substring(i));
      best = hyphen.found ? dict.word(hyphen.index) :
        dict.word(left.index) + " " + dict.word(right.index);
    }
    if (best != null)
      ranking.add(best, best_score);
  }

  static void add_completions(Ranking ranking, Cdict dict, int[] words,
      int query_len)
  {
    for (int i : words)
    {
      String w = dict.word(i);
      ranking.add(w, completion_score(dict.freq(i), w, query_len));
    }
  }

  static int completion_score(int freq, String w, int query_len)
  {
    int added = Math.max(0,
        Math.min(w.length() - query_len, COMPLETION_MAX_LETTERS));
    return freq * FREQ_WEIGHT - COMPLETION_COST
      - added * COMPLETION_LETTER_COST
      - (Character.isUpperCase(w.codePointAt(0)) ? COMPLETION_NAME_COST : 0);
  }

  /** Apply the same substitutions that were used when building the
      dictionaries to find word aliases. This catches missing diacritics for
      example. */
  public static String normalize(String w)
  {
    StringBuilder b = new StringBuilder(w.toLowerCase(Locale.ROOT));
    int len = b.length();
    for (int i = 0; i < len; i++)
      b.setCharAt(i, normalize(b.charAt(i)));
    return b.toString();
  }

  static char normalize(char c)
  {
    char r = ComposeKey.transform_char(ComposeKeyData.substitutions, c);
    return (r == 0) ? c : r;
  }

  /** Write the suggestion [s] in the same case as the typed word. */
  static String match_case(String s, String typed)
  {
    int first = typed.codePointAt(0);
    if (!Character.isUpperCase(first))
      return s;
    int first_len = Character.charCount(first);
    String rest = typed.substring(first_len);
    // Single letter words are not considered to be all caps.
    if (rest.length() > 0 && rest.equals(rest.toUpperCase(Locale.ROOT))
        && !rest.equals(rest.toLowerCase(Locale.ROOT)))
      return s.toUpperCase(Locale.ROOT);
    return capitalize(s);
  }

  static String capitalize(String s)
  {
    int i = s.offsetByCodePoints(0, 1);
    return s.substring(0, i).toUpperCase(Locale.ROOT) + s.substring(i);
  }

  /** Grows with the logarithm of the number of uses. */
  static int history_bonus(int count)
  {
    if (count <= 0)
      return 0;
    int bits = 32 - Integer.numberOfLeadingZeros(count);
    return Math.min(bits * HISTORY_BONUS, HISTORY_MAX_BONUS);
  }

  /** Grows with the logarithm of the prediction score. */
  static int context_bonus(NextWords.Prediction p)
  {
    if (p == null || p.score <= 0)
      return 0;
    int bits = 32 - Integer.numberOfLeadingZeros(p.score);
    return Math.min(bits * CONTEXT_BONUS, CONTEXT_MAX_BONUS);
  }

  static boolean has_digit(String w)
  {
    for (int i = 0; i < w.length(); i++)
      if (Character.isDigit(w.charAt(i)))
        return true;
    return false;
  }

  /** Words sorted by decreasing score, in the same case as the typed word. */
  static final class Ranking
  {
    final List<String> _words = new ArrayList<String>();
    final List<Integer> _scores = new ArrayList<Integer>();
    final String _typed;
    final UserHistory _history;
    final Map<String, NextWords.Prediction> _followers;

    Ranking(String typed) { this(typed, UserHistory.EMPTY); }

    Ranking(String typed, UserHistory history)
    {
      this(typed, history,
          Collections.<String, NextWords.Prediction>emptyMap());
    }

    Ranking(String typed, UserHistory history,
        Map<String, NextWords.Prediction> followers)
    { _typed = typed; _history = history; _followers = followers; }

    /** Keep the highest score if the word was already added. */
    public void add(String word, int score)
    {
      // The exact matches have the highest scores and must not overflow.
      if (score < Integer.MAX_VALUE - MAX_BONUS)
      {
        score += history_bonus(_history.count(word));
        if (!_followers.isEmpty())
          score += context_bonus(_followers.get(normalize(word)));
      }
      word = match_case(word, _typed);
      int prev = _words.indexOf(word);
      if (prev >= 0)
      {
        if (_scores.get(prev) >= score)
          return;
        _words.remove(prev);
        _scores.remove(prev);
      }
      int i = 0;
      while (i < _words.size() && _scores.get(i) >= score)
        i++;
      _words.add(i, word);
      _scores.add(i, score);
    }

    public List<String> best(int count)
    {
      return new ArrayList<String>(
          _words.subList(0, Math.min(count, _words.size())));
    }
  }
}
