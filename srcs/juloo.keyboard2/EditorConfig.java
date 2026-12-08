package juloo.keyboard2;

import android.app.KeyguardManager;
import android.content.Context;
import android.content.res.Resources;
import android.os.Build.VERSION;
import android.text.InputType;
import android.text.TextUtils;
import android.view.inputmethod.EditorInfo;
import juloo.keyboard2.suggestions.CandidatesView;

public final class EditorConfig
{
  /** Key that replaces the "ACTION" key. Might be [null] to remove that key. */
  public KeyValue action_key_replacement = null;
  /** Key that replaces the "ENTER" key. Might be [null] to not replace the
      enter key. */
  public KeyValue enter_key_replacement = null;
  public int actionId;
  /** Whether selection mode turns on automatically when text is selected. */
  public boolean selection_mode_enabled = true;
  /** Whether the numeric layout should be shown by default. */
  public boolean numeric_layout = false;
  /** Workaround some apps which answers to [getExtractedText] but do not react
      to [setSelection] while returning [true]. */
  public boolean should_move_cursor_force_fallback = false;
  /** Whether to insert the content of the clipboard instead of sending the paste
      action, which is ignored by terminals. */
  public boolean should_paste_as_text = false;
  /** Package of the application being typed into. Might be [null]. */
  public String package_name = null;

  /** Autocapitalisation. */
  public int caps_mode; // Argument for [getCursorCapsMode()]
  // Whether caps state is on initially.
  public boolean caps_initially_enabled = false;
  // Whether caps state should be updated right away.
  public boolean caps_initially_updated = false;

  /** CurrentlyTypedWord. */
  public CharSequence initial_text_before_cursor = null; // Might be [null].
  public CharSequence initial_text_after_cursor = null; // Might be [null].
  public int initial_sel_start;
  public int initial_sel_end;

  /** Suggestions. */
  // Doesn't override [_config.suggestions_enabled].
  public boolean should_show_candidates_view;
  // Whether words can be replaced without being selected by the user.
  public boolean autocorrect_allowed = true;
  // Whether typed words are allowed to be remembered. See [allows_learning].
  public boolean personalized_learning = true;
  /** A private tab, see [is_incognito]. The clipboard is then off, see
      [Config.clipboard_private]. */
  public boolean incognito = false;
  /** Whether the device is locked, for example when replying to a
      notification from the lock screen. Whoever holds the device must not see
      what was typed or copied before. */
  public boolean device_locked = false;
  /** Whether text can be composed before being committed, as Japanese input
      does. Not in passwords, addresses and terminals. */
  public boolean composing_allowed = true;

  public EditorConfig() {}

