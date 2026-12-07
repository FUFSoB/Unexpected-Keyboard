package juloo.keyboard2;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import java.util.List;

/** Draws the layout edited in [LayoutEditorActivity]. Changed positions are
    drawn in the accent color, keys added automatically in a lighter color
    and keys that are on the layout but not shown are faded. Tapping a key
    selects it. */
public class LayoutEditorView extends View
{
  public interface Listener
  {
    void key_selected(int row, int col);
  }

  /** Keys can be dragged to another place with a long press. While a key
      is dragged or in insert mode, a caret shows where it would go: before
      or after the key under the finger. */
  public interface DragListener
  {
    /** Whether the key can be dragged. */
    boolean can_drag(int row, int col);
    void drag_started(int row, int col);
    /** Dropped before the key at [row, col], or after it if
        [right_half]. */
    void dropped(int row, int col, boolean right_half);
    /** Released away from the preview. */
    void drag_cancelled();
  }

  LayoutEditorModel _model;
  Listener _listener;
  int _sel_row = -1;
  int _sel_col = -1;
  /** Key holding the position being moved, [-1] if none. */
  int _src_row = -1;
  int _src_col = -1;
  int _src_dir = -1;
  /** [CustomKey.id] of the custom key that is outlined, [null] if none. */
  String _highlight = null;
  /** Whether the last tap was on the right half of the key. */
  boolean _tap_right_half = false;
  DragListener _drag_listener = null;
  /** The caret follows the finger and a tap is released where it is. */
  boolean _insert_mode = false;
  /** Where the caret is, [{row, col, right_half}], [null] if not shown. */
  int[] _caret = null;
  /** The key being dragged, [-1] if none, and the position of the finger.
      */
  int _drag_row = -1;
  int _drag_col = -1;
  float _touch_x, _touch_y, _down_x, _down_y;
  /** Smaller keys, to show several layouts at once. */
  boolean _compact = false;
  final Handler _handler = new Handler(Looper.getMainLooper());
  final Runnable _long_press = new Runnable() {
    public void run() { start_drag(); }
  };
  final Paint _caret_paint = new Paint(Paint.ANTI_ALIAS_FLAG);

  final Paint _key_paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  final Paint _stroke_paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  final Paint _src_paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  final Paint _label_paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  final RectF _rect = new RectF();
  final int _fg;
  final int _accent;
  final float _density;

  /** Geometry of the last draw. */
  float _unit_w;
  float _unit_h;
  float _margin;

  public LayoutEditorView(Context ctx)
  {
    super(ctx);
    TypedArray a = ctx.obtainStyledAttributes(new int[]{
      android.R.attr.textColorPrimary, android.R.attr.colorAccent });
    _fg = a.getColor(0, 0xFF808080);
    _accent = a.getColor(1, 0xFF3F51B5);
    a.recycle();
    _density = ctx.getResources().getDisplayMetrics().density;
    _stroke_paint.setStyle(Paint.Style.STROKE);
    _stroke_paint.setStrokeWidth(2 * _density);
    _stroke_paint.setColor(_accent);
    _src_paint.setStyle(Paint.Style.STROKE);
    _src_paint.setStrokeWidth(2 * _density);
    _src_paint.setColor(_accent);
    _src_paint.setPathEffect(new DashPathEffect(
          new float[]{ 4 * _density, 3 * _density }, 0));
    _label_paint.setTextAlign(Paint.Align.CENTER);
    _caret_paint.setColor(_accent);
    setFocusable(false);
  }

  public void set_drag_listener(DragListener l)
  {
    _drag_listener = l;
  }

  public void set_insert_mode(boolean m)
  {
    _insert_mode = m;
    if (!m)
      _caret = null;
    invalidate();
  }

  public void set_compact(boolean c)
  {
    _compact = c;
    requestLayout();
  }

  public boolean is_dragging() { return _drag_row >= 0; }

