package juloo.keyboard2;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.graphics.Insets;
import android.inputmethodservice.InputMethodService;
import android.os.Build.VERSION;
import android.os.IBinder;
import android.preference.Preference;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.Locale;

public final class Utils
{
  /** The settings list reuses the views of the rows of framework preferences
      only: the rows of the preferences defined in the app are inflated again
      every time they scroll into view, which makes scrolling stutter. Call
      from the constructor of preferences that set up their views in
      [onBindView] only. */
  public static void allow_view_recycling(Preference p)
  {
    if (VERSION.SDK_INT >= 26)
      p.setRecycleEnabled(true);
  }

  /** Turn the first letter of a string uppercase. */
  public static String capitalize_string(String s)
  {
    if (s.length() < 1)
      return s;
    // Make sure not to cut a code point in half
    int i = s.offsetByCodePoints(0, 1);
    return s.substring(0, i).toUpperCase(Locale.getDefault()) + s.substring(i);
  }

  /** A builder for dialogs shown by the keyboard. They are dark or light
      like the keyboard's theme rather than like the default theme. */
  public static AlertDialog.Builder ime_dialog_builder(Context ctx)
  {
    boolean light = false;
    try
    {
      Context themed = new ContextThemeWrapper(ctx, Config.globalConfig().theme);
      TypedArray a = themed.getTheme().obtainStyledAttributes(null,
          R.styleable.keyboard, 0, 0);
      int bg = a.getColor(R.styleable.keyboard_colorKeyboard, Color.BLACK);
      a.recycle();
      light = (Color.red(bg) * 299 + Color.green(bg) * 587
          + Color.blue(bg) * 114) / 1000 >= 128;
    }
    catch (Exception _e) {}
    int style;
    if (VERSION.SDK_INT >= 22)
      style = light ? android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
        : android.R.style.Theme_DeviceDefault_Dialog_Alert;
    else
      style = light ? android.R.style.Theme_Material_Light_Dialog_Alert
        : android.R.style.Theme_Material_Dialog_Alert;
    return new AlertDialog.Builder(ctx, style);
  }

  /** Like [dialog.show()] but properly configure layout params when called
      from an IME. [token] is the input view's [getWindowToken()]. */
  public static void show_dialog_on_ime(AlertDialog dialog,
      InputMethodService ims)
  {
    show_dialog_on_ime(dialog,
        ims.getWindow().getWindow().getDecorView().getWindowToken());
  }

  public static void show_dialog_on_ime(AlertDialog dialog, IBinder token)
  {
    Window win = dialog.getWindow();
    WindowManager.LayoutParams lp = win.getAttributes();
    lp.token = token;
    lp.type = WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG;
    win.setAttributes(lp);
    win.addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
    dialog.show();
  }

  public static String read_all_utf8(InputStream inp) throws Exception
  {
    return read_all_utf8(inp, Integer.MAX_VALUE);
  }

  /** Throws an exception if the content is longer than [max_length]. */
  public static String read_all_utf8(InputStream inp, int max_length)
    throws Exception
  {
    InputStreamReader reader = new InputStreamReader(inp, "UTF-8");
    StringBuilder out = new StringBuilder();
    int buff_length = 8000;
    char[] buff = new char[buff_length];
    int l;
    while ((l = reader.read(buff, 0, buff_length)) != -1)
    {
      if (l > max_length - out.length())
        throw new IOException("File too large");
      out.append(buff, 0, l);
    }
    return out.toString();
  }

  public static byte[] read_all_bytes(InputStream inp) throws IOException
  {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    byte[] buff = new byte[128000];
    int l;
    while ((l = inp.read(buff)) != -1)
      out.write(buff, 0, l);
    return out.toByteArray();
  }
}
