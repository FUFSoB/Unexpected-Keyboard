package juloo.keyboard2.suggestions;

import java.util.ArrayList;
import java.util.List;
import juloo.cdict.Cdict;
import juloo.keyboard2.Config;
import juloo.keyboard2.EmojiUsage;
import juloo.keyboard2.dict.PersonalDictionary;
import juloo.keyboard2.dict.UserHistory;

/** Keep track of the word being typed and provide suggestions for
    [CandidatesView]. */
public final class Suggestions
{
  Callback _callback;
  Config _config;
  PersonalDictionary _personal;
  UserHistory _history;
  boolean _enabled;

  /** Current suggestions. The best suggestion is at index [0]. Elements are
      [null] when there are less than [MAX_COUNT] suggestions. The last element
      might be the label for adding the current word to the personal dictionary,
      see [word_to_add()]. */
  public String[] suggestions = new String[MAX_COUNT];
  /** Number of suggestions at the beginning of the [suggestions] array that
      are words. */
  public int count = 0;
  public String emoji_suggestion = null;
  /** Number of suggestions in [suggestions]. */
  public static final int MAX_COUNT = 3;
  /** More words, after the ones in [suggestions], shown when there's space or
      by scrolling. */
  public final List<String> more = new ArrayList<String>();
  public static final int MAX_MORE = 12;

  /** Unknown word that can be added to the personal dictionary. [null] if the
      current word is known or might be incomplete. */
  String _unknown_word = null;
  ClipboardSuggestion _clipboard = null;
  /** The clipboard suggestion shown in place of the first suggestion when no
      word is typed or [null]. */
  String _clipboard_label = null;
  boolean _safe_correction = false;
  static final String ADD_WORD_PREFIX = "+ ";

  /** Number of emoji suggestions considered when choosing the most used. */
  static final int EMOJI_QUERY_COUNT = 24;

  public Suggestions(Callback c, Config conf, PersonalDictionary personal,
      UserHistory history)
  {
    _callback = c;
    _config = conf;
    _personal = personal;
    _history = history;
  }

  public void started()
  {
    _enabled = _config.suggestions_enabled
      && _config.editor_config.should_show_candidates_view;
    clear();
    if (_enabled)
      _personal.start();
    if (_enabled && _config.learn_words)
      _history.start();
  }

  /** Whether the words typed in the current editor should be remembered. Not
      in password fields and when the editor asks for it, eg. in private tabs. */
  boolean learning()
  {
    return _enabled && _config.learn_words
      && _config.editor_config.personalized_learning;
  }

  /** The user typed or chose [word]. It might contain spaces. */
  public void learn(String word)
  {
    if (!learning())
      return;
    for (String w : word.split(" "))
      _history.learn(w);
  }

  /** [word] was entered by mistake, for example by autocorrect. */
  public void unlearn(String word)
  {
    if (!learning())
      return;
    for (String w : word.split(" "))
      _history.unlearn(w);
  }

  /** Called when [s] is entered. Returns whether it was the emoji
      suggestion. */
  public boolean emoji_entered(String s)
  {
    if (s == null || !s.equals(emoji_suggestion))
      return false;
    EmojiUsage u = EmojiUsage.get_loaded();
    if (u != null && learning())
      u.used(s);
    return true;
  }

  /** Forget a learned word, for example when the user long presses it. Returns
      whether it was known. */
  public boolean forget(String word)
  {
    return _history.forget(word);
  }

  /** The history that should be used for ranking. */
  UserHistory history()
  {
    return _config.learn_words ? _history : UserHistory.EMPTY;
  }

  public void currently_typed_word(String word)
  {
    currently_typed_word(word, null);
  }

  /** [original] is the word that was typed before being autocorrected into
      [word] or [null]. It's suggested first, to undo the correction. */
  public void currently_typed_word(String word, String original)
  {
    if (!_enabled)
      return;
    clear();
    if (word.length() >= 2 && _config.current_dictionary != null)
      query_suggestions(word);
    if (original != null)
      add_first(original);
    if (_clipboard != null)
    {
      if (word.isEmpty())
        _clipboard_label = _clipboard.label();
      else
        _clipboard.dismiss();
      if (_clipboard_label != null)
        suggestions[0] = _clipboard_label;
    }
    _callback.set_suggestions(this);
  }

  /** Suggest the content of the clipboard when no word is typed. */
  public void set_clipboard(ClipboardSuggestion c)
  {
    _clipboard = c;
  }

  /** If [suggestion] is the clipboard suggestion, return the text to paste and
      stop suggesting it. Otherwise, return [null]. */
  public String clipboard_text(String suggestion)
  {
    if (_clipboard == null || _clipboard_label == null)
      return null;
    String text = _clipboard.text_for(suggestion);
    if (text != null)
      _clipboard.dismiss();
    return text;
  }

