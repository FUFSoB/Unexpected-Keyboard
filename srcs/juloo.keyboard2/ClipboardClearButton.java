package juloo.keyboard2;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;

/** Clears the clipboard history, after a confirmation. */
final class ClipboardClearButton extends View
  implements View.OnClickListener
{
  public ClipboardClearButton(Context ctx, AttributeSet attrs)
  {
    super(ctx, attrs);
    setOnClickListener(this);
  }

  @Override
  public void onClick(View v)
  {
    ClipboardHistoryView.confirm_clear(v);
  }
}
