package juloo.keyboard2;

import android.annotation.TargetApi;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.inputmethodservice.InputMethodService;
import android.media.AudioManager;
import android.os.Build.VERSION;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.SystemClock;
import android.os.UserManager;
import android.text.InputType;
import android.util.Log;
import android.util.LogPrinter;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InlineSuggestionsRequest;
import android.view.inputmethod.InlineSuggestionsResponse;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.view.inputmethod.InputMethodSubtype;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Toast;
import java.util.AbstractMap.SimpleEntry;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import juloo.cdict.Cdict;
import juloo.keyboard2.dict.Dictionaries;
import juloo.keyboard2.dict.DictionariesActivity;
import juloo.keyboard2.dict.DictionarySwitcher;
import juloo.keyboard2.dict.NextWords;
import juloo.keyboard2.dict.PersonalDictionary;
import juloo.keyboard2.dict.UserHistory;
import juloo.keyboard2.prefs.LayoutsPreference;
import juloo.keyboard2.ja.Composer;
import juloo.keyboard2.ja.ConversionHistory;
import juloo.keyboard2.ja.DictionaryLoader;
import juloo.keyboard2.ja.JaDictionary;
import juloo.keyboard2.ja.Lattice;
import juloo.keyboard2.suggestions.AutofillView;
import juloo.keyboard2.suggestions.CandidatesView;
import juloo.keyboard2.suggestions.ClipboardSuggestion;
import juloo.keyboard2.suggestions.KeyNeighbors;
import juloo.keyboard2.suggestions.Suggestions;
import juloo.keyboard2.suggestions.SuggestionsGrid;

