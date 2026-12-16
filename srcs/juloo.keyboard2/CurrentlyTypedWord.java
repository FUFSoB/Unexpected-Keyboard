package juloo.keyboard2;

import android.os.Build.VERSION;
import android.os.Handler;
import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.SurroundingText;
import java.util.List;

/** Keep track of the word being typed. This also tracks whether the selection
    is empty. */
public final class CurrentlyTypedWord
{
  InputConnection _ic = null;
  Handler _handler;
  Callback _callback;

  /** The currently typed word. */
  StringBuilder _w = new StringBuilder();
  /** This can be disabled if the editor doesn't support looking at the text
      before the cursor. */
  boolean _enabled = false;
  /** The current word is empty while the selection is ongoing. */
  boolean _has_selection = false;
  /** Used to avoid concurrent refreshes in [delayed_refresh()]. */
  boolean _refresh_pending = false;

  /** The estimated cursor position in code points. Used to avoid expensive IPC
      calls when the typed word can be estimated locally with [typed]. When the
      cursor position gets out of sync, the text before the cursor is queried
      again to the editor. */
  int _cursor;
  /** The cursor position within the current word relative to the end of the
      word in chars. Equal to [0] when the cursor is at the end of the word. */
  int _w_cursor;
  /** The character that follows the current word. ['\0'] at the end of the text
      or if it's not known. */
  char _char_after = '\0';
  /** The word that followed the cursor when typing started in front of it,
      [null] otherwise. Typing "dog" in front of "cat" gives the word "dog",
      not "dogcat", that ends where [_word_after] starts. */
  String _word_after = null;
  /** The character that follows [_word_after]. */
  char _word_after_char_after = '\0';
  /** The text before the current word, at most [CONTEXT_BEFORE_LENGTH]
      characters. Only known after the editor was queried, [null] after
      typing. */
  String _context_before = null;
  public static final int CONTEXT_BEFORE_LENGTH = 16;
  /** The text before the current word, estimated locally like [_cursor], at
      most [TEXT_BEFORE_LENGTH] characters. Starts with a newline if it's the
      beginning of the text. Empty when not known. Used to predict the next
      word. */
  final StringBuilder _before = new StringBuilder();
  public static final int TEXT_BEFORE_LENGTH = 48;

  /** Number of characters queried on each side of the cursor. Longer words would
      be truncated and partially replaced by suggestions. */
  public static final int CONTEXT_LENGTH = 64;

  public CurrentlyTypedWord(Handler h, Callback cb)
  {
    _handler = h;
    _callback = cb;
  }

  public String get()
  {
    return _w.toString();
  }

  public boolean is_selection_not_empty()
  {
    return _has_selection;
  }

  /** The cursor position relative to the end of the word. */
  public int cursor_relative()
  {
    return _w_cursor;
  }

  /** The estimated cursor position in the editor. */
  public int cursor()
  {
    return _cursor;
  }

  public char char_after()
  {
    return _char_after;
  }

  /** Whether the current word was typed in front of an other word, which
      follows it without a space. */
  public boolean is_before_word()
  {
    return _word_after != null;
  }

  /** The text before the current word if it was queried to the editor and
      nothing was typed since, [null] otherwise. */
  public String context_before()
  {
    return _context_before;
  }

  /** The text before the current word, see [_before]. */
  public String text_before()
  {
    return _before.toString();
  }

  /** The text before the cursor, including the beginning of the current
      word. */
  public String text_before_cursor()
  {
    return _before.toString() + _w.substring(0, Math.max(_w.length() + _w_cursor, 0));
  }

  /** The keyboard moved the cursor after the character that followed the
      current word, the cursor is now at [cursor]. */
  public void skipped_char_after(int cursor)
  {
    if (!_enabled)
      return;
    _cursor = cursor;
    _word_after = null;
    append_before(_w);
    if (_char_after != '\0')
      _before.append(_char_after);
    _w.setLength(0);
    _w_cursor = 0;
    _char_after = '\0';
    _context_before = null;
    callback();
  }

  /** The last [CONTEXT_BEFORE_LENGTH] characters of [before] that are before the
      last [word_len] characters. */
  public static String context_before(CharSequence before, int word_len)
  {
    int end = Math.max(before.length() - word_len, 0);
    return before.subSequence(Math.max(end - CONTEXT_BEFORE_LENGTH, 0), end)
      .toString();
  }

  public void started(Config conf, InputConnection ic)
  {
    _ic = ic;
    _enabled = true;
    EditorConfig e = conf.editor_config;
    _has_selection = e.initial_sel_start != e.initial_sel_end;
    _cursor = e.initial_sel_start;
    _word_after = null;
    if (_has_selection)
      set_current_word(null, null);
    else
    {
      set_current_word(e.initial_text_before_cursor, e.initial_text_after_cursor);
      // The initial text might be outdated: Chromium's address bar is cleared
      // after the keyboard starts and the selection update is not sent.
      delayed_refresh(STARTED_REFRESH_DELAY);
    }
  }

