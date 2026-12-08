package juloo.keyboard2.suggestions;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import juloo.keyboard2.Config;
import juloo.keyboard2.R;

/** The suggestions in the middle of the split layout, in place of the
    suggestion keys. The suggestions are packed in rows as tall as the rows of
    keys, short words side by side. There are more suggestions than fit, the
    rest is seen by scrolling. */
public class SuggestionsGrid extends ScrollView
{
  /** At most that many suggestions per row. */
  static final int MAX_PER_ROW = 3;
  /** At most that many emojis per row, when all the emojis are shown. */
  static final int EMOJIS_PER_ROW = 6;

  LinearLayout _rows_layout;
  final List<LinearLayout> _rows = new ArrayList<LinearLayout>();
  final List<TextView> _items = new ArrayList<TextView>();
  final Paint _paint = new Paint();
  int _background_color;
  int _gap;
  int _padding;
  Config _config = null;
  int _width = 0;
  int _row_height = 0;
  float _text_size = 0.f;
  /** The [Config.keyboardOpacity] the items are styled for. The config is
      modified in place, it can't be compared to detect changes. */
  int _opacity = -1;
  /** Last suggestions shown, packed again when the size changes. */
  Suggestions _suggestions = null;
  boolean _highlight_first = false;
  /** Whether all the emojis are shown in place of the words, after a long
      press on the emoji suggestion. */
  boolean _emoji_list_open = false;

