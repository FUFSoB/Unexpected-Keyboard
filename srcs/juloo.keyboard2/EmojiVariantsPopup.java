package juloo.keyboard2;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.drawable.GradientDrawable;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;
import java.util.List;

/** The skin tone variants of an emoji, shown above it when it is long pressed
    in the emoji pane. */
final class EmojiVariantsPopup
{
  interface Callback
  {
    void chosen(Emoji e);
  }

  /** Variants per row. There are 5 skin tones, the emojis showing two people
      have 25 variants. */
  static final int COLUMNS = 6;

  private EmojiVariantsPopup() {}

  /** Show [choices] above [anchor], or below it if there's no room. */
  static PopupWindow show(View anchor, List<Emoji> choices, final Callback cb)
  {
    Context ctx = anchor.getContext();
    float density = ctx.getResources().getDisplayMetrics().density;
    final PopupWindow popup = new PopupWindow(ctx);
    LinearLayout content = new LinearLayout(ctx);
    content.setOrientation(LinearLayout.VERTICAL);
    int pad = (int)(4 * density);
    content.setPadding(pad, pad, pad, pad);
    Context item_ctx = new ContextThemeWrapper(ctx, R.style.emojiGridButton);
    int cell = anchor.getWidth();
    LinearLayout row = null;
    for (int i = 0; i < choices.size(); i++)
    {
      if (i % COLUMNS == 0)
      {
        row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        content.addView(row);
      }
      final Emoji e = choices.get(i);
      TextView v = new TextView(item_ctx);
      v.setText(e.kv().getString());
      v.setGravity(Gravity.CENTER);
      v.setOnClickListener(_v -> {
        popup.dismiss();
        cb.chosen(e);
      });
      row.addView(v, new LinearLayout.LayoutParams(cell, anchor.getHeight()));
    }
    popup.setContentView(content);
    popup.setWidth(ViewGroup.LayoutParams.WRAP_CONTENT);
    popup.setHeight(ViewGroup.LayoutParams.WRAP_CONTENT);
    popup.setBackgroundDrawable(background(ctx, 8 * density));
    popup.setElevation(8 * density);
    popup.setOutsideTouchable(true);
    // Keep the focus in the keyboard.
    popup.setFocusable(false);
    content.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
    int w = content.getMeasuredWidth();
    int h = content.getMeasuredHeight();
    int[] loc = new int[2];
    anchor.getLocationInWindow(loc);
    int xoff = (anchor.getWidth() - w) / 2;
    int yoff = (loc[1] >= h) ? -(anchor.getHeight() + h) : 0;
    popup.showAsDropDown(anchor, xoff, yoff);
    return popup;
  }

  /** Rounded, of the color of the keys. */
  static GradientDrawable background(Context ctx, float radius)
  {
    TypedArray a = ctx.obtainStyledAttributes(new int[]{ R.attr.colorKey });
    int color = a.getColor(0, 0xFF333333);
    a.recycle();
    GradientDrawable d = new GradientDrawable();
    d.setColor(color | 0xFF000000);
    d.setCornerRadius(radius);
    return d;
  }
}