  public void set_model(LayoutEditorModel m, Listener l)
  {
    _model = m;
    _listener = l;
    requestLayout();
    invalidate();
  }

  public void set_selection(int row, int col)
  {
    _sel_row = row;
    _sel_col = col;
    invalidate();
  }

  public void set_highlight(String custom_key_id)
  {
    _highlight = custom_key_id;
    invalidate();
  }

  /** The position being moved, [row = -1] for none. */
  public void set_move_source(int row, int col, int dir)
  {
    _src_row = row;
    _src_col = col;
    _src_dir = dir;
    invalidate();
  }

  public void refresh()
  {
    requestLayout();
    invalidate();
  }

  @Override
  protected void onMeasure(int wSpec, int hSpec)
  {
    int w = MeasureSpec.getSize(wSpec);
    KeyboardData kw = (_model == null) ? null : _model.shown;
    if (kw == null)
    {
      setMeasuredDimension(w, (int)(48 * _density));
      return;
    }
    float unit_w = (w - getPaddingLeft() - getPaddingRight()) / kw.keysWidth;
    // Keys are about as high as wide, not too small to be tapped and not
    // too big on wide screens.
    float unit_h = _compact
      ? Math.max(32 * _density, Math.min(unit_w * 1.0f, 44 * _density))
      : Math.max(40 * _density, Math.min(unit_w * 1.15f, 62 * _density));
    int h = (int)(unit_h * kw.keysHeight) + getPaddingTop() + getPaddingBottom();
    setMeasuredDimension(w, h);
  }

  @Override
  protected void onDraw(Canvas canvas)
  {
    KeyboardData kw = (_model == null) ? null : _model.shown;
    if (kw == null || _model.infos == null)
      return;
    float w = getWidth() - getPaddingLeft() - getPaddingRight();
    float h = getHeight() - getPaddingTop() - getPaddingBottom();
    _unit_w = w / kw.keysWidth;
    _unit_h = h / kw.keysHeight;
    _margin = 2 * _density;
    float radius = 6 * _density;
    float y = getPaddingTop();
    for (int r = 0; r < kw.rows.size(); r++)
    {
      KeyboardData.Row row = kw.rows.get(r);
      y += row.shift * _unit_h;
      float x = getPaddingLeft();
      float kh = row.height * _unit_h;
      for (int c = 0; c < row.keys.size(); c++)
      {
        KeyboardData.Key k = row.keys.get(c);
        x += k.shift * _unit_w;
        float kw_ = k.width * _unit_w;
        _rect.set(x + _margin, y + _margin, x + kw_ - _margin, y + kh - _margin);
        boolean selected = (r == _sel_row && c == _sel_col);
        CustomKey custom = (r < _model.infos.length && c < _model.infos[r].length)
          ? _model.infos[r][c][0].custom : null;
        boolean outlined = selected
          || (custom != null && custom.id.equals(_highlight));
        if (r == _drag_row && c == _drag_col)
        {
          // The key being dragged is a hole until it's dropped.
          canvas.drawRoundRect(_rect, radius, radius, _src_paint);
          if (_caret != null && _caret[0] == r && _caret[1] == c)
            draw_caret(canvas, _caret[2] != 0 ? x + kw_ : x, y, kh);
          x += kw_;
          continue;
        }
        _key_paint.setColor(with_alpha((selected || custom != null) ? _accent : _fg,
              (selected || custom != null) ? 0.18f : (k.role == KeyboardData.Key.Role.Normal ? 0.07f : 0.13f)));
        canvas.drawRoundRect(_rect, radius, radius, _key_paint);
        if (outlined)
          canvas.drawRoundRect(_rect, radius, radius, _stroke_paint);
        else if (r == _src_row && c == _src_col)
          canvas.drawRoundRect(_rect, radius, radius, _src_paint);
        if (r < _model.infos.length && c < _model.infos[r].length)
          draw_labels(canvas, _model.infos[r][c], _rect);
        if (_caret != null && _caret[0] == r && _caret[1] == c)
          draw_caret(canvas, _caret[2] != 0 ? x + kw_ : x, y, kh);
        x += kw_;
      }
      y += kh;
    }
    if (_drag_row >= 0)
      draw_ghost(canvas, radius);
  }

