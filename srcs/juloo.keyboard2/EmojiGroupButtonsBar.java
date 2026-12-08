package juloo.keyboard2;

import android.content.Context;
import android.util.AttributeSet;
import android.view.ContextThemeWrapper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout.LayoutParams;
import android.widget.LinearLayout;

public class EmojiGroupButtonsBar extends LinearLayout
{
  private EmojiGridView _emoji_grid = null;

  public EmojiGroupButtonsBar(Context context, AttributeSet attrs)
  {
    super(context, attrs);
    Emoji.init(context.getResources());
    add_group(EmojiGridView.GROUP_LAST_USE, "\uD83D\uDD59");
    for (int i = 0; i < Emoji.getNumGroups(); i++)
    {
      Emoji first = Emoji.getEmojisByGroup(i).get(0);
      add_group(i, first.kv().getString());
    }
  }

  /** The button of the emojis used before, hidden on the lock screen. */
  @Override
  protected void onWindowVisibilityChanged(int visibility)
  {
    super.onWindowVisibilityChanged(visibility);
    if (visibility == View.VISIBLE && getChildCount() > 0)
      getChildAt(0).setVisibility(
          EditorConfig.is_device_locked(getContext()) ? GONE : VISIBLE);
  }

  @Override
  protected void onAttachedToWindow()
  {
    super.onAttachedToWindow();
    final EmojiGridView grid = get_emoji_grid();
    if (grid == null)
      return;
    grid.set_on_group_change(new Runnable() {
      public void run() { show_current_group(grid.current_group()); }
    });
    show_current_group(grid.current_group());
  }

  /** The buttons of the other groups are dimmed. */
  void show_current_group(int group)
  {
    for (int i = 0; i < getChildCount(); i++)
    {
      View v = getChildAt(i);
      if (v instanceof EmojiGroupButton)
      {
        boolean current = ((EmojiGroupButton)v)._group_id == group;
        v.setAlpha(current ? 1.f : 0.5f);
        v.setSelected(current);
      }
    }
  }

  void add_group(int id, String symbol)
  {
    addView(this.new EmojiGroupButton(getContext(), id, symbol),
        new LayoutParams(LayoutParams.FILL_PARENT, LayoutParams.WRAP_CONTENT, 1.f));
  }

  EmojiGridView get_emoji_grid()
  {
    if (_emoji_grid == null)
      _emoji_grid = (EmojiGridView)((ViewGroup)(getParent())).findViewById(R.id.emoji_grid);
    return _emoji_grid;
  }

  class EmojiGroupButton extends Button implements View.OnTouchListener
  {
    int _group_id;

    public EmojiGroupButton(Context context, int group_id, String symbol)
    {
      super(new ContextThemeWrapper(context, R.style.emojiTypeButton), null, 0);
      _group_id = group_id;
      setText(symbol);
      setOnTouchListener(this);
    }

    public boolean onTouch(View view, MotionEvent event)
    {
      if (event.getAction() != MotionEvent.ACTION_DOWN)
        return false;
      get_emoji_grid().setEmojiGroup(_group_id);
      return true;
    }
  }
}
