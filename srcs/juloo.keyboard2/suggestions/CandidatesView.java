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

  HorizontalScrollView _scroll;
  LinearLayout _items_layout;
  /** Views in [_items_layout], some might be hidden. */
  final List<TextView> _item_views = new ArrayList<TextView>();
  TextView _emoji_view;
  TextView _message_view;

  /** Message when no dictionary is installed. Visible when no candidates are
      shown. Might be [null]. */
  View _status_no_dict = null;

  View _dictionary_switch_button;
  boolean should_show_dictionary_switch = false;

  TextView _lang_name_view;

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
  }

  @Override
  protected void onFinishInflate()
  {
    super.onFinishInflate();
    _scroll = (HorizontalScrollView)findViewById(R.id.candidates_scroll);
    _items_layout = (LinearLayout)findViewById(R.id.candidates_items);
    // The cloud behind the text of the items overflows them.
    _items_layout.setClipChildren(false);
    _emoji_view = (TextView)findViewById(R.id.candidates_emoji);
    _emoji_view.setOnClickListener(SuggestionItem.ON_CLICK);
    _emoji_view.setVisibility(View.GONE);
    _message_view = (TextView)findViewById(R.id.candidates_message);
    setup_dictionary_switch_button();
    _lang_name_view = (TextView)findViewById(R.id.candidates_lang_name);
    // The fixed slots depend on the width.
    _scroll.addOnLayoutChangeListener(
        (v, l, t, r, b, ol, ot, or, ob) -> {
          if (r - l != or - ol)
            v.post(this::update_widths);
        });
  }

  /** [highlight_first] is whether the first suggestion will be entered by the
      space bar. */
  public void set_candidates(Suggestions s, boolean highlight_first)
  {
    _message_view.setVisibility(View.GONE);
    // Hide the status message when showing candidates.
    if (!s.is_empty() && _status_no_dict != null)
      _status_no_dict.setVisibility(View.GONE);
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
        v.setVisibility(View.VISIBLE);
        if (hl)
          highlighted = v;
      }
    }
    for (int i = items.size(); i < _item_views.size(); i++)
      _item_views.get(i).setVisibility(View.GONE);
    _scroll.setVisibility(s.is_empty() ? View.GONE : View.VISIBLE);
    _scroll.scrollTo(0, 0);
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
      _emoji_view.setVisibility(View.VISIBLE);
    }
    else
      _emoji_view.setVisibility(View.GONE);
    int dict_vis =
      (should_show_dictionary_switch && s.is_empty()) ? View.VISIBLE : View.GONE;
    _dictionary_switch_button.setVisibility(dict_vis);
    _lang_name_view.setVisibility(dict_vis);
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
    SuggestionItem.set_style(v, _config, _text_size, _background_color,
        i < FIXED_SLOTS);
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
    _scroll.setVisibility(View.GONE);
    _emoji_view.setVisibility(View.GONE);
    _dictionary_switch_button.setVisibility(View.GONE);
    _lang_name_view.setVisibility(View.GONE);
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
    // The status message indicates whether the dictionaries should be
    // installed.
    if (config.current_dictionary == null)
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
    SuggestionItem.set_style(_message_view, config, _text_size,
        _background_color, true);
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
