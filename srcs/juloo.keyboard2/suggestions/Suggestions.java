package juloo.keyboard2.suggestions;

import java.util.List;
import juloo.cdict.Cdict;
import juloo.keyboard2.Config;
import juloo.keyboard2.dict.PersonalDictionary;

/** Keep track of the word being typed and provide suggestions for
    [CandidatesView]. */
public final class Suggestions
{
  Callback _callback;
  Config _config;
  PersonalDictionary _personal;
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

  /** Unknown word that can be added to the personal dictionary. [null] if the
      current word is known or might be incomplete. */
  String _unknown_word = null;
  boolean _safe_correction = false;
  static final String ADD_WORD_PREFIX = "+ ";

  public Suggestions(Callback c, Config conf, PersonalDictionary personal)
  {
    _callback = c;
    _config = conf;
    _personal = personal;
  }

  public void started()
  {
    _enabled = _config.editor_config.should_show_candidates_view;
    clear();
    if (_enabled)
      _personal.start();
  }

  public void currently_typed_word(String word)
  {
    if (!_enabled)
      return;
    clear();
    if (word.length() >= 2 && _config.current_dictionary != null)
      query_suggestions(word);
    _callback.set_suggestions(this);
  }

  /** Whether there is nothing to show. */
  public boolean is_empty()
  {
    return count == 0 && _unknown_word == null;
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
    _unknown_word = null;
    _safe_correction = false;
  }

  void query_suggestions(String word)
  {
    WordSearch s = WordSearch.search(_config.current_dictionary,
        _personal.words(), _config.key_neighbors, word, MAX_COUNT);
    List<String> results = s.results;
    if (!s.known && !s.is_prefix && can_add(word))
      _unknown_word = word;
    _safe_correction = s.known || (!s.is_prefix && word.length() >= 4)
      || (results.size() > 0 && is_same_word(results.get(0), word));
    count = Math.min(results.size(),
        (_unknown_word == null) ? MAX_COUNT : MAX_COUNT - 1);
    for (int i = 0; i < count; i++)
      suggestions[i] = results.get(i);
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

  String query_emoji(String word)
  {
    Cdict dict = _config.emoji_dictionary;
    // Disable emoji suggestion for short words
    if (dict == null || word.length() < 3)
      return null;
    String emoji = query_emoji(dict, word);
    // The name of countries are capitalized in some dictionaries.
    return (emoji != null) ? emoji :
      query_emoji(dict, WordSearch.capitalize(word));
  }

  /** Whether words differ only by the case, the diacritics or by 'ё', which is
      often written 'е'. */
  static boolean is_same_word(String a, String b)
  {
    return WordSearch.normalize(a).replace('ё', 'е')
      .equals(WordSearch.normalize(b).replace('ё', 'е'));
  }

  static String query_emoji(Cdict dict, String word)
  {
    Cdict.Result r = dict.find(word);
    if (r.found)
      return dict.word(r.index);
    int[] s = dict.suffixes(r, 1);
    return (s.length > 0) ? dict.word(s[0]) : null;
  }

  public static interface Callback
  {
    public void set_suggestions(Suggestions suggestions);
  }
}
