package juloo.keyboard2;

import android.Manifest;
import android.content.ContentUris;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build.VERSION;
import android.provider.MediaStore;
import java.util.Locale;
import juloo.keyboard2.suggestions.ClipboardSuggestion;

/** Finds the screenshot that was just taken, for the clipboard suggestion to
    offer pasting it. It is copied by [ClipboardHistoryService] but not added
    to the history. Looked for while the keyboard is shown: when it is shown
    and when the photos change. Requires the permission to read the photos,
    asked for in the settings. */
public final class ScreenshotWatcher
{
  /** Waits for the changes to settle: saving a screenshot changes the photos
      several times. */
  static final long CHANGE_DELAY_MS = 500;
  static final Uri IMAGES = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;

  final Context _ctx;
  final ClipboardHistoryService _service;
  ContentObserver _observer = null;
  final Runnable _look = this::look;
  /** The last screenshot copied, not copied again. Only used on the copying
      thread. */
  long _last_id = -1;

  ScreenshotWatcher(Context ctx, ClipboardHistoryService service)
  {
    _ctx = ctx;
    _service = service;
  }

  /** The permission needed to read the screenshots. */
  public static String permission()
  {
    return (VERSION.SDK_INT >= 33) ? Manifest.permission.READ_MEDIA_IMAGES
      : Manifest.permission.READ_EXTERNAL_STORAGE;
  }

  public static boolean has_permission(Context ctx)
  {
    return VERSION.SDK_INT < 23 || ctx.checkSelfPermission(permission())
      == PackageManager.PERMISSION_GRANTED;
  }

  /** The keyboard is shown or hidden. */
  void set_shown(boolean shown)
  {
    Config conf = Config.globalConfig();
    boolean enabled = shown && conf.suggest_screenshots
      && conf.suggestions_enabled && has_permission(_ctx)
      && !EditorConfig.is_device_locked(_ctx);
    _service._main.removeCallbacks(_look);
    if (!enabled)
    {
      stop_observing();
      return;
    }
    look();
    if (_observer != null)
      return;
    _observer = new ContentObserver(_service._main) {
      @Override
      public void onChange(boolean self)
      {
        _service._main.removeCallbacks(_look);
        _service._main.postDelayed(_look, CHANGE_DELAY_MS);
      }
    };
    try
    {
      _ctx.getContentResolver().registerContentObserver(IMAGES, true,
          _observer);
    }
    catch (Exception e)
    {
      Logs.exn("Failed to watch the screenshots", e);
      _observer = null;
    }
  }

  void stop_observing()
  {
    if (_observer == null)
      return;
    try { _ctx.getContentResolver().unregisterContentObserver(_observer); }
    catch (Exception _e) {}
    _observer = null;
  }

  /** Look for a new screenshot, away from the main thread. */
  void look()
  {
    _service._copy.execute(this::query);
  }

  /** Called on the copying thread of [_service]. */
  void query()
  {
    long since =
      (System.currentTimeMillis() - ClipboardSuggestion.MAX_AGE_MS) / 1000;
    String path_col = (VERSION.SDK_INT >= 29) ?
      MediaStore.MediaColumns.RELATIVE_PATH : MediaStore.MediaColumns.DATA;
    String[] proj = new String[]{
      MediaStore.MediaColumns._ID,
      MediaStore.MediaColumns.DATE_ADDED,
      MediaStore.MediaColumns.MIME_TYPE,
      MediaStore.MediaColumns.DISPLAY_NAME,
      path_col
    };
    try (Cursor c = _ctx.getContentResolver().query(IMAGES, proj,
          MediaStore.MediaColumns.DATE_ADDED + " >= ?",
          new String[]{ Long.toString(since) },
          MediaStore.MediaColumns.DATE_ADDED + " DESC"))
    {
      while (c != null && c.moveToNext())
      {
        if (!is_screenshot(c.getString(3), c.getString(4)))
          continue;
        long id = c.getLong(0);
        String mime = c.getString(2);
        // The newest screenshot is already known.
        if (id == _last_id || mime == null || !mime.startsWith("image/"))
          return;
        // Retried on the next change if the file is not written yet.
        if (_service.copy_screenshot(ContentUris.withAppendedId(IMAGES, id),
              mime, c.getLong(1) * 1000))
          _last_id = id;
        return;
      }
    }
    catch (Exception e)
    {
      Logs.exn("Failed to look for screenshots", e);
    }
  }

  /** Screenshots are in a "Screenshots" directory or named "Screenshot_…",
      depending on the device. */
  static boolean is_screenshot(String name, String path)
  {
    return (name != null
        && name.toLowerCase(Locale.ROOT).startsWith("screenshot"))
      || (path != null
          && path.toLowerCase(Locale.ROOT).contains("screenshot"));
  }
}
