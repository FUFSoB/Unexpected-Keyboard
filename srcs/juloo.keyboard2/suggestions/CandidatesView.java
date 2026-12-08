package juloo.keyboard2.suggestions;

import android.content.Context;
import android.content.res.TypedArray;
import android.text.InputType;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.content.res.Resources;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.view.Gravity;
import juloo.keyboard2.Keyboard2View;
import juloo.keyboard2.Theme;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import juloo.keyboard2.Config;
import juloo.keyboard2.KeyValue;
import juloo.keyboard2.Pointers;
import juloo.keyboard2.R;
import juloo.keyboard2.dict.DictionarySwitcher;
import juloo.keyboard2.dict.SupportedDictionaries;

public class CandidatesView extends LinearLayout
{
  /** The first three suggestions are at fixed positions, each taking a third
      of the visible width: the third on the left, the best in the middle and
      the second on the right. The other suggestions follow and are seen by
      scrolling. */
  static final int FIXED_SLOTS = 3;

  /** Contains [_scroll] and [_scroll_arrow], which is beside it so that it
      never covers the suggestions. */
  View _scroll_frame;
  HorizontalScrollView _scroll;
  /** Shown when there are more suggestions to the right. */
  TextView _scroll_arrow;
  LinearLayout _items_layout;
  /** Views in [_items_layout], some might be hidden. */
  final List<TextView> _item_views = new ArrayList<TextView>();
  SuggestionItem.Item _emoji_view;
  /** Shown in place of [_items_layout] when the emoji suggestion is long
      pressed: all the emojis suggested. */
  LinearLayout _emoji_list_layout;
  final List<TextView> _emoji_list_views = new ArrayList<TextView>();
  boolean _emoji_list_open = false;
  /** The suggestions shown. */
  Suggestions _suggestions = null;
  TextView _message_view;

  /** Message when no dictionary is installed. Visible when no candidates are
      shown. Might be [null]. */
  View _status_no_dict = null;
  /** Whether [_status_no_dict] should be shown when there are no
      candidates. */
  boolean _no_dictionary = false;

  View _dictionary_switch_button;
  boolean should_show_dictionary_switch = false;

  TextView _lang_name_view;

  /** The private mode symbol, on the left when there are no suggestions to
      show. Mirrors the private mode key, which might be small or not on the
      layout. Tapping it tells why. */
  TextView _private_view;
  /** Its color, [0] when the private mode is off. */
  int _private_color = 0;
  /** Whether suggestions can come in this editor. The language and the globe
      are shown only then: their absence tells that there are none. */
  boolean _available = true;
  int _key_color;

  /** Color of the background of the items. */
  int _background_color;
  Config _config = null;
  float _text_size = 0.f;

  public CandidatesView(Context context, AttributeSet attrs)
  {
    super(context, attrs);
    TypedArray a = context.obtainStyledAttributes(
        new int[]{ R.attr.suggestions_background });
    _background_color = a.getColor(0, 0);
    a.recycle();
    a = context.obtainStyledAttributes(new int[]{ R.attr.colorKey });
    _key_color = a.getColor(0, 0xff404040);
    a.recycle();
  }

  @Override
  protected void onFinishInflate()
  {
    super.onFinishInflate();
    _scroll_frame = findViewById(R.id.candidates_scroll_frame);
    _scroll = (HorizontalScrollView)findViewById(R.id.candidates_scroll);
    _items_layout = (LinearLayout)findViewById(R.id.candidates_items);
    _emoji_list_layout = (LinearLayout)findViewById(R.id.candidates_emoji_list);
    // The cloud behind the text of the items overflows them.
    _items_layout.setClipChildren(false);
    _emoji_list_layout.setClipChildren(false);
    ((ViewGroup)_scroll.getChildAt(0)).setClipChildren(false);
    setup_emoji_view();
    setup_scroll_arrow();
    _message_view = (TextView)findViewById(R.id.candidates_message);
    setup_dictionary_switch_button();
    _lang_name_view = (TextView)findViewById(R.id.candidates_lang_name);
    setup_private_view();
    // The fixed slots depend on the width.
    _scroll.addOnLayoutChangeListener(
        (v, l, t, r, b, ol, ot, or, ob) -> {
          if (r - l != or - ol)
            v.post(this::update_widths);
        });
  }

