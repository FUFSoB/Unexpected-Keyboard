package juloo.keyboard2;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build.VERSION;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;
import android.util.LruCache;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.webkit.MimeTypeMap;
import android.widget.Toast;
import androidx.core.content.FileProvider;
import androidx.core.view.inputmethod.EditorInfoCompat;
import androidx.core.view.inputmethod.InputConnectionCompat;
import androidx.core.view.inputmethod.InputContentInfoCompat;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Remembers what is copied: the history of the system clipboard, which is
    persisted, and the pinned clips. Images are copied into the app's storage
    as the apps they come from might revoke the access to them. They are given
    to editors through a [FileProvider]. */
public final class ClipboardHistoryService
{
  /** Start the service on startup and start listening to clipboard changes. */
  public static void on_startup(Context ctx, ClipboardPasteCallback cb)
  {
    get_service(ctx);
    _paste_callback = cb;
  }

  /** Start the service if it hasn't been started before. Returns [null] if the
      feature is unsupported. */
  public static ClipboardHistoryService get_service(Context ctx)
  {
    if (VERSION.SDK_INT <= 11)
      return null;
    if (_service == null)
      _service = new ClipboardHistoryService(ctx);
    return _service;
  }

  /** The service if it has been started. */
  public static ClipboardHistoryService instance() { return _service; }

  public static void set_history_enabled(boolean e)
  {
    Config.globalConfig().set_clipboard_history_enabled(e);
    if (_service == null)
      return;
    if (e)
      _service.add_current_clip();
    else
      _service.clear_history();
    _service.changed();
  }

  /** Send the given clip to the editor. */
  public static void paste(Clip clip)
  {
    if (_paste_callback != null)
      _paste_callback.paste_from_clipboard_pane(clip);
  }

  /** The text currently in the system clipboard. Returns [null] if there is
      none. */
  public static String get_current_text()
  {
    ClipData clip = (_service == null) ? null : _service.get_current_clip();
    if (clip == null || clip.getItemCount() == 0)
      return null;
    CharSequence text = clip.getItemAt(0).getText();
    return (text == null) ? null : text.toString();
  }

  public static final int MAX_HISTORY_SIZE = 50;
  /** Bigger images are not copied. */
  static final long MAX_IMAGE_BYTES = 32 * 1024 * 1024;
  /** Largest side of the thumbnails, in pixels. */
  static final int THUMBNAIL_SIZE = 384;
  /** Directory, in the app's files, where the images and the history are
      stored. It is served by the [FileProvider], see [res/xml/file_paths]. */
  static final String DIR_NAME = "clipboard";
  static final String HISTORY_FILE = "history.json";
  static final String PINNED_PREFS = "pinned_clipboards";
  static final String PINNED_PREF = "pinned";

  static ClipboardHistoryService _service = null;
  static ClipboardPasteCallback _paste_callback = null;

  final Context _ctx;
  final ClipboardManager _cm;
  final Handler _main;
  /** Copies images and writes the history. Tasks run in order. */
  final ExecutorService _io = Executors.newSingleThreadExecutor();
  /** [null] if the storage is not available, in direct boot mode. */
  File _dir = null;
  SharedPreferences _pinned_store = null;
  List<Clip> _history = new ArrayList<Clip>();
  List<Clip> _pinned = new ArrayList<Clip>();
  /** What is in the system clipboard if it's known. Images are known once
      they are copied. Not necessarily in the history. */
  Clip _current = null;
  /** Incremented when the system clipboard changes, to ignore images whose
      copy finished too late. */
  int _generation = 0;
  /** Images being copied, not referenced yet but not to be removed. */
  final Set<String> _pending_files = new HashSet<String>();
  final LruCache<String, Bitmap> _thumbnails =
    new LruCache<String, Bitmap>(16 * 1024 * 1024) {
      @Override
      protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };
  List<OnClipboardHistoryChange> _listeners =
    new ArrayList<OnClipboardHistoryChange>();

