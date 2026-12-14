package juloo.keyboard2.prefs;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.preference.PreferenceManager;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import juloo.keyboard2.DirectBootAwarePreferences;
import juloo.keyboard2.Logs;
import juloo.keyboard2.R;

/** Choose among the installed applications, for an [AppsPreference]. The list
    is loaded in the background while a spinner is shown. It shows the icons of
    the applications and can be filtered by name. Every change is saved at
    once. */
public class AppsPickerActivity extends Activity
{
  static final String EXTRA_KEY = "key";
  static final String EXTRA_RULES = "rules";
  static final String EXTRA_TITLE = "title";

  public static void start(Context ctx, String key, boolean rules,
      CharSequence title)
  {
    Intent i = new Intent(ctx, AppsPickerActivity.class);
    i.putExtra(EXTRA_KEY, key);
    i.putExtra(EXTRA_RULES, rules);
    if (title != null)
      i.putExtra(EXTRA_TITLE, title.toString());
    ctx.startActivity(i);
  }

  SharedPreferences _prefs;
  String _key;
  /** A rule is chosen for each app, see [AppRules]. The apps are selected
      otherwise. */
  boolean _rules_mode;
  /** The rules of [_key], if [_rules_mode]. */
  AppRules _app_rules;
  Set<String> _selected = new HashSet<String>();
  /** Code of the rule for each package, if [_rules_mode]. */
  Map<String, String> _rules = new HashMap<String, String>();

  /** All the applications, the selected ones first. [null] until loaded. */
  List<App> _apps = null;
  Adapter _adapter;
  IconLoader _icons;
  ListView _list;
  ProgressBar _progress;
  TextView _empty;
  EditText _search;
  Thread _loader = null;
  final Handler _main = new Handler(Looper.getMainLooper());
  /** The icons are drawn at this size, a placeholder of the same size is
      shown until loaded: changing to a picture of another size would lay out
      the whole list again, for each icon. */
  int _icon_size;
  Bitmap _placeholder;

  @Override
  public void onCreate(Bundle saved)
  {
    super.onCreate(saved);
    try { _prefs = PreferenceManager.getDefaultSharedPreferences(this); }
    catch (Exception e) { finish(); return; } // Device locked
    _key = getIntent().getStringExtra(EXTRA_KEY);
    if (_key == null) { finish(); return; }
    _rules_mode = getIntent().getBooleanExtra(EXTRA_RULES, false);
    if (_rules_mode)
    {
      _app_rules = AppRules.of_key(_key);
      if (_app_rules == null) { finish(); return; }
    }
    String title = getIntent().getStringExtra(EXTRA_TITLE);
    if (title != null)
      setTitle(title);
    if (getActionBar() != null)
      getActionBar().setDisplayHomeAsUpEnabled(true);
    load_value();
    _icon_size = dp(40);
    _placeholder = Bitmap.createBitmap(_icon_size, _icon_size,
        Bitmap.Config.ALPHA_8);
    setContentView(build_views());
    // Kept across a rotation, it takes time to load.
    @SuppressWarnings("unchecked")
    List<App> retained = (List<App>)getLastNonConfigurationInstance();
    if (retained != null)
      apps_loaded(retained);
    else
      load_apps();
  }

  @Override
  public Object onRetainNonConfigurationInstance()
  {
    return _apps;
  }

  @Override
  protected void onPause()
  {
    super.onPause();
    // The keyboard reads a copy of the preferences, which [SettingsActivity]
    // updates but it might not be running anymore.
    DirectBootAwarePreferences.copy_preferences_to_protected_storage(this,
        _prefs);
  }

  @Override
  protected void onDestroy()
  {
    if (_icons != null)
      _icons.stop();
    if (_loader != null)
      _loader.interrupt();
    _main.removeCallbacksAndMessages(null);
    super.onDestroy();
  }

  @Override
  public boolean onOptionsItemSelected(MenuItem item)
  {
    if (item.getItemId() == android.R.id.home)
    {
      finish();
      return true;
    }
    return super.onOptionsItemSelected(item);
  }

