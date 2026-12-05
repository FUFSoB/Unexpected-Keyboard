package juloo.keyboard2.dict;

import android.content.Context;
import android.database.ContentObserver;
import android.database.Cursor;
import android.os.Handler;
import android.provider.UserDictionary;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import juloo.keyboard2.Logs;

/** Access to Android's personal dictionary. It is shared with the other
    keyboards and can be edited from the system settings. It is only accessible
    to the enabled keyboards. Queries are made on a separate thread. */
public final class PersonalDictionary
{
  final Context _context;
  final Handler _handler;
  final ExecutorService _executor = Executors.newSingleThreadExecutor();
  final ContentObserver _observer;
  boolean _observing = false;
  /** Whether the personal dictionary could be accessed. It's not available
      until the device is unlocked. */
  boolean _available = false;
  PersonalWords _words = PersonalWords.EMPTY;

  static final int WORD_FREQUENCY = 250; // Same as AOSP keyboard

  public PersonalDictionary(Context ctx, Handler handler)
  {
    _context = ctx;
    _handler = handler;
    _observer = new ContentObserver(handler)
    {
      @Override
      public void onChange(boolean self_change) { load(); }
    };
  }

  public PersonalWords words() { return _words; }

  /** Whether [add] can be called. */
  public boolean is_available() { return _available; }

  /** Load the words if that's not already done. Must be called from the main
      thread, like the other methods. */
  public void start()
  {
    if (!_observing)
    {
      try
      {
        _context.getContentResolver().registerContentObserver(
            UserDictionary.Words.CONTENT_URI, true, _observer);
        _observing = true;
      }
      catch (Exception e) { Logs.exn("Personal dictionary", e); }
    }
    if (!_available)
      load();
  }

  public void stop()
  {
    if (_observing)
      _context.getContentResolver().unregisterContentObserver(_observer);
    _observing = false;
    _executor.shutdown();
  }

  /** Add a word for every languages. The observer is called when it's done. */
  public void add(final String word)
  {
    _executor.execute(new Runnable()
        {
          public void run()
          {
            try
            {
              UserDictionary.Words.addWord(_context, word, WORD_FREQUENCY, null,
                  null);
            }
            catch (Exception e) { Logs.exn("Personal dictionary", e); }
          }
        });
  }

  void load()
  {
    if (_executor.isShutdown())
      return;
    _executor.execute(new Runnable()
        {
          public void run()
          {
            final List<String> words = query();
            if (words == null)
              return;
            final PersonalWords pw = new PersonalWords(words);
            _handler.post(new Runnable()
                {
                  public void run()
                  {
                    _words = pw;
                    _available = true;
                  }
                });
          }
        });
  }

  /** Returns [null] on error. */
  List<String> query()
  {
    Cursor c = null;
    try
    {
      c = _context.getContentResolver().query(UserDictionary.Words.CONTENT_URI,
          new String[]{ UserDictionary.Words.WORD }, null, null, null);
      if (c == null)
        return null;
      List<String> words = new ArrayList<String>();
      while (c.moveToNext())
        words.add(c.getString(0));
      return words;
    }
    catch (Exception e)
    {
      Logs.exn("Personal dictionary", e);
      return null;
    }
    finally
    {
      if (c != null)
        c.close();
    }
  }
}