  ClipboardHistoryService(Context ctx)
  {
    _ctx = ctx;
    _main = new Handler(Looper.getMainLooper());
    _cm = (ClipboardManager)ctx.getSystemService(Context.CLIPBOARD_SERVICE);
    load();
    _cm.addPrimaryClipChangedListener(this.new SystemListener());
    capture_current_clip();
  }

  /** The history without the expired entries. */
  public synchronized List<Clip> clear_expired_and_get_history()
  {
    if (_dir == null)
      load();
    long ttl = get_history_ttl_ms();
    long now = System.currentTimeMillis();
    boolean changed = false;
    Iterator<Clip> it = _history.iterator();
    while (it.hasNext())
    {
      Clip c = it.next();
      if ((ttl >= 0 && now - c.time > ttl) || !image_exists(c))
      {
        it.remove();
        changed = true;
      }
    }
    if (changed)
    {
      save_history();
      collect_files();
    }
    return new ArrayList<Clip>(_history);
  }

  public synchronized List<Clip> get_pinned()
  {
    load_pinned();
    boolean changed = false;
    Iterator<Clip> it = _pinned.iterator();
    while (it.hasNext())
      if (!image_exists(it.next()))
      {
        it.remove();
        changed = true;
      }
    if (changed)
      save_pinned();
    return new ArrayList<Clip>(_pinned);
  }

  /** Remove an entry of the history. The system clipboard is cleared if it
      contains it. */
  public synchronized void remove_history_entry(Clip clip)
  {
    remove_history_entry_no_clear(clip);
    if (_current != null && _current.same_content(clip))
    {
      _current = null;
      try
      {
        if (VERSION.SDK_INT >= 28)
          _cm.clearPrimaryClip();
        else
          _cm.setText("");
      }
      catch (Exception _e) {}
    }
    changed();
  }

  void remove_history_entry_no_clear(Clip clip)
  {
    for (int i = _history.size() - 1; i >= 0; i--)
      if (_history.get(i).same_content(clip))
        _history.remove(i);
    save_history();
    collect_files();
  }

  /** Move an entry of the history to the pinned clips. */
  public synchronized void pin(Clip clip)
  {
    load_pinned();
    _pinned.add(0, clip);
    save_pinned();
    remove_history_entry_no_clear(clip);
    changed();
  }

  /** Move a pinned clip back to the top of the history. */
  public synchronized void unpin(Clip clip)
  {
    load_pinned();
    _pinned.remove(clip);
    save_pinned();
    add_clip(new Clip(clip.text, clip.image, clip.mime,
          System.currentTimeMillis()));
    collect_files();
    changed();
  }

  public synchronized void delete_pinned(Clip clip)
  {
    load_pinned();
    _pinned.remove(clip);
    save_pinned();
    collect_files();
    changed();
  }

  public synchronized void clear_history()
  {
    _history.clear();
    save_history();
    collect_files();
    changed();
  }

  /** Add an entry to the history, it is moved to the top if it is already
      there. Empty strings are ignored. The entry at the top is not changed if
      it's the same, which happens when the keyboard starts. */
  synchronized void add_clip(Clip clip)
  {
    if (!Config.globalConfig().clipboard_history_enabled)
      return;
    if (clip.text != null && clip.text.isEmpty())
      return;
    if (_history.size() > 0 && _history.get(0).same_content(clip))
      return;
    for (int i = _history.size() - 1; i >= 0; i--)
      if (_history.get(i).same_content(clip))
        _history.remove(i);
    _history.add(0, clip);
    while (_history.size() > MAX_HISTORY_SIZE)
      _history.remove(_history.size() - 1);
    save_history();
    collect_files();
    changed();
  }

  public void add_on_clipboard_history_change(OnClipboardHistoryChange l)
  {
    _listeners.add(l);
  }

