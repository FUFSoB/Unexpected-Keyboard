package juloo.keyboard2;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build.VERSION;
import android.os.Bundle;
import android.preference.Preference;
import android.preference.PreferenceActivity;
import android.preference.PreferenceCategory;
import android.preference.PreferenceGroup;
import android.preference.TwoStatePreference;
import android.view.WindowManager;
import juloo.keyboard2.prefs.LayoutOverridesPreference;
import juloo.keyboard2.prefs.ListGroupPreference;
import android.widget.Toast;
import java.io.InputStream;
import java.io.OutputStream;

public class SettingsActivity extends PreferenceActivity
{
  static final int REQUEST_EXPORT = 1;
  static final int REQUEST_IMPORT = 2;
  static final int REQUEST_SCREENSHOTS_PERMISSION = 3;
  /** Avoid loading a big unrelated file selected by mistake. */
  static final int MAX_IMPORT_LENGTH = 8000000;

  /** Extras of [PreferenceActivity] that show a fragment named by the caller.
      The activity is exported and runs in the keyboard's process: another
      app could crash the keyboard with them. */
  static final String[] FRAGMENT_EXTRAS = new String[]{
    ":android:show_fragment", ":android:show_fragment_args",
    ":android:show_fragment_title", ":android:show_fragment_short_title",
    ":android:no_headers"
  };

  /** The layout's name shown when a physical keyboard switches it is a toast,
      which Android shows only for an app that may post notifications. Asked
      once, while that shortcut is on. */
  void ask_toast_permission()
  {
    if (VERSION.SDK_INT < 33)
      return;
    SharedPreferences prefs = getPreferenceManager().getSharedPreferences();
    if (prefs.getBoolean("asked_toast_permission", false)
        || "off".equals(prefs.getString("physical_keyboard_switch", "ctrl_space"))
        || checkSelfPermission("android.permission.POST_NOTIFICATIONS")
          == PackageManager.PERMISSION_GRANTED)
      return;
    prefs.edit().putBoolean("asked_toast_permission", true).apply();
    requestPermissions(new String[]{ "android.permission.POST_NOTIFICATIONS" }, 7);
  }

  /** The layout's name over other apps ([LayoutNotice]) needs "Display over
      other apps", given on its own screen. Opened once by itself, while the
      setting is on, and again on turning the setting on. */
  void ask_overlay_permission()
  {
    SharedPreferences prefs = getPreferenceManager().getSharedPreferences();
    if (VERSION.SDK_INT < 26
        || prefs.getBoolean("asked_overlay_permission", false)
        || !prefs.getBoolean("physical_keyboard_overlay", true)
        || "off".equals(prefs.getString("physical_keyboard_switch", "ctrl_space"))
        || LayoutNotice.permitted(this))
      return;
    prefs.edit().putBoolean("asked_overlay_permission", true).apply();
    open_overlay_permission();
  }

