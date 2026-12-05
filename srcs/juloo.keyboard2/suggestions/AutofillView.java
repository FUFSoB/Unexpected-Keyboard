package juloo.keyboard2.suggestions;

import android.annotation.TargetApi;
import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.drawable.Icon;
import android.os.Build.VERSION;
import android.os.Bundle;
import android.util.AttributeSet;
import android.util.Size;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InlineSuggestion;
import android.view.inputmethod.InlineSuggestionsRequest;
import android.view.inputmethod.InlineSuggestionsResponse;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.inline.InlinePresentationSpec;
import androidx.autofill.inline.UiVersions;
import androidx.autofill.inline.common.TextViewStyle;
import androidx.autofill.inline.common.ViewStyle;
import androidx.autofill.inline.v1.InlineSuggestionUi;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import juloo.keyboard2.Config;
import juloo.keyboard2.Logs;
import juloo.keyboard2.R;

/** Show the suggestions sent by the autofill service, for example a password
    manager. The suggestions are drawn and handled by an other process, the
    keyboard doesn't know their content. Supported since Android 11, this view
    stays empty on older versions. */
public class AutofillView extends FrameLayout
{
  static final int CHIP_HEIGHT_DP = 40;
  static final int MARGIN_DP = 4;
  /** Time given to new suggestions to be drawn before the old ones are
      removed. Otherwise, the suggestions disappear for a frame on every typed
      character. */
  static final int SWAP_DELAY_MS = 200;

  /** Contains the suggestions currently shown. [null] if there are none.
      Previous layers might still be shown until the current is drawn. */
  ViewGroup _layer = null;
  /** The last suggestions received. Inflated again when the size changes. */
  List<InlineSuggestion> _suggestions = Collections.emptyList();
  /** The suggestions in [_layer]. */
  final List<View> _views = new ArrayList<View>();
  /** Whether the suggestions are stacked vertically instead of horizontally. */
  boolean _vertical = false;
  /** In vertical mode, the height of a keyboard row. The suggestions are
      aligned with the rows. */
  int _row_height = 0;
  /** Maximum width of the suggestions in vertical mode. */
  int _max_width = 0;
  boolean _visible = false;
  /** Called when [is_empty()] might have changed. */
  Runnable _on_change = null;
  /** Identify the last response. Suggestions are inflated asynchronously and an
      other response might arrive in the meantime. */
  int _response_id = 0;

  public AutofillView(Context ctx, AttributeSet attrs)
  {
    super(ctx, attrs);
  }

  public void set_on_change(Runnable r) { _on_change = r; }

  public boolean is_empty() { return _views.isEmpty(); }

  /** Must be called instead of [setVisibility]. The suggestions are drawn on
      separate surfaces that are not hidden with their parent.
      [replace_candidates] is whether this view is shown in place of the
      candidates view, it must have the same height to avoid moving the
      keyboard. */
  public void refresh(Config config, boolean visible,
      boolean replace_candidates)
  {
    set_vertical(false, 0, 0);
    set_height(replace_candidates ?
        CandidatesView.height(config) : dp(CHIP_HEIGHT_DP + 2 * MARGIN_DP));
    set_visible(visible);
  }

  /** Stack the suggestions vertically, each aligned with a row of the
      keyboard. The size and position of the view are set by the caller. */
  public void refresh_vertical(boolean visible, int row_height, int width)
  {
    set_vertical(true, row_height, width);
    set_visible(visible);
  }

  void set_height(int height)
  {
    ViewGroup.LayoutParams p = getLayoutParams();
    if (p != null && p.height != height)
    {
      p.height = height;
      setLayoutParams(p);
    }
  }

  void set_visible(boolean visible)
  {
    _visible = visible;
    int vis = visible ? View.VISIBLE : View.GONE;
    setVisibility(vis);
    for (int i = 0; i < getChildCount(); i++)
    {
      ViewGroup items = items_of_layer((ViewGroup)getChildAt(i));
      for (int j = 0; j < items.getChildCount(); j++)
        items.getChildAt(j).setVisibility(vis);
    }
  }

  void set_vertical(boolean vertical, int row_height, int max_width)
  {
    if (vertical == _vertical && row_height == _row_height
        && max_width == _max_width)
      return;
    _vertical = vertical;
    _row_height = row_height;
    _max_width = max_width;
    // The size of the suggestions changes.
    if (VERSION.SDK_INT >= 30)
      inflate_suggestions();
  }

  /** Describe the size and the style of the suggestions. */
  @TargetApi(30)
  public InlineSuggestionsRequest create_request(Config config)
  {
    // The candidates view might be small.
    int height = Math.min(dp(CHIP_HEIGHT_DP), CandidatesView.height(config));
    // Smaller sizes are chosen when inflating, the request is made before the
    // keyboard layout is known.
    int max_width = getResources().getDisplayMetrics().widthPixels;
    InlinePresentationSpec spec = new InlinePresentationSpec.Builder(
        new Size(0, height), new Size(max_width, height))
      .setStyle(create_style())
      .build();
    // The last spec is used for every suggestions
    return new InlineSuggestionsRequest.Builder(Collections.singletonList(spec))
      .build();
  }

