package juloo.keyboard2;

import android.view.View;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/** Blur what's behind a view on Samsung devices. One UI disables the standard
    cross-window blur ([Window.setBackgroundBlurRadius]) but has its own,
    [View.semSetBlurInfo], which is accessed by reflection. */
public final class SamsungBlur
{
  /** [SemBlurInfo.BLUR_MODE_WINDOW]: blur the windows behind the view. */
  static final int BLUR_MODE_WINDOW = 0;

  static boolean _loaded = false;
  static Constructor<?> _builder_new = null;
  static Method _builder_set_radius = null;
  static Method _builder_set_color = null;
  static Method _builder_build = null;
  static Method _view_set_blur_info = null;

  /** Whether the Samsung blur API is present. */
  public static boolean is_available()
  {
    load();
    return _view_set_blur_info != null;
  }

  /** Blur behind [v] with the given radius in pixels, or remove the blur if
      [radius] is [0]. Returns [false] if the API is not available. The
      background of [v] is replaced by the blur and set to [null] when the blur
      is removed. */
  public static boolean set(View v, int radius)
  {
    if (!is_available())
      return false;
    try
    {
      Object info = null;
      if (radius > 0)
      {
        Object b = _builder_new.newInstance(BLUR_MODE_WINDOW);
        _builder_set_radius.invoke(b, radius);
        // The view draws its own translucent background over the blur.
        _builder_set_color.invoke(b, 0);
        info = _builder_build.invoke(b);
      }
      _view_set_blur_info.invoke(v, info);
      return true;
    }
    catch (Exception e)
    {
      Logs.exn("SamsungBlur.set", e);
      return false;
    }
  }

  static void load()
  {
    if (_loaded)
      return;
    _loaded = true;
    try
    {
      Class<?> info = Class.forName("android.view.SemBlurInfo");
      Class<?> builder = Class.forName("android.view.SemBlurInfo$Builder");
      _builder_new = builder.getConstructor(int.class);
      _builder_set_radius = builder.getMethod("setRadius", int.class);
      _builder_set_color = builder.getMethod("setBackgroundColor", int.class);
      _builder_build = builder.getMethod("build");
      _view_set_blur_info = View.class.getMethod("semSetBlurInfo", info);
    }
    catch (Exception e)
    {
      _view_set_blur_info = null;
    }
  }
}
