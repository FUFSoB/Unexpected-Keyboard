package juloo.keyboard2;

import android.Manifest;
import android.content.ContentUris;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build.VERSION;
import android.provider.MediaStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import juloo.keyboard2.suggestions.ClipboardSuggestion;

/** Finds the screenshots that were taken, for the clipboard suggestion to
    offer pasting the newest and for the clipboard history to keep them as long
    as it keeps what is copied. They are copied by [ClipboardHistoryService].
    Looked for while the keyboard is shown: when it is shown and when the
    photos change. The screenshots taken while it was hidden are found when it
    is shown. Requires the permission to read the photos, asked for in the
    settings. */
public final class ScreenshotWatcher
{
  /** Waits for the changes to settle: saving a screenshot changes the photos
      several times. */
  static final long CHANGE_DELAY_MS = 500;
  static final Uri IMAGES = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
  /** Screenshots older than that are not looked for, even if the history
      keeps them longer. */
  static final long MAX_LOOKBACK_MS = TimeUnit.DAYS.toMillis(1);
  /** At most that many screenshots are copied at once, the newest. */
  static final int MAX_COPIED_AT_ONCE = 10;
  /** A screenshot that couldn't be copied is retried on the next change while
      it is that recent: it might not be written yet. */
  static final long RETRY_MS = 60 * 1000;
  /** Remembers the newest screenshot copied, so that the screenshots removed
      from the history don't come back when the keyboard restarts. */
  static final String SEEN_PREFS = "screenshots";
  static final String SEEN_TIME_PREF = "seen_time";
  static final String SEEN_ID_PREF = "seen_id";

  final Context _ctx;
  final ClipboardHistoryService _service;
  ContentObserver _observer = null;
  final Runnable _look = this::look;
  /** The newest screenshot copied, the older ones are not copied again:
      [DATE_ADDED], in seconds, and [_ID]. [_seen_time] is negative if none was
      copied since the feature was enabled. Only used on the copying thread. */
  long _seen_time = -1;
  long _seen_id = -1;
  boolean _seen_loaded = false;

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
      && !EditorConfig.is_device_locked(_ctx) && !conf.clipboard_private();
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

  /** Look for new screenshots, away from the main thread. */
  void look()
  {
    _service._copy.execute(this::query);
  }

  /** Copy the screenshots that are new since the last ones copied, the oldest
      first. Called on the copying thread of [_service]. */
  void query()
  {
    load_seen();
    long now = System.currentTimeMillis();
    // Only the screenshot just taken when the feature was just enabled.
    long since = (_seen_time < 0) ?
      (now - ClipboardSuggestion.MAX_AGE_MS) / 1000
      : Math.max(_seen_time, (now - lookback_ms()) / 1000);
    String path_col = (VERSION.SDK_INT >= 29) ?
      MediaStore.MediaColumns.RELATIVE_PATH : MediaStore.MediaColumns.DATA;
    String[] proj = new String[]{
      MediaStore.MediaColumns._ID,
      MediaStore.MediaColumns.DATE_ADDED,
      MediaStore.MediaColumns.MIME_TYPE,
      MediaStore.MediaColumns.DISPLAY_NAME,
      path_col
    };
    // The newest first.
    List<long[]> found = new ArrayList<long[]>();
    List<String> mimes = new ArrayList<String>();
    try (Cursor c = _ctx.getContentResolver().query(IMAGES, proj,
          MediaStore.MediaColumns.DATE_ADDED + " >= ?",
          new String[]{ Long.toString(since) },
          MediaStore.MediaColumns.DATE_ADDED + " DESC, "
          + MediaStore.MediaColumns._ID + " DESC"))
    {
      while (c != null && c.moveToNext() && found.size() < MAX_COPIED_AT_ONCE)
      {
        long id = c.getLong(0);
        long time = c.getLong(1);
        // The older ones are known too.
        if (time < _seen_time || (time == _seen_time && id <= _seen_id))
          break;
        String mime = c.getString(2);
        if (!is_screenshot(c.getString(3), c.getString(4))
            || mime == null || !mime.startsWith("image/"))
          continue;
        found.add(new long[]{ id, time });
        mimes.add(mime);
      }
    }
    catch (Exception e)
    {
      Logs.exn("Failed to look for screenshots", e);
      return;
    }
    long seen_time = _seen_time, seen_id = _seen_id;
    for (int i = found.size() - 1; i >= 0; i--)
    {
      long id = found.get(i)[0];
      long time = found.get(i)[1] * 1000;
      if (!_service.copy_screenshot(ContentUris.withAppendedId(IMAGES, id),
            mimes.get(i), time) && now - time < RETRY_MS)
        break;
      seen_time = found.get(i)[1];
      seen_id = id;
    }
    if (seen_time != _seen_time || seen_id != _seen_id)
      save_seen(seen_time, seen_id);
  }

  /** How old the screenshots looked for can be: as long as the history keeps
      them, at least as long as they are suggested. */
  long lookback_ms()
  {
    long ttl = Config.globalConfig().clipboard_history_enabled ?
      _service.get_history_ttl_ms() : 0;
    if (ttl < 0)
      ttl = MAX_LOOKBACK_MS;
    return Math.max(ClipboardSuggestion.MAX_AGE_MS,
        Math.min(ttl, MAX_LOOKBACK_MS));
  }

  static SharedPreferences seen_prefs(Context ctx)
  {
    return ctx.getSharedPreferences(SEEN_PREFS, Context.MODE_PRIVATE);
  }

  void load_seen()
  {
    if (_seen_loaded)
      return;
    try
    {
      SharedPreferences p = seen_prefs(_ctx);
      _seen_time = p.getLong(SEEN_TIME_PREF, -1);
      _seen_id = p.getLong(SEEN_ID_PREF, -1);
      _seen_loaded = true;
    }
    catch (Exception _e) {}
  }

  void save_seen(long time, long id)
  {
    _seen_time = time;
    _seen_id = id;
    try
    {
      seen_prefs(_ctx).edit().putLong(SEEN_TIME_PREF, time)
        .putLong(SEEN_ID_PREF, id).apply();
    }
    catch (Exception _e) {}
  }

  /** The feature is enabled: the screenshots taken while it was disabled are
      not copied, apart from the one just taken. */
  public static void forget_seen(Context ctx)
  {
    try { seen_prefs(ctx).edit().clear().apply(); }
    catch (Exception _e) {}
    final ClipboardHistoryService s = ClipboardHistoryService.instance();
    if (s != null)
      s._copy.execute(() -> { s._screenshots._seen_loaded = false; });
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
