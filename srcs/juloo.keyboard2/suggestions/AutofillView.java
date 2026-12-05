package juloo.keyboard2.suggestions;

import android.annotation.TargetApi;
import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.drawable.Icon;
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
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.inline.InlinePresentationSpec;
import androidx.autofill.inline.UiVersions;
import androidx.autofill.inline.common.TextViewStyle;
import androidx.autofill.inline.common.ViewStyle;
import androidx.autofill.inline.v1.InlineSuggestionUi;
import java.util.Collections;
import java.util.List;
import juloo.keyboard2.Config;
import juloo.keyboard2.Logs;
import juloo.keyboard2.R;

/** Show the suggestions sent by the autofill service, for example a password
    manager. The suggestions are drawn and handled by an other process, the
    keyboard doesn't know their content. Supported since Android 11, this view
    stays empty on older versions. */
public class AutofillView extends HorizontalScrollView
{
  static final int CHIP_HEIGHT_DP = 40;
  static final int MARGIN_DP = 4;

  LinearLayout _items;
  /** Called when [is_empty()] might have changed. */
  Runnable _on_change = null;
  /** Identify the last response. Suggestions are inflated asynchronously and an
      other response might arrive in the meantime. */
  int _response_id = 0;

  public AutofillView(Context ctx, AttributeSet attrs)
  {
    super(ctx, attrs);
    setHorizontalScrollBarEnabled(false);
    setFillViewport(true);
    _items = new LinearLayout(ctx);
    _items.setGravity(Gravity.CENTER);
    addView(_items, new LayoutParams(LayoutParams.WRAP_CONTENT,
          LayoutParams.MATCH_PARENT));
  }

  public void set_on_change(Runnable r) { _on_change = r; }

  public boolean is_empty() { return _items.getChildCount() == 0; }

  /** Must be called instead of [setVisibility]. The suggestions are drawn on
      separate surfaces that are not hidden with their parent.
      [replace_candidates] is whether this view is shown in place of the
      candidates view, it must have the same height to avoid moving the
      keyboard. */
  public void refresh(Config config, boolean visible,
      boolean replace_candidates)
  {
    int vis = visible ? View.VISIBLE : View.GONE;
    setVisibility(vis);
    for (int i = 0; i < _items.getChildCount(); i++)
      _items.getChildAt(i).setVisibility(vis);
    int height = replace_candidates ?
      CandidatesView.height(config) : dp(CHIP_HEIGHT_DP + 2 * MARGIN_DP);
    ViewGroup.LayoutParams p = getLayoutParams();
    if (p.height != height)
    {
      p.height = height;
      setLayoutParams(p);
    }
  }

  /** Describe the size and the style of the suggestions. */
  @TargetApi(30)
  public InlineSuggestionsRequest create_request(Config config)
  {
    // The candidates view might be small.
    int height = Math.min(dp(CHIP_HEIGHT_DP), CandidatesView.height(config));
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
    final int response_id = ++_response_id;
    List<InlineSuggestion> suggestions = response.getInlineSuggestions();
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
      int height = s.getInfo().getInlinePresentationSpec().getMaxSize().getHeight();
      try
      {
        s.inflate(getContext(), new Size(LayoutParams.WRAP_CONTENT, height),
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

  /** Elements might be [null]. */
  void set_views(View[] views)
  {
    _items.removeAllViews();
    int margin = dp(MARGIN_DP);
    for (View v : views)
    {
      if (v == null)
        continue;
      // The size is already set and can't be measured.
      LinearLayout.LayoutParams p =
        new LinearLayout.LayoutParams(v.getLayoutParams());
      p.setMargins(margin, 0, margin, 0);
      _items.addView(v, p);
    }
    scrollTo(0, 0);
    if (_on_change != null)
      _on_change.run();
  }

  int dp(int v)
  {
    return (int)TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
        getResources().getDisplayMetrics());
  }
}