  public void remove_on_clipboard_history_change(OnClipboardHistoryChange l)
  {
    _listeners.remove(l);
  }

  public static interface OnClipboardHistoryChange
  {
    public void on_clipboard_history_change();
  }

  /** The image in the system clipboard or [null] if it doesn't contain an
      image or its copy is not finished. */
  public synchronized Clip current_image()
  {
    return (_current != null && _current.is_image()) ? _current : null;
  }

  /** The URI of an image, readable by the editors it's given to. */
  public Uri uri_of(Clip clip)
  {
    if (_dir == null || !clip.is_image())
      return null;
    try
    {
      return FileProvider.getUriForFile(_ctx, authority(),
          new File(_dir, clip.image));
    }
    catch (Exception _e) { return null; }
  }

  String authority() { return _ctx.getPackageName() + ".clipboard"; }

  /** Whether the editor accepts images of the type of [clip] through
      [commitContent]. */
  public static boolean editor_accepts(EditorInfo info, Clip clip)
  {
    if (info == null || !clip.is_image())
      return false;
    for (String m : EditorInfoCompat.getContentMimeTypes(info))
      if (ClipDescription.compareMimeTypes(clip.mime, m))
        return true;
    return false;
  }

  /** Insert an image into the editor. Returns [false] if the editor doesn't
      accept it. */
  public boolean commit_image(InputConnection conn, EditorInfo info, Clip clip)
  {
    if (conn == null || !editor_accepts(info, clip))
      return false;
    Uri uri = uri_of(clip);
    if (uri == null)
      return false;
    int flags = 0;
    if (VERSION.SDK_INT >= 25)
      flags |= InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION;
    else
    {
      try
      {
        _ctx.grantUriPermission(info.packageName, uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION);
      }
      catch (Exception _e) { return false; }
    }
    InputContentInfoCompat content = new InputContentInfoCompat(uri,
        new ClipDescription(clip.label(), new String[]{ clip.mime }), null);
    return InputConnectionCompat.commitContent(conn, info, content, flags,
        null);
  }

  /** Put an image in the system clipboard, for editors that don't accept
      images from the keyboard but that can paste them. */
  public void copy_to_system_clipboard(Clip clip)
  {
    Uri uri = uri_of(clip);
    if (uri == null)
      return;
    try
    {
      ClipData data = new ClipData(clip.label(), new String[]{ clip.mime },
          new ClipData.Item(uri));
      _cm.setPrimaryClip(data);
      Toast.makeText(_ctx, R.string.clipboard_image_not_accepted,
          Toast.LENGTH_SHORT).show();
    }
    catch (Exception _e) {}
  }

  /** A small version of an image, [null] if not loaded yet. [on_loaded] is
      called on the main thread once loaded if it is not [null]. */
  public Bitmap thumbnail(final Clip clip, final Runnable on_loaded)
  {
    if (!clip.is_image())
      return null;
    Bitmap b = _thumbnails.get(clip.image);
    if (b != null || _dir == null)
      return b;
    final File f = new File(_dir, clip.image);
    _io.execute(new Runnable() {
      public void run()
      {
        // Not called if the image can't be loaded, which could loop.
        if (load_thumbnail(clip.image, f) != null && on_loaded != null)
          _main.post(on_loaded);
      }
    });
    return null;
  }

  /** Called on the [_io] thread. */
  Bitmap load_thumbnail(String name, File f)
  {
    Bitmap b = _thumbnails.get(name);
    if (b != null)
      return b;
    try
    {
      BitmapFactory.Options opts = new BitmapFactory.Options();
      opts.inJustDecodeBounds = true;
      BitmapFactory.decodeFile(f.getPath(), opts);
      int sample = 1;
      int side = Math.max(opts.outWidth, opts.outHeight);
      while (side / (sample * 2) >= THUMBNAIL_SIZE)
        sample *= 2;
      opts = new BitmapFactory.Options();
      opts.inSampleSize = sample;
      b = BitmapFactory.decodeFile(f.getPath(), opts);
      if (b == null)
        return null;
      int w = b.getWidth(), h = b.getHeight();
      if (Math.max(w, h) > THUMBNAIL_SIZE)
      {
        float s = THUMBNAIL_SIZE / (float)Math.max(w, h);
        b = Bitmap.createScaledBitmap(b, Math.max(1, (int)(w * s)),
            Math.max(1, (int)(h * s)), true);
      }
      _thumbnails.put(name, b);
      return b;
    }
    catch (Throwable _e) { return null; }
  }

