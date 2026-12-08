package juloo.keyboard2;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.content.res.TypedArray;
import android.graphics.Bitmap;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build.VERSION;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;
import java.util.Collections;
import java.util.List;
import juloo.keyboard2.ClipboardHistoryService.Clip;

/** A section of the clipboard pane, the history or the pinned clips depending
    on the tag of the view ("history" or "pinned"). Clips are shown as cards in
    columns. A card is pasted when tapped, a long press shows the actions. */
public final class ClipboardSection extends LinearLayout
  implements ClipboardHistoryService.OnClipboardHistoryChange
{
  final boolean _pinned;
  final ClipboardHistoryService _service;
  final TextView _heading;
  final TextView _empty;
  final Grid _grid;
  /** The button for the options of the history, [null] in the pinned
      section. */
  View _menu_button = null;
  final int _card_color;
  final int _label_color;
  final int _sublabel_color;
  final float _radius;
  final float _dp;

  public ClipboardSection(Context ctx, AttributeSet attrs)
  {
    super(ctx, attrs);
    setOrientation(VERTICAL);
    _pinned = "pinned".equals(getTag());
    _service = ClipboardHistoryService.get_service(ctx);
    _dp = getResources().getDisplayMetrics().density;
    TypedArray a = ctx.getTheme().obtainStyledAttributes(null,
        R.styleable.keyboard, 0, 0);
    _card_color = a.getColor(R.styleable.keyboard_colorKey, 0xff404040);
    _label_color = a.getColor(R.styleable.keyboard_colorLabel, 0xffffffff);
    _sublabel_color = a.getColor(R.styleable.keyboard_colorSubLabel,
        _label_color);
    _radius = Math.max(a.getDimension(R.styleable.keyboard_keyBorderRadius, 0),
        8 * _dp);
    a.recycle();
    _heading = new TextView(ctx);
    _heading.setText(_pinned ? R.string.clipboard_pin_heading
        : R.string.clipboard_history_heading);
    _heading.setTextColor(_sublabel_color);
    _heading.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
    _heading.setAllCaps(true);
    _heading.setLetterSpacing(0.05f);
    _heading.setPadding(dp(6), dp(12), dp(6), dp(6));
    if (_pinned)
      addView(_heading);
    else
      addView(heading_with_menu(ctx), new LayoutParams(
            LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    _grid = new Grid(ctx, dp(6), dp(160));
    addView(_grid, new LayoutParams(LayoutParams.MATCH_PARENT,
          LayoutParams.WRAP_CONTENT));
    _empty = new TextView(ctx);
    _empty.setTextColor(_sublabel_color);
    _empty.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
    _empty.setGravity(Gravity.CENTER);
    _empty.setPadding(dp(16), dp(24), dp(16), dp(24));
    addView(_empty, new LayoutParams(LayoutParams.MATCH_PARENT,
          LayoutParams.WRAP_CONTENT));
    update();
  }

  int dp(float v) { return (int)(v * _dp + 0.5f); }

  /** The heading of the history, with a button at the end for the options of
      the history. They don't take space above the clips. */
  View heading_with_menu(Context ctx)
  {
    LinearLayout row = new LinearLayout(ctx);
    row.setOrientation(HORIZONTAL);
    row.setGravity(Gravity.CENTER_VERTICAL);
    row.addView(_heading, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1.f));
    TextView more = new TextView(ctx);
    more.setText("⋮");
    more.setTextColor(_sublabel_color);
    more.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
    more.setGravity(Gravity.CENTER);
    more.setPadding(dp(12), dp(6), dp(6), 0);
    more.setContentDescription(ctx.getString(R.string.clipboard_options));
    more.setOnClickListener(this::show_history_menu);
    _menu_button = more;
    row.addView(more, new LayoutParams(LayoutParams.WRAP_CONTENT,
          LayoutParams.WRAP_CONTENT));
    return row;
  }

  /** Whether to remember what is copied and clearing the history. Unlike
      [PopupMenu], it doesn't take the focus, which closes the keyboard. */
  void show_history_menu(final View anchor)
  {
    Context ctx = getContext();
    final PopupWindow popup = new PopupWindow(ctx);
    LinearLayout content = new LinearLayout(ctx);
    content.setOrientation(VERTICAL);
    content.setPadding(0, dp(4), 0, dp(4));
    final boolean enabled = Config.globalConfig().clipboard_history_enabled;
    CheckBox remember = new CheckBox(ctx);
    remember.setChecked(enabled);
    // The box at the end, the labels of the items are aligned.
    TypedArray a = ctx.obtainStyledAttributes(
        new int[]{ android.R.attr.listChoiceIndicatorMultiple });
    Drawable box = a.getDrawable(0);
    a.recycle();
    remember.setButtonDrawable(null);
    remember.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, box,
        null);
    remember.setCompoundDrawablePadding(dp(16));
    if (VERSION.SDK_INT >= 23)
      remember.setCompoundDrawableTintList(
          ColorStateList.valueOf(_label_color));
    menu_item(content, remember, R.string.clipboard_history_toggle, v -> {
      popup.dismiss();
      // Turning it off clears the history.
      if (enabled && _service != null
          && !_service.clear_expired_and_get_history().isEmpty())
        confirm(anchor, R.string.clipboard_history_off_confirm,
            () -> ClipboardHistoryService.set_history_enabled(false));
      else
      {
        ClipboardHistoryService.set_history_enabled(!enabled);
        update();
      }
    });
    menu_item(content, new TextView(ctx), R.string.clipboard_clear_history,
        v -> {
          popup.dismiss();
          confirm_clear_history(anchor);
        });
    popup.setContentView(content);
    popup.setWidth(LayoutParams.WRAP_CONTENT);
    popup.setHeight(LayoutParams.WRAP_CONTENT);
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(_card_color | 0xFF000000);
    bg.setCornerRadius(_radius);
    popup.setBackgroundDrawable(bg);
    popup.setElevation(dp(8));
    popup.setOutsideTouchable(true);
    popup.setFocusable(false);
    popup.showAsDropDown(anchor, 0, 0, Gravity.END);
  }

  void menu_item(LinearLayout menu, TextView item, int text,
      View.OnClickListener on_click)
  {
    item.setText(text);
    item.setTextColor(_label_color);
    item.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
    item.setGravity(Gravity.CENTER_VERTICAL);
    item.setMinHeight(dp(44));
    item.setPadding(dp(16), 0, dp(12), 0);
    item.setBackground(new RippleDrawable(
          ColorStateList.valueOf(0x40808080), null, new ColorDrawable(-1)));
    item.setOnClickListener(on_click);
    menu.addView(item, new LayoutParams(LayoutParams.MATCH_PARENT,
          LayoutParams.WRAP_CONTENT));
  }

  /** Clears the clipboard history, after a confirmation. */
  void confirm_clear_history(View v)
  {
    if (_service == null)
      return;
    confirm(v, R.string.clipboard_clear_history_confirm,
        () -> _service.clear_history());
  }

  void confirm(View v, int title, final Runnable on_confirmed)
  {
    AlertDialog d = Utils.ime_dialog_builder(getContext())
      .setTitle(title)
      .setPositiveButton(R.string.clipboard_remove_confirmed,
          (_dialog, _which) -> on_confirmed.run())
      .setNegativeButton(android.R.string.cancel, null)
      .create();
    Utils.show_dialog_on_ime(d, v.getWindowToken());
  }

  @Override
  public void on_clipboard_history_change() { update(); }

  @Override
  protected void onAttachedToWindow()
  {
    super.onAttachedToWindow();
    if (_service != null)
      _service.add_on_clipboard_history_change(this);
    update();
  }

  @Override
  protected void onDetachedFromWindow()
  {
    super.onDetachedFromWindow();
    if (_service != null)
      _service.remove_on_clipboard_history_change(this);
  }

  @Override
  protected void onWindowVisibilityChanged(int visibility)
  {
    super.onWindowVisibilityChanged(visibility);
    // Entries might have expired.
    if (visibility == View.VISIBLE)
      update();
  }

  void update()
  {
    List<Clip> clips = Collections.emptyList();
    // Whoever holds the locked device must not see what was copied.
    boolean locked = EditorConfig.is_device_locked(getContext());
    // In private mode, what is copied is not saved, what was saved before
    // stays usable, like in Gboard's incognito mode.
    boolean priv = Config.globalConfig().clipboard_private();
    if (!_pinned)
      _heading.setText(priv ? R.string.clipboard_history_heading_private
          : R.string.clipboard_history_heading);
    if (_menu_button != null)
      _menu_button.setVisibility(locked ? GONE : VISIBLE);
    if (_service != null && !locked)
      clips = _pinned ? _service.get_pinned()
        : _service.clear_expired_and_get_history();
    _grid.removeAllViews();
    for (Clip c : clips)
      _grid.addView(make_card(c));
    boolean empty = clips.isEmpty();
    _grid.setVisibility(empty ? GONE : VISIBLE);
    if (_pinned)
    {
      // Nothing is shown until something is pinned.
      _heading.setVisibility(empty ? GONE : VISIBLE);
      _empty.setVisibility(GONE);
      return;
    }
    _empty.setVisibility(empty ? VISIBLE : GONE);
    _empty.setText(locked ? R.string.clipboard_history_locked
        : Config.globalConfig().clipboard_history_enabled ?
        R.string.clipboard_history_empty : R.string.clipboard_history_off);
  }

  View make_card(final Clip clip)
  {
    final Context ctx = getContext();
    FrameLayout card = new FrameLayout(ctx);
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(_card_color);
    bg.setCornerRadius(_radius);
    card.setBackground(bg);
    card.setClipToOutline(true);
    if (VERSION.SDK_INT >= 23)
    {
      GradientDrawable mask = new GradientDrawable();
      mask.setColor(0xffffffff);
      mask.setCornerRadius(_radius);
      card.setForeground(new RippleDrawable(
            ColorStateList.valueOf((_label_color & 0x00ffffff) | 0x30000000),
            null, mask));
    }
    if (clip.is_image())
      card.addView(make_image(clip));
    else
    {
      TextView t = new TextView(ctx);
      // At most 5 lines are shown, a long text would make the history slow.
      String text = clip.text;
      if (text.length() > 1000)
        text = text.substring(0, 1000);
      t.setText(text.trim());
      t.setTextColor(_label_color);
      t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
      t.setMaxLines(5);
      t.setEllipsize(TextUtils.TruncateAt.END);
      t.setPadding(dp(12), dp(10), dp(12), dp(10));
      card.addView(t, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT));
    }
    if (_pinned)
    {
      // On a circle to be visible on top of images.
      ImageView pin = new ImageView(ctx);
      pin.setImageResource(R.drawable.ic_clipboard_save);
      pin.setImageTintList(ColorStateList.valueOf(_sublabel_color));
      pin.setPadding(dp(4), dp(4), dp(4), dp(4));
      GradientDrawable circle = new GradientDrawable();
      circle.setShape(GradientDrawable.OVAL);
      circle.setColor(_card_color);
      pin.setBackground(circle);
      FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(22),
          dp(22), Gravity.TOP | Gravity.RIGHT);
      lp.setMargins(0, dp(4), dp(4), 0);
      card.addView(pin, lp);
    }
    card.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v)
      {
        // The entry might have expired while the history was shown.
        if (!_pinned && _service != null && !is_in_history(clip))
        {
          update();
          return;
        }
        ClipboardHistoryService.paste(clip);
      }
    });
    card.setOnLongClickListener(new View.OnLongClickListener() {
      public boolean onLongClick(View v) { show_actions(v, clip); return true; }
    });
    return card;
  }

  boolean is_in_history(Clip clip)
  {
    for (Clip c : _service.clear_expired_and_get_history())
      if (c.same_content(clip))
        return true;
    return false;
  }

  View make_image(final Clip clip)
  {
    final AspectImageView iv = new AspectImageView(getContext(), dp(56),
        dp(180));
    iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
    iv.setContentDescription(getContext().getString(R.string.clipboard_image));
    // Only this image is updated once loaded, updating the whole history
    // would load the other images again.
    Bitmap b = (_service == null) ? null : _service.thumbnail(clip,
        new Runnable() {
          public void run()
          {
            Bitmap loaded = _service.thumbnail(clip, null);
            if (loaded != null)
              iv.setImageBitmap(loaded);
          }
        });
    if (b != null)
      iv.setImageBitmap(b);
    else
      iv.setImageDrawable(
          new ColorDrawable((_sublabel_color & 0x00ffffff) | 0x20000000));
    return iv;
  }

  void show_actions(View v, final Clip clip)
  {
    if (_service == null)
      return;
    // A clip unpinned while the history is off would be lost.
    final boolean can_move = !_pinned
      || Config.globalConfig().clipboard_history_enabled;
    final String delete = getContext().getString(R.string.clipboard_delete);
    String[] items = can_move ? new String[]{
      getContext().getString(_pinned ? R.string.clipboard_unpin
          : R.string.clipboard_pin),
      delete,
    } : new String[]{ delete };
    final View anchor = v;
    AlertDialog d = Utils.ime_dialog_builder(getContext())
      .setItems(items, new DialogInterface.OnClickListener() {
        public void onClick(DialogInterface _d, int which)
        {
          if (can_move && which == 0)
          {
            if (_pinned)
              _service.unpin(clip);
            else
              _service.pin(clip);
          }
          else if (_pinned)
            // Pinned clips are kept on purpose.
            confirm(anchor, R.string.clipboard_remove_confirm,
                () -> _service.delete_pinned(clip));
          else
            _service.remove_history_entry(clip);
        }
      })
      .create();
    Utils.show_dialog_on_ime(d, v.getWindowToken());
  }

  /** Shows a picture as wide as the view and as high as the picture's aspect
      ratio wants, within limits. */
  static final class AspectImageView extends ImageView
  {
    final int _min_h;
    final int _max_h;

    AspectImageView(Context ctx, int min_h, int max_h)
    {
      super(ctx);
      _min_h = min_h;
      _max_h = max_h;
    }

    @Override
    protected void onMeasure(int wspec, int hspec)
    {
      int w = MeasureSpec.getSize(wspec);
      int h = w * 2 / 3;
      if (getDrawable() != null && getDrawable().getIntrinsicWidth() > 0)
        h = w * getDrawable().getIntrinsicHeight()
          / getDrawable().getIntrinsicWidth();
      h = Math.max(_min_h, Math.min(_max_h, h));
      setMeasuredDimension(w, h);
    }
  }

  /** Lays out its children in columns of the same width, each child is put in
      the shortest column. */
  static final class Grid extends ViewGroup
  {
    final int _gap;
    final int _min_column_width;
    int[] _x = new int[0];
    int[] _y = new int[0];

    Grid(Context ctx, int gap, int min_column_width)
    {
      super(ctx);
      _gap = gap;
      _min_column_width = min_column_width;
    }

    @Override
    protected void onMeasure(int wspec, int hspec)
    {
      int width = MeasureSpec.getSize(wspec);
      int columns = Math.max(2, (width + _gap) / (_min_column_width + _gap));
      int col_w = (width - _gap * (columns - 1)) / columns;
      int[] heights = new int[columns];
      int n = getChildCount();
      _x = new int[n];
      _y = new int[n];
      int child_w = MeasureSpec.makeMeasureSpec(col_w, MeasureSpec.EXACTLY);
      int child_h = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
      for (int i = 0; i < n; i++)
      {
        View c = getChildAt(i);
        c.measure(child_w, child_h);
        int col = 0;
        for (int j = 1; j < columns; j++)
          if (heights[j] < heights[col])
            col = j;
        _x[i] = col * (col_w + _gap);
        _y[i] = heights[col];
        heights[col] += c.getMeasuredHeight() + _gap;
      }
      int h = 0;
      for (int ch : heights)
        h = Math.max(h, ch);
      setMeasuredDimension(width, Math.max(0, h - _gap));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b)
    {
      int n = Math.min(getChildCount(), _x.length);
      for (int i = 0; i < n; i++)
      {
        View c = getChildAt(i);
        c.layout(_x[i], _y[i], _x[i] + c.getMeasuredWidth(),
            _y[i] + c.getMeasuredHeight());
      }
    }
  }
}
