package juloo.keyboard2.ja;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.channels.FileChannel;

/** Load the Japanese dictionary, installed in the app's files or bundled in
    its assets. It's mapped in memory rather than read. */
public final class DictionaryLoader
{
  private DictionaryLoader() {}

  public static final String FILE_NAME = "ja.jadict";
  /** Same directory as the other bundled dictionaries. */
  static final String BUNDLED_DIR = "dictionaries";

  /** Returns [null] if there's no dictionary. */
  public static JaDictionary load(Context ctx)
  {
    JaDictionary d = load_installed(ctx);
    return (d != null) ? d : load_bundled(ctx);
  }

  static JaDictionary load_installed(Context ctx)
  {
    try
    {
      // Not available before the device is unlocked.
      File f = new File(ctx.getFilesDir(), FILE_NAME);
      if (!f.exists())
        return null;
      try (FileInputStream inp = new FileInputStream(f))
      {
        FileChannel ch = inp.getChannel();
        return new JaDictionary(
            ch.map(FileChannel.MapMode.READ_ONLY, 0, ch.size()));
      }
    }
    catch (Exception e) { return null; }
  }

  static JaDictionary load_bundled(Context ctx)
  {
    try (AssetFileDescriptor fd =
        ctx.getAssets().openFd(BUNDLED_DIR + "/" + FILE_NAME);
        FileInputStream inp = fd.createInputStream())
    {
      return new JaDictionary(inp.getChannel().map(
            FileChannel.MapMode.READ_ONLY, fd.getStartOffset(),
            fd.getLength()));
    }
    catch (IOException e) { return null; }
  }
}