  /** The emoji suggestion is drawn like the other suggestions, see
      [SuggestionItem.Item], in place of the view in the layout. */
  void setup_emoji_view()
  {
    _emoji_view = replace_with_item(R.id.candidates_emoji);
    _emoji_view.setVisibility(View.GONE);
    // Long press shows all the emojis suggested.
    _emoji_view.setOnLongClickListener(v -> {
      if (_suggestions == null || _suggestions.emojis.size() < 2)
        return SuggestionItem.ON_LONG_CLICK.onLongClick(v);
      set_emoji_list_open(!_emoji_list_open);
      return true;
    });
  }

  /** Replace the view [id] of the layout with a [SuggestionItem.Item], which
      draws a cloud behind its text when the keyboard is transparent. */
  SuggestionItem.Item replace_with_item(int id)
  {
    TextView placeholder = (TextView)findViewById(id);
    SuggestionItem.Item v =
      (SuggestionItem.Item)SuggestionItem.create(getContext());
    v.setLayoutParams(placeholder.getLayoutParams());
    v.setPadding(placeholder.getPaddingLeft(), placeholder.getPaddingTop(),
        placeholder.getPaddingRight(), placeholder.getPaddingBottom());
    v.setText(placeholder.getText());
    v.setVisibility(placeholder.getVisibility());
    v.setIncludeFontPadding(placeholder.getIncludeFontPadding());
    v.setId(id);
    ViewGroup parent = (ViewGroup)placeholder.getParent();
    int i = parent.indexOfChild(placeholder);
    parent.removeViewAt(i);
    parent.addView(v, i);
    return v;
  }

  void setup_scroll_arrow()
  {
    _scroll_arrow = replace_with_item(R.id.candidates_scroll_arrow);
    _scroll_arrow.setOnLongClickListener(null);
    _scroll_arrow.setOnClickListener(v ->
        _scroll.smoothScrollBy(_scroll.getWidth() * 2 / 3, 0));
    _scroll.getViewTreeObserver().addOnScrollChangedListener(
        this::update_scroll_arrow);
    _scroll.getChildAt(0).addOnLayoutChangeListener(
        (v, l, t, r, b, ol, ot, or, ob) -> post(this::update_scroll_arrow));
  }

  /** Show the arrow when the suggestions can be scrolled to the right. Its
      space is kept, the suggestions don't move when it appears. */
  void update_scroll_arrow()
  {
    boolean more = _scroll_frame.getVisibility() == View.VISIBLE
      && _scroll.canScrollHorizontally(1);
    _scroll_arrow.setVisibility(more ? View.VISIBLE : View.INVISIBLE);
  }

  /** Show all the emojis suggested in place of the words, or the words
      again. */
  void set_emoji_list_open(boolean open)
  {
    _emoji_list_open = open;
    if (open && _suggestions != null)
    {
      List<String> emojis = _suggestions.emojis;
      // The first emoji is already in [_emoji_view].
      int n = Math.max(emojis.size() - 1, 0);
      for (int i = 0; i < n; i++)
      {
        TextView v = emoji_list_view(i);
        SuggestionItem.bind(v, emojis.get(i + 1), false);
        v.setVisibility(View.VISIBLE);
      }
      for (int i = n; i < _emoji_list_views.size(); i++)
        _emoji_list_views.get(i).setVisibility(View.GONE);
      _scroll_frame.setVisibility(View.VISIBLE);
    }
    else if (_suggestions != null)
      _scroll_frame.setVisibility(
          _suggestions.is_empty() ? View.GONE : View.VISIBLE);
    _items_layout.setVisibility(open ? View.GONE : View.VISIBLE);
    _emoji_list_layout.setVisibility(open ? View.VISIBLE : View.GONE);
    _scroll.scrollTo(0, 0);
  }

