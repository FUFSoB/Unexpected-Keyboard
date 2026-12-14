package juloo.keyboard2;

import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Canvas;
import android.graphics.Insets;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.inputmethodservice.InputMethodService;
import android.os.Build.VERSION;
import android.util.AttributeSet;
import android.util.DisplayMetrics;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;
import java.util.Arrays;
import java.util.List;
import juloo.keyboard2.suggestions.ClipboardSuggestion;

public class Keyboard2View extends View
  implements View.OnTouchListener, Pointers.IPointerEventHandler
{
  private KeyboardData _keyboard;

  /** The key holding the shift key is used to set shift state from
      autocapitalisation. */
  private KeyboardData.Key _shift_key;

  /** Used to add fake pointers. */
  private KeyboardData.Key _compose_key;

  private Pointers _pointers;

  private Pointers.Modifiers _mods;

  private static int _currentWhat = 0;

  private Config _config;

  private float _keyWidth;
  private float _mainLabelSize;
  private float _subLabelSize;
  private float _marginRight;
  private float _marginLeft;
  private float _marginBottom;
  private int _insets_left = 0;
  private int _insets_right = 0;
  private int _insets_bottom = 0;

  private Theme _theme;
  private Theme.Computed _tc;

  private static RectF _tmpRect = new RectF();

  enum Vertical
  {
    TOP,
    CENTER,
    BOTTOM
  }

  public Keyboard2View(Context context, AttributeSet attrs)
  {
    super(context, attrs);
    _theme = new Theme(getContext(), attrs);
    _config = Config.globalConfig();
    _pointers = new Pointers(this, _config);
    refresh_navigation_bar(context);
    setOnTouchListener(this);
    int layout_id = (attrs == null) ? 0 :
      attrs.getAttributeResourceValue(null, "layout", 0);
    if (layout_id == 0)
      reset();
    else
      setKeyboard(KeyboardData.load(getResources(), layout_id));
  }

  private Window getParentWindow(Context context)
  {
    if (context instanceof InputMethodService)
      return ((InputMethodService)context).getWindow().getWindow();
    if (context instanceof ContextWrapper)
      return getParentWindow(((ContextWrapper)context).getBaseContext());
    return null;
  }

  public void refresh_navigation_bar(Context context)
  {
    if (VERSION.SDK_INT < 21)
      return;
    // The intermediate Window is a [Dialog].
    Window w = getParentWindow(context);
    w.setNavigationBarColor(_theme.colorNavBar);
    if (VERSION.SDK_INT < 26)
      return;
    int uiFlags = getSystemUiVisibility();
    if (_theme.isLightNavBar)
      uiFlags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
    else
      uiFlags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
    setSystemUiVisibility(uiFlags);
  }

  public void setKeyboard(KeyboardData kw)
  {
    _keyboard = kw;
    _shift_key = _keyboard.findKeyWithValue(KeyValue.SHIFT);
    _compose_key = _keyboard.findKeyWithValue(KeyValue.COMPOSE);
    KeyModifier.set_modmap(_keyboard.modmap);
    refresh();
  }

  /** Redraw the keyboard. The modifiers that are held or locked stay so:
      the editor might restart the input, the settings might change, while
      typing. */
  public void refresh()
  {
    _pointers.keep_modifiers(_keyboard);
    _mods = _pointers.getModifiers();
    requestLayout();
    invalidate();
  }

  /** Release every key, when the keyboard is hidden. */
  public void reset()
  {
    _mods = Pointers.Modifiers.EMPTY;
    _pointers.clear();
    requestLayout();
    invalidate();
  }

  void set_fake_ptr_latched(KeyboardData.Key key, KeyValue kv, boolean latched,
      boolean lock)
  {
    if (_keyboard == null || key == null)
      return;
    _pointers.set_fake_pointer_state(key, kv, latched, lock);
  }

  /** Called by auto-capitalisation. */
  public void set_shift_state(boolean latched, boolean lock)
  {
    // Shift would type the next letter in lower case.
    if (latched && !lock && _pointers.isCapsOn())
      return;
    set_fake_ptr_latched(_shift_key, KeyValue.SHIFT, latched, lock);
  }

  /** Called from [KeyEventHandler]. */
  public void set_compose_pending(boolean pending)
  {
    set_fake_ptr_latched(_compose_key, KeyValue.COMPOSE, pending, false);
  }

  /** Called from [Keybard2.onUpdateSelection].  */
  public void set_selection_state(boolean selection_state)
  {
    if (_config.editor_config.selection_mode_enabled)
      set_fake_ptr_latched(KeyboardData.Key.EMPTY,
          KeyValue.SELECTION_MODE, selection_state, true);
  }

  public KeyValue modifyKey(KeyValue k, Pointers.Modifiers mods)
  {
    return KeyModifier.modify(k, mods);
  }

  public void onPointerDown(KeyValue k, boolean isSwipe)
  {
    updateFlags();
    _config.handler.key_down(k, isSwipe);
    invalidate();
    vibrate();
  }

  public void onPointerUp(KeyValue k, Pointers.Modifiers mods)
  {
    // [key_up] must be called before [updateFlags]. The latter might disable
    // flags.
    _config.handler.key_up(k, mods);
    updateFlags();
    invalidate();
  }

  public void onPointerHold(KeyValue k, Pointers.Modifiers mods,
      VibratorCompat.Mode vibration_mode)
  {
    _config.handler.key_up(k, mods);
    updateFlags();
    VibratorCompat.vibrate(this, _config, vibration_mode);
  }

  public void onPointerFlagsChanged(boolean shouldVibrate)
  {
    updateFlags();
    invalidate();
    if (shouldVibrate)
      vibrate();
  }

  private void updateFlags()
  {
    _mods = _pointers.getModifiers();
    _config.handler.mods_changed(_mods);
  }

  @Override
  public boolean onTouch(View v, MotionEvent event)
  {
    int p;
    switch (event.getActionMasked())
    {
      case MotionEvent.ACTION_UP:
      case MotionEvent.ACTION_POINTER_UP:
        _pointers.onTouchUp(event.getPointerId(event.getActionIndex()));
        break;
      case MotionEvent.ACTION_DOWN:
      case MotionEvent.ACTION_POINTER_DOWN:
        p = event.getActionIndex();
        float tx = event.getX(p);
        float ty = event.getY(p);
        KeyboardData.Key key = getKeyAtPosition(tx, ty);
        if (key != null)
          _pointers.onTouchDown(tx, ty, event.getPointerId(p), key);
        break;
      case MotionEvent.ACTION_MOVE:
        for (p = 0; p < event.getPointerCount(); p++)
          _pointers.onTouchMove(event.getX(p), event.getY(p), event.getPointerId(p));
        break;
      case MotionEvent.ACTION_CANCEL:
        _pointers.onTouchCancel();
        break;
      default:
        return (false);
    }
    return (true);
  }

  private KeyboardData.Row getRowAtPosition(float ty)
  {
    float y = _config.marginTop;
    if (ty < y)
      return null;
    for (KeyboardData.Row row : _keyboard.rows)
    {
      y += (row.shift + row.height) * _tc.row_height;
      if (ty < y)
        return row;
    }
    return null;
  }

  private KeyboardData.Key getKeyAtPosition(float tx, float ty)
  {
    KeyboardData.Row row = getRowAtPosition(ty);
    float x = _marginLeft;
    if (row == null || tx < x)
      return null;
    for (KeyboardData.Key key : row.keys)
    {
      float xLeft = x + key.shift * _keyWidth;
      float xRight = xLeft + key.width * _keyWidth;
      if (tx < xLeft)
        return null;
      if (tx < xRight)
        return key;
      x = xRight;
    }
    return null;
  }

  private void vibrate()
  {
    VibratorCompat.vibrate(this, _config, VibratorCompat.Mode.TAP);
  }

  @Override
  public void onMeasure(int wSpec, int hSpec)
  {
    DisplayMetrics dm = getContext().getResources().getDisplayMetrics();
    int width = dm.widthPixels;
    _marginLeft = Math.max(_config.horizontal_margin, _insets_left);
    _marginRight = Math.max(_config.horizontal_margin, _insets_right);
    _marginBottom = _config.margin_bottom + _insets_bottom;
    _keyWidth = (width - _marginLeft - _marginRight) / _keyboard.keysWidth;
    _tc = new Theme.Computed(_theme, _config, _keyWidth, _keyboard);
    // Compute the size of labels based on the width or the height of keys. The
    // margin around keys is taken into account. Keys normal aspect ratio is
    // assumed to be 3/2 for a 10 columns layout. It's generally more, the
    // width computation is useful when the keyboard is unusually high.
    float labelBaseSize = Math.min(
        _tc.row_height - _tc.vertical_margin,
        (width / 10 - _tc.horizontal_margin) * 3/2
        ) * _config.characterSize;
    _mainLabelSize = labelBaseSize * _config.labelTextSize;
    _subLabelSize = labelBaseSize * _config.sublabelTextSize;
    int height =
      (int)(_tc.row_height * _keyboard.keysHeight
          + _config.marginTop + _marginBottom);
    setMeasuredDimension(width, height);
  }

  Rect _cached_exclusion_rect = new Rect();
  List<Rect> _cached_exclusion_rects = Arrays.asList(_cached_exclusion_rect);
  @Override
  public void onLayout(boolean changed, int left, int top, int right, int bottom)
  {
    if (!changed)
      return;
    // Since SDK 30, this is done automatically:
    // https://android.googlesource.com/platform/frameworks/base/+/android11-release/core/java/android/inputmethodservice/InputMethodService.java#852
    if (VERSION.SDK_INT == 29)
    {
      // Disable the back-gesture on the keyboard area
      _cached_exclusion_rect.set(
          left + (int)_marginLeft,
          top + (int)_config.marginTop,
          right - (int)_marginRight,
          bottom - (int)_marginBottom);
      setSystemGestureExclusionRects(_cached_exclusion_rects);
    }
  }

  @Override
  public WindowInsets onApplyWindowInsets(WindowInsets wi)
  {
    // LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS is set in [Keyboard2#updateSoftInputWindowLayoutParams] for SDK_INT >= 35.
    if (VERSION.SDK_INT < 35)
      return wi;
    int insets_types =
      WindowInsets.Type.systemBars()
      | WindowInsets.Type.displayCutout();
    Insets insets = wi.getInsets(insets_types);
    _insets_left = insets.left;
    _insets_right = insets.right;
    _insets_bottom = insets.bottom;
    return WindowInsets.CONSUMED;
  }

  /** Horizontal and vertical position of the 9 indexes. */
  static final Paint.Align[] LABEL_POSITION_H = new Paint.Align[]{
    Paint.Align.CENTER, Paint.Align.LEFT, Paint.Align.RIGHT, Paint.Align.LEFT,
    Paint.Align.RIGHT, Paint.Align.LEFT, Paint.Align.RIGHT,
    Paint.Align.CENTER, Paint.Align.CENTER
  };

  static final Vertical[] LABEL_POSITION_V = new Vertical[]{
    Vertical.CENTER, Vertical.TOP, Vertical.TOP, Vertical.BOTTOM,
    Vertical.BOTTOM, Vertical.CENTER, Vertical.CENTER, Vertical.TOP,
    Vertical.BOTTOM
  };

  @Override
  protected void onDraw(Canvas canvas)
  {
    if (_tc.keyboard_background_paint != null)
    {
      canvas.drawRect(
              0,
              0,
              getWidth(),
              getHeight(),
              _tc.keyboard_background_paint);
    }

    float y = _tc.margin_top;
    for (KeyboardData.Row row : _keyboard.rows)
    {
      y += row.shift * _tc.row_height;
      float x = _marginLeft + _tc.margin_left;
      float keyH = row.height * _tc.row_height - _tc.vertical_margin;
      for (KeyboardData.Key k : row.keys)
      {
        x += k.shift * _keyWidth;
        float keyW = _keyWidth * k.width - _tc.horizontal_margin;
        if (_hide_suggestion_keys && k.role == KeyboardData.Key.Role.Suggestion)
        {
          x += _keyWidth * k.width;
          continue;
        }
        boolean isKeyDown = _pointers.isKeyDown(k);
        Theme.Computed.Key tc_key;
        if (isKeyDown)
          tc_key = _tc.key_activated;
        else
          switch (k.role)
          {
            case Action: tc_key = _tc.key_action; break;
            case Space_bar: tc_key = _tc.key_space_bar; break;
            case Suggestion: tc_key = _tc.key_suggestion; break;
            default:
            case Normal: tc_key = _tc.key; break;
          }
        drawKeyFrame(canvas, x, y, keyW, keyH, tc_key);
        if (k.keys[0] != null)
          drawLabel(canvas, k.keys[0], keyW / 2f + x, y, keyW, keyH, isKeyDown, tc_key);
        for (int i = 1; i < 9; i++)
        {
          if (k.keys[i] != null)
            drawSubLabel(canvas, k.keys[i], x, y, keyW, keyH, i, isKeyDown, tc_key);
        }
        if (_config.latin_hints)
          drawLatinHint(canvas, k, x, y, keyW, keyH, tc_key);
        drawIndication(canvas, k, x, y, keyW, keyH, _tc);
        x += _keyWidth * k.width;
      }
      y += row.height * _tc.row_height;
    }
  }

  /** The area covered by the suggestion keys, which are in the middle of the
      split layout, in this view's coordinates. Includes the margins around the
      keys. Returns [null] if there are no such keys. */
  public RectF suggestion_keys_area()
  {
    if (_tc == null)
      return null;
    RectF area = null;
    float y = _config.marginTop;
    for (KeyboardData.Row row : _keyboard.rows)
    {
      y += row.shift * _tc.row_height;
      float x = _marginLeft;
      float h = row.height * _tc.row_height;
      for (KeyboardData.Key k : row.keys)
      {
        x += k.shift * _keyWidth;
        float w = _keyWidth * k.width;
        if (k.role == KeyboardData.Key.Role.Suggestion)
        {
          RectF r = new RectF(x, y, x + w, y + h);
          if (area == null)
            area = r;
          else
            area.union(r);
        }
        x += w;
      }
      y += h;
    }
    return area;
  }

  /** Whether the suggestion keys are covered by an other view. */
  boolean _hide_suggestion_keys = false;

  public void set_suggestion_keys_hidden(boolean hidden)
  {
    if (hidden == _hide_suggestion_keys)
      return;
    _hide_suggestion_keys = hidden;
    invalidate();
  }

  /** Height of a row of keys, including the margins. */
  public float row_height()
  {
    return (_tc == null) ? 0.f : _tc.row_height;
  }

  @Override
  public void onDetachedFromWindow()
  {
    super.onDetachedFromWindow();
  }

  /** Draw borders and background of the key. */
  void drawKeyFrame(Canvas canvas, float x, float y, float keyW, float keyH,
      Theme.Computed.Key tc)
  {
    float r = tc.border_radius;
    float w = tc.border_width;
    float padding = w / 2.f;
    _tmpRect.set(x + padding, y + padding, x + keyW - padding, y + keyH - padding);
    canvas.drawRoundRect(_tmpRect, r, r, tc.bg_paint);
    if (w > 0.f)
    {
      float overlap = r - r * 0.85f + w; // sin(45°)
      drawBorder(canvas, x, y, x + overlap, y + keyH, tc.border_left_paint, tc);
      drawBorder(canvas, x + keyW - overlap, y, x + keyW, y + keyH, tc.border_right_paint, tc);
      drawBorder(canvas, x, y, x + keyW, y + overlap, tc.border_top_paint, tc);
      drawBorder(canvas, x, y + keyH - overlap, x + keyW, y + keyH, tc.border_bottom_paint, tc);
    }
  }

  /** Clip to draw a border at a time. This allows to call [drawRoundRect]
      several time with the same parameters but a different Paint. */
  void drawBorder(Canvas canvas, float clipl, float clipt, float clipr,
      float clipb, Paint paint, Theme.Computed.Key tc)
  {
    float r = tc.border_radius;
    canvas.save();
    canvas.clipRect(clipl, clipt, clipr, clipb);
    canvas.drawRoundRect(_tmpRect, r, r, paint);
    canvas.restore();
  }

  private int labelColor(KeyValue k, boolean isKeyDown, boolean sublabel)
  {
    if (isKeyDown)
    {
      int flags = _pointers.getKeyFlags(k);
      if (flags != -1)
      {
        if ((flags & Pointers.FLAG_P_LOCKED) != 0)
          return _theme.lockedColor;
        return _theme.activatedColor;
      }
      // Another value of the key is pressed or latched, eg. Shift with the
      // private mode key in a corner: the private mode stays visible.
      int private_color = private_mode_color(k);
      if (private_color != 0)
        return private_color;
      return _theme.pressedColor;
    }
    int private_color = private_mode_color(k);
    if (private_color != 0)
      return private_color;
    if (k.hasFlagsAny(KeyValue.FLAG_SECONDARY | KeyValue.FLAG_GREYED))
    {
      if (k.hasFlagsAny(KeyValue.FLAG_GREYED))
        return _theme.greyedLabelColor;
      return _theme.secondaryLabelColor;
    }
    return sublabel ? _theme.subLabelColor : _theme.labelColor;
  }

  static final int PRIVATE_NO_LEARNING_COLOR = 0xFFFBC02D;
  public static final int PRIVATE_FULL_COLOR = 0xFFE53935;

  /** The color of the private mode key [k], depending on the level in the
      current app or asked by the editor if higher, see [Config.private_mode].
      Shown less contrasted when it's not the level set from the keyboard,
      which the key can't turn off. [0] for other keys or when the private
      mode is off. */
  int private_mode_color(KeyValue k)
  {
    if (k.getKind() != KeyValue.Kind.Event)
      return 0;
    switch (k.getEvent())
    {
      case PRIVATE_MODE: case PRIVATE_MODE_FULL: break;
      default: return 0;
    }
    return private_mode_color(_config, _theme.colorKey);
  }

  /** The color of the private mode in the current editor, also shown in the
      suggestion bar. [color_key] is the background of the keys. */
  public static int private_mode_color(Config conf, int color_key)
  {
    int user = conf.private_mode_user;
    int level = Math.max(conf.private_mode, conf.editor_config.private_mode());
    int c = (level == Config.PRIVATE_FULL) ? PRIVATE_FULL_COLOR
      : (level == Config.PRIVATE_NO_LEARNING) ? PRIVATE_NO_LEARNING_COLOR : 0;
    if (c == 0 || (!conf.private_mode_forced() && user >= level))
      return c;
    return blend_colors(c, color_key, 0.45f);
  }

  /** [a] mixed with [b] in proportion [r] of [b]. */
  static int blend_colors(int a, int b, float r)
  {
    int out = 0xFF000000;
    for (int shift = 0; shift < 24; shift += 8)
    {
      int ca = (a >> shift) & 0xFF;
      int cb = (b >> shift) & 0xFF;
      out |= ((int)(ca + (cb - ca) * r) & 0xFF) << shift;
    }
    return out;
  }

  /** Stateful keys can have an icon from the key font as label, which is in
      the private use area. */
  static boolean uses_key_font(KeyValue kv)
  {
    if (kv.hasFlagsAny(KeyValue.FLAG_KEY_FONT))
      return true;
    if (kv.getKind() != KeyValue.Kind.Stateful)
      return false;
    String s = kv.getString();
    return s.length() == 1 && s.charAt(0) >= '\uE000' && s.charAt(0) <= '\uF8FF';
  }

  private void drawLabel(Canvas canvas, KeyValue kv, float x, float y,
      float keyW, float keyH, boolean isKeyDown, Theme.Computed.Key tc)
  {
    kv = modifyKey(kv, _mods);
    if (kv == null)
      return;
    float textSize = scaleTextSize(kv, true);
    Paint p = tc.label_paint(uses_key_font(kv), labelColor(kv, isKeyDown, false), textSize);
    // Show which suggestion will be entered by the space bar.
    boolean highlight = kv.getKind() == KeyValue.Kind.Stateful
      && kv.getStateful() == KeyValue.Stateful.Complete_first
      && _config.handler.will_autocorrect();
    p.setFakeBoldText(highlight);
    p.setUnderlineText(highlight);
    String label = kv.getString();
    float base = (keyH - p.ascent() - p.descent()) / 2f + y;
    if (kv.getKind() == KeyValue.Kind.Stateful
        && ClipboardSuggestion.is_label(label))
    {
      // The icon is in the key font, the text is centered with it. The label
      // is made smaller to fit in the key.
      String icon = label.substring(0, 1);
      String text = label.substring(1);
      Paint icon_p = tc.label_paint(true, labelColor(kv, isKeyDown, false),
          textSize);
      float width = icon_p.measureText(icon) + p.measureText(text);
      float max_width = keyW - 2 * _config.keyPadding;
      if (width > max_width)
      {
        float s = max_width / width;
        p.setTextSize(textSize * s);
        icon_p.setTextSize(textSize * s);
        base = (keyH - p.ascent() - p.descent()) / 2f + y;
      }
      float icon_w = icon_p.measureText(icon);
      float text_w = p.measureText(text);
      float left = x - (icon_w + text_w) / 2f;
      canvas.drawText(icon, left + icon_w / 2f, base, icon_p);
      canvas.drawText(text, left + icon_w + text_w / 2f, base, p);
      return;
    }
    int mode = ja_mode_index(kv);
    if (mode >= 0)
    {
      draw_ja_mode(canvas, label, mode, x, base, keyW, p, textSize);
      return;
    }
    canvas.drawText(label, x, base, p);
  }

  /** The mode of the Japanese 12-key layout that the "あa1" key [kv] is on,
      or -1 if it's not that key. */
  static int ja_mode_index(KeyValue kv)
  {
    if (kv.getKind() != KeyValue.Kind.Event)
      return -1;
    switch (kv.getEvent())
    {
      case JA_MODE_LATIN: return 0; // On the kana layout
      case JA_MODE_NUMBER: return 1;
      case JA_MODE_KANA: return 2;
      default: return -1;
    }
  }

  /** Draw the "あa1" key like Gboard: the current mode stands out. */
  void draw_ja_mode(Canvas canvas, String label, int mode, float x,
      float base, float keyW, Paint p, float textSize)
  {
    int color = p.getColor();
    float max_width = keyW - 2 * _config.keyPadding;
    float width = p.measureText(label);
    if (width > max_width)
      p.setTextSize(textSize * max_width / width);
    width = p.measureText(label);
    float left = x - width / 2f;
    Paint.Align align = p.getTextAlign();
    p.setTextAlign(Paint.Align.LEFT);
    for (int i = 0; i < label.length(); i++)
    {
      String c = label.substring(i, i + 1);
      // The other modes are faded.
      int alpha = (color >>> 24) * ((i == mode) ? 255 : 90) / 255;
      p.setColor(((i == mode ? _theme.labelColor : color) & 0x00FFFFFF)
          | (alpha << 24));
      p.setFakeBoldText(i == mode);
      canvas.drawText(c, left, base, p);
      left += p.measureText(c);
    }
    p.setTextAlign(align);
    p.setColor(color);
    p.setFakeBoldText(false);
  }

  private void drawSubLabel(Canvas canvas, KeyValue kv, float x, float y,
      float keyW, float keyH, int sub_index, boolean isKeyDown,
      Theme.Computed.Key tc)
  {
    Paint.Align a = LABEL_POSITION_H[sub_index];
    Vertical v = LABEL_POSITION_V[sub_index];
    kv = modifyKey(kv, _mods);
    if (kv == null)
      return;
    float textSize = scaleTextSize(kv, false);
    Paint p = tc.sublabel_paint(kv.hasFlagsAny(KeyValue.FLAG_KEY_FONT), labelColor(kv, isKeyDown, true), textSize, a);
    float subPadding = _config.keyPadding;
    if (v == Vertical.CENTER)
      y += (keyH - p.ascent() - p.descent()) / 2f;
    else
      y += (v == Vertical.TOP) ? subPadding - p.ascent() : keyH - subPadding - p.descent();
    if (a == Paint.Align.CENTER)
      x += keyW / 2f;
    else
      x += (a == Paint.Align.LEFT) ? subPadding : keyW - subPadding;
    String label = kv.getString();
    int label_len = label.length();
    // Limit the label of string keys to 3 characters
    if (label_len > 3 && kv.getKind() == KeyValue.Kind.String)
      label_len = 3;
    canvas.drawText(label, 0, label_len, x, y, p);
  }

  /** Show the Latin key that the main symbol of [k] sends with Ctrl, Alt or
      Meta, as defined by the [<ctrl>] modmap of the layout. It is drawn at the
      bottom or at the top of the key, if that place is free. */
  private void drawLatinHint(Canvas canvas, KeyboardData.Key k, float x,
      float y, float keyW, float keyH, Theme.Computed.Key tc)
  {
    String hint = latin_hint(k);
    if (hint == null)
      return;
    // The main label might already show the Latin key, for example while Ctrl
    // is on.
    KeyValue main = modifyKey(k.keys[0], _mods);
    if (main != null && hint.equals(main.getString()))
      return;
    boolean bottom;
    if (k.keys[8] == null && (k.indication == null || k.indication.isEmpty()))
      bottom = true;
    else if (k.keys[7] == null)
      bottom = false;
    else
      return;
    Paint p = tc.sublabel_paint(false, _theme.greyedLabelColor,
        _subLabelSize * 0.85f, Paint.Align.CENTER);
    float pad = _config.keyPadding;
    float ty = bottom ? y + keyH - pad - p.descent() : y + pad - p.ascent();
    canvas.drawText(hint, x + keyW / 2f, ty, p);
  }

  /** The Latin key that the main symbol of [k] is mapped to by the [<ctrl>]
      modmap of the layout, or [null]. */
  private String latin_hint(KeyboardData.Key k)
  {
    if (_keyboard.modmap == null || k.keys[0] == null
        || k.keys[0].getKind() != KeyValue.Kind.Char)
      return null;
    KeyValue mapped = _keyboard.modmap.get(Modmap.M.Ctrl, k.keys[0]);
    if (mapped == null || mapped.getKind() != KeyValue.Kind.Char)
      return null;
    char c = mapped.getChar();
    if (c >= 128 || c == k.keys[0].getChar())
      return null;
    return String.valueOf(c);
  }

  private void drawIndication(Canvas canvas, KeyboardData.Key k, float x,
      float y, float keyW, float keyH, Theme.Computed tc)
  {
    if (k.indication == null || k.indication.equals(""))
      return;
    Paint p = tc.indication_paint;
    p.setTextSize(_subLabelSize);
    canvas.drawText(k.indication, 0, k.indication.length(),
        x + keyW / 2f, (keyH - p.ascent() - p.descent()) * 4/5 + y, p);
  }

  private float scaleTextSize(KeyValue k, boolean main_label)
  {
    float smaller_font = k.hasFlagsAny(KeyValue.FLAG_SMALLER_FONT) ? 0.75f : 1.f;
    float label_size = main_label ? _mainLabelSize : _subLabelSize;
    return label_size * smaller_font;
  }
}
