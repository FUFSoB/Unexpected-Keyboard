package juloo.keyboard2.prefs;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.preference.MultiSelectListPreference;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import juloo.keyboard2.R;

/** Choose among the installed applications. The dialog shows the icons of the
    applications and can be filtered by name. */
public class AppsPreference extends MultiSelectListPreference
{
  /** All the applications, the selected ones first. */
  List<App> _apps = new ArrayList<App>();
  /** The selection being edited, saved when the dialog is confirmed. */
  Set<String> _selected = new HashSet<String>();

  public AppsPreference(Context ctx, AttributeSet attrs)
  {
    super(ctx, attrs);
  }

  @Override
  protected void onPrepareDialogBuilder(AlertDialog.Builder builder)
  {
    // The list of [MultiSelectListPreference] is replaced.
    load_value(getSharedPreferences()
        .getStringSet(getKey(), new HashSet<String>()));
    load_apps();
    final Context ctx = getContext();
    final Adapter adapter = new Adapter();
    _adapter = adapter;
    LinearLayout layout = new LinearLayout(ctx);
    layout.setOrientation(LinearLayout.VERTICAL);
    int pad = dp(16);
    EditText search = new EditText(ctx);
    search.setHint(R.string.pref_apps_search);
    search.setSingleLine(true);
    search.setInputType(InputType.TYPE_CLASS_TEXT
        | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
    LinearLayout.LayoutParams search_params = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    search_params.setMargins(pad, pad / 2, pad, 0);
    layout.addView(search, search_params);
    ListView list = new ListView(ctx);
    list.setAdapter(adapter);
    list.setOnItemClickListener((parent, view, position, id) -> {
      clicked(adapter.getItem(position));
    });
    layout.addView(list, new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.f));
    search.addTextChangedListener(new TextWatcher() {
      public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
      public void onTextChanged(CharSequence s, int a, int b, int c) {}
      public void afterTextChanged(Editable s)
      {
        adapter.filter(s.toString());
      }
    });
    builder.setView(layout);
    builder.setPositiveButton(android.R.string.ok, this);
    builder.setNegativeButton(android.R.string.cancel, this);
  }

  @Override
  protected void onDialogClosed(boolean positive)
  {
    // Not calling super, which would save the values of the replaced list.
    Set<String> value = value();
    if (positive && callChangeListener(value))
      setValues(value);
  }

  /** The adapter of the dialog being shown. */
  Adapter _adapter = null;

  /** Start editing [value], the saved preference. */
  protected void load_value(Set<String> value)
  {
    _selected = new HashSet<String>(value);
  }

  /** The value being edited, to be saved. */
  protected Set<String> value()
  {
    return _selected;
  }

  /** The apps for which [is_selected] is true are listed first. */
  protected boolean is_selected(String pkg)
  {
    return _selected.contains(pkg);
  }

  /** Change the value when [app] is clicked. [changed()] must be called
      after the value is changed. */
  protected void clicked(App app)
  {
    if (!_selected.remove(app.pkg))
      _selected.add(app.pkg);
    changed();
  }

  /** Refresh the list after the value changed. */
  protected void changed()
  {
    if (_adapter != null)
      _adapter.notifyDataSetChanged();
  }

  /** The view at the end of each row, showing the state of the app. */
  protected View create_state_view()
  {
    CheckBox checkbox = new CheckBox(getContext());
    // Clicks are handled by the list.
    checkbox.setClickable(false);
    checkbox.setFocusable(false);
    return checkbox;
  }

  /** Show the state of [app] on [state], see [create_state_view]. */
  protected void bind_state(View state, App app)
  {
    ((CheckBox)state).setChecked(is_selected(app.pkg));
  }

  void load_apps()
  {
    PackageManager pm = getContext().getPackageManager();
    Intent launcher = new Intent(Intent.ACTION_MAIN)
      .addCategory(Intent.CATEGORY_LAUNCHER);
    List<App> apps = new ArrayList<App>();
    Set<String> seen = new HashSet<String>();
    for (ResolveInfo ri : pm.queryIntentActivities(launcher, 0))
    {
      String pkg = ri.activityInfo.packageName;
      if (!seen.add(pkg) || pkg.equals(getContext().getPackageName()))
        continue;
      apps.add(new App(ri.loadLabel(pm).toString(), pkg, ri));
    }
    // Keep the uninstalled apps that were selected.
    for (String pkg : selected_apps())
      if (seen.add(pkg))
        apps.add(new App(pkg, pkg, null));
    final Collator collator = Collator.getInstance();
    Collections.sort(apps, new Comparator<App>()
        {
          public int compare(App a, App b)
          {
            boolean sa = is_selected(a.pkg);
            if (sa != is_selected(b.pkg))
              return sa ? -1 : 1;
            return collator.compare(a.label, b.label);
          }
        });
    _apps = apps;
  }

  /** The apps in the value being edited, even if they are not installed. */
  protected Set<String> selected_apps()
  {
    return _selected;
  }

  int dp(float v)
  {
    return (int)TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
        getContext().getResources().getDisplayMetrics());
  }

  static final class App
  {
    public final String label;
    public final String pkg;
    /** [null] if the app is not installed. */
    public final ResolveInfo info;
    /** Loaded when first shown. */
    public Drawable icon = null;

    public App(String l, String p, ResolveInfo i)
    {
      label = l;
      pkg = p;
      info = i;
    }

    public boolean matches(String query)
    {
      return label.toLowerCase(Locale.ROOT).contains(query)
        || pkg.toLowerCase(Locale.ROOT).contains(query);
    }
  }

  static final class Row
  {
    public ImageView icon;
    public TextView label;
    public TextView pkg;
    /** See [create_state_view]. */
    public View state;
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
      PackageManager pm = getContext().getPackageManager();
      if (app.icon == null)
        app.icon = (app.info != null) ? app.info.loadIcon(pm)
          : pm.getDefaultActivityIcon();
      row.icon.setImageDrawable(app.icon);
      row.label.setText(app.label);
      row.pkg.setText(app.pkg);
      bind_state(row.state, app);
      return view;
    }

    View create_row(Row row)
    {
      Context ctx = getContext();
      LinearLayout v = new LinearLayout(ctx);
      v.setOrientation(LinearLayout.HORIZONTAL);
      v.setGravity(Gravity.CENTER_VERTICAL);
      v.setMinimumHeight(dp(56));
      v.setPadding(dp(16), dp(4), dp(12), dp(4));
      row.icon = new ImageView(ctx);
      LinearLayout.LayoutParams icon_params =
        new LinearLayout.LayoutParams(dp(40), dp(40));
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
      row.pkg.setEllipsize(TextUtils.TruncateAt.MIDDLE);
      row.pkg.setAlpha(0.6f);
      texts.addView(row.label);
      texts.addView(row.pkg);
      v.addView(texts, new LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1.f));
      row.state = create_state_view();
      v.addView(row.state);
      return v;
    }
  }
}
