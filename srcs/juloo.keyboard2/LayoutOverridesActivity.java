package juloo.keyboard2;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.os.Bundle;
import android.preference.PreferenceManager;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import juloo.keyboard2.prefs.LayoutsPreference;

/** Lists the layouts and rows that can be changed with
    [LayoutEditorActivity]: the current layout, the user's layouts, the rows
    shared by every layouts and the panes. */
public class LayoutOverridesActivity extends Activity
{
  static final int MENU_RESET_ALL = 1;

  /** Rows and panes, in the order they are listed. */
  static final String[] SHARED_TARGETS = new String[]{
    LayoutOverrides.BOTTOM_ROW,
    LayoutOverrides.NUMBER_ROW_NO_SYMBOLS,
    LayoutOverrides.NUMBER_ROW,
    LayoutOverrides.NUMPAD,
    "numeric",
    "numeric_landscape",
    "greekmath",
    "ja_12key_latin",
    "ja_12key_number",
  };

  SharedPreferences _prefs;
  LinearLayout _list;

  @Override
  public void onCreate(Bundle saved)
  {
    super.onCreate(saved);
    try { _prefs = PreferenceManager.getDefaultSharedPreferences(this); }
    catch (Exception e) { finish(); return; } // Device locked
    ScrollView scroll = new ScrollView(this);
    scroll.setFitsSystemWindows(true);
    _list = new LinearLayout(this);
    _list.setOrientation(LinearLayout.VERTICAL);
    scroll.addView(_list);
    setContentView(scroll);
  }

  @Override
  protected void onResume()
  {
    super.onResume();
    if (_list != null)
      build_list();
    invalidateOptionsMenu();
  }

  LayoutOverrides overrides()
  {
    return LayoutOverrides.parse_or_empty(
        _prefs.getString(LayoutOverrides.PREF, null));
  }

