package juloo.keyboard2;

import android.annotation.TargetApi;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build.VERSION;
import android.os.UserManager;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** How many times each emoji was used, from the emoji pane or from the
    suggestions. Used to sort the "last used" group of the emoji pane and to
    choose the emoji suggestion. */
public final class EmojiUsage
{
  static final String PREFS_NAME = "emoji_last_use";
  static final String PREF_KEY = "emoji_last_use";

  static EmojiUsage _instance = null;

  final Context _context;
  /** Indexed by the string of the emoji. */
  final Map<String, Integer> _counts = new HashMap<String, Integer>();
  boolean _loaded = false;

  EmojiUsage(Context ctx) { _context = ctx.getApplicationContext(); }

  public static EmojiUsage instance(Context ctx)
  {
    if (_instance == null)
      _instance = new EmojiUsage(ctx);
    _instance.load();
    return _instance;
  }

  /** The instance if it was already created, otherwise [null]. Doesn't load
      anything. */
  public static EmojiUsage get_loaded()
  {
    return (_instance != null && _instance._loaded) ? _instance : null;
  }

  public int count(String emoji)
  {
    Integer c = _counts.get(emoji);
    return (c == null) ? 0 : c.intValue();
  }

  public boolean is_empty() { return _counts.isEmpty(); }

  public void used(String emoji)
  {
    if (!_loaded)
      return;
    _counts.put(emoji, count(emoji) + 1);
    save();
  }

  public void forget_all()
  {
    _counts.clear();
    save();
  }

  /** Most used first. */
  public List<String> most_used()
  {
    List<String> l = new ArrayList<String>(_counts.keySet());
    Collections.sort(l, new Comparator<String>()
        {
          public int compare(String a, String b)
          {
            return count(b) - count(a);
          }
        });
    return l;
  }

  void load()
  {
    if (_loaded)
      return;
    // On Android 7, reading while the device is locked doesn't fail but gives
    // nothing, which would be saved later.
    if (VERSION.SDK_INT >= 24 && !is_user_unlocked())
      return;
    Set<String> set;
    // Storage might not be available (eg. the device is locked), avoid
    // crashing.
    try { set = prefs().getStringSet(PREF_KEY, null); }
    catch (Exception _e) { return; }
    _loaded = true;
    if (set == null)
      return;
    for (String s : set)
    {
      String[] data = s.split("-", 2);
      if (data.length != 2)
        continue;
      try { _counts.put(data[1], Integer.valueOf(data[0])); }
      catch (NumberFormatException _e) {}
    }
  }

  void save()
  {
    HashSet<String> set = new HashSet<String>();
    for (Map.Entry<String, Integer> e : _counts.entrySet())
      set.add(e.getValue() + "-" + e.getKey());
    try { prefs().edit().putStringSet(PREF_KEY, set).apply(); }
    catch (Exception _e) {}
  }

  @TargetApi(24)
  boolean is_user_unlocked()
  {
    UserManager um = (UserManager)_context.getSystemService(Context.USER_SERVICE);
    return um == null || um.isUserUnlocked();
  }

  SharedPreferences prefs()
  {
    return _context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
  }
}
