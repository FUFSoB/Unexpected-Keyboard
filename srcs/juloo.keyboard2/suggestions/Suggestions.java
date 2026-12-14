package juloo.keyboard2.suggestions;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import juloo.cdict.Cdict;
import juloo.keyboard2.ClipboardHistoryService;
import juloo.keyboard2.Config;
import juloo.keyboard2.EmojiUsage;
import juloo.keyboard2.dict.NextWords;
import juloo.keyboard2.dict.PersonalDictionary;
import juloo.keyboard2.dict.PersonalWords;
import juloo.keyboard2.dict.UserHistory;

/** Keep track of the word being typed and provide suggestions for
    [CandidatesView]. */
public final class Suggestions
{
  Callback _callback;
  Config _config;
  PersonalDictionary _personal;
  UserHistory _history;
  NextWords _next_words;
  boolean _enabled;

  /** Current suggestions. The best suggestion is at index [0]. Elements are
      [null] when there are less than [MAX_COUNT] suggestions. The last element
      might be the label for adding the current word to the personal dictionary,
      see [word_to_add()]. */
  public String[] suggestions = new String[MAX_COUNT];
  /** Number of suggestions at the beginning of the [suggestions] array that
      are words. */
  public int count = 0;
  /** The best emoji, shown apart from the words. */
  public String emoji_suggestion = null;
  /** All the emojis suggested, the best first. Shown when the emoji
      suggestion is long pressed. */
  public final List<String> emojis = new ArrayList<String>();
  /** Longer words are not searched for. */
  static final int MAX_WORD_LENGTH = 48;
  /** Number of suggestions in [suggestions]. */
  public static final int MAX_COUNT = 3;
  /** More words, after the ones in [suggestions], shown when there's space or
      by scrolling. */
  public final List<String> more = new ArrayList<String>();
  public static final int MAX_MORE = 12;
  /** The suggestion to show as selected, in place of the first one that is
      entered by the space bar. [null] for the first one. */
  public String highlighted = null;

  /** Unknown word that can be added to the personal dictionary. [null] if the
      current word is known or might be incomplete. */
  String _unknown_word = null;
  ClipboardSuggestion _clipboard = null;
  /** The clipboard suggestion shown in place of the first suggestion when no
      word is typed or [null]. */
  String _clipboard_label = null;
  boolean _safe_correction = false;
  static final String ADD_WORD_PREFIX = "+ ";

  /** Number of emojis considered for the words that start with the typed
      word. */
  static final int EMOJI_QUERY_COUNT = 64;
  /** Number of emojis in [emojis]. */
  static final int MAX_EMOJIS = 32;
  /** The normalized word the emojis are suggested for, [null] when they are
      predictions. */
  String _emoji_word = null;
  /** Number of predictions considered for the next word. */
  static final int PREDICTION_QUERY_COUNT = 32;
  /** Whether the current suggestions are predictions of the next word. */
  boolean _predicting = false;

  public Suggestions(Callback c, Config conf, PersonalDictionary personal,
      UserHistory history, NextWords next_words)
  {
    _callback = c;
    _config = conf;
    _personal = personal;
    _history = history;
    _next_words = next_words;
  }

  public void started()
  {
    _enabled = _config.suggestions_enabled
      && _config.editor_config.should_show_candidates_view;
    clear();
    if (_enabled)
      _personal.start();
    if (_enabled && _config.learn_words)
    {
      _history.start();
      _next_words.start();
    }
  }

  /** Whether the words typed in the current editor should be remembered. Not
      when suggestions are off, in password fields, when the editor asks for
      it, see [EditorConfig.allows_learning], nor in private mode, see
      [Config.private_mode]. */
  public boolean learning()
  {
    return _enabled && _config.learn_words
      && _config.editor_config.personalized_learning
      && _config.private_mode == Config.PRIVATE_OFF;
  }

