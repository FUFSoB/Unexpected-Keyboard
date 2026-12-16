package juloo.keyboard2;

import android.content.Context;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.os.Build.VERSION;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;

/** The layout's name over other apps for a moment, when a physical keyboard
    switches it: what a toast would show, without the few-a-minute limit Android
    puts on a keyboard's toasts. Needs "Display over other apps"; [show]
    returns [false] without it. As the notices of StageRoom's floating
    controls: touches pass through it (Android allows that through another
    app's window only up to 0.8 opacity), it fades in, and another switch
    replaces the name in place. Main thread only. */
final class LayoutNotice
{
  static final long SHOWN_MS = 1500;
  static final float OPACITY = 0.8f;

  final Context _service;
  final Handler _handler = new Handler(Looper.getMainLooper());
  Context _context = null;
  WindowManager _windows = null;
  FrameLayout _frame = null;
  TextView _text = null;
  final Runnable _hide = new Runnable() { public void run() { remove(); } };

  LayoutNotice(Context service) { _service = service; }

  static boolean permitted(Context ctx)
  {
    return VERSION.SDK_INT < 23 || Settings.canDrawOverlays(ctx);
  }

  boolean show(String name)
  {
    if (VERSION.SDK_INT < 26 || !permitted(_service))
      return false;
    if (_context == null)
    {
      // Views drawn over other apps belong to a window context (Android 11+):
      // the keyboard service's own context is not a visual one for this type.
      if (VERSION.SDK_INT >= 30)
      {
        Display display = _service.getSystemService(DisplayManager.class)
          .getDisplay(Display.DEFAULT_DISPLAY);
        _context = _service.createDisplayContext(display)
          .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null);
      }
      else
        _context = _service;
      _windows = _context.getSystemService(WindowManager.class);
    }
    _handler.removeCallbacks(_hide);
    if (_frame != null && _frame.isAttachedToWindow())
    {
      _text.setText(name);
      _handler.postDelayed(_hide, SHOWN_MS);
      return true;
    }
    float dp = _context.getResources().getDisplayMetrics().density;
    _text = new TextView(_context);
    _text.setText(name);
    _text.setTextColor(0xFFF4F5F7);
    _text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
    GradientDrawable bg = new GradientDrawable();
    bg.setCornerRadius(18 * dp);
    bg.setColor(0xFF191B20);
    bg.setStroke(Math.round(dp), 0xFF333741);
    _text.setBackground(bg);
    _text.setPadding(Math.round(16 * dp), Math.round(9 * dp),
        Math.round(16 * dp), Math.round(9 * dp));
    _text.setElevation(4 * dp);
    _frame = new FrameLayout(_context);
    int room = Math.round(10 * dp); // for the shadow
    _frame.setPadding(room, room, room, room);
    _frame.setClipToPadding(false);
    _frame.addView(_text);
    WindowManager.LayoutParams p = new WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
          | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
          | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT);
    p.alpha = OPACITY;
    // Where a toast is: low in the middle, above the navigation bar.
    p.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
    p.y = bottom_inset() + Math.round(48 * dp);
    p.setTitle("Keyboard layout");
    try { _windows.addView(_frame, p); }
    catch (Exception e)
    {
      Logs.exn("LayoutNotice", e);
      _frame = null;
      return false;
    }
    _frame.setAlpha(0f);
    _frame.animate().alpha(1f).setDuration(120).start();
    _handler.postDelayed(_hide, SHOWN_MS);
    return true;
  }

  int bottom_inset()
  {
    if (VERSION.SDK_INT >= 30)
      return _windows.getCurrentWindowMetrics().getWindowInsets()
        .getInsetsIgnoringVisibility(WindowInsets.Type.systemBars()).bottom;
    return 0;
  }

  void remove()
  {
    _handler.removeCallbacks(_hide);
    FrameLayout frame = _frame;
    _frame = null;
    if (frame != null)
      try { _windows.removeViewImmediate(frame); } catch (Exception _e) {}
  }
}