  /** Where the key will be inserted. */
  void draw_caret(Canvas canvas, float x, float y, float kh)
  {
    float w = 2f * _density;
    _rect.set(x - w, y + _margin, x + w, y + kh - _margin);
    canvas.drawRoundRect(_rect, w, w, _caret_paint);
  }

  /** The key being dragged, under the finger, above it to be visible. */
  void draw_ghost(Canvas canvas, float radius)
  {
    KeyboardData kw = _model.shown;
    if (_drag_row >= kw.rows.size()
        || _drag_col >= kw.rows.get(_drag_row).keys.size())
      return;
    KeyboardData.Key k = kw.rows.get(_drag_row).keys.get(_drag_col);
    KeyboardData.Row row = kw.rows.get(_drag_row);
    float gw = Math.max(k.width, 1f) * _unit_w;
    float gh = row.height * _unit_h;
    float cy = _touch_y - gh * 0.9f;
    _rect.set(_touch_x - gw / 2f, cy - gh / 2f, _touch_x + gw / 2f, cy + gh / 2f);
    _key_paint.setColor(with_alpha(_accent, 0.45f));
    canvas.drawRoundRect(_rect, radius, radius, _key_paint);
    canvas.drawRoundRect(_rect, radius, radius, _stroke_paint);
    if (_drag_row < _model.infos.length
        && _drag_col < _model.infos[_drag_row].length)
      draw_labels(canvas, _model.infos[_drag_row][_drag_col], _rect);
  }

  /** Vertical position of each direction: -1 top, 0 middle, 1 bottom. */
  static final int[] DIR_V = new int[]{ 0, -1, -1, 1, 1, 0, 0, -1, 1 };
  /** Horizontal position: -1 left, 0 center, 1 right. */
  static final int[] DIR_H = new int[]{ 0, -1, 1, -1, 1, -1, 1, 0, 0 };

  void draw_labels(Canvas canvas, LayoutEditorModel.SlotInfo[] infos, RectF r)
  {
    float kw = r.width();
    float kh = r.height();
    float main_size = Math.min(kw, kh) * 0.40f;
    float sub_size = Math.min(kw, kh) * 0.24f;
    float pad = Math.min(kw, kh) * 0.10f;
    boolean[] vis = new boolean[9];
    for (int d = 0; d < 9; d++)
      vis[d] = infos[d].visible() != null || infos[d].overridden;
    for (int d = 0; d < 9; d++)
    {
      LayoutEditorModel.SlotInfo si = infos[d];
      KeyValue kv = si.visible();
      if (!vis[d])
        continue;
      String label = (kv == null) ? "·" : kv.getString();
      if (label.equals(""))
        continue;
      float size = (d == 0) ? main_size : sub_size;
      if (kv != null && kv.hasFlagsAny(KeyValue.FLAG_SMALLER_FONT))
        size *= 0.75f;
      _label_paint.setTypeface((kv != null && Keyboard2View.uses_key_font(kv))
          ? Theme.getKeyFont(getContext()) : Typeface.DEFAULT);
      _label_paint.setTextSize(size);
      // Shrink long labels to fit, next to the other labels of the same
      // line.
      float max_w = max_label_width(d, vis, kw - 2 * pad);
      float tw = _label_paint.measureText(label);
      if (tw > max_w && tw > 0)
      {
        size *= max_w / tw;
        _label_paint.setTextSize(size);
      }
      _label_paint.setColor(color_of(si));
      Paint.Align align = (DIR_H[d] < 0) ? Paint.Align.LEFT
        : (DIR_H[d] > 0) ? Paint.Align.RIGHT : Paint.Align.CENTER;
      _label_paint.setTextAlign(align);
      float x = (DIR_H[d] < 0) ? r.left + pad
        : (DIR_H[d] > 0) ? r.right - pad : r.centerX();
      Paint.FontMetrics fm = _label_paint.getFontMetrics();
      float y;
      if (DIR_V[d] < 0)
        y = r.top + pad - fm.ascent;
      else if (DIR_V[d] > 0)
        y = r.bottom - pad - fm.descent;
      else
        y = r.centerY() - (fm.ascent + fm.descent) / 2f;
      canvas.drawText(label, x, y, _label_paint);
      if (si.overridden || (_src_dir == d && _src_row >= 0
            && infos == source_infos()))
        draw_marker(canvas, label, x, y, align, fm, si.overridden);
    }
  }

