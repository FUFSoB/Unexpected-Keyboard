package juloo.keyboard2.dict;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Resources;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import juloo.cdict.Cdict;
import juloo.keyboard2.Config;
import juloo.keyboard2.DirectBootAwarePreferences;
import juloo.keyboard2.Logs;
import juloo.keyboard2.Utils;
import juloo.keyboard2.suggestions.EmojiKeywords;

/** Manage and load installed dictionaries. */
public final class Dictionaries
{
  public static Dictionaries instance(Context ctx)
  {
    if (_instance == null)
    {
      // Device protected storage so the installed dictionaries are known during
      // direct boot, when credential protected storage is locked.
      SharedPreferences prefs =
        DirectBootAwarePreferences.get_protected_prefs(ctx, "dictionaries");
      _instance = new Dictionaries(ctx, prefs);
    }
    return _instance;
  }

  /** Load the given dictionary and set it as the current dictionary in
      [config]. If [name] is null, unset the current dictionary. */
  public void set_current_dictionary(Config config, String name)
  {
    config.current_dictionary_name = null;
    config.current_dictionary = null;
    config.emoji_dictionary = null;
    config.emoji_keywords = null;
    if (name == null)
      return;
    Cdict[] dicts = load(name);
    if (dicts == null)
      return;
    config.current_dictionary_name = name;
    config.current_dictionary = find_by_name(dicts, "main");
    config.emoji_dictionary = find_by_name(dicts, "emoji");
    config.emoji_keywords =
      EmojiKeywords.for_dictionary(_context.getAssets(), name);
  }

  /** Util for finding a dictionary by name. Returns [null] if not found. */
  public static Cdict find_by_name(Cdict[] dicts, String name)
  {
    for (Cdict d : dicts)
      if (d.name.equals(name))
        return d;
    return null;
  }

  /** Load an installed dictionary. Return [null] if the requested dictionary
      is not installed or the dictionary couldn't be loaded. */
  public Cdict[] load(String dict_name)
  {
    if (_loaded_dictionaries.containsKey(dict_name))
      return _loaded_dictionaries.get(dict_name);
    Cdict[] dict = load_uncached(dict_name);
    // Not cached if it failed, the storage is not readable while the device is
    // locked.
    if (dict != null)
      _loaded_dictionaries.put(dict_name, dict);
    return dict;
  }

  /** Installed and bundled dictionaries. */
  public Set<String> get_installed()
  {
    if (_bundled.isEmpty())
      return _installed_dictionaries;
    Set<String> s = new TreeSet<String>(_installed_dictionaries);
    s.addAll(_bundled);
    return s;
  }

  /** The dictionary is part of the app and can't be uninstalled. */
  public boolean is_bundled_only(String dict_name)
  {
    return _bundled.contains(dict_name)
      && !_installed_dictionaries.contains(dict_name);
  }

  /** The selected dictionary for the current layout. */
  public String get_selected(Config config)
  {
    return _shared_prefs.getString(dict_selection_pref_name(config), null);
  }

  /** Set the dictionary returned by [get_selected()] for the current layout. */
  public void set_selected(Config config, String dict_name)
  {
    _shared_prefs.edit()
      .putString(dict_selection_pref_name(config), dict_name)
      .apply();
  }

  /** The dictionaries selected by the user for every layouts. The keys are
      opaque and can be passed to [set_selections]. */
  public Map<String, String> get_selections()
  {
    Map<String, String> selections = new TreeMap<String, String>();
    for (Map.Entry<String, ?> e : _shared_prefs.getAll().entrySet())
      if (e.getKey().startsWith(PREF_SELECTION_PREFIX)
          && e.getValue() instanceof String)
        selections.put(e.getKey(), (String)e.getValue());
    return selections;
  }

  /** Replace every selections. */
  public void set_selections(Map<String, String> selections)
  {
    SharedPreferences.Editor e = _shared_prefs.edit();
    for (String k : get_selections().keySet())
      e.remove(k);
    for (Map.Entry<String, String> s : selections.entrySet())
      if (s.getKey().startsWith(PREF_SELECTION_PREFIX))
        e.putString(s.getKey(), s.getValue());
    e.apply();
  }

  /** The dictionary to use when the user didn't select one. It's the dictionary
      for the current locale unless it is not adapted to the layout or not
      installed. Might return [null] or a dictionary that is not installed.
      - [locale_dict], [locale_script] The current locale, might be [null].
      - [layout_script] Script of the current layout, might be [null].
      - [preferred] Dictionaries for the languages enabled in the system.
      - [installed] Installed dictionaries.
      - [scripts] Script of each dictionaries. */
  public static String choose_default(String locale_dict, String locale_script,
      String layout_script, List<String> preferred, Set<String> installed,
      Map<String, String> scripts)
  {
    if (layout_script == null || locale_script == null
        || layout_script.equals(locale_script))
    {
      if (locale_dict == null || installed.contains(locale_dict))
        return locale_dict;
      // An other variant of the same language, eg. [en_US] for [en_GB].
      for (String d : new TreeSet<String>(installed))
        if (language(d).equals(language(locale_dict))
            && (locale_script == null || locale_script.equals(scripts.get(d))))
          return d;
      return locale_dict;
    }
    // Typing in an other script than the current locale.
    for (String d : preferred)
      if (installed.contains(d) && layout_script.equals(scripts.get(d)))
        return d;
    // Do not guess if several languages are possible.
    String found = null;
    for (String d : new TreeSet<String>(installed))
      if (layout_script.equals(scripts.get(d)))
      {
        if (found == null)
          found = d;
        else if (!language(found).equals(language(d)))
          return locale_dict;
      }
    return (found == null) ? locale_dict : found;
  }