  View build_views()
  {
    LinearLayout layout = new LinearLayout(this);
    layout.setOrientation(LinearLayout.VERTICAL);
    int pad = dp(16);
    _search = new EditText(this);
    // An id to keep the text across a rotation.
    _search.setId(android.R.id.edit);
    _search.setHint(R.string.pref_apps_search);
    _search.setSingleLine(true);
    _search.setInputType(InputType.TYPE_CLASS_TEXT
        | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
    LinearLayout.LayoutParams search_params = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    search_params.setMargins(pad, pad / 2, pad, 0);
    layout.addView(_search, search_params);
    _search.addTextChangedListener(new TextWatcher() {
      public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
      public void onTextChanged(CharSequence s, int a, int b, int c) {}
      public void afterTextChanged(Editable s)
      {
        if (_adapter != null)
          _adapter.filter(s.toString());
        refresh_empty();
      }
    });
    FrameLayout frame = new FrameLayout(this);
    _list = new ListView(this);
    _list.setVisibility(View.GONE);
    _list.setFastScrollEnabled(true);
    _list.setOnItemClickListener((parent, view, position, id) -> {
      clicked(_adapter.getItem(position));
    });
    // Rows are recycled when scrolling, the icon of the visible ones are
    // loaded first.
    _list.setRecyclerListener(v -> {
      Object tag = v.getTag();
      if (tag instanceof Row)
        ((Row)tag).app = null;
    });
    frame.addView(_list, new FrameLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT,
          ViewGroup.LayoutParams.MATCH_PARENT));
    _progress = new ProgressBar(this);
    _progress.setIndeterminate(true);
    frame.addView(_progress, new FrameLayout.LayoutParams(
          ViewGroup.LayoutParams.WRAP_CONTENT,
          ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
    _empty = new TextView(this);
    _empty.setText(R.string.pref_apps_none_found);
    _empty.setGravity(Gravity.CENTER);
    _empty.setPadding(pad, pad, pad, pad);
    _empty.setVisibility(View.GONE);
    frame.addView(_empty, new FrameLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT,
          ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
    layout.addView(frame, new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.f));
    return layout;
  }

  void refresh_empty()
  {
    boolean empty = _adapter != null && _adapter.getCount() == 0;
    _empty.setVisibility(empty ? View.VISIBLE : View.GONE);
  }

  /** Value */

  void load_value()
  {
    Set<String> v = _prefs.getStringSet(_key, new HashSet<String>());
    if (_rules_mode)
      _rules = _app_rules.parse(v);
    else
      _selected = new HashSet<String>(v);
  }

  /** Saved at each change: a change that looks done is not lost. */
  void save()
  {
    Set<String> value = new HashSet<String>();
    if (_rules_mode)
    {
      for (Map.Entry<String, String> e : _rules.entrySet())
        value.add(e.getKey() + "=" + e.getValue());
    }
    else
      value.addAll(_selected);
    if (value.isEmpty())
      _prefs.edit().remove(_key).apply();
    else
      _prefs.edit().putStringSet(_key, value).apply();
  }

  boolean is_selected(String pkg)
  {
    return _rules_mode ? _rules.containsKey(pkg) : _selected.contains(pkg);
  }

  /** The apps in the value, even if they are not installed. */
  Set<String> selected_apps()
  {
    return new HashSet<String>(_rules_mode ? _rules.keySet() : _selected);
  }

  void clicked(final App app)
  {
    if (!_rules_mode)
    {
      if (!_selected.remove(app.pkg))
        _selected.add(app.pkg);
      changed();
      return;
    }
    // Choose the rule for [app], or none.
    String[] codes = _app_rules.codes;
    CharSequence[] items = new CharSequence[codes.length + 1];
    items[0] = getString(_app_rules.default_entry);
    for (int i = 0; i < codes.length; i++)
      items[i + 1] = getString(_app_rules.entries[i]);
    int checked = _app_rules.index_of_code(_rules.get(app.pkg)) + 1;
    new AlertDialog.Builder(this)
      .setTitle(app.label)
      .setSingleChoiceItems(items, checked, (dialog, which) -> {
        if (which == 0)
          _rules.remove(app.pkg);
        else
          _rules.put(app.pkg, codes[which - 1]);
        changed();
        dialog.dismiss();
      })
      .setNegativeButton(android.R.string.cancel, null)
      .show();
  }

  void changed()
  {
    save();
    if (_adapter != null)
      _adapter.notifyDataSetChanged();
  }

  /** Loading */

  /** Reading the labels of the apps takes time, it's done in the
      background. */
  void load_apps()
  {
    final Context ctx = getApplicationContext();
    final String own_pkg = getPackageName();
    final Set<String> selected = selected_apps();
    _loader = new Thread(() -> {
      Process.setThreadPriority(Process.THREAD_PRIORITY_DEFAULT);
      final List<App> apps;
      try { apps = query_apps(ctx, own_pkg, selected); }
      catch (Exception e)
      {
        Logs.exn("AppsPickerActivity", e);
        return;
      }
      if (Thread.interrupted())
        return;
      _main.post(() -> apps_loaded(apps));
    }, "AppsPickerActivity apps");
    _loader.start();
  }

  static List<App> query_apps(Context ctx, String own_pkg,
      final Set<String> selected)
  {
    PackageManager pm = ctx.getPackageManager();
    Intent launcher = new Intent(Intent.ACTION_MAIN)
      .addCategory(Intent.CATEGORY_LAUNCHER);
    List<App> apps = new ArrayList<App>();
    Set<String> seen = new HashSet<String>();
    for (ResolveInfo ri : pm.queryIntentActivities(launcher, 0))
    {
      if (Thread.currentThread().isInterrupted())
        return apps;
      String pkg = ri.activityInfo.packageName;
      if (!seen.add(pkg) || pkg.equals(own_pkg))
        continue;
      apps.add(new App(ri.loadLabel(pm).toString(), pkg, ri));
    }
    // Keep the uninstalled apps that were selected.
    for (String pkg : selected)
      if (seen.add(pkg))
        apps.add(new App(pkg, pkg, null));
    final Collator collator = Collator.getInstance();
    Collections.sort(apps, new Comparator<App>()
        {
          public int compare(App a, App b)
          {
            boolean sa = selected.contains(a.pkg);
            if (sa != selected.contains(b.pkg))
              return sa ? -1 : 1;
            return collator.compare(a.label, b.label);
          }
        });
    return apps;
  }

  void apps_loaded(List<App> apps)
  {
    _loader = null;
    _apps = apps;
    _adapter = new Adapter();
    _icons = new IconLoader();
    _list.setAdapter(_adapter);
    _adapter.filter(_search.getText().toString());
    _progress.setVisibility(View.GONE);
    _list.setVisibility(View.VISIBLE);
    refresh_empty();
    // Load every icons, the first ones first. The visible rows are requested
    // again when shown, which puts them first.
    // The tasks of a previous activity, before a rotation, are forgotten.
    for (App app : apps)
      app.icon_task = null;
    for (int i = apps.size() - 1; i >= 0; i--)
      _icons.request(apps.get(i));
  }

  int dp(float v)
  {
    return (int)TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
        getResources().getDisplayMetrics());
  }

  static final class App
  {
    public final String label;
    public final String pkg;
    /** [null] if the app is not installed. */
    public final ResolveInfo info;
    final String _label_lc;
    final String _pkg_lc;
    /** Loaded by [IconLoader], [null] until then. */
    public volatile Bitmap icon = null;
    /** The task that loads the icon, while it's waiting. */
    Runnable icon_task = null;

    public App(String l, String p, ResolveInfo i)
    {
      label = l;
      pkg = p;
      info = i;
      _label_lc = l.toLowerCase(Locale.ROOT);
      _pkg_lc = p.toLowerCase(Locale.ROOT);
    }

    public boolean matches(String query)
    {
      return _label_lc.contains(query) || _pkg_lc.contains(query);
    }
  }

  static final class Row
  {
    public ImageView icon;
    public TextView label;
    public TextView pkg;
    /** A checkbox or the rule, see [create_row]. */
    public View state;
    /** The app shown in the row. */
    public App app;
  }

  /** Loading the icons and drawing them at their size is too slow to be done
      while scrolling. The icons are loaded in the background and shown when
      loaded. The last requested icon is loaded first. */
  final class IconLoader
  {
    final PackageManager _pm = getPackageManager();
    final LinkedBlockingDeque<Runnable> _queue =
      new LinkedBlockingDeque<Runnable>() {
        @Override
        public boolean offer(Runnable r) { return offerFirst(r); }
      };
    final ThreadPoolExecutor _executor = new ThreadPoolExecutor(1, 1,
        0, TimeUnit.MILLISECONDS, _queue,
        r -> new Thread(() -> {
          Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
          r.run();
        }, "AppsPickerActivity icons"));

    /** Called on the main thread. A waiting request is moved first. */
    void request(final App app)
    {
      if (_executor.isShutdown() || app.icon != null)
        return;
      if (app.icon_task != null)
      {
        if (_queue.remove(app.icon_task))
          _queue.offerFirst(app.icon_task);
        return;
      }
      Runnable task = () -> {
        if (app.icon != null || _executor.isShutdown())
          return;
        try
        {
          app.icon = render((app.info != null) ? app.info.loadIcon(_pm)
              : _pm.getDefaultActivityIcon());
        }
        // This runs in the keyboard's process, don't let an icon crash it.
        catch (Exception e) { Logs.exn("AppsPickerActivity icon", e); return; }
        _main.post(() -> show(app));
      };
      app.icon_task = task;
      _executor.execute(task);
    }

    void stop()
    {
      _executor.shutdownNow();
    }

    /** Draw the icon once at the size it is shown. */
    Bitmap render(Drawable d)
    {
      Bitmap b = Bitmap.createBitmap(_icon_size, _icon_size,
          Bitmap.Config.ARGB_8888);
      d.setBounds(0, 0, _icon_size, _icon_size);
      d.draw(new Canvas(b));
      return b;
    }

    /** Update the visible row of [app]. */
    void show(App app)
    {
      app.icon_task = null;
      for (int i = 0; i < _list.getChildCount(); i++)
      {
        Object tag = _list.getChildAt(i).getTag();
        if (tag instanceof Row && ((Row)tag).app == app)
          ((Row)tag).icon.setImageBitmap(app.icon);
      }
    }
  }

  final class Adapter extends BaseAdapter
  {
    List<App> _shown = _apps;

    public void filter(String query)
    {
      String q = query.trim().toLowerCase(Locale.ROOT);
      if (q.isEmpty())
        _shown = _apps;
      else
      {
        _shown = new ArrayList<App>();
        for (App app : _apps)
          if (app.matches(q))
            _shown.add(app);
      }
      notifyDataSetChanged();
    }

    @Override
    public int getCount() { return _shown.size(); }

    @Override
    public App getItem(int i) { return _shown.get(i); }

    @Override
    public long getItemId(int i) { return i; }

    @Override
    public boolean hasStableIds() { return false; }

    @Override
    public View getView(int i, View view, ViewGroup parent)
    {
      Row row;
      if (view == null)
      {
        row = new Row();
        view = create_row(row);
        view.setTag(row);
      }
      else
        row = (Row)view.getTag();
      App app = getItem(i);
      boolean recycled = row.app != app;
      if (recycled)
      {
        row.app = app;
        Bitmap icon = app.icon;
        row.icon.setImageBitmap((icon != null) ? icon : _placeholder);
        // Shown when loaded, loaded first as it is visible.
        if (icon == null && _icons != null)
          _icons.request(app);
        row.label.setText(app.label);
        row.pkg.setText(app.pkg);
      }
      bind_state(row.state, app, recycled);
      return view;
    }

    View create_row(Row row)
    {
      Context ctx = AppsPickerActivity.this;
      LinearLayout v = new LinearLayout(ctx);
      v.setOrientation(LinearLayout.HORIZONTAL);
      v.setGravity(Gravity.CENTER_VERTICAL);
      v.setLayoutParams(new AbsListView.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(60)));
      v.setPadding(dp(16), dp(4), dp(12), dp(4));
      row.icon = new ImageView(ctx);
      LinearLayout.LayoutParams icon_params =
        new LinearLayout.LayoutParams(_icon_size, _icon_size);
      icon_params.rightMargin = dp(16);
      v.addView(row.icon, icon_params);
      LinearLayout texts = new LinearLayout(ctx);
      texts.setOrientation(LinearLayout.VERTICAL);
      row.label = new TextView(ctx);
      row.label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
      row.label.setSingleLine(true);
      row.label.setEllipsize(TextUtils.TruncateAt.END);
      row.pkg = new TextView(ctx);
      row.pkg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
      row.pkg.setSingleLine(true);
      row.pkg.setEllipsize(TextUtils.TruncateAt.END);
      // Faded by its color, an alpha would draw it in a layer.
      row.pkg.setTextColor(row.pkg.getTextColors().withAlpha(150));
      texts.addView(row.label, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT));
      texts.addView(row.pkg, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT));
      v.addView(texts, new LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1.f));
      row.state = create_state_view();
      v.addView(row.state);
      return v;
    }
  }

  /** The view at the end of each row, showing the state of the app. */
  View create_state_view()
  {
    if (_rules_mode)
    {
      TextView v = new TextView(this);
      v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
      v.setGravity(Gravity.END);
      v.setMaxWidth(dp(140));
      v.setPadding(dp(8), 0, 0, 0);
      return v;
    }
    CheckBox checkbox = new CheckBox(this);
    // Clicks are handled by the list.
    checkbox.setClickable(false);
    checkbox.setFocusable(false);
    return checkbox;
  }

  /** [recycled]: the row showed another app, a change is not animated. */
  void bind_state(View state, App app, boolean recycled)
  {
    if (_rules_mode)
    {
      int i = _app_rules.index_of_code(_rules.get(app.pkg));
      ((TextView)state).setText(i < 0 ? ""
          : getString(_app_rules.short_entries[i]));
    }
    else
    {
      CheckBox c = (CheckBox)state;
      boolean sel = _selected.contains(app.pkg);
      if (c.isChecked() != sel)
      {
        c.setChecked(sel);
        if (recycled)
          c.jumpDrawablesToCurrentState();
      }
    }
  }
}
