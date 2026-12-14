package juloo.keyboard2;

import java.util.ArrayList;
import java.util.List;

/** Layouts built without Android resources, for the tests of other
    packages. */
public final class TestLayouts
{
  /** Rows of letter keys, 1 unit wide. [shifts] is the shift of each row. */
  public static KeyboardData letters(float[] shifts, String... rows)
  {
    List<KeyboardData.Row> rs = new ArrayList<KeyboardData.Row>();
    float width = 0.f;
    for (int r = 0; r < rows.length; r++)
    {
      ArrayList<KeyboardData.Key> keys = new ArrayList<KeyboardData.Key>();
      String letters = rows[r];
      for (int i = 0; i < letters.length(); i++)
      {
        KeyValue[] ks = new KeyValue[9];
        ks[0] = KeyValue.getKeyByName(letters.substring(i, i + 1));
        keys.add(new KeyboardData.Key(ks, null, 0, 1f,
              (i == 0) ? shifts[r] : 0f, null, KeyboardData.Key.Role.Normal));
      }
      width = Math.max(width, shifts[r] + letters.length());
      rs.add(new KeyboardData.Row(keys, 1f, 0f));
    }
    return new KeyboardData(rs, width, null, null, null, null,
        true, false, true, null, true, null, false, true, null);
  }

  /** [kw] split with [gap] in the middle, without the middle column. */
  public static KeyboardData split(KeyboardData kw, float gap)
  {
    LayoutModifier.split_middle_column = new KeyboardData.Row(
        new ArrayList<KeyboardData.Key>(), 1f, 0f);
    return LayoutLandscapeModifier.transform_to_landscape(kw, gap);
  }
}