  void open_overlay_permission()
  {
    if (VERSION.SDK_INT < 23)
      return;
    try
    {
      startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            android.net.Uri.parse("package:" + getPackageName())));
    }
    catch (Exception _e) {}
  }

  @Override
  public void onCreate(Bundle savedInstanceState)
  {
    try
    {
      Intent intent = new Intent(getIntent());
      for (String e : FRAGMENT_EXTRAS)
        intent.removeExtra(e);
      setIntent(intent);
    }
    catch (RuntimeException _e)
    {
      // Extras that can't be read, from another app.
      setIntent(new Intent(this, SettingsActivity.class));
    }
    super.onCreate(savedInstanceState);
    // The preferences can't be read when in direct-boot mode. Avoid crashing
    // and don't allow changing the settings.
    // Run the config migration on this prefs as it might be different from the
    // one used by the keyboard, which have been migrated.
    try
    {
      Config.migrate(getPreferenceManager().getSharedPreferences());
    }
    catch (Exception _e) { fallbackEncrypted(); return; }
    // The keyboard might have changed some settings with its keys.
    DirectBootAwarePreferences.copy_keyboard_owned(this,
        getPreferenceManager().getSharedPreferences());
    addPreferencesFromResource(R.xml.settings);
    set_layouts(getPreferenceScreen());

    boolean foldableDevice = FoldStateTracker.isFoldableDevice(this);
    findPreference("margin_bottom_portrait_unfolded").setEnabled(foldableDevice);
    findPreference("margin_bottom_landscape_unfolded").setEnabled(foldableDevice);
    findPreference("horizontal_margin_portrait_unfolded").setEnabled(foldableDevice);
    findPreference("horizontal_margin_landscape_unfolded").setEnabled(foldableDevice);
    findPreference("keyboard_height_unfolded").setEnabled(foldableDevice);
    findPreference("keyboard_height_landscape_unfolded").setEnabled(foldableDevice);

    if (!is_blur_available())
    {
      Preference blur = findPreference("blur_apps");
      blur.setSummary(R.string.pref_blur_apps_unavailable);
      blur.setEnabled(false);
    }
    // The keyboard reads a copy of the preferences, update it on every change.
    // [onStop] is not enough: on a tablet, this activity can stay visible next
    // to the app being typed in, in split screen or in a floating window.
    getPreferenceManager().getSharedPreferences()
      .registerOnSharedPreferenceChangeListener(_sync_prefs);
    ask_toast_permission();
    ask_overlay_permission();
    findPreference("physical_keyboard_overlay").setOnPreferenceChangeListener(
        new Preference.OnPreferenceChangeListener() {
          public boolean onPreferenceChange(Preference p, Object v)
          {
            if (Boolean.TRUE.equals(v) && !LayoutNotice.permitted(SettingsActivity.this))
              open_overlay_permission();
            return true;
          }
        });

    // On a tablet, the keyboard can be used while this activity is visible.
    if (VERSION.SDK_INT >= 24)
      DirectBootAwarePreferences.get_protected_prefs(this)
        .registerOnSharedPreferenceChangeListener(_keyboard_owned_changed);
    findPreference("profiles_screen").setOnPreferenceClickListener(
        new Preference.OnPreferenceClickListener()
        {
          @Override
          public boolean onPreferenceClick(Preference _p)
          {
            startActivity(new Intent(SettingsActivity.this,
                  ProfilesActivity.class));
            return true;
          }
        });
    findPreference("touch_forget_adaptive").setOnPreferenceClickListener(
        new Preference.OnPreferenceClickListener()
        {
          @Override
          public boolean onPreferenceClick(Preference _p)
          {
            TouchModel.get(SettingsActivity.this).clear();
            show_toast(getString(R.string.pref_touch_forget_adaptive_done));
            return true;
          }
        });
    findPreference("forget_learned_words").setOnPreferenceClickListener(
        new Preference.OnPreferenceClickListener()
        {
          @Override
          public boolean onPreferenceClick(Preference _p)
          {
            confirm_forget_learned_words();
            return true;
          }
        });
    start_activity_on_click("export_settings", REQUEST_EXPORT,
        new Intent(Intent.ACTION_CREATE_DOCUMENT)
        .setType("application/json")
        .putExtra(Intent.EXTRA_TITLE, "unexpected-keyboard-settings.json"));
    // Not all file managers know about the JSON type.
    start_activity_on_click("import_settings", REQUEST_IMPORT,
        new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*"));
    findPreference("suggest_screenshots").setOnPreferenceChangeListener(
        new Preference.OnPreferenceChangeListener()
        {
          @Override
          public boolean onPreferenceChange(Preference _p, Object v)
          {
            if (Boolean.TRUE.equals(v))
              ScreenshotWatcher.forget_seen(SettingsActivity.this);
            if (Boolean.TRUE.equals(v)
                && !ScreenshotWatcher.has_permission(SettingsActivity.this))
              requestPermissions(new String[]{ ScreenshotWatcher.permission() },
                  REQUEST_SCREENSHOTS_PERMISSION);
            return true;
          }
        });
  }

  @Override
  protected void onResume()
  {
    super.onResume();
    // The permission can be revoked from the system settings.
    if (getPreferenceScreen() != null
        && !ScreenshotWatcher.has_permission(this))
      set_suggest_screenshots(false);
    // Changed in [LayoutEditorActivity].
    Preference overrides = (getPreferenceScreen() == null) ? null
      : findPreference(LayoutOverrides.PREF);
    if (overrides instanceof LayoutOverridesPreference)
      ((LayoutOverridesPreference)overrides).refresh_summary();
  }

  @Override
  public void onRequestPermissionsResult(int request, String[] perms,
      int[] results)
  {
    super.onRequestPermissionsResult(request, perms, results);
    if (request != REQUEST_SCREENSHOTS_PERMISSION
        || ScreenshotWatcher.has_permission(this))
      return;
    set_suggest_screenshots(false);
    show_toast(getString(R.string.pref_suggest_screenshots_denied));
  }

  void set_suggest_screenshots(boolean v)
  {
    Preference p = findPreference("suggest_screenshots");
    if (p instanceof TwoStatePreference)
      ((TwoStatePreference)p).setChecked(v);
  }

  /** The layouts of the system themes have different margins depending on the
      kind of preference, use the same everywhere. The widgets of switches
      and checkboxes are kept. */
  static void set_layouts(PreferenceGroup group)
  {
    for (int i = 0; i < group.getPreferenceCount(); i++)
    {
      Preference p = group.getPreference(i);
      if (p instanceof ListGroupPreference)
        continue; // Has its own layouts.
      if (p instanceof PreferenceCategory)
        p.setLayoutResource(R.layout.pref_category);
      else
        p.setLayoutResource(R.layout.pref_row);
      if (p instanceof PreferenceGroup)
        set_layouts((PreferenceGroup)p);
    }
  }

  void start_activity_on_click(String pref_key, final int request,
      final Intent intent)
  {
    intent.addCategory(Intent.CATEGORY_OPENABLE);
    findPreference(pref_key).setOnPreferenceClickListener(
        new Preference.OnPreferenceClickListener()
        {
          @Override
          public boolean onPreferenceClick(Preference _p)
          {
            try { startActivityForResult(intent, request); }
            catch (ActivityNotFoundException e) { show_error(request, e); }
            return true;
          }
        });
  }

  @Override
  protected void onActivityResult(int request, int result, Intent data)
  {
    super.onActivityResult(request, result, data);
    if (result != Activity.RESULT_OK || data == null || data.getData() == null
        || getPreferenceScreen() == null)
      return;
    try
    {
      if (request == REQUEST_EXPORT)
        export_settings(data.getData());
      else if (request == REQUEST_IMPORT)
        import_settings(data.getData());
    }
    catch (Exception e) { show_error(request, e); }
  }

  void export_settings(Uri uri) throws Exception
  {
    String text = SettingsBackup.export(this, getPreferenceScreen());
    // Truncate the file if it exists
    try (OutputStream out = getContentResolver().openOutputStream(uri, "wt"))
    {
      out.write(text.getBytes("UTF-8"));
    }
    show_toast(getString(R.string.export_settings_success));
  }

  void import_settings(Uri uri) throws Exception
  {
    String text;
    try (InputStream inp = getContentResolver().openInputStream(uri))
    {
      text = Utils.read_all_utf8(inp, MAX_IMPORT_LENGTH);
    }
    final SettingsBackup backup =
      SettingsBackup.parse(this, getPreferenceScreen(), text);
    new AlertDialog.Builder(this)
      .setTitle(R.string.pref_import_settings_title)
      .setMessage(R.string.import_settings_confirm)
      .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener(){
        public void onClick(DialogInterface _dialog, int _which)
        {
          backup.apply(SettingsActivity.this,
              getPreferenceManager().getSharedPreferences());
          show_toast(getString(R.string.import_settings_success));
          // Show the new values. The margins are wrong after [recreate()].
          finish();
          startActivity(new Intent(SettingsActivity.this, SettingsActivity.class));
        }
      })
      .setNegativeButton(android.R.string.cancel, null)
      .show();
  }

  void show_error(int request, Exception e)
  {
    Logs.exn("Settings backup", e);
    show_toast(getString((request == REQUEST_EXPORT) ?
          R.string.export_settings_failed : R.string.import_settings_failed)
        + " (" + e.getMessage() + ")");
  }

  @Override
  protected boolean isValidFragment(String name)
  {
    return false;
  }

  void confirm_forget_learned_words()
  {
    new AlertDialog.Builder(this)
      .setTitle(R.string.pref_forget_learned_words_title)
      .setMessage(R.string.forget_learned_words_confirm)
      .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener(){
        public void onClick(DialogInterface _dialog, int _which)
        {
          juloo.keyboard2.dict.UserHistory.forget_all(SettingsActivity.this);
          juloo.keyboard2.dict.NextWords.forget_all(SettingsActivity.this);
          EmojiUsage.instance(SettingsActivity.this).forget_all();
          Keyboard2.forget_conversion_history(SettingsActivity.this);
          show_toast(getString(R.string.forget_learned_words_done));
        }
      })
      .setNegativeButton(android.R.string.cancel, null)
      .show();
  }

  void show_toast(String msg)
  {
    Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
  }

  void fallbackEncrypted()
  {
    // Can't communicate with the user here.
    finish();
  }

  /** Kept in a field: [SharedPreferences] only holds weak references to its
      listeners. */
  final SharedPreferences.OnSharedPreferenceChangeListener _sync_prefs =
    (prefs, key) ->
    {
      if (key == null)
        DirectBootAwarePreferences.copy_preferences_to_protected_storage(this,
            prefs);
      else
        DirectBootAwarePreferences.copy_key(this, prefs, key);
    };

  /** A [DirectBootAwarePreferences.KEYBOARD_OWNED] setting was changed by
      the keyboard. Shown and copied to this activity's preferences, which
      would otherwise overwrite it. */
  final SharedPreferences.OnSharedPreferenceChangeListener _keyboard_owned_changed =
    (prefs, key) ->
    {
      if (key == null || getPreferenceScreen() == null
          || !java.util.Arrays.asList(DirectBootAwarePreferences.KEYBOARD_OWNED)
          .contains(key))
        return;
      Preference p = findPreference(key);
      Object v = prefs.getAll().get(key);
      if (p instanceof TwoStatePreference && v instanceof Boolean)
        ((TwoStatePreference)p).setChecked((Boolean)v);
      else if (p instanceof android.preference.ListPreference
          && v instanceof String)
        ((android.preference.ListPreference)p).setValue((String)v);
      else
        DirectBootAwarePreferences.copy_keyboard_owned(this,
            getPreferenceManager().getSharedPreferences(), key);
    };

  @Override
  protected void onDestroy()
  {
    if (VERSION.SDK_INT >= 24)
      DirectBootAwarePreferences.get_protected_prefs(this)
        .unregisterOnSharedPreferenceChangeListener(_keyboard_owned_changed);
    getPreferenceManager().getSharedPreferences()
      .unregisterOnSharedPreferenceChangeListener(_sync_prefs);
    super.onDestroy();
  }

  /** Whether the background of the keyboard can be blurred. Blurs can be
      unsupported by the device or disabled at runtime, for example in power
      saving mode. */
  boolean is_blur_available()
  {
    return VERSION.SDK_INT >= 31
      && (getSystemService(WindowManager.class).isCrossWindowBlurEnabled()
          || SamsungBlur.is_available());
  }

  protected void onStop()
  {
    DirectBootAwarePreferences
      .copy_preferences_to_protected_storage(this,
          getPreferenceManager().getSharedPreferences());
    super.onStop();
  }
}
