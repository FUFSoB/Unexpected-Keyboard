package juloo.keyboard2;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.LinearLayout;

/** The root of the panes shown in place of the keyboard, like the emoji and
    clipboard panes. It has the height of the keyboard, so that the keyboard
    doesn't change size when a pane is opened. The child with a weight takes
    the space that is left. */
public class PaneLayout extends LinearLayout
{
  /** Height of the keyboard, [0] if unknown. The pane is then as tall as its
      content. */
  int _height = 0;

  public PaneLayout(Context ctx, AttributeSet attrs)
  {
    super(ctx, attrs);
  }

  /** Set the height of the pane, [height] is the height of the keyboard. */
  public void set_height(int height)
  {
    if (height == _height)
      return;
    _height = height;
    requestLayout();
  }

  @Override
  protected void onMeasure(int width_spec, int height_spec)
  {
    if (_height > 0)
      height_spec = MeasureSpec.makeMeasureSpec(_height, MeasureSpec.EXACTLY);
    super.onMeasure(width_spec, height_spec);
  }
}
