package juloo.keyboard2.prefs;

import android.content.Context;
import android.content.SharedPreferences;
import android.preference.Preference;
import android.preference.PreferenceManager;
import android.util.AttributeSet;
import java.util.Set;
import juloo.keyboard2.R;
import juloo.keyboard2.Utils;

/** Choose among the installed applications, in [AppsPickerActivity]. Saved as
    a set of package names, or of "package=rule" strings if [rules()]. */
public class AppsPreference extends Preference
{
  public AppsPreference(Context ctx, AttributeSet attrs)
  {
    super(ctx, attrs);
    Utils.allow_view_recycling(this);
  }

  /** Whether a rule is chosen for each app, see [AppsPrivateModePreference],
      rather than selecting the app. */
  protected boolean rules() { return false; }

  @Override
  protected void onClick()
  {
    AppsPickerActivity.start(getContext(), getKey(), rules(), getTitle());
  }

  /** The summary shows the number of chosen apps, which changes in
      [AppsPickerActivity]. Kept in a field: [SharedPreferences] only holds
      weak references to its listeners. */
  final SharedPreferences.OnSharedPreferenceChangeListener _listener =
    (prefs, key) -> {
      if (getKey().equals(key))
        notifyChanged();
    };

  @Override
  protected void onAttachedToHierarchy(PreferenceManager pm)
  {
    super.onAttachedToHierarchy(pm);
    SharedPreferences prefs = getSharedPreferences();
    if (prefs != null)
      prefs.registerOnSharedPreferenceChangeListener(_listener);
  }

  @Override
  protected void onPrepareForRemoval()
  {
    SharedPreferences prefs = getSharedPreferences();
    if (prefs != null)
      prefs.unregisterOnSharedPreferenceChangeListener(_listener);
    super.onPrepareForRemoval();
  }

  /** The number of chosen apps before the description. */
  @Override
  public CharSequence getSummary()
  {
    CharSequence s = super.getSummary();
    SharedPreferences prefs = getSharedPreferences();
    Set<String> v = (prefs == null) ? null : prefs.getStringSet(getKey(), null);
    int n = (v == null) ? 0 : v.size();
    if (n == 0)
      return s;
    String count = getContext().getResources()
      .getQuantityString(R.plurals.pref_apps_chosen, n, n);
    return (s == null) ? count : count + "\n" + s;
  }
}
