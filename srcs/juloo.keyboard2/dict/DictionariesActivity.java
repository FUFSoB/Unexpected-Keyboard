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
    try
    {
      String name = install_from_file(data.getData());
      show_toast(getString(R.string.dictionaries_file_installed,
            SupportedDictionaries.get(getResources()).get_display_name(name)));
      // Show the new state of the list.
      recreate();
    }
    catch (Exception e)
    {
      Logs.exn("Install dictionary", e);
      show_toast(getString(R.string.dictionaries_file_failed, e.getMessage()));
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
      bytes = Utils.read_all_bytes(gzip ? new GZIPInputStream(inp) : inp);
    }
    // Throws if the file is not a dictionary.
    Cdict[] dicts = Cdict.of_bytes(bytes);
    if (Dictionaries.find_by_name(dicts, "main") == null)
      throw new Exception(getString(R.string.dictionaries_file_bad_name));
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
