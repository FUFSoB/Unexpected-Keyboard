package juloo.keyboard2.prefs;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.TextView;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import juloo.keyboard2.Config;
import juloo.keyboard2.R;

/** The private mode in some apps, see [Config.private_mode]: the lowest
    level, which the private mode key can raise, or the only one, which the key
    can't change. Saved as a set of "package=rule" strings. */
public class AppsPrivateModePreference extends AppsPreference
{
  public static final String PREF = "private_mode_apps";

  /** The rule for an app. */
  public static final class Rule
  {
    /** One of [Config.PRIVATE_*]. */
    public final int level;
    /** Whether the level is the only one, otherwise it's the lowest. */
    public final boolean forced;

    Rule(int l, boolean f) { level = l; forced = f; }
  }

  /** The rules that can be chosen, in the order shown. */
  static final String[] CODES =
    { "min1", "min2", "only0", "only1", "only2" };
  static final int[] ENTRIES = {
    R.string.pref_private_mode_apps_min_no_learning,
    R.string.pref_private_mode_apps_min_full,
    R.string.pref_private_mode_apps_only_off,
    R.string.pref_private_mode_apps_only_no_learning,
    R.string.pref_private_mode_apps_only_full,
  };
  static final int[] SHORT_ENTRIES = {
    R.string.pref_private_mode_apps_min_no_learning_short,
    R.string.pref_private_mode_apps_min_full_short,
    R.string.pref_private_mode_apps_only_off_short,
    R.string.pref_private_mode_apps_only_no_learning_short,
    R.string.pref_private_mode_apps_only_full_short,
  };

  /** Code of the rule for each package, see [CODES]. */
  Map<String, String> _rules = new HashMap<String, String>();

  public AppsPrivateModePreference(Context ctx, AttributeSet attrs)
  {
    super(ctx, attrs);
  }

  /** The rule for [pkg] or [null]. */
  public static Rule get(SharedPreferences prefs, String pkg)
  {
    if (pkg == null)
      return null;
    Set<String> entries = prefs.getStringSet(PREF, null);
    if (entries == null)
      return null;
    String code = parse(entries).get(pkg);
    if (code == null)
      return null;
    int level = code.charAt(code.length() - 1) - '0';
    if (level < Config.PRIVATE_OFF || level > Config.PRIVATE_FULL)
      return null;
    return new Rule(level, code.startsWith("only"));
  }

  static Map<String, String> parse(Set<String> entries)
  {
    Map<String, String> rules = new HashMap<String, String>();
    for (String e : entries)
    {
      int sep = e.lastIndexOf('=');
      if (sep <= 0 || index_of_code(e.substring(sep + 1)) < 0)
        continue;
      rules.put(e.substring(0, sep), e.substring(sep + 1));
    }
    return rules;
  }

  static int index_of_code(String code)
  {
    for (int i = 0; i < CODES.length; i++)
      if (CODES[i].equals(code))
        return i;
    return -1;
  }

  @Override
  protected void load_value(Set<String> value)
  {
    _rules = parse(value);
  }

  @Override
  protected Set<String> value()
  {
    Set<String> value = new HashSet<String>();
    for (Map.Entry<String, String> e : _rules.entrySet())
      value.add(e.getKey() + "=" + e.getValue());
    return value;
  }

  @Override
  protected boolean is_selected(String pkg)
  {
    return _rules.containsKey(pkg);
  }

  @Override
  protected Set<String> selected_apps()
  {
    return _rules.keySet();
  }

  /** Choose the rule for [app], or none. */
  @Override
  protected void clicked(final App app)
  {
    Context ctx = getContext();
    CharSequence[] items = new CharSequence[CODES.length + 1];
    items[0] = ctx.getString(R.string.pref_private_mode_apps_default);
    for (int i = 0; i < CODES.length; i++)
      items[i + 1] = ctx.getString(ENTRIES[i]);
    int checked = index_of_code(_rules.get(app.pkg)) + 1;
    new AlertDialog.Builder(ctx)
      .setTitle(app.label)
      .setSingleChoiceItems(items, checked, (dialog, which) -> {
        if (which == 0)
          _rules.remove(app.pkg);
        else
          _rules.put(app.pkg, CODES[which - 1]);
        changed();
        dialog.dismiss();
      })
      .setNegativeButton(android.R.string.cancel, null)
      .show();
  }

  @Override
  protected View create_state_view()
  {
    TextView v = new TextView(getContext());
    v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
    v.setGravity(Gravity.END);
    v.setMaxWidth(dp(140));
    v.setPadding(dp(8), 0, 0, 0);
    return v;
  }

  @Override
  protected void bind_state(View state, App app)
  {
    int i = index_of_code(_rules.get(app.pkg));
    ((TextView)state).setText(i < 0 ? "" : getContext().getString(SHORT_ENTRIES[i]));
  }
}
