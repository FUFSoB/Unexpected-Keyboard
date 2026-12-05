package juloo.keyboard2.dict;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.View;
import android.widget.Toast;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.GZIPInputStream;
import juloo.cdict.Cdict;
import juloo.keyboard2.Logs;
import juloo.keyboard2.R;
import juloo.keyboard2.Utils;

public class DictionariesActivity extends Activity
{
  static final int REQUEST_INSTALL_FILE = 1;

  @Override
  public void onCreate(Bundle savedInstanceState)
  {
    super.onCreate(savedInstanceState);
    setContentView(R.layout.dictionaries_activity);
    findViewById(R.id.dictionaries_install_file).setOnClickListener(
        new View.OnClickListener()
        {
          public void onClick(View _v)
          {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT)
              .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
            try { startActivityForResult(i, REQUEST_INSTALL_FILE); }
            catch (ActivityNotFoundException e) { show_toast(e.getMessage()); }
          }
        });
  }

  @Override
  protected void onActivityResult(int request, int result, Intent data)
  {
    super.onActivityResult(request, result, data);
    if (request != REQUEST_INSTALL_FILE || result != Activity.RESULT_OK
        || data == null || data.getData() == null)
      return;
    final Uri uri = data.getData();
    // Reading and checking a large file takes time.
    new Thread(new Runnable()
        {
          public void run()
          {
            String name = null;
            Exception error = null;
            try { name = install_from_file(uri); }
            catch (Exception e) { error = e; }
            final String name_ = name;
            final Exception error_ = error;
            runOnUiThread(new Runnable()
                {
                  public void run() { installed_from_file(name_, error_); }
                });
          }
        }).start();
  }

  void installed_from_file(String name, Exception error)
  {
    if (isFinishing() || isDestroyed())
      return;
    if (error != null)
    {
      Logs.exn("Install dictionary", error);
      show_toast(getString(R.string.dictionaries_file_failed, error.getMessage()));
      return;
    }
    show_toast(getString(R.string.dictionaries_file_installed,
          SupportedDictionaries.get(getResources()).get_display_name(name)));
    // Show the new state of the list.
    recreate();
  }

  /** Larger than every dictionaries. */
  static final int MAX_DICT_SIZE = 64 << 20;

  static byte[] read_bounded(InputStream inp) throws Exception
  {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    byte[] buf = new byte[65536];
    int n;
    while ((n = inp.read(buf)) > 0)
    {
      out.write(buf, 0, n);
      if (out.size() > MAX_DICT_SIZE)
        throw new Exception("File too large");
    }
    return out.toByteArray();
  }

  /** The native code doesn't check the offsets in the file, a truncated or
      corrupted file could crash the keyboard every time it's used. */
  static void check_structure(byte[] b) throws Exception
  {
    final int HEADER = 5, DICT_HEADER = 24;
    if (b.length < HEADER || b.length < HEADER + (b[4] & 0xFF) * DICT_HEADER)
      throw new Exception("Truncated file");
    for (int i = 0; i < (b[4] & 0xFF); i++)
    {
      int h = HEADER + i * DICT_HEADER;
      int name = int32(b, h), root = int32(b, h + 4), freq = int32(b, h + 8);
      int keys = int32(b, h + 16), values = int32(b, h + 20);
      for (int off : new int[]{ name, root, freq, keys, values })
        if (off < 0 || off >= b.length)
          throw new Exception("Truncated file");
      int end = name;
      while (end < b.length && b[end] != 0)
        end++;
      if (end >= b.length)
        throw new Exception("Truncated file");
    }
  }

  static int int32(byte[] b, int i)
  {
    return ((b[i] & 0xFF) << 24) | ((b[i + 1] & 0xFF) << 16)
      | ((b[i + 2] & 0xFF) << 8) | (b[i + 3] & 0xFF);
  }

  /** Walk a large part of the dictionary before installing it. A corrupted
      dictionary crashes the settings rather than the keyboard. */
  static void smoke_test(Cdict d)
  {
    Cdict.Result root = d.find("");
    for (int i : d.suffixes(root, 5000))
    {
      String w = d.word(i);
      d.freq(i);
      d.find(w);
      if (w.length() > 1)
        d.suffixes(d.find(w.substring(0, w.length() / 2)), 8);
    }
  }

  /** Install a dictionary file, compressed with gzip or not. Its name must be
      the name of a supported dictionary, for example [ru.dict]. Returns the
      name of the installed dictionary. */
  String install_from_file(Uri uri) throws Exception
  {
    String name = dict_name_of_file(display_name(uri));
    SupportedDictionaries ds = SupportedDictionaries.get(getResources());
    if (name == null || ds.find(name) < 0)
      throw new Exception(getString(R.string.dictionaries_file_bad_name));
    byte[] bytes;
    try (InputStream inp = new BufferedInputStream(
          getContentResolver().openInputStream(uri)))
    {
      inp.mark(2);
      boolean gzip = inp.read() == 0x1f && inp.read() == 0x8b;
      inp.reset();
      bytes = read_bounded(gzip ? new GZIPInputStream(inp) : inp);
    }
    // Throws if the file is not a dictionary.
    if (bytes.length >= 4 && bytes[0] == 'D' && bytes[1] == 'i'
        && bytes[2] == 'c')
      check_structure(bytes);
    Cdict[] dicts = Cdict.of_bytes(bytes);
    if (Dictionaries.find_by_name(dicts, "main") == null)
      throw new Exception(getString(R.string.dictionaries_file_bad_name));
    for (Cdict d : dicts)
      smoke_test(d);
    Dictionaries.instance(this).install(name, bytes);
    return name;
  }

  /** [ru.dict] or [ru.dict.gz] gives [ru]. Files saved by some browsers have
      a number added, like [ru (1).dict]. */
  static String dict_name_of_file(String file_name)
  {
    if (file_name == null)
      return null;
    String n = file_name.replaceAll("\\.gz$", "").replaceAll("\\.dict$", "")
      .replaceAll(" *\\(\\d+\\)$", "").replaceAll("-\\d+$", "");
    return n.isEmpty() ? null : n;
  }

  String display_name(Uri uri)
  {
    try (Cursor c = getContentResolver().query(uri,
          new String[]{ OpenableColumns.DISPLAY_NAME }, null, null, null))
    {
      if (c != null && c.moveToFirst())
        return c.getString(0);
    }
    catch (Exception e) {}
    return uri.getLastPathSegment();
  }

  void show_toast(String msg)
  {
    Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
  }
}
