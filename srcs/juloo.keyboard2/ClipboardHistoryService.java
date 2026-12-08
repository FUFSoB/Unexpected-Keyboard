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
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import juloo.keyboard2.suggestions.ClipboardSuggestion;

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
  /** The images of the history, together. The oldest are removed first. */
  static final long MAX_IMAGES_TOTAL_BYTES = 256 * 1024 * 1024;
  /** Items of a clip that are looked at, the others are ignored. */
  static final int MAX_CLIP_ITEMS = 4;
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
  /** Writes the history, removes and loads files. Tasks run in order. */
  final ExecutorService _io = Executors.newSingleThreadExecutor();
  /** Copies images from other apps, which might never finish: apart from
      [_io], not to hold back the history. */
  final ExecutorService _copy = Executors.newSingleThreadExecutor();
  /** The clipboard changed while the device was locked, when it can't be
      read. It is read again once unlocked. */
  boolean _missed_while_locked = false;
  /** [null] if the storage is not available, in direct boot mode. */
  File _dir = null;
  SharedPreferences _pinned_store = null;
  List<Clip> _history = new ArrayList<Clip>();
  List<Clip> _pinned = new ArrayList<Clip>();
  /** What is in the system clipboard if it's known. Images are known once
      they are copied. Not necessarily in the history. */
  Clip _current = null;
  /** The image put in the system clipboard by [copy_to_system_clipboard]. */
  String _own_copy = null;
  /** The screenshot just taken, suggested for pasting, or [null]. It's also
      in the history if it keeps it. See [ScreenshotWatcher]. */
  Clip _screenshot = null;
  final ScreenshotWatcher _screenshots;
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
  /** Names of the images whose thumbnail is being loaded. */
  final Set<String> _thumbnails_loading = new HashSet<String>();
  List<OnClipboardHistoryChange> _listeners =
    new ArrayList<OnClipboardHistoryChange>();

  ClipboardHistoryService(Context ctx)
  {
    _ctx = ctx;
    _main = new Handler(Looper.getMainLooper());
    _cm = (ClipboardManager)ctx.getSystemService(Context.CLIPBOARD_SERVICE);
    _screenshots = new ScreenshotWatcher(ctx, this);
    load();
    _cm.addPrimaryClipChangedListener(this.new SystemListener());
    clear_expired();
    capture_current_clip();
  }

  /** The history without the expired entries. */
  public synchronized List<Clip> clear_expired_and_get_history()
  {
    clear_expired();
    return new ArrayList<Clip>(_history);
  }

  /** Remove the expired entries, from the file too. Not only when the history
      is shown: what was copied must not stay on the storage longer than the
      user chose. */
  public synchronized void clear_expired()
  {
    ensure_loaded();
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

  /** Move a pinned clip back to the top of the history. It stays pinned if
      the history is off, it would be lost. */
  public synchronized void unpin(Clip clip)
  {
    if (!Config.globalConfig().clipboard_history_enabled)
      return;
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
    add_clip(clip, false);
  }

  /** [by_time]: The entry is put among the others by its time rather than at
      the top, for the screenshots found after what was copied since. */
  synchronized void add_clip(Clip clip, boolean by_time)
  {
    Config conf = Config.globalConfig();
    if (!conf.clipboard_history_enabled || conf.clipboard_private())
      return;
    // Only spaces would show as an empty card.
    if (clip.text != null && clip.text.trim().isEmpty())
      return;
    if (_history.size() > 0 && _history.get(0).same_content(clip))
      return;
    for (int i = _history.size() - 1; i >= 0; i--)
      if (_history.get(i).same_content(clip))
        _history.remove(i);
    int pos = 0;
    if (by_time)
      while (pos < _history.size() && _history.get(pos).time > clip.time)
        pos++;
    _history.add(pos, clip);
    while (_history.size() > MAX_HISTORY_SIZE)
      _history.remove(_history.size() - 1);
    if (clip.is_image())
      limit_images_size();
    save_history();
    collect_files();
    changed();
  }

  /** Remove the oldest images while they take more than
      [MAX_IMAGES_TOTAL_BYTES]. The newest is kept. */
  void limit_images_size()
  {
    if (_dir == null)
      return;
    long total = 0;
    for (int i = 0; i < _history.size(); i++)
    {
      Clip c = _history.get(i);
      if (!c.is_image())
        continue;
      total += new File(_dir, c.image).length();
      if (i > 0 && total > MAX_IMAGES_TOTAL_BYTES)
      {
        _history.remove(i);
        i--;
      }
    }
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
    // Whoever holds the locked device must not paste what was copied.
    if (EditorConfig.is_device_locked(_ctx))
      return null;
    return (_current != null && _current.is_image()) ? _current : null;
  }

  /** The screenshot just taken or [null]. It is suggested if it's newer than
      what was copied. Its copy is removed once it's too old to be
      suggested. */
  public synchronized Clip screenshot()
  {
    if (_screenshot != null && System.currentTimeMillis() - _screenshot.time
        > ClipboardSuggestion.MAX_AGE_MS)
    {
      _screenshot = null;
      collect_files();
    }
    if (EditorConfig.is_device_locked(_ctx))
      return null;
    return _screenshot;
  }

  /** The keyboard is shown or hidden. Screenshots are looked for while it is
      shown. */
  public void set_shown(boolean shown)
  {
    _screenshots.set_shown(shown);
  }

  /** Copy a screenshot taken at [time] into the history, which keeps it as
      long as what is copied, and suggest it if it's recent. Returns [false]
      if it couldn't be copied. Called on the [_copy] thread. */
  boolean copy_screenshot(Uri uri, final String mime, final long time)
  {
    if (_dir == null)
      return false;
    final String name = copy_image(uri, mime);
    if (name == null)
      return false;
    load_thumbnail(name, new File(_dir, name));
    _main.post(new Runnable() {
      public void run()
      {
        synchronized (ClipboardHistoryService.this)
        {
          _pending_files.remove(name);
          Clip c = new Clip(null, name, mime, time);
          long ttl = get_history_ttl_ms();
          if (ttl < 0 || System.currentTimeMillis() - time <= ttl)
            add_clip(c, true);
          if ((_screenshot == null || time >= _screenshot.time)
              && System.currentTimeMillis() - time
              <= ClipboardSuggestion.MAX_AGE_MS)
            _screenshot = c;
          collect_files();
          changed();
        }
      }
    });
    return true;
  }

  /** The URI of an image, readable by the editors it's given to. */
  public Uri uri_of(Clip clip)
  {
    // Never the other files of the directory, like the history.
    if (_dir == null || !clip.is_image() || !is_image_name(clip.image))
      return null;
    try
    {
      return FileProvider.getUriForFile(_ctx, authority(),
          new File(_dir, clip.image));
    }
    catch (Exception _e) { return null; }
  }

  String authority() { return _ctx.getPackageName() + ".clipboard"; }

  /** Names given to the images by [copy_image]. */
  static final Pattern IMAGE_NAME = Pattern.compile("[0-9a-f]{40}\\.[a-z0-9]{1,8}");

  static boolean is_image_name(String name)
  {
    return name != null && IMAGE_NAME.matcher(name).matches();
  }

  /** Whether an image can be copied from [uri]. The keyboard reads it with
      its own rights: an app that can't read the keyboard's files could
      otherwise put their address in the clipboard and have them pasted into
      its editor. Only content from other apps. */
  boolean can_copy_from(Uri uri)
  {
    String auth = provider_of(uri);
    String pkg = _ctx.getPackageName().toLowerCase(Locale.ROOT);
    return "content".equals(uri.getScheme()) && auth != null
      && !auth.equals(pkg) && !auth.startsWith(pkg + ".");
  }

  /** The authority of [uri] without the user it might start with, as in
      [content://0@authority/], which still names the keyboard's own provider.
      [null] if there's none. */
  static String provider_of(Uri uri)
  {
    // Decoded, [content://0%40authority/] names it too.
    String auth = uri.getAuthority();
    if (auth == null)
      return null;
    auth = auth.substring(auth.lastIndexOf('@') + 1);
    return auth.toLowerCase(Locale.ROOT);
  }

  /** Whether [uri] is one of the keyboard's images, put in the clipboard by
      [copy_to_system_clipboard]. Not the other files of the directory. */
  boolean is_own_image(Uri uri)
  {
    return "content".equals(uri.getScheme())
      && authority().toLowerCase(Locale.ROOT).equals(provider_of(uri))
      && is_image_name(uri.getLastPathSegment());
  }

  /** Whether the clip says it holds an image. Doesn't ask the app that owns
      [uri], which might never answer. */
  static boolean declares_image(ClipDescription desc)
  {
    if (desc == null)
      return false;
    for (int i = 0; i < desc.getMimeTypeCount(); i++)
      if (desc.getMimeType(i).startsWith("image/"))
        return true;
    return false;
  }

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
    if (conn == null || !editor_accepts(info, clip)
        || EditorConfig.is_device_locked(_ctx))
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
    if (EditorConfig.is_device_locked(_ctx))
      return;
    Uri uri = uri_of(clip);
    if (uri == null)
      return;
    try
    {
      ClipData data = new ClipData(clip.label(), new String[]{ clip.mime },
          new ClipData.Item(uri));
      // It's already in the history or pinned, it shouldn't move.
      _own_copy = clip.image;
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
    // The same image is asked for again while it's loading, eg. when the
    // history is shown again.
    synchronized (_thumbnails_loading)
    {
      if (!_thumbnails_loading.add(clip.image))
        return null;
    }
    final File f = new File(_dir, clip.image);
    _io.execute(new Runnable() {
      public void run()
      {
        Bitmap b = load_thumbnail(clip.image, f);
        synchronized (_thumbnails_loading)
        {
          _thumbnails_loading.remove(clip.image);
        }
        // Not called if the image can't be loaded, which could loop.
        if (b != null && on_loaded != null)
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

  /** Since Android 13, the system clears the clipboard an hour after the copy.
      A clip cleared sooner was cleared on purpose. */
  static final long SYSTEM_CLEAR_DELAY_MS = TimeUnit.MINUTES.toMillis(55);

  /** Whether the clipboard was cleared: nothing in it or an empty text.
      Password managers clear the passwords they copied, with
      [clearPrimaryClip()] or, before Android 9, an empty text. [null] if it
      can't be read. */
  Boolean is_cleared()
  {
    if (EditorConfig.is_device_locked(_ctx))
      return null;
    try
    {
      ClipData clip = _cm.getPrimaryClip();
      if (clip == null || clip.getItemCount() == 0)
        return _cm.hasPrimaryClip() ? null : true;
      ClipData.Item item = clip.getItemAt(0);
      CharSequence t = item.getText();
      return clip.getItemCount() == 1 && item.getUri() == null
        && item.getIntent() == null && t != null && t.length() == 0;
    }
    catch (Exception _e) { return null; }
  }

  /** The clipboard held [prev] and was cleared: [prev] was a secret, such as a
      password, it must not stay in the history. Pinned clips stay. */
  void forget_cleared(Clip prev)
  {
    if (prev == null
        || System.currentTimeMillis() - prev.time >= SYSTEM_CLEAR_DELAY_MS)
      return;
    remove_history_entry_no_clear(prev);
  }

  /** Add what is currently in the system clipboard into the history. */
  void add_current_clip()
  {
    capture_current_clip();
  }

  /** The device was unlocked: read the clipboard if it changed meanwhile. */
  public synchronized void unlocked()
  {
    if (!_missed_while_locked || EditorConfig.is_device_locked(_ctx))
      return;
    _missed_while_locked = false;
    capture_current_clip();
    changed();
  }

  /** The entry of the history with the same content as [c], which keeps the
      time it was copied, or [c]. */
  Clip known(Clip c)
  {
    for (Clip h : _history)
      if (h.same_content(c))
        return h;
    return c;
  }

  /** Read the system clipboard. Text is added to the history right away,
      images once they are copied. */
  synchronized void capture_current_clip()
  {
    // Nothing can be read while the device is locked: an empty clipboard
    // doesn't mean that it was cleared.
    if (EditorConfig.is_device_locked(_ctx))
    {
      _missed_while_locked = true;
      return;
    }
    final int gen = ++_generation;
    clear_expired();
    Clip prev = _current;
    _current = null;
    if (Boolean.TRUE.equals(is_cleared()))
    {
      forget_cleared(prev);
      return;
    }
    ClipData clip = get_current_clip();
    if (clip == null)
      return;
    ClipDescription desc = clip.getDescription();
    if (is_sensitive(desc))
      return;
    // An app could put many items, each to be copied.
    int count = Math.min(clip.getItemCount(), MAX_CLIP_ITEMS);
    for (int i = 0; i < count; i++)
    {
      ClipData.Item item = clip.getItemAt(i);
      Uri uri = item.getUri();
      if (uri != null && (is_own_image(uri)
            || (can_copy_from(uri) && declares_image(desc))))
      {
        capture_image(uri, desc, gen, i == 0);
        continue;
      }
      CharSequence text = item.getText();
      if (text == null)
        continue;
      Clip c = known(Clip.of_text(text.toString()));
      if (i == 0)
        _current = c;
      add_clip(c);
    }
    // The previous image might not be needed anymore.
    collect_files();
  }

  void capture_image(final Uri uri, final ClipDescription desc, final int gen,
      final boolean is_current)
  {
    if (_dir == null)
      return;
    // Set by [copy_to_system_clipboard], in this process.
    if (is_own_image(uri))
    {
      String mime = image_mime(desc, uri);
      if (mime == null)
        return;
      Clip c = known(Clip.of_image(uri.getLastPathSegment(), mime));
      if (!new File(_dir, c.image).exists())
        return;
      if (is_current)
        _current = c;
      boolean own_copy = c.image.equals(_own_copy);
      _own_copy = null;
      if (!own_copy)
        add_clip(c);
      return;
    }
    if (!can_copy_from(uri))
      return;
    _copy.execute(new Runnable() {
      public void run()
      {
        // Asks the app that owns [uri], away from the main thread.
        final String mime = image_mime(desc, uri);
        if (mime == null)
          return;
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
              Clip c = known(Clip.of_image(name, mime));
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
      the file or [null]. Called on the [_copy] thread. */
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
      if (size == 0 || !is_image(tmp))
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

  /** Whether the file is an image Android can decode, not any file announced
      as an image. */
  static boolean is_image(File f)
  {
    BitmapFactory.Options opts = new BitmapFactory.Options();
    opts.inJustDecodeBounds = true;
    BitmapFactory.decodeFile(f.getPath(), opts);
    return opts.outWidth > 0 && opts.outHeight > 0;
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

  /** Load the history if it wasn't, for example because the keyboard started
      before the device was first unlocked. The clips captured meanwhile are
      kept and everything is saved. */
  void ensure_loaded()
  {
    if (_dir != null)
      return;
    load();
    if (_dir == null)
      return;
    while (_history.size() > MAX_HISTORY_SIZE)
      _history.remove(_history.size() - 1);
    save_history();
    collect_files();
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
        // Clips captured before the storage was available are newer.
        for (int i = 0; i < arr.length(); i++)
        {
          Clip c = Clip.of_json(arr.get(i), 0);
          if (c != null && known(c) == c)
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
          if (_screenshot != null)
            used.add(_screenshot.image);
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
      // An entry naming another file was planted, see [capture_image].
      if (image != null)
        return is_image_name(image) ?
          new Clip(null, image, o.optString("mime", "image/*"), time) : null;
      String text = o.optString("text", null);
      return (text == null) ? null : new Clip(text, null, null, time);
    }
  }

  public interface ClipboardPasteCallback
  {
    public void paste_from_clipboard_pane(Clip clip);
  }
}