public class Keyboard2 extends InputMethodService
  implements SharedPreferences.OnSharedPreferenceChangeListener
{
  /** The view containing the keyboard and candidates view. */
  private ViewGroup _keyboard_container_view;
  private Keyboard2View _keyboard_layout_view;
  private CandidatesView _candidates_view;
  private AutofillView _autofill_view;
  /** Suggestions in place of the suggestion keys of the split layout. */
  private SuggestionsGrid _suggestions_grid;
  private Suggestions _suggestions;
  private KeyEventHandler _keyeventhandler;
  /** If not 'null', the layout to use instead of [_config.current_layout]. */
  private KeyboardData _currentSpecialLayout;
  /** Layout associated with the currently selected locale. Not 'null'. */
  private KeyboardData _localeTextLayout;
  /** Installed and current locales. */
  private Dictionaries _dictionaries;
  private PersonalDictionary _personal_dictionary;
  private UserHistory _user_history;
  private NextWords _next_words;
  private ViewGroup _emojiPane = null;
  private ViewGroup _clipboard_pane = null;
  private Handler _handler;

  private Config _config;

  private FoldStateTracker _foldStateTracker;

  /** Layout currently visible before it has been modified. */
  KeyboardData current_layout_unmodified()
  {
    if (_currentSpecialLayout != null)
      return _currentSpecialLayout;
    return current_text_layout();
  }

  /** Layout selected by the user before it has been modified. */
  KeyboardData current_text_layout()
  {
    KeyboardData layout = null;
    int layout_i = _config.get_current_layout();
    if (layout_i >= _config.layouts.size())
      layout_i = 0;
    if (layout_i < _config.layouts.size())
      layout = _config.layouts.get(layout_i);
    if (layout == null)
      layout = _localeTextLayout;
    if (layout.wide_layout != null && _config.wide_screen
        && _config.use_wide_layouts)
    {
      KeyboardData wide = wide_layout(layout.wide_layout);
      if (wide != null)
        layout = wide;
    }
    return _config.apply_overrides(layout);
  }

  /** [layout_id] of the text layout in use, for the settings, which run in
      the same process. [null] if the keyboard is not running. */
  public static String current_layout_id()
  {
    Keyboard2 k = _running;
    if (k == null || k._config == null || k._localeTextLayout == null)
      return null;
    try { return k.current_text_layout().layout_id; }
    catch (Exception e) { return null; }
  }

  /** When [show_over_next_window] was called, [0] once handled. Static
      because the keyboard might not be running yet: Android starts it when
      the next window gets the focus. */
  static long _show_requested_at = 0;
  static final long SHOW_REQUEST_TIMEOUT = 3000;

  /** Show the keyboard over the window that gets the focus next, even if it
      has no text field. Used by the Quick Settings tile, whose own window is
      closing. Keys are then sent to that window through the connection
      Android gives to windows without a text field: shortcuts like Ctrl+T
      work. */
  public static void show_over_next_window()
  {
    _show_requested_at = SystemClock.uptimeMillis();
    Keyboard2 k = _running;
    if (k == null)
      return;
    // In case no input starts, when the window below was already connected.
    k._handler.removeCallbacks(k._show_self);
    k._handler.postDelayed(k._show_self, 1000);
  }

  static boolean show_requested()
  {
    return _show_requested_at != 0
      && SystemClock.uptimeMillis() - _show_requested_at < SHOW_REQUEST_TIMEOUT;
  }

  private final Runnable _show_self = new Runnable() {
    public void run()
    {
      if (!show_requested())
        return;
      _show_requested_at = 0;
      if (VERSION.SDK_INT >= 28)
        requestShowSelf(0);
      else
        ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE))
          .showSoftInputFromInputMethod(
              getWindow().getWindow().getAttributes().token, 0);
    }
  };

  @Override
  public void onStartInput(EditorInfo info, boolean restarting)
  {
    super.onStartInput(info, restarting);
    // The window of the tile is skipped, the keyboard is for the app below.
    if (show_requested() && info != null
        && !getPackageName().equals(info.packageName))
    {
      _handler.removeCallbacks(_show_self);
      // Posted, the input is still starting.
      _handler.post(_show_self);
    }
  }

  /** Kana to kanji conversion, loaded when Japanese input is first used. */
  private Composer.Converter _ja_converter = null;
  private boolean _ja_converter_loaded = false;

  /** Conversions chosen by the user, loaded with the converter. */
  private ConversionHistory _ja_history = null;
  static final String JA_HISTORY_FILE = "ja_history.txt";

  /** Whether [_ja_history] could be loaded. Otherwise, it's not saved, to not
      overwrite the file. */
  private boolean _ja_history_saveable = false;

  /** The running keyboard, for the settings, which run in the same
      process. */
  static Keyboard2 _running = null;

  /** Forget the Japanese conversions chosen before, from the settings. */
  public static void forget_conversion_history(Context ctx)
  {
    Keyboard2 k = _running;
    if (k != null && k._ja_history != null)
    {
      k._handler.removeCallbacks(k._save_ja_history);
      k._ja_history.clear();
    }
    ctx.deleteFile(JA_HISTORY_FILE);
  }

  private ConversionHistory conversion_history()
  {
    if (_ja_history == null)
    {
      _ja_history = new ConversionHistory();
      _ja_history.set_on_modified(new Runnable() {
        public void run()
        {
          // Save soon, in case the process is killed.
          _handler.removeCallbacks(_save_ja_history);
          _handler.postDelayed(_save_ja_history, JA_HISTORY_SAVE_DELAY);
        }
      });
      // The files are not accessible before the device is unlocked.
      _ja_history_saveable = VERSION.SDK_INT < 24
        || ((UserManager)getSystemService(USER_SERVICE)).isUserUnlocked();
      if (!_ja_history_saveable)
        return _ja_history;
      try (Reader r = new InputStreamReader(openFileInput(JA_HISTORY_FILE),
            "UTF-8"))
      {
        _ja_history.load(r);
      }
      catch (Exception e) {} // Missing or the device is locked.
    }
    return _ja_history;
  }

  static final long JA_HISTORY_SAVE_DELAY = 5000;

  private final Runnable _save_ja_history = new Runnable() {
    public void run() { save_conversion_history(); }
  };

  private void save_conversion_history()
  {
    _handler.removeCallbacks(_save_ja_history);
    if (_ja_history == null || !_ja_history.is_modified()
        || !_ja_history_saveable)
      return;
    try (Writer w = new OutputStreamWriter(
          openFileOutput(JA_HISTORY_FILE, MODE_PRIVATE), "UTF-8"))
    {
      _ja_history.save(w);
    }
    catch (Exception e) {}
  }

  /** Layouts used in place of others on wide screens, by name. */
  private final HashMap<String, KeyboardData> _wide_layouts =
    new HashMap<String, KeyboardData>();

  private KeyboardData wide_layout(String name)
  {
    if (!_wide_layouts.containsKey(name))
      _wide_layouts.put(name,
          LayoutsPreference.layout_of_string(getResources(), name));
    return _wide_layouts.get(name);
  }

  /** Whether the current layout is split, the suggestions are then in the
      middle of the keyboard. */
  private boolean layout_is_split()
  {
    return _config.split_layout && current_text_layout().splittable;
  }

  /** Layout currently visible. */
  KeyboardData current_layout()
  {
    if (_currentSpecialLayout != null)
      return _currentSpecialLayout;
    return LayoutModifier.modify_layout(current_layout_unmodified());
  }

  void setTextLayout(int l)
  {
    _keyeventhandler.finish_composing();
    _config.set_current_layout(l);
    _currentSpecialLayout = null;
    // The active dictionary depends on the current layout.
    refresh_current_dictionary();
    refresh_candidates_view();
    _keyboard_layout_view.setKeyboard(current_layout());
    _keyeventhandler.refresh_ime();
    report_subtype();
  }

  void incrTextLayout(int delta)
  {
    int s = _config.layouts.size();
    setTextLayout((_config.get_current_layout() + delta + s) % s);
  }

  /** Switch to the layout on which the user typed most recently, then to the
      ones before when pressed again without typing. See [RecentLayouts]. */
  void switchToRecentLayout()
  {
    if (_config.layouts.size() > 1)
      setTextLayout(_config.next_recent_layout());
  }

  void setSpecialLayout(KeyboardData l)
  {
    _currentSpecialLayout = l;
    _keyboard_layout_view.setKeyboard(l);
    // The layout might type differently, see [current_ime()].
    _keyeventhandler.refresh_ime();
  }

  /** Load a layout and apply the user's changes, see [LayoutOverrides]. */
  KeyboardData loadLayout(int layout_id)
  {
    return _config.apply_overrides(KeyboardData.load(getResources(), layout_id));
  }

  /** Load a layout that contains a numpad. */
  KeyboardData loadNumpad(int layout_id)
  {
    return LayoutModifier.modify_numpad(loadLayout(layout_id),
        current_layout_unmodified());
  }

  KeyboardData loadNumericLayout()
  {
    return loadNumpad(_config.orientation_landscape ?
        R.xml.numeric_landscape : R.xml.numeric);
  }

  KeyboardData loadPinentry(int layout_id)
  {
    return LayoutModifier.modify_pinentry(loadLayout(layout_id),
        current_layout_unmodified());
  }

  @Override
  public void onCreate()
  {
    _running = this;
    // Must be set before the window is created in [super.onCreate()].
    if (VERSION.SDK_INT >= 31)
      setTheme(R.style.imeTheme);
    super.onCreate();
    SharedPreferences prefs = DirectBootAwarePreferences.get_shared_preferences(this);
    // The application is not hardware accelerated but the background blur
    // requires it. This can only be set before the window is shown.
    if (VERSION.SDK_INT >= 31)
      getWindow().getWindow().addFlags(
          WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED);
    _handler = new Handler(getMainLooper());
    _foldStateTracker = new FoldStateTracker(this);
    _dictionaries = Dictionaries.instance(this);
    Config.initGlobalConfig(prefs, getResources(),
        _foldStateTracker.isUnfolded(), _dictionaries);
    _config = Config.globalConfig();
    _config.touch_model = TouchModel.get(this);
    Receiver recvr = this.new Receiver();
    _personal_dictionary = new PersonalDictionary(this, _handler);
    _user_history = new UserHistory(this, _handler);
    _next_words = new NextWords(this, _handler);
    _suggestions = new Suggestions(recvr, _config, _personal_dictionary,
        _user_history, _next_words);
    _suggestions.set_clipboard(new ClipboardSuggestion(this));
    _keyeventhandler = new KeyEventHandler(_config, recvr, _suggestions);
    KeyValue.Stateful._handler = recvr;
    _config.handler = _keyeventhandler;
    prefs.registerOnSharedPreferenceChangeListener(this);
    Logs.set_debug_logs(getResources().getBoolean(R.bool.debug_logs));
    refreshSubtypeImm();
    create_keyboard_view();
    ClipboardHistoryService.on_startup(this, _keyeventhandler);
    ClipboardHistoryService clipboard = ClipboardHistoryService.instance();
    if (clipboard != null)
      clipboard.add_on_clipboard_history_change(_clipboard_listener);
    // The layout can depend on the width, see [refresh_config].
    _foldStateTracker.setChangedCallback(() -> {
      refresh_config();
      _keyboard_layout_view.setKeyboard(current_layout());
      _keyeventhandler.refresh_ime();
    });
  }

  /** An image or a screenshot copied in the background can be suggested. */
  final ClipboardHistoryService.OnClipboardHistoryChange _clipboard_listener =
    () -> _keyeventhandler.clipboard_changed();

  @Override
  public void onDestroy() {
    super.onDestroy();
    _layout_notice.remove();
    if (VERSION.SDK_INT >= 26)
      getSystemService(android.app.NotificationManager.class)
        .cancel(LAYOUT_NOTIFICATION);
    if (_running == this)
      _running = null;

    _foldStateTracker.close();
    ClipboardHistoryService clipboard = ClipboardHistoryService.instance();
    if (clipboard != null)
    {
      clipboard.remove_on_clipboard_history_change(_clipboard_listener);
      clipboard.set_shown(false);
    }
    save_conversion_history();
    _personal_dictionary.stop();
    _user_history.stop();
    _next_words.stop();
  }

  private void create_keyboard_view()
  {
    _keyboard_container_view = (ViewGroup)inflate_view(R.layout.keyboard);
    _keyboard_layout_view = (Keyboard2View)_keyboard_container_view.findViewById(R.id.keyboard_view);
    _candidates_view = (CandidatesView)_keyboard_container_view.findViewById(R.id.candidates_view);
    // The keys leave room for the navigation bar themselves (Keyboard2View's
    // insets): the suggestion bar alone needs it too, or the gesture handle is
    // drawn over it.
    if (VERSION.SDK_INT >= 35)
      _keyboard_container_view.setOnApplyWindowInsetsListener(
          new View.OnApplyWindowInsetsListener() {
            public WindowInsets onApplyWindowInsets(View v, WindowInsets wi)
            {
              _bars_bottom = wi.getInsets(WindowInsets.Type.systemBars()
                  | WindowInsets.Type.displayCutout()).bottom;
              pad_strip();
              return wi; // on to the keys
            }
          });
    _autofill_view = (AutofillView)_keyboard_container_view.findViewById(R.id.autofill_view);
    _autofill_view.set_on_change(() -> { refresh_top_bar(); });
    _suggestions_grid = new SuggestionsGrid(_keyboard_container_view.getContext());
    _suggestions_grid.setVisibility(View.GONE);
    // The position of the autofill suggestions depends on the layout.
    // Views can't be moved during the layout pass.
    _keyboard_layout_view.addOnLayoutChangeListener(
        (v, l, t, r, b, ol, ot, or, ob) -> { v.post(this::refresh_top_bar); });
  }

  InputMethodManager get_imm()
  {
    return (InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
  }

  private void refreshSubtypeImm()
  {
    _config.shouldOfferVoiceTyping = true;
    _config.device_locales = DeviceLocales.load(this);
    _config.extra_keys_subtype = _config.device_locales.extra_keys();
    refresh_system_layout();
  }

  /** The "system" layout is the layout of one of the languages enabled in the
      system that is not already in the list of layouts, in the order of the
      system languages. It doesn't follow the current subtype, which is
      changed by [report_subtype()] to match the current layout. */
  private void refresh_system_layout()
  {
    if (_config.device_locales == null)
      return;
    Set<String> listed = new HashSet<String>();
    for (KeyboardData l : _config.layouts)
      if (l != null)
        listed.add(l.name);
    if (_chosen_system_layout != null
        && !listed.contains(_chosen_system_layout.name))
    {
      _localeTextLayout = _chosen_system_layout;
      return;
    }
    List<DeviceLocales.Loc> locs = new ArrayList<DeviceLocales.Loc>();
    if (VERSION.SDK_INT >= 24)
    {
      android.os.LocaleList system = android.os.LocaleList.getDefault();
      for (int i = 0; i < system.size(); i++)
        for (DeviceLocales.Loc l : _config.device_locales.installed)
          if (l.lang_tag.equals(system.get(i).toLanguageTag())
              && !locs.contains(l))
            locs.add(l);
    }
    for (DeviceLocales.Loc l : _config.device_locales.installed)
      if (!locs.contains(l))
        locs.add(l);
    KeyboardData first = null;
    for (DeviceLocales.Loc l : locs)
    {
      KeyboardData kb = builtin_layout(l.default_layout);
      if (kb == null)
        continue;
      if (!listed.contains(kb.name))
      {
        _localeTextLayout = kb;
        return;
      }
      if (first == null)
        first = kb;
    }
    _localeTextLayout = (first != null) ? first
      : KeyboardData.load(getResources(), R.xml.latn_qwerty_us);
  }

  private void refresh_current_dictionary()
  {
    _config.should_show_dictionary_switch =
      (_config.device_locales.installed.size() > 0);
    String dict_name = _dictionaries.get_selected(_config);
    KeyboardData layout = current_text_layout();
    // The selected dictionary might have been uninstalled.
    if (dict_name == null || !_dictionaries.get_installed().contains(dict_name))
      dict_name = default_dictionary(layout);
    _dictionaries.set_current_dictionary(_config, dict_name);
    _config.current_layout_ime = layout.ime;
    // In the touch typing mode, where the keys are touched is compared with
    // the keys as they are shown, the split layout has no neighbors across
    // the middle, and with where they are touched on average.
    if (_config.touch_spatial)
      _config.key_neighbors = KeyNeighbors.of_layout(
          LayoutModifier.modify_layout(layout),
          _config.split_layout && layout.splittable,
          _config.touch_adaptive ? _config.touch_model : null);
    else
      _config.key_neighbors = KeyNeighbors.of_layout(layout);
  }

  /** Tell the system which language is being typed, like Gboard does, so that
      it shows the right one, for example in the input method switcher. The
      enabled subtype that fits the current layout best is chosen. */
  void report_subtype()
  {
    if (VERSION.SDK_INT < 28)
      return;
    try
    {
      InputMethodManager imm = get_imm();
      InputMethodInfo imi = null;
      for (InputMethodInfo i : imm.getEnabledInputMethodList())
        if (i.getPackageName().equals(getPackageName()))
          imi = i;
      if (imi == null)
        return;
      KeyboardData layout = current_text_layout();
      InputMethodSubtype best = null;
      int best_score = 0;
      for (InputMethodSubtype st :
          imm.getEnabledInputMethodSubtypeList(imi, true))
      {
        int s = subtype_score(st, layout);
        if (s > best_score)
        {
          best = st;
          best_score = s;
        }
      }
      InputMethodSubtype current = imm.getCurrentInputMethodSubtype();
      Logs.debug("report_subtype: layout=" + layout.name + " current="
          + ((current == null) ? null : current.getLocale()) + " best="
          + ((best == null) ? null : best.getLocale()) + " score=" + best_score);
      boolean keep = best == null || (current != null
            && subtype_score(current, layout) >= best_score);
      InputMethodSubtype now = keep ? current : best;
      _layout_lang = (now == null) ? null : now.getLanguageTag();
      if (keep)
        return;
      _reported_subtype = best;
      switchInputMethod(imi.getId(), best);
    }
    catch (Exception e)
    {
      Logs.exn("report_subtype", e);
    }
  }

  /** How well [st] describes the language typed on [layout], 0 if not at
      all. */
  int subtype_score(InputMethodSubtype st, KeyboardData layout)
  {
    String lang = (VERSION.SDK_INT >= 24) ? st.getLanguageTag() : st.getLocale();
    boolean ja_subtype = lang != null && lang.startsWith("ja");
    boolean ja_layout = "ja".equals(layout.ime);
    if (ja_subtype && ja_layout)
      return 3;
    // Japanese typed on a Latin layout (romaji) with no Japanese language in
    // the system: a Latin one, for a physical keyboard's layout to type Latin
    // letters (which go to the composition, see [physical_key_ja]) rather than
    // those of the language before.
    if (ja_layout && !ja_subtype && "latin".equals(layout.script)
        && "latin".equals(st.getExtraValueOf("script")))
      return 1;
    if (ja_subtype || ja_layout)
      return 0;
    int score = 0;
    KeyboardData st_layout = builtin_layout(st.getExtraValueOf("default_layout"));
    if (st_layout != null && st_layout.name.equals(layout.name))
      score += 2;
    String dict = st.getExtraValueOf("dictionary");
    if (dict != null && dict.equals(_config.current_dictionary_name))
      score += 1;
    // A layout of one's own (not a built-in one, no dictionary): its script.
    // Enough to tell Russian from English, which a physical keyboard's layout
    // follows (see [hw_switch_layout]).
    String st_script = st.getExtraValueOf("script");
    if (score == 0 && st_script != null && st_script.equals(layout.script))
      score += 1;
    return score;
  }

  /** Built-in layouts by resource name, loaded once. */
  final HashMap<String, KeyboardData> _builtin_layouts =
    new HashMap<String, KeyboardData>();

  KeyboardData builtin_layout(String layout_id)
  {
    if (layout_id == null)
      return null;
    if (!_builtin_layouts.containsKey(layout_id))
      _builtin_layouts.put(layout_id,
          LayoutsPreference.layout_of_string(getResources(), layout_id));
    return _builtin_layouts.get(layout_id);
  }

  /** The subtype last passed to [switchInputMethod()]. */
  InputMethodSubtype _reported_subtype = null;

  /** The user chose a language in the system's switcher: switch to the layout
      that fits it best, if it's not the current one. */
  void follow_subtype(InputMethodSubtype st)
  {
    if (st == null || st.equals(_reported_subtype))
      return;
    int current = _config.get_current_layout();
    int best = -1;
    int best_score = subtype_score(st, current_text_layout());
    for (int l = 0; l < _config.layouts.size(); l++)
    {
      KeyboardData kb = _config.layouts.get(l);
      int s = subtype_score(st, (kb == null) ? _localeTextLayout : kb);
      if (l != current && s > best_score)
      {
        best = l;
        best_score = s;
      }
    }
    if (best >= 0)
    {
      setTextLayout(best);
      return;
    }
    // The language is not in the list of layouts, the "system" layout becomes
    // the layout of that language.
    KeyboardData kb = builtin_layout(st.getExtraValueOf("default_layout"));
    if (kb == null || kb.name.equals(current_text_layout().name))
      return;
    _chosen_system_layout = kb;
    refresh_system_layout();
    int system_l = _config.layouts.indexOf(null);
    if (system_l >= 0)
      setTextLayout(system_l);
  }

  /** Layout of the language chosen in the system's switcher, used as the
      "system" layout. */
  KeyboardData _chosen_system_layout = null;

  private String default_dictionary(KeyboardData layout)
  {
    DeviceLocales locales = _config.device_locales;
    DeviceLocales.Loc loc = locales.default_;
    List<String> preferred = new ArrayList<String>();
    for (DeviceLocales.Loc l : locales.installed)
      if (l.dictionary != null)
        preferred.add(l.dictionary);
    return Dictionaries.choose_default(
        (loc == null) ? null : loc.dictionary,
        (loc == null) ? null : loc.script,
        layout.script, preferred, _dictionaries.get_installed(),
        locales.dictionary_scripts);
  }

  /** Remember and apply the dictionary chosen by the user for the current
      context. */
  private void select_dictionary(String dict_name)
  {
    _dictionaries.set_selected(_config, dict_name);
    refresh_current_dictionary();
    refresh_candidates_view();
    report_subtype();
  }

  /** The most recently typed on of the layouts that are Japanese or not, or
      -1. */
  int recent_layout(boolean japanese)
  {
    List<Integer> order = new ArrayList<Integer>(_config.recent_layouts()._recent);
    for (int l = 0; l < _config.layouts.size(); l++)
      if (!order.contains(l))
        order.add(l);
    for (int l : order)
    {
      if (l >= _config.layouts.size())
        continue;
      KeyboardData kb = _config.layouts.get(l);
      if (kb == null)
        kb = _localeTextLayout;
      if ("ja".equals(kb.ime) == japanese)
        return l;
    }
    return -1;
  }

  /** Whether suggestions are shown in the current editor, either above the
      keyboard or in the split layout. */
  private boolean should_show_suggestions()
  {
    // Conversion candidates are needed for Japanese input even when word
    // suggestions are disabled.
    return (_config.suggestions_enabled || is_japanese_layout())
      && _config.editor_config.should_show_candidates_view;
  }

  private boolean is_japanese_layout()
  {
    return "ja".equals(current_text_layout().ime)
      && _config.editor_config.composing_allowed;
  }

  int _bars_bottom = 0;

  /** Room for the navigation bar under the suggestion bar when it is alone. */
  void pad_strip()
  {
    int bottom = strip_only() ? _bars_bottom : 0;
    if (_keyboard_container_view.getPaddingBottom() != bottom)
      _keyboard_container_view.setPadding(0, 0, 0, bottom);
  }

  /** A physical keyboard is there and only the suggestion bar is shown, see
      [Config.physical_keyboard_strip]. */
  boolean strip_only()
  {
    return _config.physical_keyboard_strip
      && getResources().getConfiguration().hardKeyboardHidden
        == Configuration.HARDKEYBOARDHIDDEN_NO;
  }

  private boolean should_show_candidates_view()
  {
    if (strip_only())
      return true; // the bar is all there is

    // Kept in every editor, even without suggestions: the keyboard doesn't
    // change height between a name and a password field. It shows then
    // whether what is typed is remembered.
    return (_config.suggestions_pref || is_japanese_layout())
      && !layout_is_split();
  }

  private void refresh_candidates_view()
  {
    if (should_show_candidates_view())
      _candidates_view.refresh_config(_config);
    refresh_top_bar();
    if (should_show_suggestions())
      _keyeventhandler.dictionary_changed();
  }

  /** The autofill suggestions take the place of the candidates view while there
      are some. They stay while typing, the autofill service filters them. On
      the split layout, they are shown in the middle of the keyboard, in place of
      the suggestion keys. */
  private void refresh_top_bar()
  {
    boolean candidates = should_show_candidates_view();
    boolean autofill = !_autofill_view.is_empty();
    boolean strip = strip_only();
    // The keys go with a physical keyboard: the bar alone, above where they were.
    _keyboard_container_view.findViewById(R.id.keyboard_frame)
      .setVisibility(strip ? View.GONE : View.VISIBLE);
    pad_strip();
    RectF area = (layout_is_split() && !strip) ?
      _keyboard_layout_view.suggestion_keys_area() : null;
    place_view(_autofill_view, area);
    if (area != null)
      _autofill_view.refresh_vertical(autofill,
          (int)_keyboard_layout_view.row_height(), (int)area.width());
    else
      _autofill_view.refresh(_config, autofill, candidates);
    boolean grid = area != null && !autofill && should_show_suggestions();
    if (grid)
    {
      place_view(_suggestions_grid, area);
      boolean was_visible = _suggestions_grid.getVisibility() == View.VISIBLE;
      _suggestions_grid.configure(_config, (int)area.width(),
          (int)_keyboard_layout_view.row_height());
      _suggestions_grid.setVisibility(View.VISIBLE);
      if (!was_visible)
        _suggestions_grid.set_candidates(_suggestions,
            _keyeventhandler.will_autocorrect());
    }
    else
      _suggestions_grid.setVisibility(View.GONE);
    _keyboard_layout_view.set_suggestion_keys_hidden(area != null
        && (autofill || grid));
    _candidates_view.setVisibility(
        (candidates && !autofill) ? View.VISIBLE : View.GONE);
    // Don't autocorrect to words that the user can't see.
    _keyeventhandler.set_suggestions_hidden(autofill);
  }

  /** Move the autofill view above the keyboard or over [area] in the keyboard
      view if it's not [null]. */
  /** Place [view] above the keyboard or over [area] in the keyboard. */
  private void place_view(View view, RectF area)
  {
    ViewGroup parent = (area == null) ? _keyboard_container_view
      : (ViewGroup)_keyboard_container_view.findViewById(R.id.keyboard_frame);
    ViewGroup.LayoutParams params;
    if (area == null)
      params = new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT, view.getHeight());
    else
    {
      FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(
          (int)area.width(), (int)area.height());
      p.leftMargin = (int)area.left;
      p.topMargin = (int)area.top;
      params = p;
    }
    if (view.getParent() != parent)
    {
      if (view.getParent() != null)
        ((ViewGroup)view.getParent()).removeView(view);
      parent.addView(view, (area == null) ? 0 : -1, params);
    }
    else if (area != null && !same_frame_params(
          view.getLayoutParams(), (FrameLayout.LayoutParams)params))
      view.setLayoutParams(params);
  }

  static boolean same_frame_params(ViewGroup.LayoutParams a,
      FrameLayout.LayoutParams b)
  {
    if (!(a instanceof FrameLayout.LayoutParams))
      return false;
    FrameLayout.LayoutParams p = (FrameLayout.LayoutParams)a;
    return p.width == b.width && p.height == b.height
      && p.leftMargin == b.leftMargin && p.topMargin == b.topMargin;
  }

  @Override
  @TargetApi(30)
  public InlineSuggestionsRequest onCreateInlineSuggestionsRequest(Bundle _ui_extras)
  {
    return _autofill_view.create_request(_config);
  }

  @Override
  @TargetApi(30)
  public boolean onInlineSuggestionsResponse(InlineSuggestionsResponse response)
  {
    _autofill_view.set_response(response);
    return true;
  }

  /** Might re-create the keyboard view. [_keyboard_layout_view.setKeyboard()] and
      [setInputView()] must be called soon after. */
  private void refresh_config()
  {
    int prev_theme = _config.theme;
    _config.refresh(getResources(), _foldStateTracker.isUnfolded(), _dictionaries);
    // The list of layouts might have changed.
    refresh_system_layout();
    refresh_current_dictionary();
    // Refreshing the theme config requires re-creating the views
    if (prev_theme != _config.theme)
    {
      create_keyboard_view();
      _emojiPane = null;
      _clipboard_pane = null;
      setInputView(_keyboard_container_view);
    }
    // Set keyboard background opacity
    Drawable bg = _keyboard_container_view.getBackground().mutate();
    bg.setAlpha(_config.keyboardOpacity);
    _keyboard_container_view.setBackground(bg);
    refresh_window_blur();
    _keyboard_layout_view.refresh();
    refresh_candidates_view();
  }

  /** Blur the content behind the keyboard, see [Config.background_blur]. */
  private void refresh_window_blur()
  {
    if (VERSION.SDK_INT < 31)
      return;
    Window window = getWindow().getWindow();
    int radius = (int)(BLUR_RADIUS_DP * getResources().getDisplayMetrics().density);
    boolean cross_window_blur =
      window.getWindowManager().isCrossWindowBlurEnabled();
    boolean blur = _config.background_blur && cross_window_blur;
    window.setBackgroundBlurRadius(blur ? radius : 0);
    // Samsung devices disable the standard blur but have their own, which
    // blurs behind a view instead of the whole window. It replaces the
    // background of the view, it can't be the keyboard view, which has its
    // own background. The input frame, its parent, has no background.
    if (!cross_window_blur)
      SamsungBlur.set(window.findViewById(android.R.id.inputArea),
          _config.background_blur ? radius : 0);
    if (blur != _window_blur)
    {
      _window_blur = blur;
      updateSoftInputWindowLayoutParams();
    }
  }

  private boolean _window_blur = false;

  static final float BLUR_RADIUS_DP = 16.f;

  private KeyboardData refresh_special_layout()
  {
    if (_config.editor_config.numeric_layout)
    {
      switch (_config.selected_number_layout)
      {
        case PIN:
          return loadPinentry(_config.orientation_landscape ?
              R.xml.pin_landscape : R.xml.pin);
        case NUMBER:
          return loadNumericLayout();
      }
    }
    return null;
  }

  @Override
  public void onStartInputView(EditorInfo info, boolean restarting)
  {
    boolean locked = EditorConfig.is_device_locked(this);
    _config.editor_config.refresh(info, getResources(), locked);
    // What was chosen before is not shown on the lock screen.
    if (_ja_converter instanceof Lattice)
      ((Lattice)_ja_converter).set_history(locked ? null
          : conversion_history());
    // Not available until the device is unlocked, retried every time.
    EmojiUsage.instance(this);
    ClipboardHistoryService clipboard = ClipboardHistoryService.instance();
    if (clipboard != null)
    {
      clipboard.clear_expired();
      // What was copied while the device was locked couldn't be read.
      clipboard.unlocked();
      clipboard.screenshot(); // Forget an old screenshot.
    }
    refresh_config();
    // After [refresh_config], screenshots are not looked for in private mode,
    // which depends on the app.
    if (clipboard != null)
      clipboard.set_shown(true);
    _currentSpecialLayout = refresh_special_layout();
    _keyboard_layout_view.setKeyboard(current_layout());
    _keyeventhandler.started();
    report_subtype();
    refresh_layout_notification();
    // Avoid detaching the view when it is already visible, which happens when
    // the editor restarts the input while typing. This can be seen as a flicker
    // when the keyboard is transparent.
    // The emoji or clipboard pane stays open when the input restarts, which
    // happens after inserting an emoji or pasting in some apps.
    boolean pane_shown = restarting
      && ((_emojiPane != null && _emojiPane.isAttachedToWindow())
          || (_clipboard_pane != null && _clipboard_pane.isAttachedToWindow()));
    if (!pane_shown && !_keyboard_container_view.isAttachedToWindow())
      setInputView(_keyboard_container_view);
    Logs.debug_startup_input_view(info, _config);
  }

  @Override
  public void setExtractViewShown(boolean shown){
      super.setExtractViewShown(false);
  }

  /** Show a pane in place of the keyboard, as tall as the keyboard. */
  private void show_pane(ViewGroup pane)
  {
    if (pane instanceof PaneLayout)
      ((PaneLayout)pane).set_height(_keyboard_container_view.getHeight());
    setInputView(pane);
  }

  @Override
  public void setInputView(View v)
  {
    ViewParent parent = v.getParent();
    if (parent != null && parent instanceof ViewGroup)
      ((ViewGroup)parent).removeView(v);
    super.setInputView(v);
    updateSoftInputWindowLayoutParams();
    v.requestApplyInsets();
  }

  @Override
  public void updateFullscreenMode() {
    super.updateFullscreenMode();
    updateSoftInputWindowLayoutParams();
  }

  private void updateSoftInputWindowLayoutParams() {
    final Window window = getWindow().getWindow();
    // On API >= 35, Keyboard2View behaves as edge-to-edge
    // APIs 30 to 34 have visual artifact when edge-to-edge is enabled
    if (VERSION.SDK_INT >= 35)
    {
      WindowManager.LayoutParams wattrs = window.getAttributes();
      wattrs.layoutInDisplayCutoutMode =
        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
      // Allow to draw behind system bars
      wattrs.setFitInsetsTypes(0);
      window.setDecorFitsSystemWindows(false);
    }
    // The blur covers the whole window, which must then be only as tall as
    // the keyboard.
    updateLayoutHeightOf(window, _window_blur
        ? ViewGroup.LayoutParams.WRAP_CONTENT
        : ViewGroup.LayoutParams.MATCH_PARENT);
    final View inputArea = window.findViewById(android.R.id.inputArea);

    updateLayoutHeightOf(
            (View) inputArea.getParent(),
            isFullscreenMode()
                    ? ViewGroup.LayoutParams.MATCH_PARENT
                    : ViewGroup.LayoutParams.WRAP_CONTENT);
    updateLayoutGravityOf((View) inputArea.getParent(), Gravity.BOTTOM);

  }

  private static void updateLayoutHeightOf(final Window window, final int layoutHeight) {
    final WindowManager.LayoutParams params = window.getAttributes();
    if (params != null && params.height != layoutHeight) {
      params.height = layoutHeight;
      window.setAttributes(params);
    }
  }

  private static void updateLayoutHeightOf(final View view, final int layoutHeight) {
    final ViewGroup.LayoutParams params = view.getLayoutParams();
    if (params != null && params.height != layoutHeight) {
      params.height = layoutHeight;
      view.setLayoutParams(params);
    }
  }

  private static void updateLayoutGravityOf(final View view, final int layoutGravity) {
    final ViewGroup.LayoutParams lp = view.getLayoutParams();
    if (lp instanceof LinearLayout.LayoutParams) {
      final LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) lp;
      if (params.gravity != layoutGravity) {
        params.gravity = layoutGravity;
        view.setLayoutParams(params);
      }
    } else if (lp instanceof FrameLayout.LayoutParams) {
      final FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) lp;
      if (params.gravity != layoutGravity) {
        params.gravity = layoutGravity;
        view.setLayoutParams(params);
      }
    }
  }

  @Override
  public void onCurrentInputMethodSubtypeChanged(InputMethodSubtype subtype)
  {
    refreshSubtypeImm();
    follow_subtype(subtype);
    refresh_current_dictionary();
    refresh_candidates_view();
    _keyboard_layout_view.setKeyboard(current_layout());
    _keyeventhandler.refresh_ime();
  }

  @Override
  public void onUpdateSelection(int oldSelStart, int oldSelEnd, int newSelStart, int newSelEnd, int candidatesStart, int candidatesEnd)
  {
    super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd);
    _keyeventhandler.selection_updated(oldSelStart, newSelStart, newSelEnd,
        candidatesStart, candidatesEnd);
    if ((oldSelStart == oldSelEnd) != (newSelStart == newSelEnd))
      _keyboard_layout_view.set_selection_state(newSelStart != newSelEnd);
  }

  @Override
  public void onFinishInputView(boolean finishingInput)
  {
    super.onFinishInputView(finishingInput);
    ClipboardHistoryService clipboard = ClipboardHistoryService.instance();
    if (clipboard != null)
      clipboard.set_shown(false);
    _keyeventhandler.finish_composing();
    save_conversion_history();
    _keyboard_layout_view.reset();
    _config.touch_trail.clear();
    if (_config.touch_model != null)
      _config.touch_model.flush();
  }

  @Override
  public void onSharedPreferenceChanged(SharedPreferences _prefs, String key)
  {
    // Written by the keyboard itself, which is already up to date. Refreshing
    // would drop the keys being pressed, the first key typed after switching
    // layout writes them.
    if (key != null)
      switch (key)
      {
        case "current_layout_portrait":
        case "current_layout_landscape":
        case "recent_layouts_portrait":
        case "recent_layouts_landscape":
          return;
      }
    refresh_config();
    _keyboard_layout_view.setKeyboard(current_layout());
    _keyeventhandler.refresh_ime();
  }

  /** The active profile changed without a change of the settings, see
      [Config.set_profile]. */
  void profile_changed()
  {
    refresh_config();
    _keyboard_layout_view.setKeyboard(current_layout());
    _keyeventhandler.refresh_ime();
  }

  @Override
  public boolean onEvaluateFullscreenMode()
  {
    /* Entirely disable fullscreen mode. */
    return false;
  }

  /** Android shows no input method on its own while a physical keyboard is
      there, unless asked to in its settings: the suggestion bar alone is
      shown anyway, see [strip_only]. */
  @Override
  public boolean onShowInputRequested(int flags, boolean configChange)
  {
    if (strip_only())
      return true;
    return super.onShowInputRequested(flags, configChange);
  }

  @Override
  public boolean onEvaluateInputViewShown()
  {
    // Since Android 16, this method returns [false] for unknown reasons.
    if (super.onEvaluateInputViewShown())
      return true;
    if (getResources().getConfiguration().hardKeyboardHidden
        == Configuration.HARDKEYBOARDHIDDEN_NO
        && _config.physical_keyboard_hide)  // "strip": shown, the bar alone
    {
      Logs.debug("Physical keyboard is present");
      return false;
    }
    return true;
  }

  /** The physical keyboard's language shortcut, see
      [Config.physical_keyboard_switch]: the next layout, and with it the
      system's language ([report_subtype]), which a physical keyboard's layout
      follows since Android 14 (a layout per language in its settings).
      Android's own shortcut does not do it on every device. */
  boolean _hw_switch_armed = false; // Alt+Shift, Ctrl+Shift: nothing else since
  /** Keys whose press was taken here: their release is too. */
  final HashSet<Integer> _hw_swallow_up = new HashSet<Integer>();

  static boolean from_physical_keyboard(KeyEvent ev)
  {
    return ev.getDeviceId() != KeyCharacterMap.VIRTUAL_KEYBOARD
      && (ev.getFlags() & KeyEvent.FLAG_SOFT_KEYBOARD) == 0;
  }

  static boolean is_shift(int code)
  {
    return code == KeyEvent.KEYCODE_SHIFT_LEFT || code == KeyEvent.KEYCODE_SHIFT_RIGHT;
  }

  static boolean is_alt(int code)
  {
    return code == KeyEvent.KEYCODE_ALT_LEFT || code == KeyEvent.KEYCODE_ALT_RIGHT;
  }

  static boolean is_ctrl(int code)
  {
    return code == KeyEvent.KEYCODE_CTRL_LEFT || code == KeyEvent.KEYCODE_CTRL_RIGHT;
  }

  /** Space with exactly the shortcut's modifier. */
  boolean hw_switch_space(KeyEvent ev)
  {
    boolean c = ev.isCtrlPressed(), s = ev.isShiftPressed(),
            a = ev.isAltPressed(), m = ev.isMetaPressed();
    switch (_config.physical_keyboard_switch)
    {
      case "ctrl_space": return c && !s && !a && !m;
      case "shift_space": return s && !c && !a && !m;
      case "alt_space": return a && !c && !s && !m;
      case "meta_space": return m && !c && !s && !a;
      default: return false;
    }
  }

  /** The two modifiers of a modifier-only shortcut held, and no other. */
  boolean hw_switch_modifiers(int code, KeyEvent ev)
  {
    boolean c = ev.isCtrlPressed(), s = ev.isShiftPressed(),
            a = ev.isAltPressed(), m = ev.isMetaPressed();
    switch (_config.physical_keyboard_switch)
    {
      case "alt_shift":
        return (is_shift(code) || is_alt(code)) && a && s && !c && !m;
      case "ctrl_shift":
        return (is_shift(code) || is_ctrl(code)) && c && s && !a && !m;
      default: return false;
    }
  }

  void hw_switch_layout()
  {
    if (_config.layouts.size() < 2)
      return;
    incrTextLayout(1);
    // The keyboard is hidden while a physical one is there: say which. The
    // layout's own name: the system's language may be another (Japanese on a
    // Latin one).
    KeyboardData kb = current_text_layout();
    refresh_layout_notification();
    if (kb.name != null)
      show_layout_badge(kb.name);
  }

  /** The layout's name for a moment. A toast: Android shows those of an app
      that may post notifications (asked in the settings, see
      [SettingsActivity]), and drops them otherwise, a keyboard never being in
      the foreground. Not in the keyboard's own window: shown with a physical
      keyboard, its height would push the app up for that moment. */
  Toast _layout_toast = null;
  final LayoutNotice _layout_notice = new LayoutNotice(this);

  void show_layout_badge(String name)
  {
    // The suggestion bar, when shown ("only the suggestion bar" with a physical
    // keyboard), has the language on its right: nothing else.
    if (isInputViewShown() && _candidates_view.getVisibility() == View.VISIBLE)
    {
      refresh_candidates_view();
      return;
    }
    // Over other apps when allowed: a toast otherwise, of which Android shows
    // a keyboard's three in 20 s and drops the rest.
    if (_config.physical_keyboard_overlay && _layout_notice.show(name))
      return;
    if (_layout_toast != null)
      _layout_toast.cancel();
    _layout_toast = Toast.makeText(this, name, Toast.LENGTH_SHORT);
    _layout_toast.show();
  }

  /** The system's language that goes with the layout, see [report_subtype]. */
  String _layout_lang = null;

  static final String LAYOUT_CHANNEL = "physical_keyboard_layout";
  static final int LAYOUT_NOTIFICATION = 7;

  /** The layout in the status bar while a physical keyboard is there
      ([Config.physical_keyboard_status]): its language's letters as the icon,
      its name in the notification. Removed without a physical keyboard. */
  void refresh_layout_notification()
  {
    if (VERSION.SDK_INT < 26)
      return;
    android.app.NotificationManager nm =
      getSystemService(android.app.NotificationManager.class);
    boolean physical = getResources().getConfiguration().hardKeyboardHidden
      == Configuration.HARDKEYBOARDHIDDEN_NO;
    if (!physical || !_config.physical_keyboard_status
        || (VERSION.SDK_INT >= 33 && checkSelfPermission(
            "android.permission.POST_NOTIFICATIONS")
          != android.content.pm.PackageManager.PERMISSION_GRANTED))
    {
      nm.cancel(LAYOUT_NOTIFICATION);
      return;
    }
    if (nm.getNotificationChannel(LAYOUT_CHANNEL) == null)
    {
      android.app.NotificationChannel ch = new android.app.NotificationChannel(
          LAYOUT_CHANNEL, getString(R.string.pref_physical_keyboard_status),
          android.app.NotificationManager.IMPORTANCE_LOW);
      ch.setShowBadge(false);
      nm.createNotificationChannel(ch);
    }
    KeyboardData kb = current_text_layout();
    android.app.Notification n =
      new android.app.Notification.Builder(this, LAYOUT_CHANNEL)
      .setSmallIcon(android.graphics.drawable.Icon.createWithBitmap(
            text_icon(layout_code(kb))))
      .setContentTitle((kb.name != null) ? kb.name : layout_code(kb))
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setShowWhen(false)
      .setCategory(android.app.Notification.CATEGORY_STATUS)
      .build();
    nm.notify(LAYOUT_NOTIFICATION, n);
  }

  /** Two letters for the layout: its language ("EN", "RU"), "あ" for
      Japanese. */
  String layout_code(KeyboardData kb)
  {
    if ("ja".equals(kb.ime))
      return "あ";
    String lang = _layout_lang;
    if (lang == null || lang.length() < 2)
      lang = (kb.name != null && kb.name.length() >= 2) ? kb.name : "??";
    return lang.substring(0, 2).toUpperCase();
  }

  /** [code] in white on nothing: the status bar draws icons as masks. */
  static android.graphics.Bitmap text_icon(String code)
  {
    int size = 96;
    android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(size, size,
        android.graphics.Bitmap.Config.ARGB_8888);
    android.graphics.Canvas c = new android.graphics.Canvas(b);
    android.graphics.Paint p =
      new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
    p.setColor(0xFFFFFFFF);
    p.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
    p.setTextAlign(android.graphics.Paint.Align.CENTER);
    p.setTextSize(size * 0.62f);
    float w = p.measureText(code);
    if (w > size * 0.96f)
      p.setTextSize(p.getTextSize() * size * 0.96f / w);
    android.graphics.Paint.FontMetrics fm = p.getFontMetrics();
    c.drawText(code, size / 2f, size / 2f - (fm.ascent + fm.descent) / 2f, p);
    return b;
  }


  @Override
  public boolean onKeyDown(int keyCode, KeyEvent ev)
  {
    if (from_physical_keyboard(ev) && !"off".equals(_config.physical_keyboard_switch))
    {
      if (keyCode == KeyEvent.KEYCODE_SPACE && hw_switch_space(ev))
      {
        _hw_switch_armed = false;
        if (ev.getRepeatCount() == 0)
          hw_switch_layout();
        _hw_swallow_up.add(keyCode);
        return true;
      }
      _hw_switch_armed = hw_switch_modifiers(keyCode, ev);
    }
    if (from_physical_keyboard(ev) && _keyeventhandler.physical_key_ja(ev))
    {
      _hw_swallow_up.add(keyCode);
      return true;
    }
    return super.onKeyDown(keyCode, ev);
  }

  @Override
  public boolean onKeyUp(int keyCode, KeyEvent ev)
  {
    if (_hw_swallow_up.remove(keyCode))
      return true;
    // Released with nothing pressed in between. The modifiers still reach the
    // app as they were: a modifier alone types nothing.
    if (_hw_switch_armed && from_physical_keyboard(ev)
        && (is_shift(keyCode) || is_alt(keyCode) || is_ctrl(keyCode)))
    {
      _hw_switch_armed = false;
      hw_switch_layout();
    }
    return super.onKeyUp(keyCode, ev);
  }

  public void launch_dictionaries_activity()
  {
    start_activity(DictionariesActivity.class);
  }

  /** Called from [onClick] attributes. */
  public void launch_dictionaries_activity(View v)
  {
    launch_dictionaries_activity();
  }

  void start_activity(Class cls)
  {
    Intent intent = new Intent(this, cls);
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    startActivity(intent);
  }

  /** Not static */
  public class Receiver implements KeyEventHandler.IReceiver,
         KeyValue.Stateful.Symbol_provider, DictionarySwitcher.Callback
  {
    public void handle_event_key(KeyValue.Event ev)
    {
      switch (ev)
      {
        case CONFIG:
          start_activity(SettingsActivity.class);
          break;

        case SWITCH_TEXT:
        case JA_MODE_KANA:
          _currentSpecialLayout = null;
          _keyboard_layout_view.setKeyboard(current_layout());
          _keyeventhandler.refresh_ime();
          break;

        case JA_MODE_LATIN:
          setSpecialLayout(LayoutModifier.modify_layout(
                loadLayout(R.xml.ja_12key_latin)));
          break;

        case JA_MODE_NUMBER:
          setSpecialLayout(LayoutModifier.modify_layout(
                loadLayout(R.xml.ja_12key_number)));
          break;

        case SWITCH_NUMERIC:
          setSpecialLayout(loadNumericLayout());
          break;

        case SWITCH_EMOJI:
          if (_emojiPane == null)
            _emojiPane = (ViewGroup)inflate_view(R.layout.emoji_pane);
          show_pane(_emojiPane);
          break;

        case SWITCH_CLIPBOARD:
          if (_clipboard_pane == null)
            _clipboard_pane = (ViewGroup)inflate_view(R.layout.clipboard_pane);
          show_pane(_clipboard_pane);
          break;

        case SWITCH_BACK_EMOJI:
        case SWITCH_BACK_CLIPBOARD:
          setInputView(_keyboard_container_view);
          break;

        case CHANGE_METHOD_PICKER:
          get_imm().showInputMethodPicker();
          break;

        case CHANGE_METHOD_PREV:
          if (VERSION.SDK_INT < 28)
            get_imm().switchToLastInputMethod(getConnectionToken());
          else
            switchToPreviousInputMethod();
          break;

        case CHANGE_METHOD_NEXT:
          if (VERSION.SDK_INT < 28)
            get_imm().switchToNextInputMethod(getConnectionToken(), false);
          else
            switchToNextInputMethod(false);
          break;

        case ACTION:
          InputConnection conn = getCurrentInputConnection();
          if (conn != null)
            conn.performEditorAction(_config.editor_config.actionId);
          break;

        case SWITCH_FORWARD:
          incrTextLayout(1);
          break;

        case SWITCH_BACKWARD:
          incrTextLayout(-1);
          break;

        case SWITCH_RECENT:
          switchToRecentLayout();
          break;

        case SWITCH_GREEKMATH:
          setSpecialLayout(loadNumpad(R.xml.greekmath));
          break;

        case SHIFT_LOCK:
          set_shift_state(true, true);
          break;

        case SWITCH_VOICE_TYPING:
          if (!VoiceImeSwitcher.switch_to_voice_ime(Keyboard2.this, get_imm(),
                Config.globalPrefs()))
            _config.shouldOfferVoiceTyping = false;
          break;

        case SWITCH_VOICE_TYPING_CHOOSER:
          VoiceImeSwitcher.choose_voice_ime(Keyboard2.this, get_imm(),
              Config.globalPrefs());
          break;

        case HIDE_SELF:
          Keyboard2.this.requestHideSelf(0);
          break;

        case CHANGE_DICTIONARY:
          new DictionarySwitcher(Keyboard2.this, _dictionaries, this).choose();
          break;

        // Swiping turns learning off, long pressing turns suggestions off too.
        // Either turns the private mode off when it's already on.
        case PRIVATE_MODE:
          set_private_mode(_config.private_mode_user == Config.PRIVATE_OFF ?
              Config.PRIVATE_NO_LEARNING : Config.PRIVATE_OFF);
          break;

        case PRIVATE_MODE_FULL:
          set_private_mode(_config.private_mode_user == Config.PRIVATE_FULL ?
              Config.PRIVATE_OFF : Config.PRIVATE_FULL);
          break;

        // The settings are written, [onSharedPreferenceChanged] refreshes the
        // keyboard.
        case TOGGLE_SPLIT:
          _config.toggle_split_layout(getResources());
          break;

        case PROFILE:
          toggle_profile();
          break;

        case PROFILE_CHOOSER:
          ProfileChooser.choose(Keyboard2.this, _config.base_prefs(),
              new Runnable() { public void run() { profile_changed(); } });
          break;
      }
    }

    /** The next profile in the list, then none. */
    void toggle_profile()
    {
      java.util.List<Profiles.Profile> ps =
        Profiles.load(_config.base_prefs(), getResources());
      int i = -1;
      if (_config.active_profile != null)
        for (int j = 0; j < ps.size(); j++)
          if (ps.get(j).id.equals(_config.active_profile.id))
            i = j;
      Profiles.Profile p = (i + 1 < ps.size()) ? ps.get(i + 1) : null;
      if (!_config.set_profile((p == null) ? null : p.id))
        profile_changed();
      show_status((p == null) ? getString(R.string.profile_status_none)
          : getString(R.string.profile_status, p.label()));
    }

    public void autocorrected()
    {
      _keyboard_layout_view.autocorrect_feedback();
    }

    void set_private_mode(int level)
    {
      // The level for this app is set in the settings.
      if (_config.private_mode_forced())
      {
        show_status(getString(R.string.private_mode_forced));
        return;
      }
      _config.set_private_mode(level);
      _keyeventhandler.suggestions_changed();
      _keyboard_layout_view.invalidate();
      // The level shows on the key and in the suggestion bar, tapping the
      // symbol in the bar explains it.
    }

    /** A short explanation in the suggestion bar. Toasts are not shown for
        input methods on recent Android versions. */
    void show_status(String msg)
    {
      if (_candidates_view.getVisibility() == View.VISIBLE)
        _candidates_view.show_message(msg);
      else if (_suggestions_grid.getVisibility() == View.VISIBLE)
        _suggestions_grid.show_message(msg);
      else
        Toast.makeText(Keyboard2.this, msg, Toast.LENGTH_SHORT).show();
    }

    public void set_shift_state(boolean state, boolean lock)
    {
      _keyboard_layout_view.set_shift_state(state, lock);
    }

    public void set_compose_pending(boolean pending)
    {
      _keyboard_layout_view.set_compose_pending(pending);
    }

    public void selection_state_changed(boolean selection_is_ongoing)
    {
      _keyboard_layout_view.set_selection_state(selection_is_ongoing);
    }

    public InputConnection getCurrentInputConnection()
    {
      return Keyboard2.this.getCurrentInputConnection();
    }

    public EditorInfo getCurrentInputEditorInfo()
    {
      return Keyboard2.this.getCurrentInputEditorInfo();
    }

    public Handler getHandler()
    {
      return _handler;
    }

    public String current_ime()
    {
      // A special layout can set its own input method, for example the latin
      // mode of the Japanese 12-key layout types directly.
      if (_currentSpecialLayout != null && _currentSpecialLayout.ime != null)
        return _currentSpecialLayout.ime;
      return current_text_layout().ime;
    }

    public AudioManager audio_manager()
    {
      return (AudioManager)getSystemService(Context.AUDIO_SERVICE);
    }

    public Composer.Converter japanese_converter()
    {
      if (!_ja_converter_loaded)
      {
        JaDictionary d = DictionaryLoader.load(Keyboard2.this);
        Lattice l = (d == null) ? null : new Lattice(d);
        if (l != null)
          l.set_history(_config.editor_config.device_locked ? null
              : conversion_history());
        _ja_converter = l;
        // Retried later if the device is locked.
        _ja_converter_loaded = d != null;
      }
      return _ja_converter;
    }

    public void show_message(String forgotten_word)
    {
      String msg = getString(R.string.learned_word_forgotten, forgotten_word);
      _candidates_view.show_message(msg);
      if (_suggestions_grid.getVisibility() == View.VISIBLE)
        _suggestions_grid.show_message(msg);
    }

    public void set_suggestions(Suggestions suggestions)
    {
      _candidates_view.set_candidates(suggestions,
          _keyeventhandler.will_autocorrect());
      if (_suggestions_grid.getVisibility() == View.VISIBLE)
        _suggestions_grid.set_candidates(suggestions,
            _keyeventhandler.will_autocorrect());
      refresh_top_bar();
      // The label of stateful keys might have changed.
      _keyboard_layout_view.invalidate();
    }

    public String provide_stateful_key_symbol(KeyValue.Stateful q)
    {
      switch (q)
      {
        case Complete_first: return _suggestions.suggestions[0];
        case Complete_second: return _suggestions.suggestions[1];
        case Complete_third: return _suggestions.suggestions[2];
        case Complete_emoji: return _suggestions.emoji_suggestion;
        case Latin_case_or_switch:
          return _keyeventhandler.latin_case_label();
        case Ja_modify_or_switch:
        case Ja_space:
        case Ja_space_named:
          return _keyeventhandler.ja_key_label(q);
      }
      return "";
    }

    public void on_change_dictionary(String dict_name)
    {
      // The dictionaries are not used by the Japanese layouts.
      if ("ja".equals(current_text_layout().ime))
      {
        int l = recent_layout(false);
        if (l >= 0)
          setTextLayout(l);
      }
      select_dictionary(dict_name);
    }

    public boolean has_japanese_layout() { return recent_layout(true) >= 0; }

    public boolean is_japanese_layout()
    {
      return "ja".equals(current_text_layout().ime);
    }

    public void switch_to_japanese()
    {
      int l = recent_layout(true);
      if (l >= 0 && l != _config.get_current_layout())
        setTextLayout(l);
    }

    public void launch_dictionaries_activity()
    {
      Keyboard2.this.launch_dictionaries_activity();
    }
  }

  private IBinder getConnectionToken()
  {
    return getWindow().getWindow().getAttributes().token;
  }

  private View inflate_view(int layout)
  {
    return View.inflate(new ContextThemeWrapper(this, _config.theme), layout, null);
  }
}
