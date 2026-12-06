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
    choose the emoji suggestion. Also how many times each emoji was picked
    from the suggestions for a typed word, these come first for that word. */
public final class EmojiUsage
{
  static final String PREFS_NAME = "emoji_last_use";
  static final String PREF_KEY = "emoji_last_use";
  static final String PICKS_PREF_KEY = "emoji_word_picks";
  static final String TONES_PREF_KEY = "emoji_skin_tones";

  static EmojiUsage _instance = null;

  final Context _context;
  /** Indexed by the string of the emoji. */
  final Map<String, Integer> _counts = new HashMap<String, Integer>();
  /** Indexed by the normalized word, a tab and the emoji. */
  final Map<String, Integer> _picks = new HashMap<String, Integer>();
  /** The skin tone variant chosen for an emoji, indexed by the emoji without
      skin tone. */
  final Map<String, String> _tones = new HashMap<String, String>();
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

  /** The skin tone variant last chosen for [emoji], or [emoji]. */
  public String variant(String emoji)
  {
    String v = _tones.get(emoji);
    return (v == null) ? emoji : v;
  }

  /** [variant] was chosen for [base], the emoji without skin tone. It is
      shown and suggested in place of [base] from now on. */
  public void set_variant(String base, String variant)
  {
    if (!_loaded)
      return;
    if (variant.equals(base))
      _tones.remove(base);
    else
      _tones.put(base, variant);
    save();
  }

  /** How many times [emoji] was picked for [word]. */
  public int picks(String word, String emoji)
  {
    Integer c = _picks.get(word + "\t" + emoji);
    return (c == null) ? 0 : c.intValue();
  }

  /** [emoji] was picked from the suggestions for the typed [word]. */
  public void picked(String word, String emoji)
  {
    if (!_loaded)
      return;
    _picks.put(word + "\t" + emoji, picks(word, emoji) + 1);
    save();
  }

  /** Stop suggesting [emoji] first for [word]. Returns whether it was. */
  public boolean forget_pick(String word, String emoji)
  {
    if (_picks.remove(word + "\t" + emoji) == null)
      return false;
    save();
    return true;
  }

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
    _picks.clear();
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
    Set<String> picks;
    Set<String> tones;
    try
    {
      picks = prefs().getStringSet(PICKS_PREF_KEY, null);
      tones = prefs().getStringSet(TONES_PREF_KEY, null);
    }
    catch (Exception _e) { return; }
    _loaded = true;
    load_counts(set, _counts);
    load_counts(picks, _picks);
    if (tones != null)
      for (String t : tones)
      {
        String[] f = t.split("\t", 2);
        if (f.length == 2)
          _tones.put(f[0], f[1]);
      }
  }

  /** Entries are the count, a dash and the key. */
  static void load_counts(Set<String> set, Map<String, Integer> dst)
  {
    if (set == null)
      return;
    for (String s : set)
    {
      String[] data = s.split("-", 2);
      if (data.length != 2)
        continue;
      try { dst.put(data[1], Integer.valueOf(data[0])); }
      catch (NumberFormatException _e) {}
    }
  }

  static HashSet<String> save_counts(Map<String, Integer> counts)
  {
    HashSet<String> set = new HashSet<String>();
    for (Map.Entry<String, Integer> e : counts.entrySet())
      set.add(e.getValue() + "-" + e.getKey());
    return set;
  }

  HashSet<String> save_tones()
  {
    HashSet<String> set = new HashSet<String>();
    for (Map.Entry<String, String> e : _tones.entrySet())
      set.add(e.getKey() + "\t" + e.getValue());
    return set;
  }

  void save()
  {
    try
    {
      prefs().edit()
        .putStringSet(PREF_KEY, save_counts(_counts))
        .putStringSet(PICKS_PREF_KEY, save_counts(_picks))
        .putStringSet(TONES_PREF_KEY, save_tones())
        .apply();
    }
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