  ClipData get_current_clip()
  {
    // getPrimaryClip might throw when the keyboard is disconnected.
    try { return _cm.getPrimaryClip(); } catch (Exception _e) { return null; }
  }

  /** Add what is currently in the system clipboard into the history. */
  void add_current_clip()
  {
    capture_current_clip();
  }

  /** Read the system clipboard. Text is added to the history right away,
      images once they are copied. */
  synchronized void capture_current_clip()
  {
    final int gen = ++_generation;
    _current = null;
    ClipData clip = get_current_clip();
    if (clip == null)
      return;
    ClipDescription desc = clip.getDescription();
    if (is_sensitive(desc))
      return;
    int count = clip.getItemCount();
    for (int i = 0; i < count; i++)
    {
      ClipData.Item item = clip.getItemAt(i);
      Uri uri = item.getUri();
      String mime = (uri == null) ? null : image_mime(desc, uri);
      if (mime != null)
      {
        capture_image(uri, mime, gen, i == 0);
        continue;
      }
      CharSequence text = item.getText();
      if (text == null)
        continue;
      Clip c = Clip.of_text(text.toString());
      if (i == 0)
        _current = c;
      add_clip(c);
    }
    // The previous image might not be needed anymore.
    collect_files();
  }

  void capture_image(final Uri uri, final String mime, final int gen,
      final boolean is_current)
  {
    if (_dir == null)
      return;
    // Set by [copy_to_system_clipboard].
    if (authority().equals(uri.getAuthority()))
    {
      Clip c = Clip.of_image(uri.getLastPathSegment(), mime);
      if (!new File(_dir, c.image).exists())
        return;
      if (is_current)
        _current = c;
      add_clip(c);
      return;
    }
    _io.execute(new Runnable() {
      public void run()
      {
        final String name = copy_image(uri, mime);
        if (name == null)
          return;
        load_thumbnail(name, new File(_dir, name));
        _main.post(new Runnable() {
          public void run()
          {
            synchronized (ClipboardHistoryService.this)
            {
              _pending_files.remove(name);
              if (gen != _generation)
              {
                collect_files();
                return;
              }
              Clip c = Clip.of_image(name, mime);
              if (is_current)
                _current = c;
              add_clip(c);
              // Not in the history but needed for pasting.
              changed();
            }
          }
        });
      }
    });
  }