  /** The view at index [i] in [_emoji_list_layout], created if needed. The
      emojis are as compact as the emoji suggestion. */
  TextView emoji_list_view(int i)
  {
    while (_emoji_list_views.size() <= i)
    {
      TextView v = SuggestionItem.create(getContext());
      int w = getResources().getDimensionPixelSize(
          R.dimen.candidates_emoji_width);
      LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.WRAP_CONTENT,
          ViewGroup.LayoutParams.MATCH_PARENT);
      p.setMarginStart(getResources().getDimensionPixelSize(
            R.dimen.candidates_margin_vertical));
      v.setMinWidth(w);
      _emoji_list_layout.addView(v, p);
      _emoji_list_views.add(v);
      if (_config != null)
        SuggestionItem.set_style(v, _config, _text_size, _background_color,
            false);
    }
    return _emoji_list_views.get(i);
  }

  /** [highlight_first] is whether the first suggestion will be entered by the
      space bar. */
  public void set_candidates(Suggestions s, boolean highlight_first)
  {
    _suggestions = s;
    _message_view.setVisibility(View.GONE);
    // Hide the status message when showing candidates, it comes back when
    // there are no candidates anymore.
    if (_status_no_dict != null)
      _status_no_dict.setVisibility(
          (_no_dictionary && _available && s.is_empty()) ? View.VISIBLE
          : View.GONE);
    refresh_private_view(s.is_empty());
    List<String> items = new ArrayList<String>();
    items.add(s.suggestions[2]);
    items.add(s.suggestions[0]);
    items.add(s.suggestions[1]);
    items.addAll(s.more);
    // Fixed slots are kept, even empty, so the suggestions don't move.
    while (items.size() > FIXED_SLOTS && items.get(items.size() - 1) == null)
      items.remove(items.size() - 1);
    TextView highlighted = null;
    for (int i = 0; i < items.size(); i++)
    {
      TextView v = item_view(i);
      String it = items.get(i);
      if (it == null)
      {
        v.setTag(null);
        v.setVisibility(View.INVISIBLE);
      }
      else
      {
        boolean hl = SuggestionItem.is_highlighted(s, it,
            i == 1 && highlight_first);
        SuggestionItem.bind(v, it, hl);
        SuggestionItem.set_autosize(v, _text_size, autosize(i, it));
        v.setVisibility(View.VISIBLE);
        if (hl)
          highlighted = v;
      }
    }
    for (int i = items.size(); i < _item_views.size(); i++)
      _item_views.get(i).setVisibility(View.GONE);
    set_emoji_list_open(false);
    // Keep the selected conversion candidate visible.
    if (s.highlighted != null && highlighted != null)
    {
      final TextView hv = highlighted;
      _scroll.post(() -> {
        int x = hv.getLeft() - (_scroll.getWidth() - hv.getWidth()) / 2;
        _scroll.scrollTo(Math.max(x, 0), 0);
      });
    }
    if (s.emoji_suggestion != null)
    {
      SuggestionItem.bind(_emoji_view, s.emoji_suggestion, false);
      _emoji_view.set_more_marker(s.emojis.size() > 1);
      _emoji_view.setVisibility(View.VISIBLE);
    }
    else
      _emoji_view.setVisibility(View.GONE);
    // The language doesn't matter without suggestions.
    int dict_vis =
      (should_show_dictionary_switch && s.is_empty() && _available)
      ? View.VISIBLE : View.GONE;
    _dictionary_switch_button.setVisibility(dict_vis);
    _lang_name_view.setVisibility(dict_vis);
    center_slots();
  }

  /** The middle slot, where the best suggestion and the clipboard are, is in
      the middle of the bar. The scroll arrow and the padding take space on the
      right, the same is left on the left, or the emoji suggestion on the left
      is balanced on the right. Each slot has a gap on its left. */
  void center_slots()
  {
    Resources res = getResources();
    int gap = res.getDimensionPixelSize(R.dimen.candidates_gap);
    int right = getPaddingEnd()
      + res.getDimensionPixelSize(R.dimen.candidates_scroll_arrow_width);
    int left = getPaddingStart();
    if (_emoji_view.getVisibility() != View.GONE)
      left += res.getDimensionPixelSize(R.dimen.candidates_emoji_width) + gap;
    if (_private_view.getVisibility() != View.GONE)
      left += _private_view.getWidth();
    int start = Math.max(0, right - left - gap);
    int end = Math.max(0, left + gap - right);
    if (_scroll_frame.getPaddingStart() != start)
      _scroll_frame.setPaddingRelative(start, 0, 0, 0);
    // Before the scroll arrow, which stays at the edge.
    LinearLayout.LayoutParams p =
      (LinearLayout.LayoutParams)_scroll.getLayoutParams();
    if (p.getMarginEnd() != end)
    {
      p.setMarginEnd(end);
      _scroll.setLayoutParams(p);
    }
  }

  /** The view at index [i] in [_items_layout], created if needed. */
  TextView item_view(int i)
  {
    while (_item_views.size() <= i)
    {
      TextView v = SuggestionItem.create(getContext());
      LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.WRAP_CONTENT,
          ViewGroup.LayoutParams.MATCH_PARENT);
      Resources res = getResources();
      p.setMarginStart(res.getDimensionPixelSize(R.dimen.candidates_gap));
      p.topMargin = p.bottomMargin =
        res.getDimensionPixelSize(R.dimen.candidates_margin_vertical);
      _items_layout.addView(v, p);
      _item_views.add(v);
      style_item(_item_views.size() - 1);
    }
    return _item_views.get(i);
  }

  /** Set the size of the item at index [i]. */
  void style_item(int i)
  {
    if (_config == null)
      return;
    TextView v = _item_views.get(i);
    Object tag = v.getTag();
    SuggestionItem.set_style(v, _config, _text_size, _background_color,
        autosize(i, (tag instanceof String) ? (String)tag : null));
    int third = slot_width();
    LinearLayout.LayoutParams p = (LinearLayout.LayoutParams)v.getLayoutParams();
    int w = (i < FIXED_SLOTS) ? third : ViewGroup.LayoutParams.WRAP_CONTENT;
    v.setMinWidth(third);
    if (p.width != w)
    {
      p.width = w;
      v.setLayoutParams(p);
    }
  }

  /** Whether the text of the item at index [i] is made smaller to fit. The
      fixed slots have a fixed width. */
  static boolean autosize(int i, String text)
  {
    return i < FIXED_SLOTS && !SuggestionItem.ellipsized(text);
  }

  /** Width of the fixed slots. */
  int slot_width()
  {
    int gap = getResources().getDimensionPixelSize(R.dimen.candidates_gap);
    return Math.max(_scroll.getWidth() / FIXED_SLOTS - gap, 0);
  }

  void update_widths()
  {
    for (int i = 0; i < _item_views.size(); i++)
      style_item(i);
  }

  /** Show a message in place of the candidates until they change. Toasts are
      not shown for input methods on recent Android versions. */
  public void show_message(String msg)
  {
    _scroll_frame.setVisibility(View.GONE);
    _emoji_view.setVisibility(View.GONE);
    _dictionary_switch_button.setVisibility(View.GONE);
    _lang_name_view.setVisibility(View.GONE);
    // Would overlap the message.
    if (_status_no_dict != null)
      _status_no_dict.setVisibility(View.GONE);
    _private_view.setVisibility(View.GONE);
    _message_view.setText(msg);
    _message_view.setVisibility(View.VISIBLE);
  }

  void clear_candidates()
  {
    for (TextView v : _item_views)
      v.setVisibility(View.GONE);
    _emoji_view.setVisibility(View.GONE);
    _message_view.setVisibility(View.GONE);
  }

  public void refresh_config(Config config)
  {
    clear_candidates();
    // Whether dictionaries are installed doesn't matter where no suggestions
    // are shown: passwords, the private mode.
    _available = (config.suggestions_enabled
        || ("ja".equals(config.current_layout_ime)
          && config.editor_config.composing_allowed))
      && config.editor_config.should_show_candidates_view;
    _private_color = Keyboard2View.private_mode_color(config, _key_color);
    int reason = private_mode_reason(config);
    _private_view.setContentDescription(
        (reason == 0) ? null : getContext().getString(reason));
    _scroll_frame.setVisibility(View.VISIBLE);
    _dictionary_switch_button.setVisibility(View.GONE);
    _lang_name_view.setVisibility(View.GONE);
    refresh_private_view(true);
    // The status message indicates whether the dictionaries should be
    // installed.
    _no_dictionary = config.current_dictionary == null;
    if (_no_dictionary && _available)
      inflate_status_no_dict(config);
    else if (_status_no_dict != null)
      _status_no_dict.setVisibility(View.GONE);
    should_show_dictionary_switch = config.should_show_dictionary_switch;
    set_sizes(config);
    SupportedDictionaries sd = SupportedDictionaries.get(getResources());
    if ("ja".equals(config.current_layout_ime))
      _lang_name_view.setText(DictionarySwitcher.JAPANESE_NAME);
    else if (config.current_dictionary_name == null)
      _lang_name_view.setText(R.string.dictionary_switcher_title);
    else
      _lang_name_view.setText(
          sd.get_display_name(config.current_dictionary_name));
  }

  /** Size of the text, a bit smaller than the labels on the keys. */
  static float text_size(Config config)
  {
    float row_height = config.keyboard_rows_height_pixels
      * (1 - config.key_vertical_margin);
    return row_height * config.characterSize * config.labelTextSize * 0.7f;
  }

  /** A fraction of the height of a keyboard row, set in the settings. Always
      high enough for the text. */
  public static int height(Config config)
  {
    float row_height = config.keyboard_rows_height_pixels
      * (1 - config.key_vertical_margin);
    return (int)Math.max(row_height * config.suggestions_height / 100.f,
        text_size(config) * 1.7f);
  }

  /** Set the height of the suggestion row and the text size. */
  void set_sizes(Config config)
  {
    ViewGroup.MarginLayoutParams p =
      (ViewGroup.MarginLayoutParams)getLayoutParams();
    p.height = height(config);
    setLayoutParams(p);
    _config = config;
    _text_size = text_size(config);
    update_widths();
    SuggestionItem.set_style(_emoji_view, config, _text_size,
        _background_color, true);
    for (TextView v : _emoji_list_views)
      SuggestionItem.set_style(v, config, _text_size, _background_color,
          false);
    SuggestionItem.set_style(_scroll_arrow, config, _text_size * 1.2f,
        _background_color, false);
    SuggestionItem.set_style(_message_view, config, _text_size,
        _background_color, true);
    _private_view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,
        _text_size * 1.2f);
    // The same color as the private mode key.
    _private_view.setTextColor(_private_color);
    // Centered as far from the edge as the globe on the other side, which is
    // also above the first key.
    Resources res = getResources();
    int center = getPaddingEnd()
      + res.getDimensionPixelSize(R.dimen.candidates_btn_width) / 2;
    int glyph_width = (int)_private_view.getPaint().measureText(
        _private_view.getText().toString());
    _private_view.setPadding(Math.max(0, center - glyph_width / 2), 0,
        res.getDimensionPixelSize(R.dimen.candidates_gap), 0);
  }

  void inflate_status_no_dict(Config config)
  {
    if (_status_no_dict == null)
    {
      _status_no_dict = View.inflate(getContext(),
          R.layout.candidates_status_no_dict, null);
      addView(_status_no_dict);
    }
    Locale current_locale = (config.device_locales.default_ != null) ?
      Locale.forLanguageTag(config.device_locales.default_.lang_tag) : null;
    TextView tv = _status_no_dict.findViewById(android.R.id.text1);
    if (tv != null && current_locale != null)
      tv.setText(getResources().getString(
            R.string.candidates_status_click_to_install,
            current_locale.getDisplayName()));
    _status_no_dict.setVisibility(View.VISIBLE);
  }

  void setup_private_view()
  {
    _private_view = new TextView(getContext());
    _private_view.setText(KeyValue.getKeyByName("private_mode").getString());
    _private_view.setTypeface(Theme.getKeyFont(getContext()));
    _private_view.setGravity(Gravity.CENTER);
    _private_view.setVisibility(View.GONE);
    // Only explains, a tap in the bar that changes the level would be too
    // easy to do by mistake.
    _private_view.setOnClickListener(v -> {
      int reason = (_config == null) ? 0 : private_mode_reason(_config);
      if (reason != 0)
        show_message(getContext().getString(reason));
    });
    // On the left, where the first suggestion would be. The language and the
    // globe stay on the right.
    addView(_private_view, 0, new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.WRAP_CONTENT,
          ViewGroup.LayoutParams.MATCH_PARENT));
  }

  /** Shown when there's nothing else to show. */
  void refresh_private_view(boolean empty)
  {
    _private_view.setVisibility((_private_color != 0 && empty) ? View.VISIBLE
        : View.GONE);
  }

  /** Why the private mode is on in the current editor, a string resource, or
      [0] when it's off. */
  public static int private_mode_reason(Config conf)
  {
    int field = conf.editor_config.private_mode();
    int app = conf.private_mode;
    int level = Math.max(app, field);
    if (level == Config.PRIVATE_OFF)
      return 0;
    if (field > app)
      return (field == Config.PRIVATE_FULL) ?
        R.string.private_mode_incognito_field
        : R.string.private_mode_field_no_learning;
    boolean full = level == Config.PRIVATE_FULL;
    if (conf.private_mode_forced() || app > conf.private_mode_user)
      return full ? R.string.private_mode_app_full
        : R.string.private_mode_app_no_learning;
    return full ? R.string.private_mode_status
      : R.string.private_mode_status_no_learning;
  }

  void setup_dictionary_switch_button()
  {
    _dictionary_switch_button = findViewById(R.id.dictionary_switch);
    _dictionary_switch_button.setOnClickListener(new View.OnClickListener()
        {
          @Override
          public void onClick(View _v)
          {
            Config.globalConfig().handler.key_up(
                KeyValue.getKeyByName("change_dictionary"),
                Pointers.Modifiers.EMPTY);
          }
        });
  }

  /** Whether the candidates view should be shown for a given editor. The
      [NO_SUGGESTIONS] flag is ignored, like other keyboards do: it's set by many
      search fields and the address bar of browsers. These fields are not
      autocorrected, see [EditorConfig.expects_autocorrect]. */
  public static boolean should_show(EditorInfo info)
  {
    int variation = info.inputType & InputType.TYPE_MASK_VARIATION;
    switch (info.inputType & InputType.TYPE_MASK_CLASS)
    {
      case InputType.TYPE_CLASS_TEXT:
        switch (variation)
        {
          case InputType.TYPE_TEXT_VARIATION_PASSWORD:
          case InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD:
          case InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD:
            return false;
          default:
            return true;
        }
      case InputType.TYPE_CLASS_NUMBER:
        // Beware of TYPE_NUMBER_VARIATION_PASSWORD
        return false;
      default: return false;
    }
  }
}
