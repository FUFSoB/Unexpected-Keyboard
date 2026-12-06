package juloo.keyboard2.ja;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The text being composed with a Japanese layout, before it is committed to
    the editor. It is first a reading, typed in kana or in romaji, which can
    then be converted into one of the candidates. */
public final class Composer
{
  /** The kana typed and the other characters that are not romaji. */
  final StringBuilder _reading = new StringBuilder();
  /** Romaji letters that are not converted to kana yet. */
  final StringBuilder _pending = new StringBuilder();
  /** What was typed when it is only Latin characters, offered as a candidate.
      [null] when kana were typed directly or after editing the reading. */
  StringBuilder _raw = new StringBuilder();
  Converter _converter = null;
  /** The candidates for the current reading, computed when needed. */
  List<Candidate> _candidates = null;
  List<String> _candidate_texts = null;
  /** Index of the candidate that replaced the reading or [-1] when not
      converting. */
  int _selected = -1;

  /** At most that many candidates are offered. */
  public static final int MAX_CANDIDATES = 48;
  /** Number of conversions before the reading as it is. */
  static final int BEST_CONVERSIONS = 3;
  /** Number of conversions before the predictions. */
  static final int CONVERSIONS_BEFORE_PREDICTIONS = 2;
  /** Number of predictions among the best conversions. */
  static final int BEST_PREDICTIONS = 2;
  static final int MAX_PREDICTIONS = 8;

  /** Whether the chosen candidates are remembered, see
      [Suggestions.learning()]. */
  public boolean learning = true;

  public Composer() {}

  /** A way of writing the reading, or the beginning of the reading. */
  public static final class Candidate
  {
    public final String text;
    /** Number of characters at the beginning of the reading that it
        replaces. */
    public final int length;
    /** The words it is made of, as pairs of reading and written form, to
        remember the choice of the user. Might be [null]. */
    public final String[] words;
    /** A word that starts with the reading. It's not selected by
        [convert()]. */
    public final boolean predicted;

    public Candidate(String t, int len, String[] w)
    {
      this(t, len, w, false);
    }

    public Candidate(String t, int len, String[] w, boolean p)
    {
      text = t;
      length = len;
      words = w;
      predicted = p;
    }
  }

  /** Converts the reading into other ways of writing it. */
  public static interface Converter
  {
    /** The most likely way to write [reading] first. Candidates that don't
        replace the entire reading come after. */
    public List<Candidate> convert(String reading, int max_count);

    /** Words whose reading starts with [prefix], the most likely first. */
    public List<Candidate> predict(String prefix, int max_count);

    /** The user chose [c]. */
    public void learn(Candidate c);

    /** Forget that the user chose [c]. Returns whether it was chosen
        before. */
    public boolean forget(Candidate c);
  }

  public void set_converter(Converter c)
  {
    _converter = c;
    _candidates = null;
  }

  public boolean is_empty()
  {
    return _reading.length() == 0 && _pending.length() == 0;
  }

  /** Whether a candidate replaced the reading. */
  public boolean is_converting()
  {
    return _selected >= 0;
  }

  /** The text shown in the editor. */
  public String text()
  {
    if (is_converting())
      return _candidates.get(_selected).text;
    return _reading.toString() + _pending.toString();
  }

  /** The reading, with the pending romaji resolved. */
  public String reading()
  {
    StringBuilder p = new StringBuilder(_pending);
    return _reading.toString() + Romaji.finish(p);
  }

  /** Type [s]. Must not be called while converting, see [commit()]. */
  public void type(String s)
  {
    for (int i = 0; i < s.length(); i++)
      type_char(s.charAt(i));
    _candidates = null;
  }

  void type_char(char c)
  {
    if (_raw != null)
    {
      // The layouts show the punctuation as it is typed in Japanese, the
      // latin candidate uses what it is typed from in romaji.
      char ascii = (c < 0x80) ? c : Romaji.ascii_of(c);
      if (ascii != 0)
        _raw.append(ascii);
      else
        _raw = null;
    }
    if (Romaji.is_romaji_char(c))
    {
      _pending.append(c);
      _reading.append(Romaji.feed(_pending));
    }
    else
    {
      _reading.append(Romaji.finish(_pending));
      _reading.append(c);
    }
  }

  /** Cycle the last kana through its variants: dakuten, handakuten and small
      kana. Returns whether the text changed. */
  public boolean modify_last()
  {
    if (is_converting() || _pending.length() > 0 || _reading.length() == 0)
      return false;
    int last = _reading.length() - 1;
    char v = Kana.next_variant(_reading.charAt(last));
    if (v == 0)
      return false;
    _reading.setCharAt(last, v);
    _raw = null;
    _candidates = null;
    return true;
  }

  /** Returns [false] if there was nothing to remove. While converting, go
      back to the reading. */
  public boolean backspace()
  {
    if (is_converting())
    {
      _selected = -1;
      return true;
    }
    if (_pending.length() > 0)
    {
      _pending.setLength(_pending.length() - 1);
      if (_raw != null && _raw.length() > 0)
        _raw.setLength(_raw.length() - 1);
    }
    else if (_reading.length() > 0)
    {
      int len = _reading.length();
      int n = Character.isLowSurrogate(_reading.charAt(len - 1)) && len >= 2
        ? 2 : 1;
      _reading.setLength(len - n);
      _raw = null;
    }
    else
      return false;
    _candidates = null;
    return true;
  }