  /** The user typed or chose [word]. It might contain spaces. [before] is the
      text before the word, see [CurrentlyTypedWord.text_before()]. */
  public void learn(String word, String before)
  {
    if (!learning())
      return;
    List<String> context = NextWords.context(before);
    for (String w : word.split(" "))
    {
      _history.learn(w);
      _next_words.learn(context, w);
    }
  }

  /** [word] was entered by mistake, for example by autocorrect. */
  public void unlearn(String word, String before)
  {
    if (!learning())
      return;
    List<String> context = NextWords.context(before);
    for (String w : word.split(" "))
    {
      _history.unlearn(w);
      _next_words.unlearn(context, w);
    }
  }

  /** Called when [s] is entered from a suggestion, [before] is the text before
      the word it replaces. Returns whether it was an emoji suggestion. */
  public boolean emoji_entered(String s, String before)
  {
    boolean for_word = _emoji_word != null && emojis.contains(s);
    if (s == null || !(for_word || (_predicting && NextWords.is_emoji(s))))
      return false;
    EmojiUsage u = EmojiUsage.get_loaded();
    if (u != null && learning())
    {
      u.used(s);
      if (for_word)
        u.picked(_emoji_word, s);
    }
    emoji_typed(s, before);
    return true;
  }

  /** An emoji was typed after [before], for example from the emoji pane. */
  public void emoji_typed(String s, String before)
  {
    if (learning())
      _next_words.learn(NextWords.context(before), s);
  }

  /** Forget a learned word, for example when the user long presses it. Returns
      whether it was known. */
  public boolean forget(String word)
  {
    // Would tell whoever holds the device that the word was typed before.
    if (_config.editor_config.device_locked)
      return false;
    boolean in_history = _history.forget(word);
    boolean predicted = _next_words.forget(word);
    boolean picked = false;
    EmojiUsage u = EmojiUsage.get_loaded();
    if (u != null && _emoji_word != null && emojis.contains(word))
      picked = u.forget_pick(_emoji_word, word);
    return in_history || predicted || picked;
  }

  /** Whether what was learned can be shown. Not on the lock screen. */
  boolean show_learned()
  {
    return _config.learn_words && !_config.editor_config.device_locked;
  }

  /** The words of the personal dictionary: names, addresses, shortcuts. Not
      on the lock screen. */
  PersonalWords personal_words()
  {
    return _config.editor_config.device_locked ? PersonalWords.EMPTY
      : _personal.words();
  }

  /** The history that should be used for ranking. */
  UserHistory history()
  {
    return show_learned() ? _history : UserHistory.EMPTY;
  }

  /** The history of the next words that should be used. */
  NextWords next_words()
  {
    return show_learned() ? _next_words : NextWords.EMPTY;
  }

  /** [before] is the text before the word, used to predict it. See
      [CurrentlyTypedWord.text_before()]. */
  public void currently_typed_word(String word, String before)
  {
    currently_typed_word(word, null, before);
  }

  /** [original] is the word that was typed before being autocorrected into
      [word] or [null]. It's suggested first, to undo the correction. */
  public void currently_typed_word(String word, String original, String before)
  {
    if (!_enabled)
      return;
    clear();
    if (_clipboard != null && clipboard_allowed())
    {
      if (word.isEmpty())
        _clipboard_label = _clipboard.label();
      else
        _clipboard.dismiss();
    }
    List<String> context = NextWords.context(before);
    if (word.isEmpty())
      predict(context);
    // Longer is not a word, the search would take long.
    else if (word.length() >= 2 && word.length() <= MAX_WORD_LENGTH
        && _config.current_dictionary != null)
      query_suggestions(word, context);
    if (original != null)
      add_first(original);
    if (_clipboard_label != null)
      suggestions[0] = _clipboard_label;
    _callback.set_suggestions(this);
  }

  /** Not on the lock screen. In private mode, what was copied can still be
      pasted, it's only not saved. */
  boolean clipboard_allowed()
  {
    return !_config.editor_config.device_locked;
  }