  /** Labels on the same line share the width [w]. */
  static float max_label_width(int d, boolean[] vis, float w)
  {
    switch (d)
    {
      case 0: return (vis[5] || vis[6]) ? w * 0.5f : w;
      case 1: case 2: return vis[7] ? w / 3f : w / 2f;
      case 3: case 4: return vis[8] ? w / 3f : w / 2f;
      case 7: return (vis[1] || vis[2]) ? w / 3f : w;
      case 8: return (vis[3] || vis[4]) ? w / 3f : w;
      default: return w / 4f; // 5 and 6, next to the center.
    }
  }

  LayoutEditorModel.SlotInfo[] source_infos()
  {
    if (_src_row < 0 || _src_row >= _model.infos.length
        || _src_col >= _model.infos[_src_row].length)
      return null;
    return _model.infos[_src_row][_src_col];
  }

  /** Underline changed positions, they are not distinguishable by color
      alone. */
  void draw_marker(Canvas canvas, String label, float x, float y,
      Paint.Align align, Paint.FontMetrics fm, boolean changed)
  {
    float tw = _label_paint.measureText(label);
    float left = (align == Paint.Align.LEFT) ? x
      : (align == Paint.Align.RIGHT) ? x - tw : x - tw / 2f;
    float uy = y + Math.max(fm.descent * 0.6f, _density);
    Paint p = changed ? _stroke_paint : _src_paint;
    float sw = p.getStrokeWidth();
    p.setStrokeWidth(_density);
    canvas.drawLine(left, uy, left + Math.max(tw, 3 * _density), uy, p);
    p.setStrokeWidth(sw);
  }

  int color_of(LayoutEditorModel.SlotInfo si)
  {
    if (si.overridden)
      return _accent;
    if (si.is_hidden())
      return with_alpha(_fg, 0.3f);
    if (si.is_auto())
      return with_alpha(_fg, 0.55f);
    return _fg;
  }

  static int with_alpha(int color, float a)
  {
    int alpha = (int)(((color >>> 24) & 0xFF) * a);
    return (color & 0x00FFFFFF) | (alpha << 24);
  }