  /** Delay in milliseconds before the text is queried again after
      [started]. */
  static final int STARTED_REFRESH_DELAY = 150;

  public void typed(String s)
  {
    if (!_enabled)
      return;
    _has_selection = false;
    _context_before = null;
    type_chars(s);
    callback();
  }

  public void selection_updated(int oldSelStart, int newSelStart, int newSelEnd)
  {
    // Avoid the expensive [refresh_current_word] call when [typed] was called
    // before.
    if (!_enabled)
      return;
    boolean new_has_sel = newSelStart != newSelEnd;
    if (new_has_sel || _has_selection) // Selection was on or is now on.
    {
      _cursor = newSelStart;
      _has_selection = new_has_sel;
      refresh_current_word();
    }
    else if (newSelStart != _cursor)
    {
      _cursor = newSelStart;
      _w_cursor += newSelStart - oldSelStart;
      // Back by something else than this keyboard: an arrow, or a Backspace
      // of a physical keyboard that took a letter of the word, which stayed
      // suggested, even once all of it was gone. Late updates while typing
      // fast only go forward.
      if (_w_cursor < -_w.length() || _w_cursor > 0
          || newSelStart < oldSelStart)
        refresh_current_word();
    }
  }

  public void event_sent(int code, int meta)
  {
    if (!_enabled)
      return;
    switch (code)
    {
      case KeyEvent.KEYCODE_DEL:
        if (meta == 0 && _w.length() + _w_cursor > 0)
          remove_surrounding_text(1, 0);
        else
          delayed_refresh();
        break;
      default:
        delayed_refresh();
        break;
    }
  }

  public void remove_surrounding_text(int remove_before, int remove_after)
  {
    if (!_enabled)
      return;
    int len = _w.length();
    int c = len + _w_cursor;
    // Removing text before the word.
    if (remove_before > c)
    {
      int b = _before.length();
      _before.setLength(Math.max(b - (remove_before - Math.max(c, 0)), 0));
    }
    _w.delete(Math.max(c - remove_before, 0), Math.max(Math.min(c + remove_after, len), 0));
    _cursor -= remove_before;
    _w_cursor = Math.min(_w_cursor + remove_after, 0);
    _context_before = null;
    // Nothing remains of the word typed in front of [_word_after].
    if (_word_after != null && _w.length() == 0)
      attach_word_after();
    callback();
  }

  void callback()
  {
    String w = _w.toString();
    _callback.currently_typed_word(w);
  }

  /** Estimate the currently typed word after [chars] has been typed. */
  void type_chars(CharSequence s, int start, int end)
  {
    int insert_start = 0;
    // [_cursor] counts UTF-16 units like the editor does.
    _cursor += end - start;
    int word_pos_before = _w.length() + _w_cursor;
    // Typing in front of a word starts a new word.
    if (word_pos_before == 0 && _w.length() > 0 && start < end
        && is_word_char(Character.codePointAt(s, start)))
      detach_word_after();
    int prev = (word_pos_before > 0) ? _w.charAt(word_pos_before - 1) : ' ';
    for (int i = start; i < end;)
    {
      int c = Character.codePointAt(s, i);
      i += Character.charCount(c);
      // [i >= end] might happen when the cursor is in the middle of a
      // surrogate pair
      if (!is_word_char(c) && !is_inner_hyphen(prev, c) && i <= end)
        insert_start = i;
      prev = c;
    }
    int word_pos = Math.max(_w.length() + _w_cursor, 0);
    if (insert_start > 0)
    {
      // The word ended, it's now before the new word.
      append_before(_w.subSequence(0, word_pos));
      append_before(s.subSequence(start, insert_start));
      // Keep the part of the word that is after the cursor.
      _w.delete(0, word_pos);
      word_pos = 0;
      // The word after is now the current word.
      if (_word_after != null)
        attach_word_after();
      // The rest is typed in front of it.
      if (insert_start < end && _w.length() > 0)
        detach_word_after();
    }
    _w.insert(word_pos, s, insert_start, end);
  }

  /** The word after the cursor is not part of the current word anymore, see
      [_word_after]. The cursor must be at the beginning of the current
      word. */
  void detach_word_after()
  {
    // Typing in front of a word that was itself typed in front of an other.
    if (_word_after != null)
      attach_word_after();
    _word_after = _w.toString();
    _word_after_char_after = _char_after;
    _char_after = _word_after.charAt(0);
    _w.setLength(0);
    _w_cursor = 0;
  }

  /** Undo [detach_word_after]: [_word_after] is appended to the current word,
      which no longer ends at the cursor. */
  void attach_word_after()
  {
    int pos = _w.length() + _w_cursor;
    _w.append(_word_after);
    _w_cursor = pos - _w.length();
    _char_after = _word_after_char_after;
    _word_after = null;
  }