  public void refresh(EditorInfo info, Resources res, boolean locked)
  {
    device_locked = locked;
    int inputType = info.inputType & InputType.TYPE_MASK_CLASS;
    int options = info.imeOptions;
    /* Selection mode.
       Editors with [TYPE_NULL] are for example Termux and Emacs. */
    selection_mode_enabled = inputType != InputType.TYPE_NULL;
    should_paste_as_text = inputType == InputType.TYPE_NULL;
    enter_key_replacement = null;
    /* Action key. Looks at [info.actionLabel] first. */
    if (info.actionLabel != null)
    {
      actionId = info.actionId;
      action_key_replacement =
        KeyValue.makeActionKey(info.actionLabel.toString());
    }
    else
    {
      actionId = options & EditorInfo.IME_MASK_ACTION;
      String label = actionLabel_of_imeAction(actionId, res);
      action_key_replacement = null;
      if (label != null)
      {
        action_key_replacement = KeyValue.makeActionKey(label);
        // Swap the enter and action keys
        if ((options & EditorInfo.IME_FLAG_NO_ENTER_ACTION) == 0)
        {
          enter_key_replacement = action_key_replacement;
          action_key_replacement = KeyValue.ENTER;
        }
      }
    }
    /* Numeric layout */
    switch (inputType)
    {
      case InputType.TYPE_CLASS_NUMBER:
      case InputType.TYPE_CLASS_PHONE:
      case InputType.TYPE_CLASS_DATETIME:
        numeric_layout = true;
        break;
      default:
        numeric_layout = false;
        break;
    }
    /* setSelection fallback */
    should_move_cursor_force_fallback = _should_move_cursor_force_fallback(info);
    package_name = info.packageName;
    /* Autocapitalisation */
    caps_mode = info.inputType & TextUtils.CAP_MODE_SENTENCES;
    caps_initially_enabled = (info.initialCapsMode != 0);
    caps_initially_updated = caps_should_update_state(info);
    /* CurrentlyTypedWord */
    if (VERSION.SDK_INT >= 30)
    {
      initial_text_before_cursor = info.getInitialTextBeforeCursor(
          CurrentlyTypedWord.CONTEXT_LENGTH, 0);
      initial_text_after_cursor = info.getInitialTextAfterCursor(
          CurrentlyTypedWord.CONTEXT_LENGTH, 0);
    }
    initial_sel_start = info.initialSelStart;
    initial_sel_end = info.initialSelEnd;
    /* Suggestions */
    should_show_candidates_view = CandidatesView.should_show(info);
    autocorrect_allowed = !is_address(info) && expects_autocorrect(info);
    personalized_learning = !locked && allows_learning(info);
    incognito = is_incognito(info);
    composing_allowed = allows_composing(info);
  }

  /** Whether a secure lock screen is shown or the device is locked. Without a
      secure lock, anyone can unlock it anyway. */
  public static boolean is_device_locked(Context ctx)
  {
    KeyguardManager km =
      (KeyguardManager)ctx.getSystemService(Context.KEYGUARD_SERVICE);
    if (km == null)
      return false;
    if (VERSION.SDK_INT >= 22)
      return km.isDeviceLocked();
    return km.isKeyguardLocked() && km.isKeyguardSecure();
  }

