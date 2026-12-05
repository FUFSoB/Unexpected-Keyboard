package juloo.keyboard2;

import java.util.ArrayList;
import java.util.List;

/** Order in which the layout switching key goes through the layouts, like on
    Gboard: the layouts on which the user typed most recently first. A layout
    that was only passed through without typing on it is not remembered, so
    pressing the key several times goes further back. */
public final class RecentLayouts
{
  /** Layouts on which the user typed, the most recent first. */
  final List<Integer> _recent = new ArrayList<Integer>();
  /** The order of the current series of switches or [null]. Its first
      element is the layout where the series started. */
  List<Integer> _order = null;
  int _pos = 0;

  public RecentLayouts() {}

  /** The user typed on layout [l]. Returns whether the order changed. */
  public boolean used(int l)
  {
    _order = null;
    if (!_recent.isEmpty() && _recent.get(0) == l)
      return false;
    _recent.remove(Integer.valueOf(l));
    _recent.add(0, l);
    return true;
  }

  /** The layout to switch to from layout [current], among [n_layouts]. */
  public int next(int current, int n_layouts)
  {
    if (n_layouts <= 1)
      return current;
    // Start a new series if the layout was changed otherwise or the list of
    // layouts changed.
    if (_order == null || _order.size() != n_layouts
        || _order.get(_pos) != current)
    {
      _order = new ArrayList<Integer>(n_layouts);
      _order.add(current);
      for (int l : _recent)
        if (l < n_layouts && !_order.contains(l))
          _order.add(l);
      for (int l = 0; l < n_layouts; l++)
        if (!_order.contains(l))
          _order.add(l);
      _pos = 0;
    }
    _pos = (_pos + 1) % n_layouts;
    return _order.get(_pos);
  }

  /** Layout indexes separated by commas, the most recent first. */
  public String serialize()
  {
    StringBuilder b = new StringBuilder();
    for (int l : _recent)
    {
      if (b.length() > 0)
        b.append(',');
      b.append(l);
    }
    return b.toString();
  }

  public static RecentLayouts parse(String s)
  {
    RecentLayouts r = new RecentLayouts();
    if (s == null)
      return r;
    for (String f : s.split(","))
    {
      try
      {
        int l = Integer.parseInt(f.trim());
        if (l >= 0 && !r._recent.contains(l))
          r._recent.add(l);
      }
      catch (NumberFormatException e) {}
    }
    return r;
  }
}