  void append_before(CharSequence s)
  {
    _before.append(s);
    int extra = _before.length() - TEXT_BEFORE_LENGTH;
    if (extra > 0)
      _before.delete(0, extra);
  }

  void type_chars(CharSequence s)
  {
    type_chars(s, 0, s.length());
  }

  /** Append chars to the current word without moving the cursor. Return the
      number of characters that were added in the current word. */
  int append_chars(CharSequence s, int start, int end)
  {
    int i = start;
    int len = _w.length();
    int prev = (len > 0) ? _w.charAt(len - 1) : ' ';
    while (i < end)
    {
      int c = Character.codePointAt(s, i);
      int next_i = i + Character.charCount(c);
      // A hyphen after the cursor is part of the word only if a letter
      // follows.
      boolean hyphen = is_inner_hyphen(prev, c) && next_i < end
        && is_word_char(Character.codePointAt(s, next_i));
      if (!is_word_char(c) && !hyphen)
        break;
      _w.appendCodePoint(c);
      prev = c;
      i = next_i;
    }
    return i - start;
  }

  /** Refresh the current word by immediately querying the editor. */
  public void refresh_current_word()
  {
    Logs.debug("Refresh current word");
    _refresh_pending = false;
    if (_ic == null)
      return;
    if (_has_selection)
      set_current_word(null, null);
    else if (VERSION.SDK_INT >= 31)
    {
      SurroundingText st =
        _ic.getSurroundingText(CONTEXT_LENGTH, CONTEXT_LENGTH, 0);
      if (st == null)
        set_current_word(null, null);
      else
      {
        CharSequence text = st.getText();
        int sel = st.getSelectionStart();
        // Updates of the selection can be late, the editor knows better.
        if (st.getOffset() >= 0)
          _cursor = st.getOffset() + sel;
        set_current_word(text.subSequence(0, sel),
            text.subSequence(sel, text.length()));
      }
    }
    else
      set_current_word(_ic.getTextBeforeCursor(CONTEXT_LENGTH, 0),
          _ic.getTextAfterCursor(CONTEXT_LENGTH, 0));
  }

  /** Set the current word from the text surrounding the cursor. Arguments are
      [null] if the text is not known. */
  void set_current_word(CharSequence before, CharSequence after)
  {
    // Editors might give more than requested.
    if (before != null && before.length() > CONTEXT_LENGTH)
      before = before.subSequence(before.length() - CONTEXT_LENGTH,
          before.length());
    if (after != null && after.length() > CONTEXT_LENGTH)
      after = after.subSequence(0, CONTEXT_LENGTH);
    _w.setLength(0);
    _w_cursor = 0;
    _char_after = '\0';
    _context_before = null;
    _before.setLength(0);
    String word_after = _word_after;
    _word_after = null;
    if (before != null)
    {
      // Less text than requested, it's the beginning.
      if (before.length() < CONTEXT_LENGTH)
        _before.append('\n');
      int saved_cursor = _cursor;
      type_chars(before);
      _cursor = saved_cursor;
      _context_before = context_before(before, _w.length());
      if (after != null)
      {
        int before_len = _w.length();
        int len = append_chars(after, 0, after.length());
        _w_cursor = -len;
        if (len < after.length())
          _char_after = after.charAt(len);
        // The word was being typed in front of [word_after], it still ends
        // there if the text agrees.
        if (word_after != null && before_len > 0
            && _w.toString().endsWith(word_after)
            && _w.length() - word_after.length() >= before_len)
        {
          _w.setLength(_w.length() - word_after.length());
          _w_cursor += word_after.length();
          _word_after = word_after;
          _word_after_char_after = _char_after;
          _char_after = word_after.charAt(0);
        }
      }
    }
    callback();
  }

  /** Wait some time to let the editor finishes reacting to changes and call
      [refresh_current_word]. */
  void delayed_refresh()
  {
    delayed_refresh(50);
  }

  void delayed_refresh(int delay_ms)
  {
    _refresh_pending = true;
    _handler.postDelayed(delayed_refresh_run, delay_ms);
  }

  Runnable delayed_refresh_run = new Runnable()
  {
    public void run()
    {
      if (_refresh_pending)
        refresh_current_word();
    }
  };

  /** A word is the longest consecutive sequence for which [is_word_char]
      returns [true]. */
  public static boolean is_word_char(int c)
  {
    return Character.isLetterOrDigit(c) || (c == '\'');
  }

  /** A hyphen that follows a letter is part of the word, like in
      "что-нибудь" or "well-known". */
  static boolean is_inner_hyphen(int prev, int c)
  {
    return c == '-' && Character.isLetterOrDigit(prev);
  }

  /** Whether the word ends with a hyphen, which is not a complete word. */
  public static boolean ends_with_hyphen(String w)
  {
    return w.length() > 0 && w.charAt(w.length() - 1) == '-';
  }

  public static interface Callback
  {
    public void currently_typed_word(String word);
  }
}