  public SuggestionsGrid(Context ctx)
  {
    super(ctx);
    TypedArray a = ctx.obtainStyledAttributes(
        new int[]{ R.attr.suggestions_background });
    _background_color = a.getColor(0, 0);
    a.recycle();
    _gap = getResources().getDimensionPixelSize(R.dimen.candidates_gap);
    _padding = getResources().getDimensionPixelSize(
        R.dimen.candidates_suggestions_padding);
    setVerticalScrollBarEnabled(false);
    // Shows that there's more to scroll.
    setVerticalFadingEdgeEnabled(true);
    setFadingEdgeLength(getResources().getDimensionPixelSize(
          R.dimen.candidates_fading_edge));
    setOverScrollMode(View.OVER_SCROLL_NEVER);
    // Touches must not reach the suggestion keys under this view.
    setClickable(true);
    _rows_layout = new LinearLayout(ctx);
    _rows_layout.setOrientation(LinearLayout.VERTICAL);
    // The cloud behind the text of the items overflows them.
    _rows_layout.setClipChildren(false);
    addView(_rows_layout, new ScrollView.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT,
          ViewGroup.LayoutParams.WRAP_CONTENT));
  }

  /** [width] is the width of the area and [row_height] the height of a row of
      keys. */
  public void configure(Config config, int width, int row_height)
  {
    float text_size = CandidatesView.text_size(config);
    if (config == _config && width == _width && row_height == _row_height
        && text_size == _text_size && config.keyboardOpacity == _opacity)
      return;
    _config = config;
    _opacity = config.keyboardOpacity;
    _width = width;
    _row_height = row_height;
    _text_size = text_size;
    _paint.setTextSize(_text_size);
    _paint.setTypeface(Typeface.DEFAULT_BOLD);
    for (LinearLayout r : _rows)
    {
      r.getLayoutParams().height = row_height;
      r.requestLayout();
    }
    for (TextView v : _items)
      SuggestionItem.set_style(v, config, _text_size, _background_color, true);
    if (_suggestions != null)
      pack();
  }

  /** [highlight_first] is whether the first suggestion will be entered by the
      space bar. */
  public void set_candidates(Suggestions s, boolean highlight_first)
  {
    _suggestions = s;
    _highlight_first = highlight_first;
    _emoji_list_open = false;
    pack();
  }

  /** Long press on the emoji suggestion shows all the emojis. */
  final View.OnLongClickListener _toggle_emoji_list = v -> {
    _emoji_list_open = !_emoji_list_open;
    pack();
    scrollTo(0, 0);
    return true;
  };

  /** Lay out [_suggestions] in rows. */
  void pack()
  {
    Suggestions s = _suggestions;
    // A message is shown.
    if (s == null)
      return;
    boolean open = _emoji_list_open;
    List<String> words = new ArrayList<String>();
    // Index in [words] of the item that opens or closes the emoji list.
    int emoji_index = -1;
    if (open)
    {
      words.addAll(s.emojis);
      emoji_index = 0;
    }
    else
    {
      for (int i = 0; i < Suggestions.MAX_COUNT; i++)
        if (s.suggestions[i] != null)
          words.add(s.suggestions[i]);
      // The emoji is visible without scrolling.
      if (s.emoji_suggestion != null)
      {
        emoji_index = Math.min(words.size(), MAX_PER_ROW);
        words.add(emoji_index, s.emoji_suggestion);
      }
      words.addAll(s.more);
    }
    boolean has_emoji_list = s.emojis.size() > 1;
    int max_per_row = open ? EMOJIS_PER_ROW : MAX_PER_ROW;
    for (LinearLayout r : _rows)
      r.removeAllViews();
    int row = 0;
    int highlighted_row = -1;
    int row_width = 0;
    int row_count = 0;
    int min_width = _width / max_per_row;
    for (int i = 0; i < words.size(); i++)
    {
      String w = words.get(i);
      int item_width = Math.min(_width, Math.max(min_width,
            (int)_paint.measureText(w) + 2 * _padding + _gap));
      if (row_count > 0 && (row_width + item_width > _width
            || row_count >= max_per_row))
      {
        row++;
        row_width = 0;
        row_count = 0;
      }
      TextView v = item(i);
      boolean hl = !open && SuggestionItem.is_highlighted(s, w,
          i == 0 && _highlight_first);
      SuggestionItem.bind(v, w, hl);
      boolean toggles = i == emoji_index && has_emoji_list;
      ((SuggestionItem.Item)v).set_more_marker(toggles);
      v.setOnLongClickListener(toggles ? _toggle_emoji_list
          : SuggestionItem.ON_LONG_CLICK);
      if (hl)
        highlighted_row = row;
      // The items of a row share its width according to their length. The
      // emojis are kept compact.
      LinearLayout.LayoutParams p = (LinearLayout.LayoutParams)v.getLayoutParams();
      p.weight = open ? 0.f : item_width;
      p.width = open ? item_width - _gap : 0;
      row(row).addView(v, p);
      row_width += item_width;
      row_count++;
    }
    int used_rows = words.isEmpty() ? 0 : row + 1;
    for (int i = 0; i < _rows.size(); i++)
      _rows.get(i).setVisibility(i < used_rows ? View.VISIBLE : View.GONE);
    scrollTo(0, 0);
    // Keep the selected conversion candidate visible.
    if (s.highlighted != null && highlighted_row > 0)
    {
      final View r = row(highlighted_row);
      post(() -> scrollTo(0, r.getTop()));
    }
  }

  /** Show a message in place of the suggestions until they change. */
  public void show_message(String msg)
  {
    _suggestions = null;
    for (LinearLayout r : _rows)
      r.removeAllViews();
    TextView v = item(0);
    SuggestionItem.bind(v, msg, false);
    // Not a suggestion, clicking does nothing. The item might have opened the
    // emoji list.
    v.setTag(null);
    v.setOnLongClickListener(null);
    v.setLongClickable(false);
    if (v instanceof SuggestionItem.Item)
      ((SuggestionItem.Item)v).set_more_marker(false);
    LinearLayout.LayoutParams p = (LinearLayout.LayoutParams)v.getLayoutParams();
    p.weight = 1.f;
    row(0).addView(v, p);
    for (int i = 0; i < _rows.size(); i++)
      _rows.get(i).setVisibility(i == 0 ? View.VISIBLE : View.GONE);
    scrollTo(0, 0);
  }

  LinearLayout row(int i)
  {
    while (_rows.size() <= i)
    {
      LinearLayout r = new LinearLayout(getContext());
      r.setOrientation(LinearLayout.HORIZONTAL);
      r.setClipChildren(false);
      _rows_layout.addView(r, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, _row_height));
      _rows.add(r);
    }
    return _rows.get(i);
  }

  TextView item(int i)
  {
    while (_items.size() <= i)
    {
      TextView v = SuggestionItem.create(getContext());
      LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0,
          ViewGroup.LayoutParams.MATCH_PARENT, 1.f);
      int margin_v = getResources().getDimensionPixelSize(
          R.dimen.candidates_margin_vertical);
      p.setMargins(_gap / 2, margin_v, _gap / 2, margin_v);
      v.setLayoutParams(p);
      if (_config != null)
        SuggestionItem.set_style(v, _config, _text_size, _background_color,
            true);
      _items.add(v);
    }
    return _items.get(i);
  }
}