  /** Use the colors of the keys. */
  @TargetApi(30)
  Bundle create_style()
  {
    Context ctx = getContext();
    TypedArray a = ctx.obtainStyledAttributes(
        new int[]{ R.attr.colorKey, R.attr.colorLabel, R.attr.colorSubLabel });
    int key_color = a.getColor(0, 0);
    int label_color = a.getColor(1, 0);
    int sublabel_color = a.getColor(2, label_color);
    a.recycle();
    ViewStyle chip = new ViewStyle.Builder()
      .setBackground(Icon.createWithResource(ctx, R.drawable.autofill_chip)
          .setTint(key_color))
      .setPadding(dp(12), 0, dp(12), 0)
      .build();
    InlineSuggestionUi.Style style = InlineSuggestionUi.newStyleBuilder()
      .setChipStyle(chip)
      .setSingleIconChipStyle(chip)
      .setTitleStyle(new TextViewStyle.Builder()
          .setTextColor(label_color)
          .setTextSize(14)
          .build())
      .setSubtitleStyle(new TextViewStyle.Builder()
          .setTextColor(sublabel_color)
          .setTextSize(12)
          .build())
      .build();
    return UiVersions.newStylesBuilder().addStyle(style).build();
  }

  /** Replace the current suggestions. The response is empty when the suggestions
      are no longer relevant. */
  @TargetApi(30)
  public void set_response(InlineSuggestionsResponse response)
  {
    _suggestions = response.getInlineSuggestions();
    inflate_suggestions();
  }

  /** Inflate [_suggestions] at the size suited to the current mode. */
  @TargetApi(30)
  void inflate_suggestions()
  {
    final int response_id = ++_response_id;
    List<InlineSuggestion> suggestions = _suggestions;
    final View[] views = new View[suggestions.size()];
    if (views.length == 0)
    {
      set_views(views);
      return;
    }
    // Update the view once, when every suggestions are ready.
    final int[] remaining = new int[]{ views.length };
    for (int i = 0; i < views.length; i++)
    {
      final int index = i;
      InlineSuggestion s = suggestions.get(i);
      Size max = s.getInfo().getInlinePresentationSpec().getMaxSize();
      int height = Math.min(max.getHeight(), (_vertical && _row_height > 0) ?
          _row_height - dp(2 * MARGIN_DP) : max.getHeight());
      // Fill the width of the column in vertical mode.
      int width = (_vertical && _max_width > 0) ?
        Math.min(max.getWidth(), _max_width - dp(2 * MARGIN_DP))
        : LayoutParams.WRAP_CONTENT;
      try
      {
        s.inflate(getContext(), new Size(width, height),
            getContext().getMainExecutor(), (view) -> {
              if (response_id != _response_id)
                return;
              views[index] = view; // Might be [null]
              if (--remaining[0] == 0)
                set_views(views);
            });
      }
      catch (RuntimeException e)
      {
        Logs.exn("Autofill suggestion", e);
        if (--remaining[0] == 0)
          set_views(views);
      }
    }
  }

  /** Elements might be [null]. The new suggestions are drawn over the old
      ones, which are removed once the new ones are visible. */
  void set_views(View[] views)
  {
    _views.clear();
    for (View v : views)
      if (v != null)
        _views.add(v);
    final ViewGroup old_layer = _layer;
    _layer = null;
    if (!_views.isEmpty())
    {
      _layer = create_layer(_views);
      addView(_layer);
      set_visible(_visible);
    }
    if (old_layer != null)
    {
      if (_layer == null || !_visible)
        removeView(old_layer);
      else
        postDelayed(() -> { removeView(old_layer); }, SWAP_DELAY_MS);
    }
    if (_on_change != null)
      _on_change.run();
  }

  ViewGroup create_layer(List<View> views)
  {
    Context ctx = getContext();
    LinearLayout items = new LinearLayout(ctx);
    FrameLayout scroll;
    if (_vertical)
    {
      items.setOrientation(LinearLayout.VERTICAL);
      items.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.TOP);
      ScrollView s = new ScrollView(ctx);
      s.setVerticalScrollBarEnabled(false);
      s.addView(items, new LayoutParams(LayoutParams.MATCH_PARENT,
            LayoutParams.WRAP_CONTENT));
      scroll = s;
    }
    else
    {
      items.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
      HorizontalScrollView s = new HorizontalScrollView(ctx);
      s.setHorizontalScrollBarEnabled(false);
      s.setFillViewport(true);
      s.addView(items, new LayoutParams(LayoutParams.WRAP_CONTENT,
            LayoutParams.MATCH_PARENT));
      scroll = s;
    }
    int margin = dp(MARGIN_DP);
    for (View v : views)
    {
      // The size is already set and can't be measured.
      LinearLayout.LayoutParams p =
        new LinearLayout.LayoutParams(v.getLayoutParams());
      if (_vertical)
      {
        // Centered on a keyboard row.
        int m = Math.max(0, (_row_height - p.height) / 2);
        p.setMargins(0, m, 0, _row_height - p.height - m);
      }
      else
        p.setMargins(margin, 0, margin, 0);
      items.addView(v, p);
    }
    scroll.setLayoutParams(new LayoutParams(LayoutParams.MATCH_PARENT,
          LayoutParams.MATCH_PARENT));
    return scroll;
  }

  static ViewGroup items_of_layer(ViewGroup layer)
  {
    return (ViewGroup)layer.getChildAt(0);
  }

  int dp(int v)
  {
    return (int)TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
        getResources().getDisplayMetrics());
  }
}