  /** Whether the words typed can be remembered. Not in passwords, when the
      editor asks for it, eg. in private tabs, nor when it asks for no
      suggestions: these fields are often for commands, codes or passwords that
      are not marked as such, eg. terminals in a web page. Google Keep sets
      [AUTO_CORRECT] along with [NO_SUGGESTIONS] for its notes. */
  static boolean allows_learning(EditorInfo info)
  {
    int t = info.inputType;
    if (!CandidatesView.should_show(info)
        || (info.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0)
      return false;
    return (t & InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) == 0
      || (t & InputType.TYPE_TEXT_FLAG_AUTO_CORRECT) != 0;
  }

  /** Marker an app puts in [EditorInfo.privateImeOptions] when it asks for
      no learning to receive the keys as typed, a terminal or a remote
      desktop, rather than for privacy. */
  public static final String NOT_INCOGNITO = "juloo.keyboard2.notIncognito";

  /** A private tab: the editor asks for no learning, like every field of
      Chrome's incognito tabs. Android has no other signal for it. Apps that
      ask that for other reasons say so with [NOT_INCOGNITO]. */
  static boolean is_incognito(EditorInfo info)
  {
    if ((info.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) == 0
        || (info.inputType & InputType.TYPE_MASK_CLASS) == InputType.TYPE_NULL)
      return false;
    if (info.privateImeOptions != null)
      for (String o : info.privateImeOptions.split(","))
        if (o.trim().equals(NOT_INCOGNITO))
          return false;
    return true;
  }

  /** What the editor lets the keyboard remember, as a level of the private
      mode, one of [Config.PRIVATE_*]. Nothing in incognito fields: neither
      what is typed nor what is copied. What is typed is not remembered in
      passwords, terminals, fields without suggestions and on the lock
      screen, see [allows_learning]. Shown on the private mode key when it's
      above the level set by the user, so that the key always tells whether
      what is typed is remembered. */
  public int private_mode()
  {
    if (incognito)
      return Config.PRIVATE_FULL;
    if (!personalized_learning)
      return Config.PRIVATE_NO_LEARNING;
    return Config.PRIVATE_OFF;
  }

  static boolean allows_composing(EditorInfo info)
  {
    int t = info.inputType;
    if ((t & InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT)
      return false;
    switch (t & InputType.TYPE_MASK_VARIATION)
    {
      case InputType.TYPE_TEXT_VARIATION_PASSWORD:
      case InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD:
      case InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD:
      // URI fields are allowed: the address bar of browsers is also a search
      // box.
      case InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS:
      case InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS:
        return false;
      default:
        return true;
    }
  }

  /** Same rule as other keyboards: single-line fields like search boxes and
      user names are not corrected unless asked for, nor are names. */
  static boolean expects_autocorrect(EditorInfo info)
  {
    int t = info.inputType;
    if ((t & InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT)
      return false;
    switch (t & InputType.TYPE_MASK_VARIATION)
    {
      case InputType.TYPE_TEXT_VARIATION_PERSON_NAME:
      case InputType.TYPE_TEXT_VARIATION_FILTER:
        return false;
      default:
        // Suggestions are shown despite [NO_SUGGESTIONS] but there is no
        // autocorrection, unless [AUTO_CORRECT] is also set, which happens
        // with Google Keep.
        if ((t & InputType.TYPE_TEXT_FLAG_AUTO_CORRECT) != 0)
          return true;
        return (t & InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) == 0
          && (t & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0;
    }
  }

  /** Addresses are not made of words. */
  static boolean is_address(EditorInfo info)
  {
    if ((info.inputType & InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT)
      return false;
    switch (info.inputType & InputType.TYPE_MASK_VARIATION)
    {
      case InputType.TYPE_TEXT_VARIATION_URI:
      case InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS:
      case InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS:
        return true;
      default:
        return false;
    }
  }

  String actionLabel_of_imeAction(int action, Resources res)
  {
    int id;
    switch (action)
    {
      case EditorInfo.IME_ACTION_NEXT: id = R.string.key_action_next; break;
      case EditorInfo.IME_ACTION_DONE: id = R.string.key_action_done; break;
      case EditorInfo.IME_ACTION_GO: id = R.string.key_action_go; break;
      case EditorInfo.IME_ACTION_PREVIOUS: id = R.string.key_action_prev; break;
      case EditorInfo.IME_ACTION_SEARCH: id = R.string.key_action_search; break;
      case EditorInfo.IME_ACTION_SEND: id = R.string.key_action_send; break;
      case EditorInfo.IME_ACTION_UNSPECIFIED:
      case EditorInfo.IME_ACTION_NONE:
      default: return null;
    }
    return res.getString(id);
  }

  boolean _should_move_cursor_force_fallback(EditorInfo info)
  {
    // This catch Acode: which sets several variations at once.
    if ((info.inputType & InputType.TYPE_MASK_VARIATION &
          InputType.TYPE_TEXT_VARIATION_PASSWORD) != 0)
      return true;
    // Godot editor: Doesn't handle setSelection() but returns true.
    return info.packageName != null
      && info.packageName.startsWith("org.godotengine.editor");
  }

  /** Whether the caps state should be updated when input starts. [inputType]
      is the field from the editor info object. */
  boolean caps_should_update_state(EditorInfo info)
  {
    int class_ = info.inputType & InputType.TYPE_MASK_CLASS;
    int variation = info.inputType & InputType.TYPE_MASK_VARIATION;
    if (class_ != InputType.TYPE_CLASS_TEXT)
      return false;
    switch (variation)
    {
      case InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE:
      case InputType.TYPE_TEXT_VARIATION_NORMAL:
      case InputType.TYPE_TEXT_VARIATION_PERSON_NAME:
      case InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE:
      case InputType.TYPE_TEXT_VARIATION_EMAIL_SUBJECT:
      case InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT:
        return true;
      default:
        return false;
    }
  }
}
