package juloo.keyboard2.dict;

import android.content.Context;
import android.os.Handler;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import juloo.keyboard2.Logs;

/** Something learned from the user, stored in a private text file, which is
    not available until the device is unlocked. The file is read on [start()]
    and written some time after a change. Must be used from the main thread. */
abstract class LearnedStore
{
  static final long SAVE_DELAY_MS = 5000;

  /** Shared by every instances so that a file written by a stopped instance
      is read after the write by a new one. */
  static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();

  final Context _context;
  final Handler _handler;
  final String _file_name;
  /** [null] when not stored. */
  final ExecutorService _executor;
  boolean _stopped = false;
  /** Whether the file has been read. Nothing is learned before that, to not
      overwrite the file. */
  boolean _loaded = false;
  boolean _loading = false;
  boolean _save_pending = false;
  /** Incremented by [forget_all], to ignore a file read before. */
  int _generation = 0;

  /** Not stored. */
  LearnedStore()
  {
    _context = null;
    _handler = null;
    _file_name = null;
    _executor = null;
  }

  LearnedStore(Context ctx, Handler handler, String file_name)
  {
    _context = ctx;
    _handler = handler;
    _file_name = file_name;
    _executor = EXECUTOR;
  }

  /** Read the lines of the file. */
  abstract void parse(List<String> lines);

  /** Write the content of the file. */
  abstract void serialize(StringBuilder b);

  /** Forget everything, in memory. */
  abstract void clear();

  /** Read the file if that's not already done. */
  public void start()
  {
    if (_loaded || _loading || _executor == null || _stopped)
      return;
    _loading = true;
    final int generation = _generation;
    _executor.execute(new Runnable()
        {
          public void run()
          {
            final List<String> lines = read_file();
            _handler.post(new Runnable()
                {
                  public void run()
                  {
                    _loading = false;
                    if (lines == null)
                      return;
                    if (generation == _generation)
                      parse(lines);
                    _loaded = true;
                  }
                });
          }
        });
  }

  public void stop()
  {
    if (_executor == null)
      return;
    if (_save_pending)
      save_now();
    _stopped = true;
  }

  public void forget_all()
  {
    clear();
    _generation++;
    if (_loaded)
      save_now();
    else if (_context != null)
      // Not loaded yet, the file must still be deleted.
      _context.deleteFile(_file_name);
  }

  void schedule_save()
  {
    if (_save_pending || _handler == null)
      return;
    _save_pending = true;
    _handler.postDelayed(new Runnable()
        {
          public void run()
          {
            if (_save_pending)
              save_now();
          }
        }, SAVE_DELAY_MS);
  }

  void save_now()
  {
    _save_pending = false;
    if (_executor == null)
      return;
    final StringBuilder b = new StringBuilder();
    serialize(b);
    _executor.execute(new Runnable()
        {
          public void run() { write_file(b.toString()); }
        });
  }

  /** Returns [null] if the file can't be read, an empty list if it doesn't
      exist. */
  List<String> read_file()
  {
    List<String> lines = new ArrayList<String>();
    try
    {
      File f = _context.getFileStreamPath(_file_name);
      if (!f.exists())
      {
        // The storage is not available while the device is locked.
        return f.getParentFile() != null && f.getParentFile().canWrite()
          ? lines : null;
      }
      try (BufferedReader r = new BufferedReader(new InputStreamReader(
              new FileInputStream(f), "UTF-8")))
      {
        String l;
        while ((l = r.readLine()) != null)
          lines.add(l);
      }
      return lines;
    }
    catch (Exception e)
    {
      Logs.exn(_file_name, e);
      return null;
    }
  }

  void write_file(String content)
  {
    try
    {
      File f = _context.getFileStreamPath(_file_name);
      File tmp = new File(f.getPath() + ".tmp");
      try (Writer w = new OutputStreamWriter(new FileOutputStream(tmp),
            "UTF-8"))
      {
        w.write(content);
      }
      if (!tmp.renameTo(f))
        throw new Exception("rename failed");
    }
    catch (Exception e) { Logs.exn(_file_name, e); }
  }
}
