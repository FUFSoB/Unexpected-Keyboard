package juloo.keyboard2;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.os.Build.VERSION;
import android.os.Bundle;
import android.preference.Preference;
import android.preference.PreferenceActivity;
import android.preference.PreferenceCategory;
import android.preference.PreferenceScreen;
import android.text.InputType;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import juloo.keyboard2.prefs.AppsPickerActivity;

/** The list of profiles, or the editor of one profile when started with
    [EXTRA_ID]. See [Profiles]. Uses the settings activity's preferences,
    copied to the keyboard's like [SettingsActivity] does. */
public class ProfilesActivity extends PreferenceActivity
{
  public static final String EXTRA_ID = "profile_id";

  SharedPreferences _prefs;
  List<Profiles.Profile> _profiles;
  /** [null] when showing the list. */
  String _id;
  /** The editor, once shown: updated in place, showing it again would
      scroll back to the top. See [update_editor]. */
  Preference _activate_pref = null;
  final Map<String, Preference> _setting_prefs =
    new HashMap<String, Preference>();
  Preference _auto_pref = null;
  Preference _apps_pref = null;
  /** Id of the profile whose apps are being chosen, see [choose_apps]. Saved
      with the state of the activity, which might be created again while the
      picker is shown, for example when the device is rotated. */
  String _apps_pending = null;
  static final String STATE_APPS_PENDING = "apps_pending";
  /** Set while this activity writes the profiles. [_keyboard_changed] is
      called for these changes too, in the middle of them: reloading there
      would drop what is not saved yet. */
  boolean _saving = false;

  /** Preferences of the app picker, which saves a set of packages: the
      profile's apps are given to it and read back through this temporary
      setting. */
  static final String APPS_PICKER_KEY = "profile_apps_picker";

  @Override
  public void onCreate(Bundle savedInstanceState)
  {
    super.onCreate(savedInstanceState);
    try
    {
      _prefs = getPreferenceManager().getSharedPreferences();
    }
    catch (Exception _e)
    {
      // The device is locked, the settings can't be read.
      finish();
      return;
    }
    _id = getIntent().getStringExtra(EXTRA_ID);
    if (savedInstanceState != null)
      _apps_pending = savedInstanceState.getString(STATE_APPS_PENDING);
  }

  @Override
  protected void onSaveInstanceState(Bundle out)
  {
    super.onSaveInstanceState(out);
    out.putString(STATE_APPS_PENDING, _apps_pending);
  }

  @Override
  protected void onResume()
  {
    super.onResume();
    if (_prefs == null)
      return;
    if (VERSION.SDK_INT >= 24)
      DirectBootAwarePreferences.get_protected_prefs(this)
        .registerOnSharedPreferenceChangeListener(_keyboard_changed);
    reload();
    if (_apps_pending != null)
      apps_chosen();
    show();
  }

  @Override
  protected void onPause()
  {
    super.onPause();
    if (VERSION.SDK_INT >= 24)
      DirectBootAwarePreferences.get_protected_prefs(this)
        .unregisterOnSharedPreferenceChangeListener(_keyboard_changed);
  }

  /** The keyboard changed a profile while this activity is visible, next to
      it on a tablet for example. Kept in a field: [SharedPreferences] only
      holds weak references to its listeners. */
  final SharedPreferences.OnSharedPreferenceChangeListener _keyboard_changed =
    new SharedPreferences.OnSharedPreferenceChangeListener()
    {
      public void onSharedPreferenceChanged(SharedPreferences _p, String key)
      {
        if (_saving)
          return;
        if (key == null || key.equals(Profiles.PREF_LIST)
            || key.equals(Profiles.PREF_CURRENT))
        {
          reload();
          show();
        }
      }
    };

  /** Show the list or the editor, or update the editor. */
  void show()
  {
    Profiles.Profile p = current();
    if (_id == null)
      show_list();
    else if (p == null)
      finish(); // Removed
    else if (_activate_pref != null)
      update_editor(p);
    else
      show_editor(p);
  }