  static String language(String dict_name)
  {
    int i = dict_name.indexOf('_');
    return (i < 0) ? dict_name : dict_name.substring(0, i);
  }

  /** Written to a temporary file first: a file cut short by a full disk or
      the process being killed would crash the keyboard every time it's
      loaded. */
  public void install(String dict_name, byte[] data) throws IOException
  {
    String tmp_name = dict_file_name(dict_name) + ".tmp";
    try (FileOutputStream outp =
          _context.openFileOutput(tmp_name, Context.MODE_PRIVATE))
    {
      outp.write(data);
    }
    File tmp = _context.getFileStreamPath(tmp_name);
    if (!tmp.renameTo(get_install_location(dict_name)))
    {
      tmp.delete();
      throw new IOException("Failed to install " + dict_name);
    }
    set_installed(dict_name);
  }

  /** Throws if [data] can't be given to the native code: it doesn't check the
      offsets in the file. */
  static void check_file(byte[] data) throws Exception
  {
    if (data.length < 5)
      throw new Exception("Truncated file");
    if (data[0] == 'D' && data[1] == 'i' && data[2] == 'c')
      DictionariesActivity.check_structure(data);
  }

  /** Return the absolute path used to store the dictionary with the given
      name. Return the same result whether the dictionary is installed or not. */
  public File get_install_location(String dict_name)
  {
    return _context.getFileStreamPath(dict_file_name(dict_name));
  }

  /** Declare a dictionary as installed. A dictionary file must exist at the
      path returned by [get_install_location(dict_name)]. */
  public void set_installed(String dict_name)
  {
    _installed_dictionaries.add(dict_name);
    _loaded_dictionaries.remove(dict_name);
    save();
  }

  public void uninstall(String dict_name)
  {
    _context.deleteFile(dict_file_name(dict_name));
    _installed_dictionaries.remove(dict_name);
    _loaded_dictionaries.remove(dict_name);
    save();
  }

  /** Private */

  Context _context;
  Set<String> _installed_dictionaries;
  SharedPreferences _shared_prefs;
  Map<String, Cdict[]> _loaded_dictionaries;
  /** Dictionaries in the app's assets, see [BUNDLED_DIR]. */
  Set<String> _bundled;

  static Dictionaries _instance = null;

  static final String PREF_INSTALLED_DICTS = "installed";
  /** Dictionaries can be bundled into the app, see [build.gradle.kts]. */
  static final String BUNDLED_DIR = "dictionaries";
  static final String PREF_SELECTION_PREFIX = "selection:";

  Dictionaries(Context ctx, SharedPreferences prefs)
  {
    _context = ctx;
    _installed_dictionaries = new HashSet();
    _shared_prefs = prefs;
    _loaded_dictionaries = new TreeMap<String, Cdict[]>();
    Set<String> installed = prefs.getStringSet(PREF_INSTALLED_DICTS, null);
    if (installed != null)
      _installed_dictionaries.addAll(installed);
    _bundled = list_bundled(ctx);
  }

  static Set<String> list_bundled(Context ctx)
  {
    Set<String> s = new TreeSet<String>();
    try
    {
      String[] files = ctx.getAssets().list(BUNDLED_DIR);
      if (files != null)
        for (String f : files)
          if (f.endsWith(".dict"))
            s.add(f.substring(0, f.length() - 5));
    }
    catch (IOException e) {}
    return s;
  }

  /** A dictionary installed from a file after the app was updated replaces
      the bundled one. */
  boolean should_load_bundled(String dict_name)
  {
    if (!_bundled.contains(dict_name))
      return false;
    if (!_installed_dictionaries.contains(dict_name))
      return true;
    try
    {
      long app_updated = _context.getPackageManager()
        .getPackageInfo(_context.getPackageName(), 0).lastUpdateTime;
      return get_install_location(dict_name).lastModified() < app_updated;
    }
    catch (Exception e) { return true; }
  }

  Cdict[] load_uncached(String dict_name)
  {
    boolean bundled = should_load_bundled(dict_name);
    if (!bundled && !_installed_dictionaries.contains(dict_name))
      return null;
    try
    {
      InputStream inp = bundled ?
        _context.getAssets().open(BUNDLED_DIR + "/" + dict_file_name(dict_name))
        : _context.openFileInput(dict_file_name(dict_name));
      byte[] data = Utils.read_all_bytes(inp);
      inp.close();
      check_file(data);
      return Cdict.of_bytes(data);
    }
    catch (Exception e)
    {
      Logs.exn("Failed to load the dictionary " + dict_name, e);
      return null;
    }
  }

  void save()
  {
    _shared_prefs.edit()
      .putStringSet(PREF_INSTALLED_DICTS, _installed_dictionaries)
      .commit();
  }

  static String dict_file_name(String dict_name)
  {
    return dict_name + ".dict";
  }

  static String dict_selection_pref_name(Config config)
  {
    String lang_tag = (config.device_locales.default_ != null) ?
      config.device_locales.default_.lang_tag : "";
    return PREF_SELECTION_PREFIX + lang_tag + "-" + config.get_current_layout();
  }
}