  /** Copy an image into [_dir], named after its content. Returns the name of
      the file or [null]. Called on the [_io] thread. */
  String copy_image(Uri uri, String mime)
  {
    File tmp = new File(_dir, "copy.tmp");
    try
    {
      MessageDigest digest = MessageDigest.getInstance("SHA-1");
      long size = 0;
      try (InputStream in = _ctx.getContentResolver().openInputStream(uri);
          OutputStream out = new FileOutputStream(tmp))
      {
        if (in == null)
          return null;
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0)
        {
          size += n;
          if (size > MAX_IMAGE_BYTES)
            return null;
          digest.update(buf, 0, n);
          out.write(buf, 0, n);
        }
      }
      if (size == 0)
        return null;
      StringBuilder name = new StringBuilder();
      for (byte b : digest.digest())
        name.append(String.format("%02x", b));
      String ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime);
      name.append('.').append(ext == null ? "img" : ext);
      String n = name.toString();
      synchronized (this) { _pending_files.add(n); }
      File dst = new File(_dir, n);
      if (dst.exists() || tmp.renameTo(dst))
        return n;
      synchronized (this) { _pending_files.remove(n); }
      return null;
    }
    catch (Exception e)
    {
      Logs.exn("Failed to copy an image from the clipboard", e);
      return null;
    }
    finally
    {
      tmp.delete();
    }
  }

  /** The type of the image at [uri] or [null] if it's not an image. */
  String image_mime(ClipDescription desc, Uri uri)
  {
    String mime = null;
    try { mime = _ctx.getContentResolver().getType(uri); }
    catch (Exception _e) {}
    if (mime != null && mime.startsWith("image/"))
      return mime;
    // The type is not always known by the content provider.
    if (desc != null)
      for (int i = 0; i < desc.getMimeTypeCount(); i++)
      {
        String m = desc.getMimeType(i);
        if (m.startsWith("image/") && !m.equals("image/*"))
          return m;
      }
    return null;
  }

  public static boolean is_sensitive(ClipDescription desc)
  {
    if (desc == null || VERSION.SDK_INT < 24)
      return false;
    PersistableBundle extras = desc.getExtras();
    return extras != null
      && extras.getBoolean("android.content.extra.IS_SENSITIVE", false);
  }

  /** Negative if the entries don't expire. */
  long get_history_ttl_ms()
  {
    int minutes = Config.globalConfig().clipboard_history_duration;
    return (minutes < 0) ? -1 : TimeUnit.MINUTES.toMillis(minutes);
  }

  void changed()
  {
    for (OnClipboardHistoryChange l :
        new ArrayList<OnClipboardHistoryChange>(_listeners))
      l.on_clipboard_history_change();
  }

  /** Load the history and the pinned clips. The storage is not available in
      direct boot mode. */
  void load()
  {
    load_pinned();
    try
    {
      File dir = new File(_ctx.getFilesDir(), DIR_NAME);
      if (!dir.isDirectory() && !dir.mkdirs())
        return;
      _dir = dir;
      File f = new File(_dir, HISTORY_FILE);
      if (f.exists())
      {
        byte[] data = new byte[(int)f.length()];
        try (InputStream in = new FileInputStream(f))
        {
          int off = 0, n;
          while (off < data.length
              && (n = in.read(data, off, data.length - off)) > 0)
            off += n;
        }
        JSONArray arr = new JSONArray(new String(data, "UTF-8"));
        for (int i = 0; i < arr.length(); i++)
        {
          Clip c = Clip.of_json(arr.get(i), 0);
          if (c != null)
            _history.add(c);
        }
      }
    }
    catch (Exception e)
    {
      Logs.exn("Failed to load the clipboard history", e);
    }
  }

  /** Pinned clips are stored in the preferences. Retried until the storage is
      available. */
  void load_pinned()
  {
    if (_pinned_store != null)
      return;
    try
    {
      _pinned_store =
        _ctx.getSharedPreferences(PINNED_PREFS, Context.MODE_PRIVATE);
      String arr_s = _pinned_store.getString(PINNED_PREF, null);
      if (arr_s == null)
        return;
      JSONArray arr = new JSONArray(arr_s);
      for (int i = 0; i < arr.length(); i++)
      {
        Clip c = Clip.of_json(arr.get(i), 0);
        if (c != null)
          _pinned.add(c);
      }
    }
    catch (Exception _e) {}
  }

  void save_pinned()
  {
    if (_pinned_store == null)
      return;
    JSONArray arr = new JSONArray();
    for (Clip c : _pinned)
      arr.put(c.to_json(false));
    _pinned_store.edit().putString(PINNED_PREF, arr.toString()).apply();
  }

  void save_history()
  {
    if (_dir == null)
      return;
    JSONArray arr = new JSONArray();
    for (Clip c : _history)
      arr.put(c.to_json(true));
    final String data = arr.toString();
    final File f = new File(_dir, HISTORY_FILE);
    final File tmp = new File(_dir, HISTORY_FILE + ".tmp");
    _io.execute(new Runnable() {
      public void run()
      {
        try
        {
          try (OutputStream out = new FileOutputStream(tmp))
          {
            out.write(data.getBytes("UTF-8"));
          }
          tmp.renameTo(f);
        }
        catch (Exception e)
        {
          Logs.exn("Failed to save the clipboard history", e);
        }
      }
    });
  }

  /** Whether the file of an image is there. Text is always there. */
  boolean image_exists(Clip c)
  {
    return !c.is_image() || _dir == null || new File(_dir, c.image).exists();
  }

  /** Remove the images that are not referenced anymore. What is referenced is
      looked at when the files are removed, not before, as an image that has
      just been copied might be referenced in the meantime. */
  void collect_files()
  {
    if (_dir == null)
      return;
    _io.execute(new Runnable() {
      public void run()
      {
        File[] files = _dir.listFiles();
        if (files == null)
          return;
        synchronized (ClipboardHistoryService.this)
        {
          Set<String> used = new HashSet<String>(_pending_files);
          for (Clip c : _history)
            if (c.is_image()) used.add(c.image);
          for (Clip c : _pinned)
            if (c.is_image()) used.add(c.image);
          if (_current != null && _current.is_image())
            used.add(_current.image);
          for (File f : files)
          {
            String n = f.getName();
            if (n.startsWith(HISTORY_FILE) || n.endsWith(".tmp")
                || used.contains(n))
              continue;
            f.delete();
            _thumbnails.remove(n);
          }
        }
      }
    });
  }

  final class SystemListener implements ClipboardManager.OnPrimaryClipChangedListener
  {
    public SystemListener() {}

    @Override
    public void onPrimaryClipChanged()
    {
      capture_current_clip();
      changed();
    }
  }

  /** An entry of the history or a pinned clip: either a text or an image. */
  public static final class Clip
  {
    /** [null] for images. */
    public final String text;
    /** Name of the file of the image in the clipboard directory or [null]. */
    public final String image;
    public final String mime;
    /** When the clip was copied. */
    public final long time;

    Clip(String t, String img, String m, long tm)
    {
      text = t;
      image = img;
      mime = m;
      time = tm;
    }

    public static Clip of_text(String t)
    {
      return new Clip(t, null, null, System.currentTimeMillis());
    }

    public static Clip of_image(String file, String mime)
    {
      return new Clip(null, file, mime, System.currentTimeMillis());
    }

    public boolean is_image() { return image != null; }

    public boolean same_content(Clip o)
    {
      return is_image() ? image.equals(o.image) : text.equals(o.text);
    }

    String label() { return is_image() ? "image" : "text"; }

    /** Pinned text is stored as a string, as it was before images. */
    Object to_json(boolean with_time)
    {
      if (!is_image() && !with_time)
        return text;
      try
      {
        JSONObject o = new JSONObject();
        if (is_image())
        {
          o.put("image", image);
          o.put("mime", mime);
        }
        else
          o.put("text", text);
        if (with_time)
          o.put("time", time);
        return o;
      }
      catch (JSONException _e) { return null; }
    }

    static Clip of_json(Object v, long default_time)
    {
      if (v instanceof String)
        return new Clip((String)v, null, null, default_time);
      if (!(v instanceof JSONObject))
        return null;
      JSONObject o = (JSONObject)v;
      long time = o.optLong("time", default_time);
      String image = o.optString("image", null);
      if (image != null)
        return new Clip(null, image, o.optString("mime", "image/*"), time);
      String text = o.optString("text", null);
      return (text == null) ? null : new Clip(text, null, null, time);
    }
  }

  public interface ClipboardPasteCallback
  {
    public void paste_from_clipboard_pane(Clip clip);
  }
}