  /** The keyboard might have changed the profiles, with the [toggle_split]
      key for example. Called before every change: the profiles held by a
      dialog or by this activity while it was paused are outdated and saving
      them would revert what the keyboard did. */
  void reload()
  {
    DirectBootAwarePreferences.copy_keyboard_owned(this, _prefs);
    _profiles = Profiles.load(_prefs, getResources());
  }

  /** The profile being edited. [null] when showing the list or if it was
      removed. */
  Profiles.Profile current()
  {
    return Profiles.find(_profiles, _id);
  }

  /** The profile [id] as it is now, see [reload]. [null] if it was
      removed. */
  Profiles.Profile fresh(String id)
  {
    reload();
    return Profiles.find(_profiles, id);
  }

  void save()
  {
    _saving = true;
    try
    {
      Profiles.save(_prefs, _profiles);
      sync();
    }
    finally { _saving = false; }
  }

  /** Make [id] the active profile, [null] for none. */
  void set_current(String id)
  {
    _saving = true;
    try
    {
      Profiles.set_current(_prefs, id);
      sync();
    }
    finally { _saving = false; }
  }

  /** Copy the profiles to the keyboard's preferences, see
      [DirectBootAwarePreferences.KEYBOARD_OWNED]. */
  void sync()
  {
    DirectBootAwarePreferences.copy_key(this, _prefs, Profiles.PREF_LIST);
    DirectBootAwarePreferences.copy_key(this, _prefs, Profiles.PREF_CURRENT);
  }

  /* Apps */

  void choose_apps(Profiles.Profile p)
  {
    _prefs.edit().putStringSet(APPS_PICKER_KEY, new HashSet<String>(p.apps))
      .commit();
    _apps_pending = p.id;
    AppsPickerActivity.start(this, APPS_PICKER_KEY, false, p.label());
  }

  /** Read the apps chosen in the picker, see [choose_apps]. */
  void apps_chosen()
  {
    String id = _apps_pending;
    _apps_pending = null;
    java.util.Set<String> apps =
      _prefs.getStringSet(APPS_PICKER_KEY, new HashSet<String>());
    _prefs.edit().remove(APPS_PICKER_KEY).commit();
    DirectBootAwarePreferences.copy_key(this, _prefs, APPS_PICKER_KEY);
    Profiles.Profile p = Profiles.find(_profiles, id);
    if (p == null)
      return;
    p.apps.clear();
    p.apps.addAll(apps);
    java.util.Collections.sort(p.apps);
    save();
  }

  /* The list */