  @Override
  public boolean onTouchEvent(MotionEvent ev)
  {
    if (_model == null || _model.shown == null)
      return false;
    _touch_x = ev.getX();
    _touch_y = ev.getY();
    switch (ev.getActionMasked())
    {
      case MotionEvent.ACTION_DOWN:
        _down_x = _touch_x;
        _down_y = _touch_y;
        if (_insert_mode)
        {
          // The caret follows the finger. The page scrolls if the finger
          // moves up or down quickly, it doesn't if it's held first.
          update_caret();
          _handler.postDelayed(_hold, ViewConfiguration.getLongPressTimeout());
        }
        else if (_drag_listener != null)
          _handler.postDelayed(_long_press,
              ViewConfiguration.getLongPressTimeout());
        return true;
      case MotionEvent.ACTION_MOVE:
        if (_insert_mode || _drag_row >= 0)
          update_caret();
        else if (Math.hypot(_touch_x - _down_x, _touch_y - _down_y)
            > ViewConfiguration.get(getContext()).getScaledTouchSlop())
          _handler.removeCallbacks(_long_press);
        return true;
      case MotionEvent.ACTION_UP:
        _handler.removeCallbacks(_long_press);
        _handler.removeCallbacks(_hold);
        // Released away from the preview: cancelled.
        int[] k = is_near(_touch_x, _touch_y) ? key_at(_touch_x, _touch_y)
          : null;
        _tap_right_half = (k != null && k[2] != 0);
        if (_drag_row >= 0)
        {
          _drag_row = _drag_col = -1;
          _caret = null;
          invalidate();
          if (k != null)
            _drag_listener.dropped(k[0], k[1], k[2] != 0);
          else
            _drag_listener.drag_cancelled();
          return true;
        }
        _caret = null;
        invalidate();
        if (k != null && _listener != null)
        {
          performClick();
          _listener.key_selected(k[0], k[1]);
        }
        return true;
      case MotionEvent.ACTION_CANCEL:
        _handler.removeCallbacks(_long_press);
        _handler.removeCallbacks(_hold);
        if (_drag_row >= 0 && _drag_listener != null)
          _drag_listener.drag_cancelled();
        _drag_row = _drag_col = -1;
        _caret = null;
        invalidate();
        return true;
    }
    return false;
  }

  /** Whether a point is on the view or close to it. */
  boolean is_near(float x, float y)
  {
    float m = 24f * getResources().getDisplayMetrics().density;
    return x >= -m && x <= getWidth() + m && y >= -m && y <= getHeight() + m;
  }

  /** The finger is held in insert mode: the page doesn't scroll anymore. */
  final Runnable _hold = new Runnable() {
    public void run()
    {
      if (getParent() != null)
        getParent().requestDisallowInterceptTouchEvent(true);
    }
  };

  @Override
  protected void onDetachedFromWindow()
  {
    _handler.removeCallbacks(_long_press);
    _handler.removeCallbacks(_hold);
    super.onDetachedFromWindow();
  }

  void update_caret()
  {
    int[] k = is_near(_touch_x, _touch_y) ? key_at(_touch_x, _touch_y) : null;
    _caret = k;
    invalidate();
  }

  /** The finger stayed on a key that can be dragged. */
  void start_drag()
  {
    int[] k = key_at(_down_x, _down_y);
    if (k == null || _drag_listener == null
        || !_drag_listener.can_drag(k[0], k[1]) || getParent() == null)
      return;
    getParent().requestDisallowInterceptTouchEvent(true);
    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
    _drag_row = k[0];
    _drag_col = k[1];
    _drag_listener.drag_started(k[0], k[1]);
    update_caret();
  }

  @Override
  public boolean performClick()
  {
    return super.performClick();
  }

  /** [{row, col, right_half}] of the key at a point, the nearest key in
      the row. [right_half] is [1] if the point is on the right half of the
      key. */
  int[] key_at(float px, float py)
  {
    KeyboardData kw = _model.shown;
    if (_unit_w <= 0f || _unit_h <= 0f)
      return null;
    float y = getPaddingTop();
    for (int r = 0; r < kw.rows.size(); r++)
    {
      KeyboardData.Row row = kw.rows.get(r);
      y += row.shift * _unit_h;
      float bottom = y + row.height * _unit_h;
      if (py < bottom || r == kw.rows.size() - 1)
      {
        float x = getPaddingLeft();
        int best = -1;
        float best_d = Float.MAX_VALUE;
        boolean best_right = false;
        for (int c = 0; c < row.keys.size(); c++)
        {
          KeyboardData.Key k = row.keys.get(c);
          x += k.shift * _unit_w;
          float right = x + k.width * _unit_w;
          float d = (px < x) ? x - px : (px > right) ? px - right : 0f;
          if (d < best_d)
          {
            best_d = d;
            best = c;
            best_right = px > (x + right) / 2f;
          }
          x = right;
        }
        return (best < 0) ? null : new int[]{ r, best, best_right ? 1 : 0 };
      }
      y = bottom;
    }
    return null;
  }
}