  /** Put [word] in front of the other suggestions. */
  void add_first(String word)
  {
    int last = (_unknown_word == null) ? MAX_COUNT : MAX_COUNT - 1;
    List<String> words = new ArrayList<String>();
    words.add(word);
    for (int i = 0; i < count; i++)
      if (!suggestions[i].equals(word))
        words.add(suggestions[i]);
    more.remove(word);
    count = Math.min(words.size(), last);
    for (int i = 0; i < count; i++)
      suggestions[i] = words.get(i);
    // The word that doesn't fit anymore.
    if (words.size() > count)
      more.add(0, words.get(count));
    _safe_correction = false;
  }

  /** Whether there is nothing to show. */
  public boolean is_empty()
  {
    return count == 0 && _unknown_word == null && _clipboard_label == null;
  }

  /** Whether the first suggestion is an other way to write the typed word and
      not the rest of it. It's not the case of abbreviations. */
  public boolean is_safe_correction()
  {
    return _safe_correction;
  }

  /** If [suggestion] is the suggestion for adding a word to the personal
      dictionary, return that word. Otherwise, return [null]. */
  public String word_to_add(String suggestion)
  {
    return (_unknown_word != null
        && suggestion.equals(ADD_WORD_PREFIX + _unknown_word)) ?
      _unknown_word : null;
  }

  public void add_to_personal_dictionary(String word)
  {
    _personal.add(word);
  }

  void clear()
  {
    count = 0;
    for (int i = 0; i < MAX_COUNT; i++)
      suggestions[i] = null;
    emoji_suggestion = null;
    more.clear();
    _unknown_word = null;
    _clipboard_label = null;
    _safe_correction = false;
  }

  void query_suggestions(String word)
  {
    WordSearch s = WordSearch.search(_config.current_dictionary,
        _personal.words(), history(), _config.key_neighbors, word,
        MAX_COUNT + MAX_MORE);
    List<String> results = s.results;
    if (!s.known && !s.is_prefix && can_add(word))
      _unknown_word = word;
    // Completing an abbreviation followed by a period would be wrong but
    // correcting a typo is not.
    _safe_correction = s.known || (!s.is_prefix && word.length() >= 4)
      || (results.size() > 0 && (is_same_word(results.get(0), word)
            || !is_completion(results.get(0), word)));
    count = Math.min(results.size(),
        (_unknown_word == null) ? MAX_COUNT : MAX_COUNT - 1);
    for (int i = 0; i < count; i++)
      suggestions[i] = results.get(i);
    for (int i = count; i < results.size(); i++)
      more.add(results.get(i));
    if (_unknown_word != null)
      suggestions[MAX_COUNT - 1] = ADD_WORD_PREFIX + _unknown_word;
    emoji_suggestion = query_emoji(WordSearch.normalize(word));
  }

  boolean can_add(String word)
  {
    return word.length() >= 3 && !WordSearch.has_digit(word)
      && _config.editor_config.personalized_learning
      && _personal.is_available();
  }

  /** The emoji matching the word or a word that starts with it. When several
      are possible, the one used the most often. */
  String query_emoji(String word)
  {
    Cdict dict = _config.emoji_dictionary;
    // Disable emoji suggestion for short words
    if (dict == null || word.length() < 3)
      return null;
    List<String> candidates = new ArrayList<String>();
    query_emoji(dict, word, candidates);
    // The name of countries are capitalized in some dictionaries.
    query_emoji(dict, WordSearch.capitalize(word), candidates);
    if (candidates.isEmpty())
      return null;
    EmojiUsage usage = EmojiUsage.get_loaded();
    if (usage == null || !_config.learn_words)
      return candidates.get(0);
    return most_used_emoji(candidates, usage);
  }

  /** The first of the most used. */
  static String most_used_emoji(List<String> candidates, EmojiUsage usage)
  {
    String best = candidates.get(0);
    int best_count = usage.count(best);
    for (String e : candidates)
    {
      int c = usage.count(e);
      if (c > best_count)
      {
        best = e;
        best_count = c;
      }
    }
    return best;
  }

  /** Whether words differ only by the case, the diacritics or by 'ё', which is
      often written 'е'. */
  /** Whether [suggestion] is [word] followed by more letters. */
  static boolean is_completion(String suggestion, String word)
  {
    String s = WordSearch.normalize(suggestion);
    String w = WordSearch.normalize(word);
    return s.length() > w.length() && s.startsWith(w);
  }

  static boolean is_same_word(String a, String b)
  {
    return WordSearch.normalize(a).replace('ё', 'е')
      .equals(WordSearch.normalize(b).replace('ё', 'е'));
  }

  /** Add the emoji for [word] and for the words starting with it, the exact
      match first. */
  static void query_emoji(Cdict dict, String word, List<String> dst)
  {
    Cdict.Result r = dict.find(word);
    if (r.found)
      add_unique(dst, dict.word(r.index));
    for (int i : dict.suffixes(r, EMOJI_QUERY_COUNT))
      add_unique(dst, dict.word(i));
  }

  static void add_unique(List<String> l, String s)
  {
    if (!l.contains(s))
      l.add(s);
  }

  public static interface Callback
  {
    public void set_suggestions(Suggestions suggestions);
  }
}