  void show_list()
  {
    setTitle(R.string.profiles_title);
    PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(this);
    String current = _prefs.getString(Profiles.PREF_CURRENT, "");
    Preference intro = new Preference(this);
    intro.setSummary(R.string.profiles_intro);
    intro.setSelectable(false);
    screen.addPreference(intro);
    for (final Profiles.Profile p : _profiles)
    {
      Preference pref = new Preference(this);
      pref.setTitle(p.label());
      int n = p.overrides.size();
      String summary = getResources().getQuantityString(
          R.plurals.profile_settings_count, n, n);
      if (p.id.equals(current))
        summary = getString(R.string.profile_active) + " · " + summary;
      if (!p.auto.equals(Profiles.AUTO_NEVER))
        summary += " · " + auto_label(p.auto);
      if (!p.apps.isEmpty())
        summary += " · " + getResources().getQuantityString(
            R.plurals.profile_apps_count, p.apps.size(), p.apps.size());
      pref.setSummary(summary);
      pref.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener()
          {
            public boolean onPreferenceClick(Preference _p)
            {
              open_editor(p.id);
              return true;
            }
          });
      screen.addPreference(pref);
    }
    Preference add = new Preference(this);
    add.setTitle(R.string.profile_add);
    add.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener()
        {
          public boolean onPreferenceClick(Preference _p)
          {
            ask_name(null);
            return true;
          }
        });
    screen.addPreference(add);
    setPreferenceScreen(screen);
  }

  void open_editor(String id)
  {
    startActivity(new Intent(this, ProfilesActivity.class)
        .putExtra(EXTRA_ID, id));
  }

  /** Ask the name and the icon of a new profile or of [p]. */
  void ask_name(final Profiles.Profile p)
  {
    LinearLayout l = new LinearLayout(this);
    l.setOrientation(LinearLayout.VERTICAL);
    int pad = (int)(20 * getResources().getDisplayMetrics().density);
    l.setPadding(pad, pad / 2, pad, 0);
    final EditText name = new EditText(this);
    name.setHint(R.string.profile_name_hint);
    name.setInputType(InputType.TYPE_CLASS_TEXT
        | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
    final EditText icon = new EditText(this);
    icon.setHint(R.string.profile_icon_hint);
    icon.setSingleLine(true);
    if (p != null)
    {
      name.setText(p.name);
      icon.setText(p.icon);
    }
    l.addView(name);
    l.addView(icon);
    new AlertDialog.Builder(this)
      .setTitle(p == null ? R.string.profile_add : R.string.profile_rename)
      .setView(l)
      .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener()
          {
            public void onClick(DialogInterface _d, int _w)
            {
              String n = name.getText().toString().trim();
              String i = icon.getText().toString().trim();
              if (n.isEmpty())
                n = getString(R.string.profile_default_name);
              if (p == null)
              {
                reload();
                Profiles.Profile np = new Profiles.Profile(
                    Profiles.new_id(_profiles), n, i,
                    new java.util.HashMap<String, Object>());
                _profiles.add(np);
                save();
                open_editor(np.id);
              }
              else
              {
                Profiles.Profile cur = fresh(p.id);
                if (cur == null)
                {
                  finish();
                  return;
                }
                cur.name = n;
                cur.icon = i;
                save();
                update_editor(cur);
              }
            }
          })
      .setNegativeButton(android.R.string.cancel, null)
      .show();
  }

  /* The editor */

  void show_editor(final Profiles.Profile p)
  {
    setTitle(p.label());
    final Resources res = getResources();
    PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(this);
    boolean active = p.id.equals(_prefs.getString(Profiles.PREF_CURRENT, ""));
    Preference activate = new Preference(this);
    activate.setTitle(active ? R.string.profile_deactivate
        : R.string.profile_activate);
    activate.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener()
        {
          public boolean onPreferenceClick(Preference _p)
          {
            Profiles.Profile cur = fresh(p.id);
            if (cur == null)
            {
              finish();
              return true;
            }
            boolean is_active =
              cur.id.equals(_prefs.getString(Profiles.PREF_CURRENT, ""));
            set_current(is_active ? null : cur.id);
            update_editor(cur);
            return true;
          }
        });
    screen.addPreference(activate);
    Preference rename = new Preference(this);
    rename.setTitle(R.string.profile_rename);
    rename.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener()
        {
          public boolean onPreferenceClick(Preference _p)
          {
            Profiles.Profile cur = current();
            if (cur != null)
              ask_name(cur);
            return true;
          }
        });
    screen.addPreference(rename);
    Preference auto = new Preference(this);
    auto.setTitle(R.string.profile_auto_title);
    auto.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener()
        {
          public boolean onPreferenceClick(Preference _p)
          {
            Profiles.Profile cur = current();
            if (cur != null)
              edit_auto(cur);
            return true;
          }
        });
    screen.addPreference(auto);
    Preference apps = new Preference(this);
    apps.setTitle(R.string.profile_apps_title);
    apps.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener()
        {
          public boolean onPreferenceClick(Preference _p)
          {
            Profiles.Profile cur = current();
            if (cur != null)
              choose_apps(cur);
            return true;
          }
        });
    screen.addPreference(apps);
    Preference intro = new Preference(this);
    intro.setSummary(R.string.profile_editor_intro);
    intro.setSelectable(false);
    screen.addPreference(intro);
    PreferenceCategory group = null;
    int group_title = 0;
    for (final ProfileSettings.Setting s : ProfileSettings.ALL)
    {
      if (s.group != group_title)
      {
        group_title = s.group;
        group = new PreferenceCategory(this);
        group.setTitle(group_title);
        screen.addPreference(group);
      }
      Preference pref = new Preference(this);
      pref.setTitle(s.title);
      pref.setSummary(describe(s, p.overrides.get(s.key)));
      pref.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener()
          {
            public boolean onPreferenceClick(Preference _p)
            {
              Profiles.Profile cur = current();
              if (cur != null)
                edit_setting(cur, s);
              return true;
            }
          });
      group.addPreference(pref);
      _setting_prefs.put(s.key, pref);
    }
    PreferenceCategory end = new PreferenceCategory(this);
    screen.addPreference(end);
    end.addPreference(action(R.string.profile_fill, new Runnable()
          {
            public void run() { confirm_fill(); }
          }));
    end.addPreference(action(R.string.profile_duplicate, new Runnable()
          {
            public void run() { duplicate(); }
          }));
    end.addPreference(action(R.string.profile_move_up, new Runnable()
          {
            public void run() { move(-1); }
          }));
    end.addPreference(action(R.string.profile_move_down, new Runnable()
          {
            public void run() { move(1); }
          }));
    Preference remove = new Preference(this);
    remove.setTitle(R.string.profile_remove);
    remove.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener()
        {
          public boolean onPreferenceClick(Preference _p)
          {
            Profiles.Profile cur = current();
            if (cur != null)
              confirm_remove(cur);
            return true;
          }
        });
    end.addPreference(remove);
    setPreferenceScreen(screen);
    _activate_pref = activate;
    _auto_pref = auto;
    _apps_pref = apps;
    update_editor(p);
  }

  Preference action(int title, final Runnable r)
  {
    Preference pref = new Preference(this);
    pref.setTitle(title);
    pref.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener()
        {
          public boolean onPreferenceClick(Preference _p)
          {
            r.run();
            return true;
          }
        });
    return pref;
  }

  static final String[] AUTO_VALUES = new String[]{
    Profiles.AUTO_NEVER, Profiles.AUTO_LANDSCAPE, Profiles.AUTO_PORTRAIT,
    Profiles.AUTO_UNFOLDED
  };
  static final int[] AUTO_LABELS = new int[]{
    R.string.profile_auto_never, R.string.profile_auto_landscape,
    R.string.profile_auto_portrait, R.string.profile_auto_unfolded
  };

  String auto_label(String auto)
  {
    for (int i = 0; i < AUTO_VALUES.length; i++)
      if (AUTO_VALUES[i].equals(auto))
        return getString(AUTO_LABELS[i]);
    return auto;
  }

  void edit_auto(final Profiles.Profile p)
  {
    String[] labels = new String[AUTO_VALUES.length];
    int checked = 0;
    for (int i = 0; i < AUTO_VALUES.length; i++)
    {
      labels[i] = getString(AUTO_LABELS[i]);
      if (AUTO_VALUES[i].equals(p.auto))
        checked = i;
    }
    new AlertDialog.Builder(this)
      .setTitle(R.string.profile_auto_title)
      .setSingleChoiceItems(labels, checked, new DialogInterface.OnClickListener()
          {
            public void onClick(DialogInterface d, int which)
            {
              d.dismiss();
              Profiles.Profile cur = fresh(p.id);
              if (cur == null)
              {
                finish();
                return;
              }
              cur.auto = AUTO_VALUES[which];
              save();
              update_editor(cur);
            }
          })
      .setNegativeButton(android.R.string.cancel, null)
      .show();
  }

  /** Every setting of the profile takes its value in the settings. */
  void confirm_fill()
  {
    new AlertDialog.Builder(this)
      .setTitle(R.string.profile_fill)
      .setMessage(R.string.profile_fill_confirm)
      .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener()
          {
            public void onClick(DialogInterface _d, int _w)
            {
              Profiles.Profile cur = fresh(_id);
              if (cur == null)
              {
                finish();
                return;
              }
              for (ProfileSettings.Setting s : ProfileSettings.ALL)
                if (!s.profile_only)
                {
                  Object v = base_value(s);
                  if (v != null)
                    cur.overrides.put(s.key, v);
                }
              save();
              update_editor(cur);
            }
          })
      .setNegativeButton(android.R.string.cancel, null)
      .show();
  }

  void duplicate()
  {
    Profiles.Profile cur = fresh(_id);
    if (cur == null)
      return;
    Profiles.Profile np = cur.copy(Profiles.new_id(_profiles),
        getString(R.string.profile_copy_name, cur.name));
    // Two profiles for the same apps or orientation, the second never
    // turns on by itself.
    np.apps.clear();
    np.auto = Profiles.AUTO_NEVER;
    _profiles.add(_profiles.indexOf(cur) + 1, np);
    save();
    open_editor(np.id);
  }

  /** Move the profile up or down in the list, which is also the order of the
      [profile] key. */
  void move(int delta)
  {
    Profiles.Profile cur = fresh(_id);
    if (cur == null)
      return;
    int i = _profiles.indexOf(cur);
    int j = i + delta;
    if (j < 0 || j >= _profiles.size())
      return;
    _profiles.remove(i);
    _profiles.add(j, cur);
    save();
  }

  /** Show the values of [p] in the editor that is already shown. */
  void update_editor(Profiles.Profile p)
  {
    setTitle(p.label());
    boolean active = p.id.equals(_prefs.getString(Profiles.PREF_CURRENT, ""));
    _activate_pref.setTitle(active ? R.string.profile_deactivate
        : R.string.profile_activate);
    _auto_pref.setSummary(auto_label(p.auto));
    _apps_pref.setSummary(p.apps.isEmpty()
        ? getString(R.string.profile_apps_none)
        : getResources().getQuantityString(R.plurals.profile_apps_count,
          p.apps.size(), p.apps.size()));
    for (ProfileSettings.Setting s : ProfileSettings.ALL)
    {
      Preference pref = _setting_prefs.get(s.key);
      if (pref != null)
        pref.setSummary(describe(s, p.overrides.get(s.key)));
    }
  }

  /** How a setting is shown in the editor: its value in the profile or that
      it's the same as in the settings. */
  String describe(ProfileSettings.Setting s, Object v)
  {
    if (v == null)
      return s.profile_only ? getString(R.string.profile_value_unset)
        : getString(R.string.profile_value_inherit,
            format_value(s, base_value(s)));
    return format_value(s, v);
  }

  /** The value in the settings, outside of profiles. */
  Object base_value(ProfileSettings.Setting s)
  {
    try
    {
      switch (s.kind)
      {
        case BOOL: return _prefs.getBoolean(s.key, (Boolean)s.def);
        case INT: return _prefs.getInt(s.key, (Integer)s.def);
        case LIST: return _prefs.getString(s.key, (String)s.def);
      }
    }
    catch (ClassCastException _e) {}
    return s.def;
  }

  String format_value(ProfileSettings.Setting s, Object v)
  {
    if (v == null)
      return "";
    switch (s.kind)
    {
      case BOOL:
        return getString((Boolean)v ? R.string.profile_value_on
            : R.string.profile_value_off);
      case INT:
        if (s.key.equals("split_half_width_mm") && ((Integer)v) == 0)
          return getString(R.string.pref_split_half_width_auto);
        return (s.unit == 0) ? v.toString() : getString(s.unit, v);
      case LIST:
        String[] values = getResources().getStringArray(s.values);
        String[] entries = getResources().getStringArray(s.entries);
        for (int i = 0; i < values.length && i < entries.length; i++)
          if (values[i].equals(v))
            return entries[i];
        return v.toString();
    }
    return v.toString();
  }

  void edit_setting(final Profiles.Profile p, final ProfileSettings.Setting s)
  {
    switch (s.kind)
    {
      case BOOL:
      case LIST:
        edit_choice(p, s);
        break;
      case INT:
        edit_int(p, s);
        break;
    }
  }

  /** The first choice keeps the value of the settings. */
  void edit_choice(final Profiles.Profile p, final ProfileSettings.Setting s)
  {
    final Object[] values;
    String[] labels;
    String first = s.profile_only ? getString(R.string.profile_value_unset)
      : getString(R.string.profile_value_inherit,
          format_value(s, base_value(s)));
    if (s.kind == ProfileSettings.Kind.BOOL)
    {
      values = new Object[]{ null, true, false };
      labels = new String[]{ first, getString(R.string.profile_value_on),
        getString(R.string.profile_value_off) };
    }
    else
    {
      String[] vs = getResources().getStringArray(s.values);
      String[] es = getResources().getStringArray(s.entries);
      values = new Object[vs.length + 1];
      labels = new String[vs.length + 1];
      labels[0] = first;
      for (int i = 0; i < vs.length; i++)
      {
        values[i + 1] = vs[i];
        labels[i + 1] = (i < es.length) ? es[i] : vs[i];
      }
    }
    Object cur = p.overrides.get(s.key);
    int checked = 0;
    for (int i = 1; i < values.length; i++)
      if (values[i].equals(cur))
        checked = i;
    new AlertDialog.Builder(this)
      .setTitle(s.title)
      .setSingleChoiceItems(labels, checked, new DialogInterface.OnClickListener()
          {
            public void onClick(DialogInterface d, int which)
            {
              d.dismiss();
              set_override(p, s, values[which]);
            }
          })
      .setNegativeButton(android.R.string.cancel, null)
      .show();
  }

  void edit_int(final Profiles.Profile p, final ProfileSettings.Setting s)
  {
    Object cur = p.overrides.get(s.key);
    int initial = (cur instanceof Integer) ? (Integer)cur
      : (s.profile_only ? s.start : (Integer)base_value(s));
    LinearLayout l = new LinearLayout(this);
    l.setOrientation(LinearLayout.VERTICAL);
    int pad = (int)(20 * getResources().getDisplayMetrics().density);
    l.setPadding(pad, pad, pad, 0);
    final TextView label = new TextView(this);
    final SeekBar bar = new SeekBar(this);
    bar.setMax(s.max - s.min);
    bar.setContentDescription(getString(s.title));
    bar.setProgress(Math.max(0, Math.min(s.max - s.min, initial - s.min)));
    label.setText(format_value(s, initial));
    bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener()
        {
          public void onProgressChanged(SeekBar _b, int progress, boolean _u)
          {
            label.setText(format_value(s, progress + s.min));
          }
          public void onStartTrackingTouch(SeekBar _b) {}
          public void onStopTrackingTouch(SeekBar _b) {}
        });
    l.addView(label);
    l.addView(bar, new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT,
          ViewGroup.LayoutParams.WRAP_CONTENT));
    new AlertDialog.Builder(this)
      .setTitle(s.title)
      .setView(l)
      .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener()
          {
            public void onClick(DialogInterface _d, int _w)
            {
              set_override(p, s, bar.getProgress() + s.min);
            }
          })
      .setNeutralButton(s.profile_only ? R.string.profile_value_unset
          : R.string.profile_value_inherit_short,
          new DialogInterface.OnClickListener()
          {
            public void onClick(DialogInterface _d, int _w)
            {
              set_override(p, s, null);
            }
          })
      .setNegativeButton(android.R.string.cancel, null)
      .show();
  }

  void set_override(Profiles.Profile p, ProfileSettings.Setting s, Object v)
  {
    p = fresh(p.id);
    if (p == null)
    {
      finish();
      return;
    }
    if (v == null)
      p.overrides.remove(s.key);
    else
      p.overrides.put(s.key, v);
    save();
    update_editor(p);
  }

  void confirm_remove(final Profiles.Profile p)
  {
    new AlertDialog.Builder(this)
      .setTitle(p.label())
      .setMessage(R.string.profile_remove_confirm)
      .setPositiveButton(R.string.profile_remove, new DialogInterface.OnClickListener()
          {
            public void onClick(DialogInterface _d, int _w)
            {
              Profiles.Profile cur = fresh(p.id);
              if (cur != null)
                _profiles.remove(cur);
              save();
              if (p.id.equals(_prefs.getString(Profiles.PREF_CURRENT, "")))
                set_current(null);
              finish();
            }
          })
      .setNegativeButton(android.R.string.cancel, null)
      .show();
  }
}
