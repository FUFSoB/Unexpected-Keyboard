package juloo.keyboard2;

import android.annotation.SuppressLint;
import android.media.AudioManager;
import android.os.Build.VERSION;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.util.SparseArray;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.SurroundingText;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import juloo.keyboard2.dict.NextWords;
import juloo.keyboard2.ja.Composer;
import juloo.keyboard2.suggestions.Suggestions;

public final class KeyEventHandler
  implements Config.IKeyEventHandler,
             ClipboardHistoryService.ClipboardPasteCallback,
             CurrentlyTypedWord.Callback
{
  Config _config;
  IReceiver _recv;
  Autocapitalisation _autocap;
  Suggestions _suggestions;
  CurrentlyTypedWord _typedword;
  /** State of the system modifiers. It is updated whether a modifier is down
      or up and a corresponding key event is sent. */
  Pointers.Modifiers _mods;
  /** Consistent with [_mods]. This is a mutable state rather than computed
      from [_mods] to ensure that the meta state is correct while up and down
      events are sent for the modifier keys. */
  int _meta_state = 0;
  /** Whether to force sending arrow keys to move the cursor when
      [setSelection] could be used instead. */
  boolean _move_cursor_force_fallback = false;
  /** Remember the action that was handled. This is used by autocorrect. */
  LastAction _last_action = null;
  /** The last key typed a letter and the cursor didn't move since, see
      [Latin_case_or_switch]. */
  boolean _just_typed_letter = false;
  LastAction _next_last_action = null;
  /** Japanese input, used while the current layout has [ime="ja"]. The text
      being composed is shown in the editor with [setComposingText] and
      committed when converted or when an other key is pressed. */
  final Composer _composer = new Composer();
  boolean _ja_active = false;
  /** Autocapitalisation is paused while Japanese input is active. */
  boolean _ja_autocap_paused = false;
  /** Position of the composition in the editor, learned from
      [selection_updated]. [-1] when not known yet. */
  int _compose_start = -1;
  /** Longest the composition has been. Updates of the selection lag behind,
      they are compared with this rather than the current length. */
  int _compose_max_len = 0;

  public KeyEventHandler(Config conf, IReceiver recv, Suggestions sg)
  {
    _config = conf;
    _recv = recv;
    Handler handler = recv.getHandler();
    _autocap = new Autocapitalisation(handler,
        this.new Autocapitalisation_callback());
    _mods = Pointers.Modifiers.EMPTY;
    _suggestions = sg;
    _typedword = new CurrentlyTypedWord(handler, this);
  }

  /** Editing just started. */
  public void started()
  {
    InputConnection ic = _recv.getCurrentInputConnection();
    _autocap.started(_config, ic);
    _last_action = null;
    _next_last_action = null;
    _just_typed_letter = false;
    _auto_space_cursor = -1;
    _auto_space_skipped = false;
    // Before [_typedword], which queries the suggestions for the initial word.
    _suggestions.started();
    _typedword.started(_config, ic);
    _move_cursor_force_fallback =
      _config.editor_config.should_move_cursor_force_fallback;
    // The composition belonged to the previous editor. The input might also
    // have been restarted, leave the text as it is.
    if (!_composer.is_empty() && ic != null)
      ic.finishComposingText();
    _composer.reset();
    _composer.learning = _suggestions.learning();
    _compose_start = -1;
    _compose_max_len = 0;
    _ja_active = false;
    refresh_ime();
  }

  /** Suggestions were turned on or off while editing, see
      [Config.private_mode]. */
  public void suggestions_changed()
  {
    _suggestions.started();
    _composer.learning = _suggestions.learning();
    dictionary_changed();
  }

  /** Selection has been updated. */
  public void selection_updated(int oldSelStart, int newSelStart, int newSelEnd,
      int candidatesStart, int candidatesEnd)
  {
    if (_ja_active && !_composer.is_empty())
      ja_selection_updated(newSelStart, newSelEnd, candidatesStart,
          candidatesEnd);
    // The cursor was moved, not by typing. Updates might lag behind when typing
    // fast.
    int expected = _typedword.cursor();
    if (newSelStart != newSelEnd || !(newSelStart == expected
          || (oldSelStart < newSelStart && newSelStart < expected)))
    {
      _last_action = LastAction.CURSOR_MOVED;
      _just_typed_letter = false;
      // The user might be going back to fix the correction.
      _corrected_touches = null;
    }
    _autocap.selection_updated(oldSelStart, newSelStart);
    _typedword.selection_updated(oldSelStart, newSelStart, newSelEnd);
  }

  /** A key is being pressed. There will not necessarily be a corresponding
      [key_up] event. */
  @Override
  public void key_down(KeyValue key, boolean isSwipe)
  {
    if (key == null)
      return;
    // Stop auto capitalisation when pressing some keys
    switch (key.getKind())
    {
      case Modifier:
        switch (key.getModifier())
        {
          case CTRL:
          case ALT:
          case META:
          case CAPS:
          case CAPS_HOLD:
            _autocap.stop();
            break;
        }
        break;
      case Compose_pending:
        _autocap.stop();
        break;
      case Slider:
        // Don't wait for the next key_up and move the cursor right away. This
        // is called after the trigger distance have been travelled.
        handle_slider(key.getSlider(), key.getSliderRepeat(), true);
        break;
      default: break;
    }
  }

  /** A key has been released. */
  @Override
  public void key_up(KeyValue key, Pointers.Modifiers mods)
  {
    if (key == null)
      return;
    refresh_ime();
    _next_last_action = LastAction.OTHER;
    // Switching layer doesn't change the text.
    KeyValue.Kind kind = key.getKind();
    if (kind != KeyValue.Kind.Modifier && kind != KeyValue.Kind.Event
        && kind != KeyValue.Kind.Compose_pending)
    {
      _prev_auto_space_cursor = _auto_space_cursor;
      _prev_auto_space_skipped = _auto_space_skipped;
      _auto_space_cursor = -1;
      _auto_space_skipped = false;
    }
    // A modifier key types nothing. Its release must not press the held
    // modifiers again, eg. Caps held while it unlocks Caps Lock.
    if (kind != KeyValue.Kind.Modifier)
    {
      Pointers.Modifiers old_mods = _mods;
      update_meta_state(mods);
      if (!(_ja_active && handle_japanese(key)))
        handle_key(key);
      update_meta_state(old_mods);
    }
    _last_action = _next_last_action;
    learn_replaced_touch();
    // The autocorrection can no longer be undone after another key.
    if (_corrected_touches_fresh)
      _corrected_touches_fresh = false;
    else if (_corrected_touches != null)
      learn_corrected_touches();
    if (kind == KeyValue.Kind.Char)
      _just_typed_letter = Character.isLetter(key.getChar());
    else if (kind != KeyValue.Kind.Modifier && !(kind == KeyValue.Kind.Stateful
          && key.getStateful() == KeyValue.Stateful.Latin_case_or_switch))
      _just_typed_letter = false;
    // Typing on a layout makes it the first the layout switching key goes
    // back to.
    if (kind == KeyValue.Kind.Char || kind == KeyValue.Kind.String)
      _config.current_layout_used();
  }

  void handle_key(KeyValue key)
  {
    switch (key.getKind())
    {
      case Char: handle_char(key.getChar()); break;
      case String: handle_string(key.getString()); break;
      case Event: _recv.handle_event_key(key.getEvent()); break;
      case Keyevent: handle_keyevent(key.getKeyevent()); break;
      case Modifier: break;
      case Editing: handle_editing_key(key.getEditing()); break;
      case Compose_pending: _recv.set_compose_pending(true); break;
      case Slider: handle_slider(key.getSlider(), key.getSliderRepeat(), false); break;
      case Macro: evaluate_macro(key.getMacro()); break;
      case Stateful: handle_stateful(key.getStateful()); break;
    }
  }

  @Override
  public void mods_changed(Pointers.Modifiers mods)
  {
    // Typing text, Caps is held for the system only around the keys pressed
    // meanwhile, see [key_up]: a tap on it doesn't reach the app. A physical
    // keyboard sends every press.
    if (!_config.input_physical)
      mods = mods.without(KeyValue.Modifier.CAPS_HOLD);
    update_meta_state(mods);
  }

  @Override
  public void suggestion_entered(String text)
  {
    // Completion keys without a suggestion.
    if (text.isEmpty())
      return;
    if (_ja_active && !_composer.is_empty())
    {
      ja_accept(text);
      _last_action = LastAction.OTHER;
      return;
    }
    String clip = _suggestions.clipboard_text(text);
    if (clip != null)
    {
      send_text(clip);
      _last_action = LastAction.OTHER;
      return;
    }
    ClipboardHistoryService.Clip image = _suggestions.clipboard_image(text);
    if (image != null)
    {
      paste_clip(image);
      _last_action = LastAction.OTHER;
      return;
    }
    // Don't add a space in the middle of the text, unless the word was typed
    // in front of an other word, which would be joined to it. Nor after an
    // emoji at the end, like other keyboards: some apps treat a message made
    // of only an emoji specially but not when a space follows, eg. Telegram
    // animates it.
    char after = _typedword.char_after();
    boolean emoji = NextWords.is_emoji(text);
    boolean before_word = _typedword.is_before_word();
    boolean add_space = _config.suggestions_add_space
      && (before_word || (!emoji && (after == '\0' || after == '\n')));
    String word_to_add = _suggestions.word_to_add(text);
    if (word_to_add != null)
    {
      _suggestions.add_to_personal_dictionary(word_to_add);
      text = word_to_add;
    }
    Correction reverted = (_revertable != null
        && text.equals(_revertable.original)) ? _revertable : null;
    if (reverted != null)
      reject_correction(reverted.original, reverted.word,
          _typedword.text_before());
    else if (!_suggestions.emoji_entered(text, _typedword.text_before()))
      _suggestions.learn(text, _typedword.text_before());
    replace_typed_word(text, add_space ? " " : "", false);
    if (add_space)
    {
      _auto_space_cursor = _typedword.cursor();
      // Punctuation goes before the space, which still separates the words.
      _auto_space_skipped = before_word;
    }
    else if (after == ' ' && !emoji && skip_space_after())
    {
      // Continue typing after the word, like after an added space.
      _auto_space_cursor = _typedword.cursor();
      _auto_space_skipped = true;
    }
    // The candidates view doesn't go through [key_up].
    _last_action = LastAction.SUGGESTION_ENTERED;
  }

  /** Replace the typed word and insert [suffix] after it. [autocorrect] is
      [false] if the word was chosen by the user. */
  void replace_typed_word(String word, String suffix, boolean autocorrect)
  {
    String old = _typedword.get();
    int cur_rel = _typedword.cursor_relative();
    // The word is estimated from what was typed and the editor reports the
    // changes late. Removing an outdated word would remove other text, and cut
    // emojis in half.
    int split = old.length() + cur_rel;
    if (!text_around_cursor_is(old.substring(0, split), old.substring(split)))
    {
      _typedword.refresh_current_word();
      old = _typedword.get();
      cur_rel = _typedword.cursor_relative();
    }
    String text = word + suffix;
    String context = autocorrect ? query_context_before(old.length()) : null;
    _next_last_action = LastAction.SUGGESTION_ENTERED;
    replace_surrounding_text(old.length() + cur_rel, -cur_rel, text);
    // There's nothing to undo if the word didn't change.
    last_replaced_word = old.equals(word) ? null : old;
    last_replacement = word;
    last_replacement_word_len = text.length();
    last_replacement_suffix = suffix;
    last_replacement_cursor = _typedword.cursor();
    last_replacement_autocorrect = autocorrect;
    if (autocorrect && last_replaced_word != null && context != null)
      remember_correction(new Correction(word, old, context));
    if (autocorrect)
    {
      _corrected_touches = corrected_touches(old, word);
      _corrected_touches_fresh = true;
    }
    // Not for the case or the accents, the signal would lose its meaning.
    if (autocorrect && last_replaced_word != null
        && _config.touch_autocorrect_feedback
        && !Suggestions.is_same_word(old, word))
      _recv.autocorrected();
  }

  @Override
  public void paste_from_clipboard_pane(ClipboardHistoryService.Clip clip)
  {
    paste_clip(clip);
  }

  /** Insert a clip from the history or the clipboard suggestion. An image
      that the editor doesn't accept is put in the system clipboard instead,
      for the user to paste it. */
  void paste_clip(ClipboardHistoryService.Clip clip)
  {
    if (!clip.is_image())
    {
      send_text(clip.text);
      return;
    }
    ClipboardHistoryService service = ClipboardHistoryService.instance();
    if (service == null)
      return;
    if (!commit_image(service, clip))
      service.copy_to_system_clipboard(clip);
  }

  boolean commit_image(ClipboardHistoryService service,
      ClipboardHistoryService.Clip clip)
  {
    EditorInfo info = _recv.getCurrentInputEditorInfo();
    if (!ClipboardHistoryService.editor_accepts(info, clip))
      return false;
    if (_ja_active)
      ja_commit();
    return service.commit_image(_recv.getCurrentInputConnection(), info, clip);
  }

  /** Paste with [commitContent] if the clipboard contains an image that the
      editor accepts. Editors don't always handle pasting images with the paste
      action or Ctrl+V but might accept images from the keyboard. Returns
      [false] if nothing was done. */
  boolean paste_image_from_clipboard()
  {
    ClipboardHistoryService service = ClipboardHistoryService.instance();
    ClipboardHistoryService.Clip clip =
      (service == null) ? null : service.current_image();
    return clip != null && commit_image(service, clip);
  }

  @Override
  public void currently_typed_word(String word)
  {
    // Japanese input shows its own candidates.
    if (_ja_active)
      return;
    _revertable = find_correction(word, _typedword.context_before());
    _suggestions.currently_typed_word(word,
        (_revertable == null) ? null : _revertable.original,
        _typedword.text_before());
  }

  /** The clipboard changed or a screenshot was taken: update the clipboard
      suggestion, which is shown while no word is typed. */
  public void clipboard_changed()
  {
    if (_ja_active)
    {
      if (_composer.is_empty())
        ja_show_candidates();
      return;
    }
    if (_typedword.get().isEmpty())
      currently_typed_word("");
  }

  public void dictionary_changed()
  {
    if (_ja_active)
    {
      ja_show_candidates();
      return;
    }
    // Refresh the suggestions immediately after dictionary changed.
    _suggestions.currently_typed_word(_typedword.get(),
        _typedword.text_before());
  }

  /** Update [_mods] to be consistent with the [mods], sending key events if
      needed. */
  void update_meta_state(Pointers.Modifiers mods)
  {
    // Released modifiers
    Iterator<KeyValue> it = _mods.diff(mods);
    while (it.hasNext())
      sendMetaKeyForModifier(it.next(), false);
    // Activated modifiers
    it = mods.diff(_mods);
    while (it.hasNext())
      sendMetaKeyForModifier(it.next(), true);
    _mods = mods;
  }

  // private void handleDelKey(int before, int after)
  // {
  //  CharSequence selection = getCurrentInputConnection().getSelectedText(0);

  //  if (selection != null && selection.length() > 0)
  //  getCurrentInputConnection().commitText("", 1);
  //  else
  //  getCurrentInputConnection().deleteSurroundingText(before, after);
  // }

  void sendMetaKey(int eventCode, int meta_flags, boolean down)
  {
    if (down)
    {
      _meta_state = _meta_state | meta_flags;
      send_keyevent(KeyEvent.ACTION_DOWN, eventCode, _meta_state);
    }
    else
    {
      send_keyevent(KeyEvent.ACTION_UP, eventCode, _meta_state);
      _meta_state = _meta_state & ~meta_flags;
    }
  }

  void sendMetaKeyForModifier(KeyValue kv, boolean down)
  {
    switch (kv.getKind())
    {
      case Modifier:
        switch (kv.getModifier())
        {
          case CTRL:
            sendMetaKey(KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.META_CTRL_LEFT_ON | KeyEvent.META_CTRL_ON, down);
            break;
          case ALT:
            sendMetaKey(KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.META_ALT_LEFT_ON | KeyEvent.META_ALT_ON, down);
            break;
          case SHIFT:
            sendMetaKey(KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.META_SHIFT_LEFT_ON | KeyEvent.META_SHIFT_ON, down);
            break;
          case META:
            sendMetaKey(KeyEvent.KEYCODE_META_LEFT, KeyEvent.META_META_LEFT_ON | KeyEvent.META_META_ON, down);
            break;
          case CAPS_HOLD:
            // Held like a physical Caps key, for remapped Caps. No meta flag:
            // [META_CAPS_LOCK_ON] would make the app type capitals.
            sendMetaKey(KeyEvent.KEYCODE_CAPS_LOCK, 0, down);
            break;
          default:
            break;
        }
        break;
    }
  }

  void handle_keyevent(int keyCode)
  {
    // Ctrl+V
    int mods = _meta_state & (KeyEvent.META_CTRL_ON | KeyEvent.META_ALT_ON
        | KeyEvent.META_META_ON | KeyEvent.META_SHIFT_ON);
    if (keyCode == KeyEvent.KEYCODE_V && mods == KeyEvent.META_CTRL_ON
        && paste_image_from_clipboard())
      return;
    if (handle_media_key(keyCode))
      return;
    send_key_down_up(keyCode);
  }

  /** Media and volume keys sent to the editor are ignored by the system, they
      are sent to the active media session or change the volume instead.
      Returns [false] if the key is not one of them. */
  boolean handle_media_key(int keyCode)
  {
    int adjust;
    switch (keyCode)
    {
      case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
      case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
      case KeyEvent.KEYCODE_MEDIA_NEXT:
      case KeyEvent.KEYCODE_MEDIA_STOP:
        AudioManager audio = _recv.audio_manager();
        long now = SystemClock.uptimeMillis();
        audio.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0));
        audio.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0));
        return true;
      case KeyEvent.KEYCODE_VOLUME_UP: adjust = AudioManager.ADJUST_RAISE; break;
      case KeyEvent.KEYCODE_VOLUME_DOWN: adjust = AudioManager.ADJUST_LOWER; break;
      case KeyEvent.KEYCODE_VOLUME_MUTE:
        if (VERSION.SDK_INT < 23)
          return false;
        adjust = AudioManager.ADJUST_TOGGLE_MUTE;
        break;
      default: return false;
    }
    _recv.audio_manager().adjustSuggestedStreamVolume(adjust,
        AudioManager.USE_DEFAULT_STREAM_TYPE, AudioManager.FLAG_SHOW_UI);
    return true;
  }

  void send_key_down_up(int keyCode)
  {
    send_key_down_up(keyCode, _meta_state);
  }

  /** Ignores currently pressed system modifiers. */
  void send_key_down_up(int keyCode, int metaState)
  {
    send_keyevent(KeyEvent.ACTION_DOWN, keyCode, metaState);
    send_keyevent(KeyEvent.ACTION_UP, keyCode, metaState);
  }

  /** Time at which the last down event was sent for each key codes. */
  final SparseArray<Long> _key_down_time = new SparseArray<Long>();

  void send_keyevent(int eventAction, int eventCode, int metaState)
  {
    InputConnection conn = _recv.getCurrentInputConnection();
    if (conn == null)
      return;
    // Some applications (eg. Chrome) crash when the time is not consistent.
    long now = SystemClock.uptimeMillis();
    if (eventAction == KeyEvent.ACTION_DOWN)
      _key_down_time.put(eventCode, now);
    long down_time = _key_down_time.get(eventCode, now);
    if (_config.input_physical && _mods.has(KeyValue.Modifier.CAPS))
      metaState |= KeyEvent.META_CAPS_LOCK_ON;
    int keyCode = eventCode;
    int scanCode = 0;
    if ((eventCode & KeyValue.KEYEVENT_SCANCODE_FLAG) != 0)
    {
      keyCode = KeyEvent.KEYCODE_UNKNOWN;
      scanCode = eventCode & ~KeyValue.KEYEVENT_SCANCODE_FLAG;
    }
    conn.sendKeyEvent(new KeyEvent(down_time, now, eventAction, keyCode, 0,
          metaState, KeyCharacterMap.VIRTUAL_KEYBOARD, scanCode,
          KeyEvent.FLAG_SOFT_KEYBOARD | KeyEvent.FLAG_KEEP_TOUCH_MODE));
    if (eventAction == KeyEvent.ACTION_UP)
    {
      _autocap.event_sent(eventCode, metaState);
      _typedword.event_sent(eventCode, metaState);
    }
  }

  void send_text(String text)
  {
    InputConnection conn = _recv.getCurrentInputConnection();
    if (conn == null)
      return;
    if (_ja_active)
      ja_commit();
    _autocap.typed(text);
    _typedword.typed(text);
    conn.commitText(text, 1);
  }

  void replace_surrounding_text(int remove_before, int remove_after,
      String new_text)
  {
    InputConnection conn = _recv.getCurrentInputConnection();
    if (conn == null)
      return;
    conn.beginBatchEdit();
    conn.deleteSurroundingText(remove_before, remove_after);
    conn.commitText(new_text, 1);
    _autocap.replaced(remove_before, new_text);
    _typedword.remove_surrounding_text(remove_before, remove_after);
    _typedword.typed(new_text);
    conn.endBatchEdit();
  }

  /** See {!InputConnection.performContextMenuAction}. */
  void send_context_menu_action(int id)
  {
    InputConnection conn = _recv.getCurrentInputConnection();
    if (conn == null)
      return;
    conn.performContextMenuAction(id);
  }

  void paste(int context_menu_action)
  {
    if (context_menu_action == android.R.id.paste && paste_image_from_clipboard())
      return;
    String text = _config.editor_config.should_paste_as_text ?
      ClipboardHistoryService.get_current_text() : null;
    if (text != null)
      send_text(text);
    else
      send_context_menu_action(context_menu_action);
  }

  @SuppressLint("InlinedApi")
  void handle_editing_key(KeyValue.Editing ev)
  {
    switch (ev)
    {
      case COPY: if(_typedword.is_selection_not_empty()) send_context_menu_action(android.R.id.copy); break;
      case PASTE: paste(android.R.id.paste); break;
      case CUT: if(_typedword.is_selection_not_empty()) send_context_menu_action(android.R.id.cut); break;
      case SELECT_ALL: send_context_menu_action(android.R.id.selectAll); break;
      case SHARE: send_context_menu_action(android.R.id.shareText); break;
      case PASTE_PLAIN: paste(android.R.id.pasteAsPlainText); break;
      case UNDO: send_context_menu_action(android.R.id.undo); break;
      case REDO: send_context_menu_action(android.R.id.redo); break;
      case REPLACE: send_context_menu_action(android.R.id.replaceText); break;
      case ASSIST: send_context_menu_action(android.R.id.textAssist); break;
      case AUTOFILL: send_context_menu_action(android.R.id.autofill); break;
      case DELETE_WORD: send_key_down_up(KeyEvent.KEYCODE_DEL, KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON); break;
      case FORWARD_DELETE_WORD: send_key_down_up(KeyEvent.KEYCODE_FORWARD_DEL, KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON); break;
      case SELECTION_CANCEL: cancel_selection(); break;
      case SPACE_BAR: handle_space_bar(); break;
      case BACKSPACE: handle_backspace(); break;
    }
  }

  static ExtractedTextRequest _move_cursor_req = null;

  /** Query the cursor position. The extracted text is empty. Returns [null] if
      the editor doesn't support this operation. */
  ExtractedText get_cursor_pos(InputConnection conn)
  {
    if (_move_cursor_req == null)
    {
      _move_cursor_req = new ExtractedTextRequest();
      _move_cursor_req.hintMaxChars = 0;
    }
    return conn.getExtractedText(_move_cursor_req, 0);
  }

  /** [r] might be negative, in which case the direction is reversed. */
  void handle_slider(KeyValue.Slider s, int r, boolean key_down)
  {
    switch (s)
    {
      case Cursor_left: move_cursor(-r); break;
      case Cursor_right: move_cursor(r); break;
      case Cursor_up: move_cursor_vertical(-r); break;
      case Cursor_down: move_cursor_vertical(r); break;
      case Selection_cursor_left: move_cursor_sel(r, true, key_down); break;
      case Selection_cursor_right: move_cursor_sel(r, false, key_down); break;
    }
  }

  void handle_stateful(KeyValue.Stateful st)
  {
    switch (st)
    {
      case Complete_first:
      case Complete_second:
      case Complete_third:
      case Complete_emoji:
        suggestion_entered(st.toString());
        break;
      case Ja_modify_or_switch:
        if (is_composing())
        {
          if (_composer.modify_last())
            ja_update();
        }
        else if (_config.layouts.size() > 1)
          _recv.handle_event_key(KeyValue.Event.SWITCH_RECENT);
        break;
      case Latin_case_or_switch:
        if (!toggle_case_before_cursor() && _config.layouts.size() > 1)
          _recv.handle_event_key(KeyValue.Event.SWITCH_RECENT);
        break;
      case Ja_space:
      case Ja_space_named:
        KeyValue space = KeyValue.getKeyByName("space");
        if (!(_ja_active && handle_japanese(space)))
          handle_key(space);
        break;
    }
  }

  /** Whether a letter was just typed, which the [Latin_case_or_switch] key
      changes the case of, like Gboard. */
  boolean can_toggle_case()
  {
    return _just_typed_letter && !_typedword.is_selection_not_empty();
  }

  /** Change the case of the letter before the cursor. Returns [false] if no
      word is being typed. */
  boolean toggle_case_before_cursor()
  {
    if (!can_toggle_case())
      return false;
    InputConnection conn = _recv.getCurrentInputConnection();
    if (conn == null)
      return false;
    CharSequence before = conn.getTextBeforeCursor(1, 0);
    if (before == null || before.length() != 1
        || !Character.isLetter(before.charAt(0)))
      return false;
    char c = before.charAt(0);
    char t = Character.isUpperCase(c) ? Character.toLowerCase(c)
      : Character.toUpperCase(c);
    if (t == c)
      return false;
    conn.beginBatchEdit();
    conn.deleteSurroundingText(1, 0);
    conn.commitText(String.valueOf(t), 1);
    conn.endBatchEdit();
    return true;
  }

  /** Label of the [Latin_case_or_switch] key. */
  public String latin_case_label()
  {
    return (can_toggle_case() || _config.layouts.size() <= 1) ? "a⇔A"
      : String.valueOf(GLOBE_ICON);
  }

  /** Whether Japanese text is being composed. */
  public boolean is_composing()
  {
    return _ja_active && !_composer.is_empty();
  }

  /** Label of the stateful Japanese keys, see [KeyValue.Stateful]. */
  public String ja_key_label(KeyValue.Stateful st)
  {
    boolean composing = is_composing();
    switch (st)
    {
      case Ja_modify_or_switch:
        return (composing || _config.layouts.size() <= 1) ? "゛゜"
          : String.valueOf(GLOBE_ICON);
      case Ja_space:
        return composing ? "変換" : String.valueOf(SPACE_ICON);
      case Ja_space_named:
        return composing ? "変換" : "日本語";
    }
    return "";
  }

  /** Glyphs of the key font. */
  static final char GLOBE_ICON = '\uE01D';
  static final char SPACE_ICON = '\uE00D';

  /** Move the cursor right or left, if possible without sending key events.
      Unlike arrow keys, the selection is not removed even if shift is not on.
      Falls back to sending arrow keys events if the editor do not support
      moving the cursor or a modifier other than shift is pressed. */
  void move_cursor(int d)
  {
    InputConnection conn = _recv.getCurrentInputConnection();
    if (conn == null)
      return;
    ExtractedText et = get_cursor_pos(conn);
    if (et != null && can_set_selection(conn))
    {
      int sel_start = et.selectionStart;
      int sel_end = et.selectionEnd;
      // Continue expanding the selection even if shift is not pressed
      if (sel_end != sel_start)
      {
        sel_end += d;
        if (sel_end == sel_start) // Avoid making the selection empty
          sel_end += d;
      }
      else
      {
        sel_end += d;
        // Leave 'sel_start' where it is if shift is pressed
        if ((_meta_state & KeyEvent.META_SHIFT_ON) == 0)
          sel_start = sel_end;
      }
      if (conn.setSelection(sel_start, sel_end))
        return; // Fallback to sending key events if [setSelection] failed
    }
    move_cursor_fallback(d);
  }

  /** Move one of the two side of a selection. If [sel_left] is true, the left
      position is moved, otherwise the right position is moved. */
  void move_cursor_sel(int d, boolean sel_left, boolean key_down)
  {
    InputConnection conn = _recv.getCurrentInputConnection();
    if (conn == null)
      return;
    ExtractedText et = get_cursor_pos(conn);
    if (et != null && can_set_selection(conn))
    {
      int sel_start = et.selectionStart;
      int sel_end = et.selectionEnd;
      // Reorder the selection when the slider has just been pressed. The
      // selection might have been reversed if one end crossed the other end
      // with a previous slider.
      if (key_down && sel_start > sel_end)
      {
        sel_start = et.selectionEnd;
        sel_end = et.selectionStart;
      }
      do
      {
        if (sel_left)
          sel_start += d;
        else
          sel_end += d;
        // Move the cursor twice if moving it once would make the selection
        // empty and stop selection mode.
      } while (sel_start == sel_end);
      if (conn.setSelection(sel_start, sel_end))
        return; // Fallback to sending key events if [setSelection] failed
    }
    move_cursor_fallback(d);
  }

  /** Returns whether the selection can be set using [conn.setSelection()].
      This can happen on Termux or when system modifiers are activated for
      example. */
  boolean can_set_selection(InputConnection conn)
  {
    final int system_mods =
      KeyEvent.META_CTRL_ON | KeyEvent.META_ALT_ON | KeyEvent.META_META_ON;
    return !_move_cursor_force_fallback && (_meta_state & system_mods) == 0;
  }

  void move_cursor_fallback(int d)
  {
    if (d < 0)
      send_key_down_up_repeat(KeyEvent.KEYCODE_DPAD_LEFT, -d);
    else
      send_key_down_up_repeat(KeyEvent.KEYCODE_DPAD_RIGHT, d);
  }

  /** Move the cursor up and down. This sends UP and DOWN key events that might
      make the focus exit the text box. */
  void move_cursor_vertical(int d)
  {
    if (d < 0)
      send_key_down_up_repeat(KeyEvent.KEYCODE_DPAD_UP, -d);
    else
      send_key_down_up_repeat(KeyEvent.KEYCODE_DPAD_DOWN, d);
  }

  void evaluate_macro(KeyValue[] keys)
  {
    if (keys.length == 0)
      return;
    // Ignore modifiers that are activated at the time the macro is evaluated
    mods_changed(Pointers.Modifiers.EMPTY);
    evaluate_macro_loop(keys, 0, Pointers.Modifiers.EMPTY, _autocap.pause());
  }

  /** Evaluate the macro asynchronously to make sure event are processed in the
      right order. */
  void evaluate_macro_loop(final KeyValue[] keys, int i, Pointers.Modifiers mods, final boolean autocap_paused)
  {
    boolean should_delay = false;
    KeyValue kv = KeyModifier.modify_no_modmap(keys[i], mods);
    if (kv != null)
    {
      if (kv.hasFlagsAny(KeyValue.FLAG_LATCH))
      {
        // Non-special latchable keys clear latched modifiers
        if (!kv.hasFlagsAny(KeyValue.FLAG_SPECIAL))
          mods = Pointers.Modifiers.EMPTY;
        mods = mods.with_extra_mod(kv);
      }
      else
      {
        key_down(kv, false);
        key_up(kv, mods);
        mods = Pointers.Modifiers.EMPTY;
      }
      should_delay = wait_after_macro_key(kv);
    }
    i++;
    if (i >= keys.length) // Stop looping
    {
      _autocap.unpause(autocap_paused);
    }
    else if (should_delay)
    {
      // Add a delay before sending the next key to avoid race conditions
      // causing keys to be handled in the wrong order. Notably, KeyEvent keys
      // handling is scheduled differently than the other edit functions.
      final int i_ = i;
      final Pointers.Modifiers mods_ = mods;
      _recv.getHandler().postDelayed(new Runnable() {
        public void run()
        {
          evaluate_macro_loop(keys, i_, mods_, autocap_paused);
        }
      }, 1000/30);
    }
    else
      evaluate_macro_loop(keys, i, mods, autocap_paused);
  }

  boolean wait_after_macro_key(KeyValue kv)
  {
    switch (kv.getKind())
    {
      case Keyevent:
      case Editing:
      case Event:
        return true;
      case Slider:
        return _move_cursor_force_fallback;
      default:
        return false;
    }
  }

  /** Repeat calls to [send_key_down_up]. */
  void send_key_down_up_repeat(int event_code, int repeat)
  {
    while (repeat-- > 0)
      send_key_down_up(event_code);
  }

  void cancel_selection()
  {
    InputConnection conn = _recv.getCurrentInputConnection();
    if (conn == null)
      return;
    ExtractedText et = get_cursor_pos(conn);
    if (et == null) return;
    final int curs = et.selectionStart;
    // Notify the receiver as Android's [onUpdateSelection] is not triggered.
    if (conn.setSelection(curs, curs))
      _recv.selection_state_changed(false);
  }

  /** The word that was replaced by a suggestion when the last action was to
      enter a suggestion (with the space bar or the candidates view) or [null]
      otherwise. */
  String last_replaced_word = null;
  /** Length of the text before the cursor that should be replaced by
      backspace. */
  int last_replacement_word_len = 0;
  /** Text inserted after the word. */
  String last_replacement_suffix = "";
  /** Cursor position after the replacement. The replacement can't be undone if
      the cursor moved since. */
  int last_replacement_cursor = -1;
  boolean last_replacement_autocorrect = false;
  /** The word that replaced [last_replaced_word]. */
  String last_replacement = "";
  /** Words for which autocorrect was undone, in lower case. These are not
      corrected again. This is not persisted. */
  final Set<String> _autocorrect_rejected = new HashSet<String>();

  /** The autocorrection was not wanted, what was typed probably was. [before]
      is the text before the word. */
  void reject_correction(String original, String replacement, String before)
  {
    _autocorrect_rejected.add(original.toLowerCase(Locale.ROOT));
    _suggestions.unlearn(replacement, before);
    _suggestions.learn(original, before);
    Iterator<Correction> it = _corrections.iterator();
    while (it.hasNext())
    {
      Correction c = it.next();
      if (c.word.equals(replacement) && c.original.equals(original))
        it.remove();
    }
  }

  /** A word that was autocorrected. It's recognized when the cursor comes
      back to it by the text before it, which changes less often than its
      position. */
  static final class Correction
  {
    public final String word;
    public final String original;
    public final String context_before;

    public Correction(String w, String o, String c)
    {
      word = w;
      original = o;
      context_before = c;
    }
  }

  /** The last autocorrections, the most recent last. Not persisted. */
  final List<Correction> _corrections = new ArrayList<Correction>();
  static final int MAX_CORRECTIONS = 32;
  /** The correction of the word under the cursor, which can be undone by
      choosing the original word in the suggestions. */
  Correction _revertable = null;

  void remember_correction(Correction c)
  {
    _corrections.remove(find_correction(c.word, c.context_before));
    _corrections.add(c);
    if (_corrections.size() > MAX_CORRECTIONS)
      _corrections.remove(0);
  }

  /** The correction of [word] that follows [context_before] or [null]. */
  Correction find_correction(String word, String context_before)
  {
    if (context_before == null || word.isEmpty())
      return null;
    for (int i = _corrections.size() - 1; i >= 0; i--)
    {
      Correction c = _corrections.get(i);
      if (c.word.equals(word) && c.context_before.equals(context_before))
        return c;
    }
    return null;
  }

  /** The text before the [word_len] characters before the cursor. */
  String query_context_before(int word_len)
  {
    InputConnection conn = _recv.getCurrentInputConnection();
    if (conn == null)
      return null;
    CharSequence before = conn.getTextBeforeCursor(
        word_len + CurrentlyTypedWord.CONTEXT_BEFORE_LENGTH, 0);
    if (before == null)
      return null;
    return CurrentlyTypedWord.context_before(before, word_len);
  }

  /** Cursor position after a suggestion was entered and a space was added
      automatically. [-1] if the last key did something else. */
  int _auto_space_cursor = -1;
  /** Value of [_auto_space_cursor] before the current key. */
  int _prev_auto_space_cursor = -1;
  /** The space before [_auto_space_cursor] was already in the text, the
      cursor moved after it. */
  boolean _auto_space_skipped = false;
  boolean _prev_auto_space_skipped = false;

  /** Move the cursor after the character following it, which is a space.
      Returns [false] if the editor didn't move the cursor. */
  boolean skip_space_after()
  {
    InputConnection conn = _recv.getCurrentInputConnection();
    if (conn == null || !text_around_cursor_is("", " "))
      return false;
    // The position estimated by [_typedword] can be outdated, the cursor would
    // land elsewhere, possibly in the middle of an emoji.
    int c = editor_cursor(conn);
    if (c < 0)
      c = _typedword.cursor();
    c += 1;
    if (!conn.setSelection(c, c))
      return false;
    _typedword.skipped_char_after(c);
    return true;
  }

  /** The position of the cursor in the editor, [-1] if not known or if the
      selection is not empty. */
  int editor_cursor(InputConnection conn)
  {
    if (VERSION.SDK_INT >= 31)
    {
      SurroundingText st = conn.getSurroundingText(0, 0, 0);
      if (st != null && st.getOffset() >= 0)
        return (st.getSelectionStart() == st.getSelectionEnd()) ?
          st.getOffset() + st.getSelectionStart() : -1;
    }
    ExtractedText et = get_cursor_pos(conn);
    if (et == null || et.selectionStart != et.selectionEnd)
      return -1;
    return et.startOffset + et.selectionStart;
  }

  /** Whether the editor contains [before] just before the cursor and [after]
      just after. Text that the keyboard is about to remove is checked first,
      in case it changed without the keyboard knowing yet. Also [true] when the
      editor can't tell. */
  boolean text_around_cursor_is(String before, String after)
  {
    InputConnection conn = _recv.getCurrentInputConnection();
    if (conn == null)
      return true;
    if (before.length() > 0)
    {
      CharSequence b = conn.getTextBeforeCursor(before.length(), 0);
      if (b != null && !before.contentEquals(b))
        return false;
    }
    if (after.length() > 0)
    {
      CharSequence a = conn.getTextAfterCursor(after.length(), 0);
      if (a != null && !after.contentEquals(a))
        return false;
    }
    return true;
  }

  /** The word that should replace the typed word when it ends. Returns [null] if
      it shouldn't be replaced. */
  String autocorrection()
  {
    return autocorrection(_last_action);
  }

  @Override
  public boolean will_autocorrect()
  {
    // This is called while a key is being handled, [_last_action] is not
    // updated yet.
    return autocorrection(_next_last_action) != null;
  }

  String autocorrection(LastAction last_action)
  {
    if (_ja_active
        || !_config.space_bar_auto_complete
        || !_config.editor_config.autocorrect_allowed
        || _suggestions_hidden
        || _suggestions.count == 0
        || _typedword.is_selection_not_empty()
        || _typedword.cursor_relative() != 0
        || last_action != LastAction.OTHER)
      return null;
    String typed = _typedword.get();
    // Quotes and possessives like "students'" are not typos.
    if (typed.isEmpty() || is_apostrophe(typed.charAt(0))
        || is_apostrophe(typed.charAt(typed.length() - 1))
        || CurrentlyTypedWord.ends_with_hyphen(typed))
      return null;
    String w = _suggestions.suggestions[0];
    // Don't replace the typed word if unecessary to avoid flickering
    if (w.equals(typed)
        || _autocorrect_rejected.contains(typed.toLowerCase(Locale.ROOT)))
      return null;
    return w;
  }

  static boolean is_apostrophe(char c)
  {
    return c == '\'' || c == '\u2019';
  }

  /** The suggestions are not visible, autocorrect shouldn't happen. */
  boolean _suggestions_hidden = false;

  public void set_suggestions_hidden(boolean hidden)
  {
    _suggestions_hidden = hidden;
  }

  /** Implement autocorrect when enabled in the settings. The space bar always
      types a space, even when one follows the word: the cursor is there to
      insert a word. */
  void handle_space_bar()
  {
    if (_config.input_physical)
    {
      if (!send_char_keyevents(' '))
        send_text(" ");
      return;
    }
    String w = autocorrection();
    if (w != null)
    {
      _suggestions.learn(w, _typedword.text_before());
      replace_typed_word(w, " ", true);
    }
    else
    {
      learn_typed_word();
      send_text(" ");
    }
  }

  /** The typed word ends, remember it. */
  void learn_typed_word()
  {
    learn_touches();
    // A chosen suggestion was already learned.
    String w = _typedword.get();
    if (_last_action != LastAction.SUGGESTION_ENTERED
        && !_typedword.is_selection_not_empty()
        && _typedword.cursor_relative() == 0
        && !CurrentlyTypedWord.ends_with_hyphen(w))
      _suggestions.learn(w, _typedword.text_before());
  }

  /** The typed word ends and was kept as it is: learn where its letters were
      touched, see [TouchModel]. Only known words, their letters are likely
      the ones that were meant. */
  void learn_touches()
  {
    if (!can_learn_touches()
        || _last_action == LastAction.SUGGESTION_ENTERED)
      return;
    String w = _typedword.get();
    int length = w.codePointCount(0, w.length());
    if (length < 2 || _config.touch_trail.offsets_for(w) == null
        || !_suggestions.is_known(w))
      return;
    _config.touch_model.learn(_config.touch_trail, length);
  }

  /** Whether the touches can be learned, see [TouchModel]. Not in private
      mode. */
  boolean can_learn_touches()
  {
    return _config.touch_adaptive && _config.touch_model != null
        && _config.private_mode == Config.PRIVATE_OFF
        && _config.editor_config.private_mode() == Config.PRIVATE_OFF
        && _config.suggestions_enabled
        && !_typedword.is_selection_not_empty()
        && _typedword.cursor_relative() == 0;
  }

  /** At most this many letters changed by an autocorrection for its touches
      to be learned. */
  static final int MAX_CORRECTED_TOUCHES = 2;

  /** The touches of the last autocorrected word, learned once the
      autocorrection can't be undone any more: [{ zone, letter, dx, dy }] for
      each letter. [null] if there's nothing to learn. */
  List<float[]> _corrected_touches = null;
  /** Set by the key that autocorrected the word, which is not the key that
      would undo it. */
  boolean _corrected_touches_fresh = false;

  /** The touches of [typed], autocorrected to [word], see
      [_corrected_touches]. The letters that changed are learned for the
      intended letter, from the touch that hit its neighbor. Only when letters
      were replaced, and only a few of them. Letters replaced by a letter that
      is not a neighbor are left out, they are not touch mistakes. */
  List<float[]> corrected_touches(String typed, String word)
  {
    if (!can_learn_touches())
      return null;
    int n = typed.codePointCount(0, typed.length());
    if (n < 2 || word.codePointCount(0, word.length()) != n)
      return null;
    float[] t = _config.touch_trail.offsets_for(typed);
    if (t == null)
      return null;
    List<float[]> samples = new ArrayList<float[]>();
    int changed = 0;
    for (int i = 0, ot = 0, ow = 0; i < n; i++)
    {
      int a = Character.toLowerCase(typed.codePointAt(ot));
      int b = Character.toLowerCase(word.codePointAt(ow));
      ot += Character.charCount(typed.codePointAt(ot));
      ow += Character.charCount(word.codePointAt(ow));
      float dx = t[i * TouchTrail.VALUES];
      float dy = t[i * TouchTrail.VALUES + 1];
      int zone = (int)t[i * TouchTrail.VALUES + 2];
      if (a == b)
      {
        samples.add(new float[]{ zone, a, dx, dy });
        continue;
      }
      if (++changed > MAX_CORRECTED_TOUCHES)
        return null;
      if (a > 0xFFFF || b > 0xFFFF)
        continue;
      float[] o = _config.key_neighbors.offset_to_neighbor((char)a, zone, dx,
          dy, (char)b);
      if (o != null)
        samples.add(new float[]{ o[2], b, o[0], o[1] });
    }
    return samples;
  }

  void learn_corrected_touches()
  {
    List<float[]> samples = _corrected_touches;
    _corrected_touches = null;
    TouchModel model = _config.touch_model;
    if (samples == null || model == null || !_config.touch_adaptive)
      return;
    for (float[] s : samples)
      model.learn_touch((int)s[0], (int)s[1], s[2], s[3]);
  }

  /** A letter was replaced with backspace right after it was typed, see
      [TouchTrail.take_replacement]. When the new letter is a neighbor of the
      removed one, the touch probably missed it. */
  void learn_replaced_touch()
  {
    float[] r = _config.touch_trail.take_replacement();
    if (r == null || !can_learn_touches() || r[0] > 0xFFFF || r[4] > 0xFFFF)
      return;
    float[] o = _config.key_neighbors.offset_to_neighbor((char)r[0],
        (int)r[3], r[1], r[2], (char)r[4]);
    if (o != null)
      _config.touch_model.learn_touch((int)o[2], (int)r[4], o[0], o[1]);
  }

  /** Keys that type a string, like emojis. */
  void handle_string(String s)
  {
    if (NextWords.is_emoji(s))
      _suggestions.emoji_typed(s, _typedword.text_before_cursor());
    send_text(s);
  }

  /** Punctuation ends a word like the space bar does. */
  void handle_char(char c)
  {
    String s = String.valueOf(c);
    if (_config.input_physical)
    {
      if (!send_char_keyevents(c))
        send_text(s);
      return;
    }
    if (is_punctuation(c))
    {
      if (_prev_auto_space_cursor >= 0
          && _prev_auto_space_cursor == _typedword.cursor()
          && !_typedword.is_selection_not_empty()
          && text_around_cursor_is(" ", ""))
      {
        // A space that was already there, the cursor moved after it, is kept
        // after the punctuation to not join it with the next word.
        String sep = _prev_auto_space_skipped ? " " : "";
        if (!is_space_allowed_before(c))
        {
          // Remove the space that was added automatically.
          replace_surrounding_text(1, 0, s + sep);
          return;
        }
        if (_prev_auto_space_skipped)
        {
          send_text(s + sep);
          return;
        }
      }
      String w = _suggestions.is_safe_correction() ? autocorrection() : null;
      if (w != null)
      {
        _suggestions.learn(w, _typedword.text_before());
        replace_typed_word(w, s, true);
        return;
      }
    }
    if (!CurrentlyTypedWord.is_word_char(c) && c != '-')
      learn_typed_word();
    send_text(s);
  }

  static KeyCharacterMap _virtual_key_map = null;

  /** Type [c] with key events, like a physical keyboard. Returns [false] if
      the system's virtual key map has no key for it. */
  boolean send_char_keyevents(char c)
  {
    // A letter in the case given by Caps Lock is a key without Shift, with
    // the Caps Lock meta state added by [send_keyevent]. Shift types the
    // other case.
    char k = c;
    if (_mods.has(KeyValue.Modifier.CAPS) && Character.isLetter(c))
      k = Character.isUpperCase(c) ? Character.toLowerCase(c)
        : Character.toUpperCase(c);
    if (_virtual_key_map == null)
      _virtual_key_map = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD);
    KeyEvent[] evs = _virtual_key_map.getEvents(new char[]{ k });
    if (evs == null)
      return false;
    boolean shift_held = (_meta_state & KeyEvent.META_SHIFT_ON) != 0;
    for (KeyEvent ev : evs)
    {
      int code = ev.getKeyCode();
      // Shift is already down.
      if (shift_held && (code == KeyEvent.KEYCODE_SHIFT_LEFT
            || code == KeyEvent.KEYCODE_SHIFT_RIGHT))
        continue;
      send_keyevent(ev.getAction(), code, ev.getMetaState() | _meta_state);
    }
    return true;
  }

  static boolean is_punctuation(char c)
  {
    switch (c)
    {
      case '.': case ',': case ';': case ':': case '!': case '?': return true;
      default: return false;
    }
  }

  /** In French, a space is expected before some punctuation characters. */
  boolean is_space_allowed_before(char c)
  {
    String dict = _config.current_dictionary_name;
    return c != '.' && c != ',' && dict != null && dict.startsWith("fr");
  }

  /** Undo the last autocorrect. */
  void handle_backspace()
  {
    // A suggestion chosen by the user is not undone, the space after it is
    // removed instead, eg. to add an apostrophe.
    if (_last_action == LastAction.SUGGESTION_ENTERED
        && last_replacement_autocorrect
        && last_replaced_word != null
        && last_replacement_cursor == _typedword.cursor()
        && !_typedword.is_selection_not_empty()
        && text_around_cursor_is(last_replacement + last_replacement_suffix,
          ""))
    {
      _corrected_touches = null;
      String before = _typedword.text_before();
      reject_correction(last_replaced_word, last_replacement,
          before.substring(0,
            Math.max(before.length() - last_replacement_word_len, 0)));
      _next_last_action = LastAction.SUGGESTION_UNDO;
      // Restore what was typed. The space that follows a suggestion chosen by
      // the user was not.
      replace_surrounding_text(last_replacement_word_len, 0,
          last_replacement_autocorrect ?
          last_replaced_word + last_replacement_suffix : last_replaced_word);
      last_replaced_word = null;
    }
    else
    {
      send_key_down_up(KeyEvent.KEYCODE_DEL);
    }
  }

  @Override
  public boolean suggestion_long_pressed(String text)
  {
    if (_ja_active && !_composer.is_empty())
    {
      if (!_composer.forget(text))
        return false;
      ja_update();
      _recv.show_message(text);
      return true;
    }
    if (!_suggestions.forget(text))
      return false;
    _suggestions.currently_typed_word(_typedword.get(),
        _typedword.text_before());
    _recv.show_message(text);
    return true;
  }

  /** The current layout or the editor changed. Start or stop Japanese
      input. */
  public void refresh_ime()
  {
    boolean ja = "ja".equals(_recv.current_ime())
      && _config.editor_config.composing_allowed;
    if (ja == _ja_active)
      return;
    if (ja)
    {
      _composer.set_converter(_recv.japanese_converter());
      _ja_active = true;
      _ja_autocap_paused = _autocap.pause();
      ja_show_candidates();
    }
    else
    {
      ja_commit();
      _ja_active = false;
      _autocap.unpause(_ja_autocap_paused);
      dictionary_changed();
    }
  }

  /** Commit the text being composed, for example before the keyboard is
      hidden or the layout changes. */
  public void finish_composing()
  {
    ja_commit();
  }

  static final int SYSTEM_MODS =
    KeyEvent.META_CTRL_ON | KeyEvent.META_ALT_ON | KeyEvent.META_META_ON;

  /** Handle a key while Japanese input is active. Returns [false] if the key
      must be handled as usual, the composition is committed first if
      needed. */
  boolean handle_japanese(KeyValue key)
  {
    if ((_meta_state & SYSTEM_MODS) != 0)
    {
      ja_commit();
      return false;
    }
    switch (key.getKind())
    {
      case Char: return ja_type(String.valueOf(key.getChar()));
      case String: return ja_type(key.getString());
      case Editing:
        switch (key.getEditing())
        {
          case SPACE_BAR:
            if (_composer.is_empty())
            {
              if (!_config.ja_full_width_space)
                return false;
              send_text("\u3000");
              return true;
            }
            _composer.convert(1);
            ja_update();
            return true;
          case BACKSPACE:
            if (!_composer.backspace())
              return false;
            ja_update();
            return true;
          case DELETE_WORD:
            if (_composer.is_empty())
              return false;
            _composer.reset();
            ja_update();
            return true;
          case KANA_MODIFY:
            if (_composer.modify_last())
              ja_update();
            return true;
          default:
            ja_commit();
            return false;
        }
      case Keyevent:
        if (_composer.is_empty())
          return false;
        ja_commit();
        // Enter only commits the composition.
        return key.getKeyevent() == KeyEvent.KEYCODE_ENTER;
      case Event:
        // The action key, which can replace enter, only commits too.
        if (key.getEvent() == KeyValue.Event.ACTION && !_composer.is_empty())
        {
          ja_commit();
          return true;
        }
        return false;
      case Modifier:
      case Compose_pending:
      case Stateful:
        return false;
      default:
        ja_commit();
        return false;
    }
  }

  /** A physical keyboard's key while Japanese input is active: romaji into
      the composition, Space converts, Backspace edits, Enter commits, as on
      the keyboard's own layout. Returns [false] for a key the app must get,
      after committing the composition if it was another key. */
  public boolean physical_key_ja(KeyEvent ev)
  {
    if (!_ja_active)
      return false;
    if (ev.isCtrlPressed() || ev.isAltPressed() || ev.isMetaPressed())
    {
      ja_commit();
      return false;
    }
    KeyValue key;
    switch (ev.getKeyCode())
    {
      case KeyEvent.KEYCODE_SPACE: key = KeyValue.getKeyByName("space"); break;
      case KeyEvent.KEYCODE_DEL: key = KeyValue.getKeyByName("backspace"); break;
      case KeyEvent.KEYCODE_ENTER:
      case KeyEvent.KEYCODE_NUMPAD_ENTER: key = KeyValue.getKeyByName("enter"); break;
      default:
        switch (ev.getKeyCode())
        {
          case KeyEvent.KEYCODE_SHIFT_LEFT:
          case KeyEvent.KEYCODE_SHIFT_RIGHT:
          case KeyEvent.KEYCODE_CAPS_LOCK:
            return false; // Shift for the next letter, the composition stays
        }
        int c = ev.getUnicodeChar();
        if (c == 0 || (c & KeyCharacterMap.COMBINING_ACCENT) != 0
            || Character.isISOControl(c))
        {
          ja_commit(); // an arrow, Tab, Esc: the composition is done
          return false;
        }
        key = KeyValue.makeStringKey(new String(Character.toChars(c)));
    }
    return handle_japanese(key);
  }

  /** Add [s] to the composition. Spaces and emojis are not composed. */
  boolean ja_type(String s)
  {
    if (s.isEmpty() || s.trim().isEmpty() || NextWords.is_emoji(s))
    {
      ja_commit();
      return false;
    }
    // Typing after choosing a candidate accepts it.
    if (_composer.is_converting())
      ja_commit();
    _composer.type(s);
    ja_update();
    return true;
  }

  /** Background of the composition while it is converted. */
  static final int CONVERTED_BACKGROUND = 0x553F8EFC;

  /** Show the composition in the editor and its candidates. */
  void ja_update()
  {
    InputConnection conn = _recv.getCurrentInputConnection();
    if (_composer.is_empty())
    {
      if (conn != null)
      {
        conn.setComposingText("", 1);
        conn.finishComposingText();
      }
      _compose_start = -1;
      _compose_max_len = 0;
    }
    else
    {
      String t = _composer.text();
      if (conn != null)
        conn.setComposingText(composing_text(t), 1);
      _compose_max_len = Math.max(_compose_max_len, t.length());
    }
    ja_show_candidates();
  }

  CharSequence composing_text(String t)
  {
    if (!_composer.is_converting())
      return t;
    SpannableString s = new SpannableString(t);
    // Composing spans are removed when the composition is committed.
    s.setSpan(new BackgroundColorSpan(CONVERTED_BACKGROUND), 0, t.length(),
        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE | Spanned.SPAN_COMPOSING);
    return s;
  }

  void ja_show_candidates()
  {
    _suggestions.set_conversion(_composer.candidates(), _composer.selected());
  }

  /** Commit the composition as it is shown. */
  void ja_commit()
  {
    if (_composer.is_empty())
      return;
    ja_commit(_composer.commit());
  }

  /** Replace the composition with [text], for example a candidate chosen in
      the candidates view. */
  void ja_commit(String text)
  {
    _composer.reset();
    InputConnection conn = _recv.getCurrentInputConnection();
    if (conn != null)
      conn.commitText(text, 1);
    _compose_start = -1;
    _compose_max_len = 0;
    ja_show_candidates();
  }

  /** The candidate [text] was chosen. It might replace only the beginning of
      the composition, the rest stays. */
  void ja_accept(String text)
  {
    String t = _composer.accept(text);
    if (_composer.is_empty())
    {
      ja_commit(t);
      return;
    }
    InputConnection conn = _recv.getCurrentInputConnection();
    if (conn != null)
    {
      conn.beginBatchEdit();
      conn.commitText(t, 1);
      conn.setComposingText(_composer.text(), 1);
      conn.endBatchEdit();
    }
    _compose_start = -1;
    _compose_max_len = _composer.text().length();
    ja_show_candidates();
  }

  /** Stop composing when the cursor is moved out of the composition, by
      touching the text for example. The text stays as it is. */
  void ja_selection_updated(int sel_start, int sel_end, int cand_start,
      int cand_end)
  {
    // Ignore the composition of updates that are late and don't match the
    // current text.
    if (cand_start >= 0 && cand_end - cand_start == _composer.text().length())
      _compose_start = cand_start;
    boolean moved_out = sel_start != sel_end
      || (_compose_start >= 0 && (sel_start < _compose_start
            || sel_start > _compose_start + _compose_max_len));
    if (!moved_out)
      return;
    _composer.reset();
    InputConnection conn = _recv.getCurrentInputConnection();
    if (conn != null)
      conn.finishComposingText();
    _compose_start = -1;
    _compose_max_len = 0;
    ja_show_candidates();
  }

  public static interface IReceiver extends Suggestions.Callback
  {
    /** A learned word was forgotten. */
    public void show_message(String forgotten_word);
    public void handle_event_key(KeyValue.Event ev);
    public void set_shift_state(boolean state, boolean lock);
    public void set_compose_pending(boolean pending);
    public void selection_state_changed(boolean selection_is_ongoing);
    public InputConnection getCurrentInputConnection();
    public EditorInfo getCurrentInputEditorInfo();
    public Handler getHandler();
    /** The [ime] attribute of the current text layout or [null]. */
    public String current_ime();
    /** Kana to kanji conversion or [null] if the dictionary is missing. */
    public Composer.Converter japanese_converter();
    public AudioManager audio_manager();
    /** The typed word was autocorrected, see
        [Config.touch_autocorrect_feedback]. */
    public void autocorrected();
  }

  class Autocapitalisation_callback implements Autocapitalisation.Callback
  {
    @Override
    public void update_shift_state(boolean should_enable, boolean should_disable)
    {
      if (should_enable)
        _recv.set_shift_state(true, false);
      else if (should_disable)
        _recv.set_shift_state(false, false);
    }
  }

  public static enum LastAction
  {
    SUGGESTION_ENTERED,
    SUGGESTION_UNDO,
    /** The cursor was moved somewhere else, the word under the cursor wasn't
        just typed. */
    CURSOR_MOVED,
    OTHER
  }
}
