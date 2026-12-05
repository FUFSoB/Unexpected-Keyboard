package juloo.keyboard2.prefs;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.preference.MultiSelectListPreference;
import android.util.AttributeSet;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import juloo.keyboard2.EditorConfig;

/** Choose among the installed applications. When the preference is not set,
    the installed Telegram apps are selected. */
public class OpaqueAppsPreference extends MultiSelectListPreference
{
  public OpaqueAppsPreference(Context ctx, AttributeSet attrs)
  {
    super(ctx, attrs);
  }

  /** The default selection is shown in the dialog but is saved only if the
      user confirms, to keep picking the default apps installed later. */
  boolean _was_unset = false;

  @Override
  protected void onDialogClosed(boolean positive)
  {
    super.onDialogClosed(positive);
    if (!positive && _was_unset)
      getSharedPreferences().edit().remove(getKey()).apply();
  }

  @Override
  protected void onClick()
  {
    load_apps();
    super.onClick();
  }

  void load_apps()
  {
    PackageManager pm = getContext().getPackageManager();
    Intent launcher = new Intent(Intent.ACTION_MAIN)
      .addCategory(Intent.CATEGORY_LAUNCHER);
    final List<String[]> apps = new ArrayList<String[]>(); // label, package
    Set<String> seen = new HashSet<String>();
    for (ResolveInfo ri : pm.queryIntentActivities(launcher, 0))
    {
      String pkg = ri.activityInfo.packageName;
      if (!seen.add(pkg) || pkg.equals(getContext().getPackageName()))
        continue;
      apps.add(new String[]{ ri.loadLabel(pm).toString(), pkg });
    }
    Set<String> selected = getSharedPreferences()
      .getStringSet(getKey(), null);
    _was_unset = (selected == null);
    if (selected == null)
    {
      selected = new HashSet<String>();
      for (String[] a : apps)
        if (EditorConfig.is_telegram(a[1]))
          selected.add(a[1]);
    }
    // Keep the uninstalled apps that were selected.
    for (String pkg : selected)
      if (seen.add(pkg))
        apps.add(new String[]{ pkg, pkg });
    final Collator collator = Collator.getInstance();
    Collections.sort(apps, new Comparator<String[]>()
        {
          public int compare(String[] a, String[] b)
          {
            return collator.compare(a[0], b[0]);
          }
        });
    CharSequence[] labels = new CharSequence[apps.size()];
    CharSequence[] packages = new CharSequence[apps.size()];
    for (int i = 0; i < apps.size(); i++)
    {
      labels[i] = apps.get(i)[0];
      packages[i] = apps.get(i)[1];
    }
    setEntries(labels);
    setEntryValues(packages);
    setValues(selected);
  }
}