  /** Show the conversion candidates of an input method, such as Japanese
      kanji for the typed reading, in place of the word suggestions.
      [selected] is the candidate currently in the text or [null]. The
      clipboard is suggested when [candidates] is empty. */
  public void set_conversion(List<String> candidates, String selected)
  {
    clear();
    if (_clipboard != null && clipboard_allowed())
    {
      if (candidates.isEmpty())
        _clipboard_label = _clipboard.label();
      else
        _clipboard.dismiss();
    }
    count = Math.min(candidates.size(), MAX_COUNT);
    for (int i = 0; i < count; i++)
      suggestions[i] = candidates.get(i);
    for (int i = count; i < candidates.size(); i++)
      more.add(candidates.get(i));
    if (_clipboard_label != null)
      suggestions[0] = _clipboard_label;
    highlighted = selected;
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

  /** If [suggestion] is the clipboard suggestion and the clipboard contains
      an image, return it and stop suggesting it. Otherwise, return [null]. */
  public ClipboardHistoryService.Clip clipboard_image(String suggestion)
  {
    if (_clipboard == null || _clipboard_label == null)
      return null;
    ClipboardHistoryService.Clip clip = _clipboard.image_for(suggestion);
    if (clip != null)
      _clipboard.dismiss();
    return clip;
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
    emojis.clear();
    _emoji_word = null;
    more.clear();
    _unknown_word = null;
    _clipboard_label = null;
    _safe_correction = false;
    _predicting = false;
    highlighted = null;
  }

  /** Suggest the words and emojis that usually follow [context]. The most
      likely emoji is in [emoji_suggestion]. When the clipboard is suggested,
      it takes the first place. */
  void predict(List<String> context)
  {
    // Nothing is predicted before the first word: at the start of the text or
    // of a sentence, there is no context to predict from.
    if (context.isEmpty()
        || context.get(context.size() - 1).equals(NextWords.START))
      return;
    List<String> words = new ArrayList<String>();
    for (NextWords.Prediction p :
        next_words().predict(context, PREDICTION_QUERY_COUNT))
    {
      if (NextWords.is_emoji(p.word))
      {
        if (emoji_suggestion == null)
          emoji_suggestion = p.word;
        add_unique(emojis, p.word);
      }
      else if (p.count >= 2 || is_known(p.word))
      {
        if (!words.contains(p.word))
          words.add(p.word);
      }
    }
    // Leave room for the clipboard suggestion.
    int first = (_clipboard_label != null) ? 1 : 0;
    count = Math.min(words.size(), MAX_COUNT - first);
    for (int i = 0; i < count; i++)
      suggestions[first + i] = words.get(i);
    for (int i = count; i < words.size() && more.size() < MAX_MORE; i++)
      more.add(words.get(i));
    _predicting = count > 0 || emoji_suggestion != null;
  }

  /** Whether [word] is in the dictionary, in the personal dictionary or was
      typed enough times. Predictions for words typed once might be typos. */
  public boolean is_known(String word)
  {
    String n = WordSearch.normalize(word);
    if (personal_words().find(n) != null || history().find(n) != null)
      return true;
    Cdict dict = _config.current_dictionary;
    return dict != null && (dict.find(word.toLowerCase(Locale.ROOT)).found
        || dict.find(n).found || dict.find(WordSearch.capitalize(n)).found);
  }

  /** The words likely to follow [context], by normalized form, with how
      strongly. Used to rank the completions and corrections. */
  Map<String, NextWords.Prediction> followers(List<String> context)
  {
    Map<String, NextWords.Prediction> m =
      new HashMap<String, NextWords.Prediction>();
    for (NextWords.Prediction p :
        next_words().predict(context, PREDICTION_QUERY_COUNT))
      if (!NextWords.is_emoji(p.word) && (p.count >= 2 || is_known(p.word)))
        m.put(WordSearch.normalize(p.word), p);
    return m;
  }

  void query_suggestions(String word, List<String> context)
  {
    // Where the letters were touched, in the touch typing mode.
    KeyNeighbors neighbors = _config.touch_spatial ?
      _config.key_neighbors.with_touches(_config.touch_trail.offsets_for(word))
      : _config.key_neighbors;
    WordSearch s = WordSearch.search(_config.current_dictionary,
        personal_words(), history(), followers(context),
        neighbors, word, MAX_COUNT + MAX_MORE);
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
    query_emojis(WordSearch.normalize(word));
  }

  boolean can_add(String word)
  {
    return word.length() >= 3 && !WordSearch.has_digit(word)
      && _config.editor_config.personalized_learning
      && _personal.is_available();
  }

  /** Suggest the emojis for [word] and the words that start with it. The
      emojis picked before for [word] come first, then the ones used before,
      for example from the emoji pane, then the ones for the whole word. */
  void query_emojis(String word)
  {
    // Disable emoji suggestion for short words
    if (word.length() < 3)
      return;
    List<String> exact = new ArrayList<String>();
    List<String> prefixed = new ArrayList<String>();
    if (_config.emoji_keywords != null)
      _config.emoji_keywords.query(word, exact, prefixed, EMOJI_QUERY_COUNT);
    Cdict dict = _config.emoji_dictionary;
    if (dict != null)
    {
      query_emoji(dict, word, exact, prefixed);
      // The name of countries are capitalized in some dictionaries.
      query_emoji(dict, WordSearch.capitalize(word), exact, prefixed);
    }
    EmojiUsage usage = EmojiUsage.get_loaded();
    if (usage != null)
    {
      // The skin tone chosen in the emoji pane.
      apply_variants(exact, usage);
      apply_variants(prefixed, usage);
    }
    if (!show_learned())
      usage = null;
    List<String> ranked = rank_emojis(word, exact, prefixed, usage);
    if (ranked.isEmpty())
      return;
    _emoji_word = word;
    for (int i = 0; i < ranked.size() && i < MAX_EMOJIS; i++)
      emojis.add(ranked.get(i));
    emoji_suggestion = emojis.get(0);
  }

  /** Replace the emojis by the skin tone variant chosen for them. */
  static void apply_variants(List<String> emojis, EmojiUsage usage)
  {
    for (int i = 0; i < emojis.size(); i++)
      emojis.set(i, usage.variant(emojis.get(i)));
  }

  /** The emojis in [exact] then in [prefixed], sorted by the number of times
      they were picked for [word], then by the number of uses, then the ones
      in [exact] first. [usage] might be [null]. */
  static List<String> rank_emojis(final String word, List<String> exact,
      List<String> prefixed, final EmojiUsage usage)
  {
    final List<String> all = new ArrayList<String>(exact);
    for (String e : prefixed)
      add_unique(all, e);
    final int exact_count = exact.size();
    List<Integer> order = new ArrayList<Integer>();
    for (int i = 0; i < all.size(); i++)
      order.add(i);
    if (usage != null)
      Collections.sort(order, new Comparator<Integer>()
          {
            public int compare(Integer a, Integer b)
            {
              String ea = all.get(a), eb = all.get(b);
              int c = usage.picks(word, eb) - usage.picks(word, ea);
              if (c != 0)
                return c;
              c = usage.count(eb) - usage.count(ea);
              if (c != 0)
                return c;
              c = Boolean.compare(a >= exact_count, b >= exact_count);
              return (c != 0) ? c : a - b;
            }
          });
    List<String> ranked = new ArrayList<String>();
    for (int i : order)
      ranked.add(all.get(i));
    return ranked;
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

  public static boolean is_same_word(String a, String b)
  {
    return WordSearch.normalize(a).replace('ё', 'е')
      .equals(WordSearch.normalize(b).replace('ё', 'е'));
  }

  /** Add the emoji for [word] to [exact] and for the words starting with it
      to [prefixed]. */
  static void query_emoji(Cdict dict, String word, List<String> exact,
      List<String> prefixed)
  {
    Cdict.Result r = dict.find(word);
    if (r.found)
      add_unique(exact, dict.word(r.index));
    for (int i : dict.suffixes(r, EMOJI_QUERY_COUNT))
      add_unique(prefixed, dict.word(i));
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
