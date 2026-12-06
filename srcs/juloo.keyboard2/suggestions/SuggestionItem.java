package juloo.keyboard2.suggestions;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Build.VERSION;
import android.text.Layout;
import android.text.SpannableString;
import android.text.TextUtils;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.MetricAffectingSpan;
import android.text.style.ReplacementSpan;
import android.util.TypedValue;
import android.view.View;
import android.widget.TextView;
import juloo.keyboard2.ClipboardHistoryService;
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
    TextView v = new Item(ctx);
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

  /** Whether [text] should be shown as selected. [first] is whether it is
      the first suggestion and it would be entered by the space bar. */
  static boolean is_highlighted(Suggestions s, String text, boolean first)
  {
    return (s.highlighted != null) ? s.highlighted.equals(text) : first;
  }

  /** The background of the items is the same color as the keyboard. When the
      keyboard is transparent, it would make opaque blocks appear and disappear
      while typing. Draw a cloud of the color of the keyboard behind the text
      instead, see [Item], which keeps it readable on top of any content,
      including text. [autosize] is whether the text is made smaller to fit in
      the width of the view, which must then be fixed. */
  static void set_style(TextView v, Config config, float text_size,
      int background_color, boolean autosize)
  {
    set_autosize(v, text_size, autosize);
    boolean opaque = config.keyboardOpacity == 255;
    Drawable bg = v.getBackground();
    if (bg != null)
      bg.mutate().setAlpha(opaque ? 255 : 0);
    // Blurring is not hardware accelerated before Android 9 and software
    // layers would cut the cloud.
    if (v instanceof Item && VERSION.SDK_INT >= 28)
      ((Item)v).set_cloud(opaque ? 0 : (background_color | 0xFF000000));
    else if (opaque)
      v.setShadowLayer(0, 0, 0, 0);
    else
      v.setShadowLayer(text_size / 5.f, 0, 0, background_color);
  }

  /** [autosize] is whether the text is made smaller to fit in the width of
      the view, otherwise it's cut with an ellipsis. */
  static void set_autosize(TextView v, float text_size, boolean autosize)
  {
    v.setEllipsize(autosize ? null : TextUtils.TruncateAt.END);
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
  }

  /** Whether [text] is cut rather than made smaller when it doesn't fit, like
      the clipboard suggestion, which would be smaller than the others. */
  static boolean ellipsized(String text)
  {
    return ClipboardSuggestion.is_label(text);
  }

  /** A suggestion that can draw a cloud behind its text: the text thickened
      and blurred. Unlike an outline or a shadow, it hides the content behind
      the text evenly, unlike a background, it stays close to the text. The
      cloud overflows the view, its parent must not clip its children. */
  static final class Item extends TextView
  {
    /** Sizes of the cloud, relative to the text size. The text is thickened
        by half of [CLOUD_STROKE] on each side. */
    static final float CLOUD_STROKE = 0.2f;
    static final float CLOUD_BLUR = 0.25f;
    /** The cloud can be drawn several times to make it denser. */
    static final int CLOUD_PASSES = 1;

    /** Color of the cloud, [0] for no cloud. */
    int _cloud_color = 0;
    /** Whether a marker shows that a long press shows more. */
    boolean _more_marker = false;
    final Path _marker_path = new Path();
    final Paint _marker_paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    BlurMaskFilter _blur = null;
    float _blur_text_size = 0.f;

    Item(Context ctx)
    {
      super(ctx, null, 0, R.style.candidates_item);
    }

    void set_cloud(int color)
    {
      if (color == _cloud_color)
        return;
      _cloud_color = color;
      invalidate();
    }

    void set_more_marker(boolean m)
    {
      if (m == _more_marker)
        return;
      _more_marker = m;
      invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas)
    {
      if (_cloud_color != 0)
        draw_cloud(canvas);
      super.onDraw(canvas);
      if (_more_marker)
        draw_more_marker(canvas);
    }

    /** A small triangle at the bottom right of the text, like the corner of
        a page that can be turned. */
    void draw_more_marker(Canvas canvas)
    {
      float size = getTextSize() * 0.4f;
      float r = getWidth() - getPaddingRight();
      float b = getHeight() - getPaddingBottom();
      Layout layout = getLayout();
      if (layout != null && layout.getLineCount() > 0)
      {
        // Same position as the text in [TextView.onDraw], vertically
        // centered.
        int top = getExtendedPaddingTop();
        int box_height = getHeight() - top - getExtendedPaddingBottom();
        float voffset = Math.max((box_height - layout.getHeight()) / 2.f, 0.f);
        r = Math.min(r, getCompoundPaddingLeft() + layout.getLineRight(0)
            + size * 0.5f);
        b = Math.min(b, top + voffset + layout.getLineBottom(0));
      }
      _marker_path.rewind();
      _marker_path.moveTo(r, b - size);
      _marker_path.lineTo(r, b);
      _marker_path.lineTo(r - size, b);
      _marker_path.close();
      _marker_paint.setColor(getCurrentTextColor());
      _marker_paint.setAlpha(170);
      canvas.drawPath(_marker_path, _marker_paint);
    }

    /** Draw the layout of the text with a modified paint. [TextView.onDraw]
        clips the text to the padding, which would cut the cloud. */
    void draw_cloud(Canvas canvas)
    {
      Layout layout = getLayout();
      if (layout == null)
        return;
      TextPaint p = getPaint();
      float text_size = p.getTextSize();
      if (_blur == null || text_size != _blur_text_size)
      {
        _blur = new BlurMaskFilter(Math.max(text_size * CLOUD_BLUR, 1.f),
            BlurMaskFilter.Blur.NORMAL);
        _blur_text_size = text_size;
      }
      int color = p.getColor();
      p.setColor(_cloud_color);
      p.setStyle(Paint.Style.FILL_AND_STROKE);
      p.setStrokeJoin(Paint.Join.ROUND);
      p.setStrokeWidth(text_size * CLOUD_STROKE);
      p.setMaskFilter(_blur);
      // Same position as in [TextView.onDraw], vertically centered.
      int top = getExtendedPaddingTop();
      int box_height = getHeight() - top - getExtendedPaddingBottom();
      float voffset = Math.max((box_height - layout.getHeight()) / 2.f, 0.f);
      canvas.save();
      canvas.translate(getCompoundPaddingLeft(), top + voffset);
      for (int i = 0; i < CLOUD_PASSES; i++)
        layout.draw(canvas);
      canvas.restore();
      p.setMaskFilter(null);
      p.setStrokeWidth(0.f);
      p.setStyle(Paint.Style.FILL);
      p.setColor(color);
    }
  }

  /** The clipboard icon of the clipboard suggestion is in the key font. A
      copied image is shown instead of its label. */
  static CharSequence label_text(Context ctx, String item)
  {
    if (!ClipboardSuggestion.is_label(item))
      return item;
    SpannableString s = new SpannableString(item);
    s.setSpan(new TypefaceSpan(Theme.getKeyFont(ctx)), 0, 1,
        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    ClipboardHistoryService.Clip image =
      ClipboardSuggestion.image_of_label(ctx, item);
    ClipboardHistoryService service = ClipboardHistoryService.instance();
    Bitmap thumb = (image == null || service == null) ? null
      : service.thumbnail(image, null);
    if (thumb != null && item.length() > 2)
      s.setSpan(new ImageSpan(thumb), 2, item.length(),
          Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    return s;
  }

  /** Draws an image instead of the text, taller than the text when the view
      leaves room for it: a screenshot is otherwise too narrow to be
      recognized. */
  static final class ImageSpan extends ReplacementSpan
  {
    /** Height of the image relative to the text size, at most. */
    static final float SCALE = 2.f;
    /** Part of the height of the view the image can take. */
    static final float MAX_VIEW_HEIGHT = 0.85f;

    final Bitmap _bitmap;
    final Paint _paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    final RectF _dst = new RectF();
    final Rect _clip = new Rect();

    public ImageSpan(Bitmap b) { _bitmap = b; }

    float height(Paint p) { return p.getTextSize() * SCALE; }

    float width(Paint p)
    {
      return height(p) * _bitmap.getWidth() / Math.max(1, _bitmap.getHeight());
    }

    @Override
    public int getSize(Paint p, CharSequence text, int start, int end,
        Paint.FontMetricsInt fm)
    {
      return (int)Math.ceil(Math.min(width(p), height(p) * 3.f));
    }

    @Override
    public void draw(Canvas canvas, CharSequence text, int start, int end,
        float x, int top, int y, int bottom, Paint p)
    {
      float h = height(p);
      float max_w = h * 3.f;
      // Centered on the text, within the view, which doesn't clip
      // vertically more than its bounds.
      Paint.FontMetrics fm = p.getFontMetrics();
      float center = y + (fm.ascent + fm.descent) / 2.f;
      if (canvas.getClipBounds(_clip))
        h = Math.min(h, 2.f * MAX_VIEW_HEIGHT
            * Math.min(center - _clip.top, _clip.bottom - center));
      h = Math.max(h, p.getTextSize());
      float w = h * _bitmap.getWidth() / Math.max(1, _bitmap.getHeight());
      if (w > max_w)
      {
        h = h * max_w / w;
        w = max_w;
      }
      // The space taken is computed with the largest height.
      x += (Math.min(width(p), max_w) - w) / 2.f;
      _dst.set(x, center - h / 2.f, x + w, center + h / 2.f);
      canvas.drawBitmap(_bitmap, null, _dst, _paint);
    }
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