  /** Select the next candidate that replaces the entire reading, or the
      previous if [delta] is negative. The first time, select the first one
      that is different from the reading. */
  public void convert(int delta)
  {
    candidates();
    int n = _candidates.size();
    if (n == 0)
      return;
    int full_len = reading().length();
    if (!is_converting())
    {
      String current = text();
      for (int i = 0; i < n; i++)
      {
        Candidate c = _candidates.get(i);
        if (c.length == full_len && !c.predicted && !c.text.equals(current))
        {
          _selected = i;
          return;
        }
      }
      _selected = 0;
      return;
    }
    int i = _selected;
    do
      i = ((i + delta) % n + n) % n;
    while (i != _selected && (_candidates.get(i).length != full_len
          || _candidates.get(i).predicted));
    _selected = i;
  }

  /** The candidate that replaced the reading or [null]. */
  public String selected()
  {
    return is_converting() ? _candidates.get(_selected).text : null;
  }

  /** Text of the candidates for the current reading: the conversions and
      the predictions first, then the reading itself in hiragana, in katakana
      and as typed in Latin letters, then the other conversions, the full-width
      form and the conversions of the beginning of the reading. */
  public List<String> candidates()
  {
    if (is_empty())
      return Collections.<String>emptyList();
    if (_candidates == null)
    {
      _candidates = compute_candidates();
      _candidate_texts = new ArrayList<String>();
      for (Candidate c : _candidates)
        _candidate_texts.add(c.text);
    }
    return _candidate_texts;
  }

  List<Candidate> compute_candidates()
  {
    String r = reading();
    int len = r.length();
    List<Candidate> full = new ArrayList<Candidate>();
    List<Candidate> partial = new ArrayList<Candidate>();
    if (_converter != null)
      for (Candidate c : _converter.convert(r, MAX_CANDIDATES))
        (c.length == len ? full : partial).add(c);
    // Predictions replace the entire composition, including the romaji not
    // converted yet.
    List<Candidate> predicted = new ArrayList<Candidate>();
    if (_converter != null && _reading.length() > 0)
      for (Candidate c : _converter.predict(_reading.toString(),
            MAX_PREDICTIONS))
        if (!c.text.equals(r))
          predicted.add(new Candidate(c.text, len, c.words, true));
    // The reading as it is comes after the best conversions.
    List<Candidate> as_is = new ArrayList<Candidate>();
    as_is.add(new Candidate(r, len, new String[]{ r, r }));
    String kata = Kana.to_katakana(r);
    as_is.add(new Candidate(kata, len, new String[]{ r, kata }));
    String raw = (_raw != null && _raw.length() > 0) ? _raw.toString() : null;
    if (raw != null)
      as_is.add(new Candidate(raw, len, null));
    List<Candidate> extra = new ArrayList<Candidate>();
    String wide = Kana.to_full_width((raw != null) ? raw : r);
    extra.add(new Candidate(wide, len, null));
    int best = Math.min(full.size(), BEST_CONVERSIONS);
    int before_preds = Math.min(best, CONVERSIONS_BEFORE_PREDICTIONS);
    int best_preds = Math.min(predicted.size(), BEST_PREDICTIONS);
    List<Candidate> cands = new ArrayList<Candidate>();
    List<String> texts = new ArrayList<String>();
    add_unique(cands, texts, full.subList(0, before_preds));
    add_unique(cands, texts, predicted.subList(0, best_preds));
    add_unique(cands, texts, full.subList(before_preds, best));
    add_unique(cands, texts, as_is);
    add_unique(cands, texts, predicted.subList(best_preds, predicted.size()));
    add_unique(cands, texts, full.subList(best, full.size()));
    add_unique(cands, texts, extra);
    add_unique(cands, texts, partial);
    return cands;
  }

  static void add_unique(List<Candidate> dst, List<String> texts,
      List<Candidate> src)
  {
    for (Candidate c : src)
      if (c.text.length() > 0 && !texts.contains(c.text)
          && dst.size() < MAX_CANDIDATES)
      {
        dst.add(c);
        texts.add(c.text);
      }
  }

  /** The user chose the candidate [text]. Returns the text to commit. When
      the candidate replaces only the beginning of the reading, the rest stays
      in the composition. */
  public String accept(String text)
  {
    candidates();
    int i = _candidate_texts.indexOf(text);
    if (i < 0)
    {
      reset();
      return text;
    }
    Candidate c = _candidates.get(i);
    learn(c);
    String rest = reading().substring(c.length);
    reset();
    _reading.append(rest);
    _raw = rest.isEmpty() ? new StringBuilder() : null;
    return c.text;
  }

  /** The user wants to forget that they chose the candidate [text] in the
      past. Returns whether it was learned. */
  public boolean forget(String text)
  {
    candidates();
    int i = _candidate_texts.indexOf(text);
    if (i < 0 || _converter == null || _candidates.get(i).words == null)
      return false;
    if (!_converter.forget(_candidates.get(i)))
      return false;
    _candidates = null;
    _candidate_texts = null;
    _selected = -1;
    return true;
  }

  /** Returns the text to commit and clear the composition. */
  public String commit()
  {
    String t;
    if (is_converting())
    {
      Candidate c = _candidates.get(_selected);
      learn(c);
      t = c.text;
    }
    else
      t = reading();
    reset();
    return t;
  }

  void learn(Candidate c)
  {
    if (learning && _converter != null && c.words != null)
      _converter.learn(c);
  }

  public void reset()
  {
    _reading.setLength(0);
    _pending.setLength(0);
    _raw = new StringBuilder();
    _candidates = null;
    _candidate_texts = null;
    _selected = -1;
  }
}
