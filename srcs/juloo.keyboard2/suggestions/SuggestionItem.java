package juloo.keyboard2.suggestions;

import android.content.Context;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Build.VERSION;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.MetricAffectingSpan;
import android.util.TypedValue;
import android.view.View;
import android.widget.TextView;
import juloo.keyboard2.Config;
import juloo.keyboard2.R;
import juloo.keyboard2.Theme;

/** A suggestion shown in [CandidatesView] or [SuggestionsGrid]. The text of
    the suggestion is stored in the tag of the view. */
final class SuggestionItem
{
  private SuggestionItem() {}

  static TextView create(Context ctx)
  {
    TextView v = new TextView(ctx, null, 0, R.style.candidates_item);
    v.setOnClickListener(ON_CLICK);
    v.setOnLongClickListener(ON_LONG_CLICK);
    return v;
  }

  /** Set the suggestion shown by [v]. [highlighted] is whether it will be
      entered by the space bar. */
  static void bind(TextView v, String text, boolean highlighted)
  {
    v.setTag(text);
    v.setText(label_text(v.getContext(), text));
    v.setTypeface(highlighted ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    int flags = v.getPaintFlags();
    v.setPaintFlags(highlighted ? flags | Paint.UNDERLINE_TEXT_FLAG
        : flags & ~Paint.UNDERLINE_TEXT_FLAG);
  }

  /** The background of the items is the same color as the keyboard. When the
      keyboard is transparent, it would make opaque blocks appear and disappear
      while typing. Draw an outline around the text instead, which keeps it
      readable on top of any content. [autosize] is whether the text is made
      smaller to fit in the width of the view, which must then be fixed. */
  static void set_style(TextView v, Config config, float text_size,
      int background_color, boolean autosize)
  {
    if (VERSION.SDK_INT >= 26)
    {
      if (autosize)
        v.setAutoSizeTextTypeUniformWithConfiguration(
            Math.max((int)(text_size / 2.f), 1), Math.max((int)text_size, 2), 1,
            TypedValue.COMPLEX_UNIT_PX);
      else
        v.setAutoSizeTextTypeWithDefaults(TextView.AUTO_SIZE_TEXT_TYPE_NONE);
    }
    v.setTextSize(TypedValue.COMPLEX_UNIT_PX, text_size);
    boolean opaque = config.keyboardOpacity == 255;
    Drawable bg = v.getBackground();
    if (bg != null)
      bg.mutate().setAlpha(opaque ? 255 : 0);
    if (opaque)
      v.setShadowLayer(0, 0, 0, 0);
    else
      v.setShadowLayer(text_size / 5.f, 0, 0, background_color);
  }

  /** The clipboard icon of the clipboard suggestion is in the key font. */
  static CharSequence label_text(Context ctx, String item)
  {
    if (!ClipboardSuggestion.is_label(item))
      return item;
    SpannableString s = new SpannableString(item);
    s.setSpan(new TypefaceSpan(Theme.getKeyFont(ctx)), 0, 1,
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

  static final View.OnClickListener ON_CLICK = new View.OnClickListener()
  {
    @Override
    public void onClick(View v)
    {
      Object text = v.getTag();
      if (text instanceof String)
        Config.globalConfig().handler.suggestion_entered((String)text);
    }
  };

  /** Long press forgets a learned word. */
  static final View.OnLongClickListener ON_LONG_CLICK =
    new View.OnLongClickListener()
  {
    @Override
    public boolean onLongClick(View v)
    {
      Object text = v.getTag();
      return text instanceof String
        && Config.globalConfig().handler.suggestion_long_pressed((String)text);
    }
  };
}
