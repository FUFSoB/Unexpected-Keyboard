package juloo.keyboard2;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.GridView;
import android.widget.PopupWindow;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

public class EmojiGridView extends GridView
  implements GridView.OnItemClickListener, GridView.OnItemLongClickListener
{
  public static final int GROUP_LAST_USE = -1;

  private List<Emoji> _emojiArray;
  private EmojiUsage _usage;
  /** The skin tone variants shown after a long press, or [null]. */
  private PopupWindow _variants_popup = null;
  /** Whether the emojis are shown with their chosen skin tone. Not in the
      "last used" group, which shows them as they were typed. */
  private boolean _apply_tones = true;

  /*
   ** TODO: adapt column width and emoji size
   ** TODO: use ArraySet instead of Emoji[]
   */
  public EmojiGridView(Context context, AttributeSet attrs)
  {
    super(context, attrs);
    Emoji.init(context.getResources());
    setOnItemClickListener(this);
    setOnItemLongClickListener(this);
    _usage = EmojiUsage.instance(context);
  }

  @Override
  protected void onAttachedToWindow() {
    super.onAttachedToWindow();

    setEmojiGroup(getDefaultEmojiGroup());
  }

  public int getDefaultEmojiGroup()
  {
    return (_usage.is_empty() || locked()) ? 0 : GROUP_LAST_USE;
  }

  /** The emojis used before are not shown on the lock screen, to whoever
      holds the device. */
  boolean locked()
  {
    return EditorConfig.is_device_locked(getContext());
  }

  @Override
  protected void onWindowVisibilityChanged(int visibility)
  {
    super.onWindowVisibilityChanged(visibility);
    // The pane might be kept from before the device was locked.
    if (visibility == View.VISIBLE && !_apply_tones && locked())
      setEmojiGroup(0);
  }

  @Override
  protected void onDetachedFromWindow()
  {
    dismiss_variants();
    super.onDetachedFromWindow();
  }

  /** The group shown, see [setEmojiGroup]. */
  int _group = 0;
  /** Called when the group shown changes, to show which one it is. */
  Runnable _on_group_change = null;

  public int current_group() { return _group; }

  public void set_on_group_change(Runnable r) { _on_group_change = r; }

  public void setEmojiGroup(int group)
  {
    _group = group;
    if (_on_group_change != null)
      _on_group_change.run();
    dismiss_variants();
    _apply_tones = group != GROUP_LAST_USE;
    _emojiArray = _apply_tones ? Emoji.getEmojisByGroup(group) : getLastEmojis();
    setAdapter(new EmojiViewAdpater(getContext(), _emojiArray,
          _apply_tones ? _usage : null));
  }

  public void onItemClick(AdapterView<?> parent, View v, int pos, long id)
  {
    type(shown(_emojiArray.get(pos), _apply_tones ? _usage : null));
  }

  /** Long press shows the skin tone variants. */
  public boolean onItemLongClick(AdapterView<?> parent, View v, int pos,
      long id)
  {
    final Emoji base = Emoji.getBase(_emojiArray.get(pos));
    List<Emoji> variants = Emoji.getVariants(base);
    if (variants.isEmpty())
      return false;
    List<Emoji> choices = new ArrayList<Emoji>();
    choices.add(base);
    choices.addAll(variants);
    dismiss_variants();
    _variants_popup = EmojiVariantsPopup.show(v, choices, e -> {
      _variants_popup = null;
      // The chosen variant is shown and suggested from now on.
      _usage.set_variant(base.kv().getString(), e.kv().getString());
      type(e);
      ((BaseAdapter)getAdapter()).notifyDataSetChanged();
    });
    return true;
  }

  void type(Emoji emoji)
  {
    // Not in private tabs, on the lock screen nor in private mode, see
    // [EditorConfig.personalized_learning] and [Config.private_mode].
    Config conf = Config.globalConfig();
    if (conf.editor_config.personalized_learning
        && conf.private_mode == Config.PRIVATE_OFF)
      _usage.used(emoji.kv().getString());
    Config.globalConfig().handler.key_up(emoji.kv(), Pointers.Modifiers.EMPTY);
  }

  void dismiss_variants()
  {
    if (_variants_popup != null)
      _variants_popup.dismiss();
    _variants_popup = null;
  }

  /** The emoji shown for [e]: the skin tone variant last chosen for it.
      [usage] is [null] to show [e] as it is. */
  static Emoji shown(Emoji e, EmojiUsage usage)
  {
    if (usage == null || Emoji.getVariants(e).isEmpty())
      return e;
    Emoji v = Emoji.getEmojiByString(usage.variant(e.kv().getString()));
    return (v == null) ? e : v;
  }

  private List<Emoji> getLastEmojis()
  {
    List<Emoji> list = new ArrayList<Emoji>();
    if (locked())
      return list;
    for (String s : _usage.most_used())
    {
      Emoji e = Emoji.getEmojiByString(s);
      if (e != null)
        list.add(e);
    }
    return list;
  }

  static class EmojiView extends TextView
  {
    /** Whether the emoji has skin tone variants, shown with a marker. */
    boolean _has_variants = false;
    final Path _marker = new Path();
    final Paint _marker_paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public EmojiView(Context context)
    {
      super(context);
    }

    public void setEmoji(Emoji emoji, boolean has_variants)
    {
      setText(emoji.kv().getString());
      _has_variants = has_variants;
    }

    @Override
    protected void onDraw(Canvas canvas)
    {
      super.onDraw(canvas);
      if (_has_variants)
        draw_marker(canvas);
    }

    /** A small triangle in the bottom right corner, a long press shows the
        variants. Like the marker of the emoji suggestion. */
    void draw_marker(Canvas canvas)
    {
      float size = getTextSize() * 0.25f;
      float r = getWidth() - getPaddingRight() - size * 0.3f;
      float b = getHeight() - getPaddingBottom() - size * 0.3f;
      _marker.rewind();
      _marker.moveTo(r, b - size);
      _marker.lineTo(r, b);
      _marker.lineTo(r - size, b);
      _marker.close();
      _marker_paint.setColor(getCurrentTextColor());
      _marker_paint.setAlpha(120);
      canvas.drawPath(_marker, _marker_paint);
    }
  }

  static class EmojiViewAdpater extends BaseAdapter
  {
    Context _button_context;

    List<Emoji> _emojiArray;
    EmojiUsage _usage;

    public EmojiViewAdpater(Context context, List<Emoji> emojiArray,
        EmojiUsage usage)
    {
      _button_context = new ContextThemeWrapper(context, R.style.emojiGridButton);
      _emojiArray = emojiArray;
      _usage = usage;
    }

    public int getCount()
    {
      if (_emojiArray == null)
        return (0);
      return (_emojiArray.size());
    }

    public Object getItem(int pos)
    {
      return (_emojiArray.get(pos));
    }

    public long getItemId(int pos)
    {
      return (pos);
    }

    public View getView(int pos, View convertView, ViewGroup parent)
    {
      EmojiView view = (EmojiView)convertView;

      if (view == null)
        view = new EmojiView(_button_context);
      Emoji e = _emojiArray.get(pos);
      view.setEmoji(shown(e, _usage),
          !Emoji.getVariants(Emoji.getBase(e)).isEmpty());
      return view;
    }
  }
}