  void build_list()
  {
    _list.removeAllViews();
    Resources res = getResources();
    LayoutOverrides o = overrides();
    Set<String> listed = new LinkedHashSet<String>();
    // Keys added to all the layouts.
    add_header(R.string.custom_keys_title);
    int nk = o.custom_keys.size();
    View ck = add_row(getString(R.string.custom_keys_title),
        getString(R.string.custom_keys_summary) + "\n" + ((nk == 0)
          ? getString(R.string.custom_keys_none)
          : res.getQuantityString(R.plurals.custom_keys_count, nk, nk)),
        R.drawable.ic_pref_add_key);
    ck.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v)
      {
        CustomKeysActivity.start(LayoutOverridesActivity.this, null, null);
      }
    });
    // The layout currently used on the keyboard.
    String current = Keyboard2.current_layout_id();
    if (current != null)
    {
      add_header(R.string.layout_overrides_current);
      add_target(current, o, null);
      listed.add(current);
    }
    // The user's layouts.
    Map<String, String> mine = user_layouts(res);
    mine.keySet().removeAll(listed);
    if (!mine.isEmpty())
    {
      add_header(R.string.layout_overrides_yours);
      for (Map.Entry<String, String> e : mine.entrySet())
        add_target(e.getKey(), o, e.getValue());
      listed.addAll(mine.keySet());
    }
    add_header(R.string.layout_overrides_shared);
    for (String t : SHARED_TARGETS)
      add_target(t, o, shared_summary(t));
    listed.addAll(java.util.Arrays.asList(SHARED_TARGETS));
    // Changes to layouts that are not in the lists above.
    List<String> others = new ArrayList<String>();
    for (String t : o.targets())
      if (!listed.contains(t))
        others.add(t);
    if (!others.isEmpty())
    {
      add_header(R.string.layout_overrides_other_changes);
      for (String t : others)
        add_target(t, o, null);
    }
    add_header(R.string.layout_overrides_all);
    View all = add_row(getString(R.string.layout_overrides_choose_layout),
        getString(R.string.layout_overrides_choose_layout_summary),
        R.drawable.ic_pref_add);
    all.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) { choose_layout(); }
    });
  }

  /** The user's layouts, by target, with a note or [null]. The "system"
      layout is the layout of the system's languages. Custom layouts can be
      changed only if they have a name. */
  Map<String, String> user_layouts(Resources res)
  {
    return user_layouts(this, _prefs);
  }

  static Map<String, String> user_layouts(Context ctx, SharedPreferences prefs)
  {
    Resources res = ctx.getResources();
    Map<String, String> r = new LinkedHashMap<String, String>();
    List<KeyboardData> layouts = LayoutsPreference.load_from_preferences(res, prefs);
    if (layouts == null)
      return r;
    for (KeyboardData kw : layouts)
    {
      if (kw == null)
      {
        for (String t : system_layouts(ctx))
          if (!r.containsKey(t))
            r.put(t, ctx.getString(R.string.layout_overrides_system_layout));
        continue;
      }
      if (kw.layout_id == null)
        continue; // Custom layouts without a name.
      if (!r.containsKey(kw.layout_id))
        r.put(kw.layout_id, null);
      // Used instead on wide screens.
      if (kw.wide_layout != null && !r.containsKey(kw.wide_layout))
        r.put(kw.wide_layout, ctx.getString(R.string.layout_overrides_wide_layout,
              target_name(ctx, kw.layout_id)));
    }
    return r;
  }

  /** Layouts of the languages enabled in the system settings. */
  static List<String> system_layouts(Context ctx)
  {
    List<String> r = new ArrayList<String>();
    try
    {
      for (DeviceLocales.Loc l : DeviceLocales.load(ctx).installed)
        if (l.default_layout != null && !r.contains(l.default_layout))
          r.add(l.default_layout);
    }
    catch (Exception e) {}
    if (r.isEmpty())
      r.add("latn_qwerty_us");
    return r;
  }

  String shared_summary(String t)
  {
    switch (t)
    {
      case LayoutOverrides.BOTTOM_ROW:
        return getString(R.string.layout_overrides_bottom_row_summary);
      case LayoutOverrides.NUMBER_ROW:
      case LayoutOverrides.NUMBER_ROW_NO_SYMBOLS:
      case LayoutOverrides.NUMPAD:
        return getString(R.string.layout_overrides_all_layouts);
      default:
        return null;
    }
  }

  void add_header(int title)
  {
    TextView t = (TextView)View.inflate(this, R.layout.pref_category, null);
    t.setText(title);
    _list.addView(t);
  }

  void add_target(final String target, LayoutOverrides o, String note)
  {
    int n = o.count(target);
    String summary = (n == 0) ? getString(R.string.layout_overrides_no_changes)
      : getResources().getQuantityString(R.plurals.layout_overrides_changes, n, n);
    if (note != null)
      summary = note + "\n" + summary;
    View row = add_row(target_name(this, target), summary,
        LayoutOverrides.is_shared_row(target) || LayoutEditorModel.is_pane(target)
        ? R.drawable.ic_pref_add_key : R.drawable.ic_pref_layout);
    row.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v)
      {
        LayoutEditorActivity.start(LayoutOverridesActivity.this, target);
      }
    });
  }

  View add_row(String title, String summary, int icon)
  {
    View v = View.inflate(this, R.layout.pref_row, null);
    ((TextView)v.findViewById(android.R.id.title)).setText(title);
    TextView s = (TextView)v.findViewById(android.R.id.summary);
    s.setText(summary);
    s.setVisibility(summary == null ? View.GONE : View.VISIBLE);
    ((ImageView)v.findViewById(android.R.id.icon)).setImageResource(icon);
    v.setClickable(true);
    v.setFocusable(true);
    android.util.TypedValue tv = new android.util.TypedValue();
    if (getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true))
      v.setBackgroundResource(tv.resourceId);
    _list.addView(v, new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT,
          ViewGroup.LayoutParams.WRAP_CONTENT));
    return v;
  }

  /** Choose among every built-in layouts. */
  void choose_layout()
  {
    Resources res = getResources();
    final List<String> ids = new ArrayList<String>();
    List<String> labels = new ArrayList<String>();
    String[] entries = res.getStringArray(R.array.pref_layout_entries);
    List<String> names = LayoutsPreference.get_layout_names(res);
    LayoutOverrides o = overrides();
    for (int i = 0; i < names.size() && i < entries.length; i++)
    {
      String n = names.get(i);
      if (n.equals("system") || n.equals("custom"))
        continue;
      ids.add(n);
      int c = o.count(n);
      labels.add((c == 0) ? entries[i] : entries[i] + "  •  "
          + res.getQuantityString(R.plurals.layout_overrides_changes, c, c));
    }
    new AlertDialog.Builder(this)
      .setTitle(R.string.layout_overrides_choose_layout)
      .setItems(labels.toArray(new String[0]), new DialogInterface.OnClickListener() {
        public void onClick(DialogInterface d, int which)
        {
          LayoutEditorActivity.start(LayoutOverridesActivity.this, ids.get(which));
        }
      })
      .setNegativeButton(android.R.string.cancel, null)
      .show();
  }

  @Override
  public boolean onCreateOptionsMenu(Menu menu)
  {
    menu.add(0, MENU_RESET_ALL, 0, R.string.layout_overrides_reset_all);
    return true;
  }

  @Override
  public boolean onPrepareOptionsMenu(Menu menu)
  {
    if (_prefs != null)
      menu.findItem(MENU_RESET_ALL).setEnabled(!overrides().is_empty());
    return true;
  }

  @Override
  public boolean onOptionsItemSelected(MenuItem item)
  {
    if (item.getItemId() != MENU_RESET_ALL)
      return super.onOptionsItemSelected(item);
    new AlertDialog.Builder(this)
      .setTitle(R.string.layout_overrides_reset_all)
      .setMessage(R.string.layout_overrides_reset_all_confirm)
      .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener() {
        public void onClick(DialogInterface d, int w)
        {
          LayoutEditorModel.save(LayoutOverridesActivity.this, _prefs,
              new LayoutOverrides());
          build_list();
          invalidateOptionsMenu();
        }
      })
      .setNegativeButton(android.R.string.cancel, null)
      .show();
    return true;
  }

  /** Name of a target shown to the user. */
  public static String target_name(Context ctx, String target)
  {
    int id = 0;
    switch (target)
    {
      case LayoutOverrides.BOTTOM_ROW: id = R.string.layout_target_bottom_row; break;
      case LayoutOverrides.NUMBER_ROW: id = R.string.layout_target_number_row; break;
      case LayoutOverrides.NUMBER_ROW_NO_SYMBOLS: id = R.string.layout_target_number_row_no_symbols; break;
      case LayoutOverrides.NUMPAD: id = R.string.layout_target_numpad; break;
      case "numeric": id = R.string.layout_target_numeric; break;
      case "numeric_landscape": id = R.string.layout_target_numeric_landscape; break;
      case "greekmath": id = R.string.layout_target_greekmath; break;
      case "ja_12key_latin": id = R.string.layout_target_ja_12key_latin; break;
      case "ja_12key_number": id = R.string.layout_target_ja_12key_number; break;
    }
    if (id != 0)
      return ctx.getString(id);
    if (target.startsWith(LayoutOverrides.CUSTOM_PREFIX))
      return target.substring(LayoutOverrides.CUSTOM_PREFIX.length());
    Resources res = ctx.getResources();
    int i = LayoutsPreference.get_layout_names(res).indexOf(target);
    String[] entries = res.getStringArray(R.array.pref_layout_entries);
    return (i >= 0 && i < entries.length) ? entries[i] : target;
  }
}
