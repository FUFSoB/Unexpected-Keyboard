package juloo.keyboard2.prefs;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.preference.Preference;
import android.util.AttributeSet;
import juloo.keyboard2.*;

/** Opens [LayoutOverridesActivity], where the keys of the layouts can be
    moved. Holds the [LayoutOverrides.PREF] option, which is exported with
    the other settings. */
public class LayoutOverridesPreference extends Preference
{
  public LayoutOverridesPreference(Context ctx, AttributeSet attrs)
  {
    super(ctx, attrs);
    Utils.allow_view_recycling(this);
    setKey(LayoutOverrides.PREF);
    setPersistent(false);
  }

  @Override
  protected void onAttachedToActivity()
  {
    super.onAttachedToActivity();
    refresh_summary();
  }

  /** Show the number of changes. */
  public void refresh_summary()
  {
    SharedPreferences prefs = getSharedPreferences();
    int n = (prefs == null) ? 0 : LayoutOverrides.parse_or_empty(
        prefs.getString(LayoutOverrides.PREF, null)).count();
    Context ctx = getContext();
    String s = ctx.getString(R.string.pref_layout_overrides_summary);
    if (n > 0)
      s += "\n" + ctx.getResources().getQuantityString(
          R.plurals.layout_overrides_changes, n, n);
    setSummary(s);
  }

  @Override
  protected void onClick()
  {
    try
    {
      getContext().startActivity(new Intent(getContext(),
            LayoutOverridesActivity.class));
    }
    catch (ActivityNotFoundException e) {}
  }

  /** Check an imported value. Returns the value to save or [null]. */
  public static String check_saved_value(Object v)
  {
    if (!(v instanceof String))
      return null;
    try
    {
      LayoutOverrides o = LayoutOverrides.parse((String)v);
      return o.is_empty() ? null : o.serialize();
    }
    catch (Exception e) { return null; }
  }
}
