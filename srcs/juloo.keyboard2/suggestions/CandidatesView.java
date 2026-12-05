package juloo.keyboard2.suggestions;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Build.VERSION;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.MetricAffectingSpan;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import juloo.keyboard2.Config;
import juloo.keyboard2.KeyValue;
import juloo.keyboard2.Pointers;
import juloo.keyboard2.R;
import juloo.keyboard2.Theme;
import juloo.keyboard2.dict.SupportedDictionaries;

public class CandidatesView extends LinearLayout
{
  static final int NUM_CANDIDATES = 4;

  /** Candidates currently visible. Entries can be [null] when there are less
      than [NUM_CANDIDATES] suggestions.
      - Entries at indexes [0] to [2] are word suggestions.
      - Entry at index [3] is the emoji suggestion. */
  String[] _items = new String[NUM_CANDIDATES];

  /** Text views showing the candidates in [_items]. Text views visibility is
      set to [GONE] when there are less than [NUM_CANDIDATES] suggestions. */
  TextView[] _item_views = new TextView[NUM_CANDIDATES];

  /** Message when no dictionary is installed. Visible when no candidates are
      shown. Might be [null]. */
  View _status_no_dict = null;

  View _dictionary_switch_button;
  boolean should_show_dictionary_switch = false;

  TextView _lang_name_view;

  /** Color of the background of the items. */
  int _background_color;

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
    setup_item_view(0, R.id.candidates_middle);
    setup_item_view(1, R.id.candidates_right);
    setup_item_view(2, R.id.candidates_left);
    setup_item_view(3, R.id.candidates_emoji);
    setup_dictionary_switch_button();
    _lang_name_view = (TextView)findViewById(R.id.candidates_lang_name);
  }

  /** [highlight_first] is whether the first suggestion will be entered by the
      space bar. */
  public void set_candidates(Suggestions s, boolean highlight_first)
  {
    set_highlighted(_item_views[0], highlight_first);
    for (int i = 0; i < Suggestions.MAX_COUNT; i++)
      _items[i] = s.suggestions[i];
    _items[3] = s.emoji_suggestion;
    // Hide the status message when showing candidates.
    if (!s.is_empty() && _status_no_dict != null)
      _status_no_dict.setVisibility(View.GONE);
    for (int i = 0; i < _item_views.length; i++)
    {
      TextView v = _item_views[i];
      if (_items[i] != null)
      {
        v.setText(label_text(_items[i]));
        v.setVisibility(View.VISIBLE);
      }
      else
      {
        v.setVisibility(View.GONE);
      }
    }
    int dict_vis =
      (should_show_dictionary_switch && s.is_empty()) ? View.VISIBLE : View.GONE;
    _dictionary_switch_button.setVisibility(dict_vis);
    _lang_name_view.setVisibility(dict_vis);
  }

  /** The clipboard icon of the clipboard suggestion is in the key font. */
  CharSequence label_text(String item)
  {
    if (!ClipboardSuggestion.is_label(item))
      return item;
    SpannableString s = new SpannableString(item);
    s.setSpan(new TypefaceSpan(Theme.getKeyFont(getContext())), 0, 1,
        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    return s;
  }

  static final class TypefaceSpan extends MetricAffectingSpan
  {
    final Typeface _typeface;

    public TypefaceSpan(Typeface t) { _typeface = t; }

    @Override
    public void updateDrawState(TextPaint p) { p.setTypeface(_typeface); }

    @Override
    public void updateMeasureState(TextPaint p) { p.setTypeface(_typeface); }
  }

  /** Show a message in place of the candidates until they change. Toasts are
      not shown for input methods on recent Android versions. */
  public void show_message(String msg)
  {
    clear_candidates();
    TextView v = _item_views[0];
    set_highlighted(v, false);
    v.setText(msg);
    v.setVisibility(View.VISIBLE);
    _dictionary_switch_button.setVisibility(View.GONE);
    _lang_name_view.setVisibility(View.GONE);
  }

  static void set_highlighted(TextView v, boolean highlighted)
  {
    v.setTypeface(highlighted ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    int flags = v.getPaintFlags();
    v.setPaintFlags(highlighted ? flags | Paint.UNDERLINE_TEXT_FLAG
        : flags & ~Paint.UNDERLINE_TEXT_FLAG);
  }

  void clear_candidates()
  {
    for (int i = 0; i < _item_views.length; i++)
    {
      _items[i] = null;
      _item_views[i].setVisibility(View.GONE);
    }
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
    if (config.current_dictionary_name == null)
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
    float text_size = text_size(config);
    for (int i = 0; i < NUM_CANDIDATES; i++)
    {
      TextView v = _item_views[i];
      // Set text size and enable auto size if supported.
      if (VERSION.SDK_INT < 26)
        v.setTextSize(TypedValue.COMPLEX_UNIT_PX, text_size);
      else
        v.setAutoSizeTextTypeUniformWithConfiguration(
            (int)(text_size / 2.), (int)text_size, 1, TypedValue.COMPLEX_UNIT_PX);
      set_item_background(v, config, text_size);
    }
  }

  /** The background of the items is the same color as the keyboard. When the
      keyboard is transparent, it would make opaque blocks appear and disappear
      while typing. Draw an outline around the text instead, which keeps it
      readable on top of any content. */
  void set_item_background(TextView v, Config config, float text_size)
  {
    boolean opaque = config.keyboardOpacity == 255;
    Drawable bg = v.getBackground();
    if (bg != null)
      bg.mutate().setAlpha(opaque ? 255 : 0);
    if (opaque)
      v.setShadowLayer(0, 0, 0, 0);
    else
      v.setShadowLayer(text_size / 5.f, 0, 0, _background_color);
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

  private void setup_item_view(final int item_index, int item_id)
  {
    TextView v = (TextView)findViewById(item_id);
    v.setOnClickListener(new View.OnClickListener()
        {
          @Override
          public void onClick(View _v)
          {
            String it = _items[item_index];
            if (it != null)
              Config.globalConfig().handler.suggestion_entered(it);
          }
        });
    // Long press forgets a learned word.
    v.setOnLongClickListener(new View.OnLongClickListener()
        {
          @Override
          public boolean onLongClick(View _v)
          {
            String it = _items[item_index];
            return it != null && item_index < Suggestions.MAX_COUNT
              && Config.globalConfig().handler.suggestion_long_pressed(it);
          }
        });
    v.setVisibility(View.GONE);
    _item_views[item_index] = v;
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
