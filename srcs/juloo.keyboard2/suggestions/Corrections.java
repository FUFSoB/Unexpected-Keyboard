package juloo.keyboard2.suggestions;

import juloo.cdict.Cdict;

/** Search for the words that are similar to a misspelled word. Contrary to
    [Cdict.distance], edits are counted in letters and not in bytes and swapped
    letters are supported. See [srcs/jni/corrections.h]. */
final class Corrections
{
  /** Word indexes in the dictionary, best first. */
  public final int[] indexes;
  /** How different each words are from the query. */
  public final int[] costs;

  /** Pairs of letters that are considered nearly equivalent. */
  static final String VARIANTS = "её";
  /** Pairs of letters that are often confused because they sound the same. */
  static final String CONFUSED = "аоеизсдт";

  /** Number of variants and neighbors for each letters. */
  static final int N_VARIANTS = 2;
  static final int N_NEIGHBORS = KeyNeighbors.MAX + 1;

  private Corrections(int[] results, int n)
  {
    indexes = new int[n];
    costs = new int[n];
    for (int i = 0; i < n; i++)
    {
      indexes[i] = results[i * 2];
      costs[i] = results[i * 2 + 1];
    }
  }

  /** [word] must be in lower case. It is normalized before being searched.
      [count] is at most 16. */
  public static Corrections find(Cdict dict, String word,
      KeyNeighbors neighbors, int count)
  {
    int length = word.codePointCount(0, word.length());
    int[] letters = new int[length];
    int[] variants = new int[length * N_VARIANTS];
    int[] near = new int[length * N_NEIGHBORS];
    // Cost of each letter in [near].
    int[] near_costs = new int[length * N_NEIGHBORS];
    java.util.Arrays.fill(near_costs, KeyNeighbors.COST_NEIGHBOR);
    int c;
    for (int i = 0, off = 0; i < length; i++, off += Character.charCount(c))
    {
      c = word.codePointAt(off);
      letters[i] = normalize(c);
      variants[i * N_VARIANTS] = normalize(paired_letter(VARIANTS, c));
      // Dictionaries contain the names with a capital letter.
      if (i == 0)
        variants[1] = Character.toUpperCase(c);
      if (c > 0xFFFF)
        continue;
      String n = neighbors.get((char)c);
      for (int j = 0; j < n.length(); j++)
      {
        near[i * N_NEIGHBORS + j] = normalize(n.charAt(j));
        near_costs[i * N_NEIGHBORS + j] =
          neighbors.neighbor_cost(i, (char)c, n.charAt(j));
      }
      near[i * N_NEIGHBORS + KeyNeighbors.MAX] =
        normalize(paired_letter(CONFUSED, c));
    }
    int[] results = new int[count * 2];
    int n = find_native(dict, letters, variants, N_VARIANTS, near, near_costs,
        N_NEIGHBORS, results);
    return new Corrections(results, n);
  }

  static int normalize(int c)
  {
    return (c > 0xFFFF) ? c : WordSearch.normalize((char)c);
  }

  /** Returns the other letter of the pair or [0]. */
  static int paired_letter(String pairs, int c)
  {
    int i = pairs.indexOf(c);
    return (i < 0) ? 0 : pairs.charAt(i ^ 1);
  }

  // Implemented in the same library as [Cdict], which is already loaded as an
  // instance of it is needed.
  private static native int find_native(Cdict dict, int[] word, int[] variants,
      int n_variants, int[] neighbors, int[] neighbor_costs, int n_neighbors,
      int[] dst);
}
