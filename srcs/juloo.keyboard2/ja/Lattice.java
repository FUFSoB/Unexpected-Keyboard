package juloo.keyboard2.ja;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Converts a reading into kanji by finding the cheapest ways to split it
    into words of the dictionary. The cost of a split is the sum of the costs
    of the words and of the connections between consecutive words. The [K]
    cheapest paths ending at each word are kept, to offer alternatives. */
public final class Lattice implements Composer.Converter
{
  final JaDictionary _dict;
  History _history = null;

  /** Number of paths kept for each node. */
  static final int K = 6;
  /** At most that many entries are considered for a reading. */
  static final int MAX_ENTRIES_PER_READING = 64;
  /** Longest word. */
  static final int MAX_WORD_LEN = 16;
  /** Cost of a character that is not part of a word in the dictionary. In
      units of [JaDictionary.COST_SCALE]. */
  static final int UNKNOWN_COST = 180;
  /** Cost of a word chosen by the user that is not in the dictionary, before
      the bonus of [History]. Same as a common word. */
  static final int LEARNED_COST = 100;
  /** Connection id of the beginning and end of the sentence. */
  static final int BOS_EOS_ID = 0;
  /** At most that many conversions of the beginning of the reading. */
  static final int MAX_PREFIXES = 16;
  /** Predict words only when that many characters are typed. */
  static final int MIN_PREDICTION_LEN = 2;
  /** Predicted words are at most that many characters longer than what's
      typed. */
  static final int MAX_PREDICTION_EXTRA_LEN = 8;
  /** Number of readings looked at when predicting. */
  static final int PREDICTION_SCAN = 2048;
  /** Entries looked at for each reading when predicting. */
  static final int PREDICTION_ENTRIES_PER_READING = 3;

  public Lattice(JaDictionary d)
  {
    _dict = d;
  }

  /** The words chosen by the user, which are preferred. */
  public static interface History
  {
    /** Cost removed from the word, in units of [JaDictionary.COST_SCALE]. */
    public int bonus(String reading, String surface);
    /** Words chosen for [reading] or [null]. */
    public List<String> surfaces(String reading);
    /** Every readings that have words. */
    public Set<String> readings();
    public void learn(String reading, String surface);
    /** Returns whether the word was learned. */
    public boolean forget(String reading, String surface);
  }

  public void set_history(History h)
  {
    _history = h;
  }

  static final class Node
  {
    final int start;
    final int end;
    final int lid;
    final int rid;
    final int cost;
    final String surface;
    /** Whether the word is in the dictionary or was chosen by the user. */
    final boolean known;
    /** The [n] cheapest paths that end with this node, by increasing cost. */
    final int[] path_cost = new int[K];
    final Node[] path_prev = new Node[K];
    final int[] path_prev_k = new int[K];
    int n = 0;
    /** Cost of the cheapest path from this node to the end, excluding the
        node itself. */
    int to_end = Integer.MAX_VALUE;

    Node(int s, int e, int l, int r, int c, String surf, boolean k)
    {
      start = s; end = e; lid = l; rid = r; cost = c; surface = surf;
      known = k;
    }

    /** Insert a path if it's among the [K] cheapest. */
    void add_path(int c, Node prev, int prev_k)
    {
      if (n == K && c >= path_cost[K - 1])
        return;
      int i = (n < K) ? n++ : K - 1;
      while (i > 0 && path_cost[i - 1] > c)
      {
        path_cost[i] = path_cost[i - 1];
        path_prev[i] = path_prev[i - 1];
        path_prev_k[i] = path_prev_k[i - 1];
        i--;
      }
      path_cost[i] = c;
      path_prev[i] = prev;
      path_prev_k[i] = prev_k;
    }
  }

  @Override
  public List<Composer.Candidate> convert(String reading, int max_count)
  {
    List<Composer.Candidate> results = new ArrayList<Composer.Candidate>();
    Set<String> seen = new HashSet<String>();
    int len = reading.length();
    if (len == 0)
      return results;
    List<List<Node>> ends = build(reading);
    Node bos = new Node(0, 0, BOS_EOS_ID, BOS_EOS_ID, 0, "", true);
    bos.add_path(0, null, 0);
    for (int j = 1; j <= len; j++)
      for (Node node : ends.get(j))
      {
        List<Node> preds = (node.start == 0) ? Collections.singletonList(bos)
          : ends.get(node.start);
        for (Node p : preds)
        {
          int conn = _dict.connection(p.rid, node.lid);
          for (int k = 0; k < p.n; k++)
            node.add_path(p.path_cost[k] + conn + node.cost, p, k);
        }
      }
    Node eos = new Node(len, len, BOS_EOS_ID, BOS_EOS_ID, 0, "", true);
    for (Node p : ends.get(len))
    {
      int conn = _dict.connection(p.rid, BOS_EOS_ID);
      for (int k = 0; k < p.n; k++)
        eos.add_path(p.path_cost[k] + conn, p, k);
    }
    // The cheapest ways to write the entire reading.
    for (int k = 0; k < eos.n && results.size() < max_count; k++)
      add_unique(results, seen,
          path_candidate(reading, eos.path_prev[k], eos.path_prev_k[k]));
    // Words that span the entire reading. Nodes are sorted by cost for each
    // reading.
    for (Node n : ends.get(len))
      if (n.start == 0 && n.known && results.size() < max_count)
        add_unique(results, seen, word_candidate(reading, n));
    add_prefixes(reading, ends, results, seen, max_count);
    return results;
  }

  @Override
  public void learn(Composer.Candidate c)
  {
    if (_history == null || c.words == null)
      return;
    for (int i = 0; i + 1 < c.words.length; i += 2)
      _history.learn(c.words[i], c.words[i + 1]);
  }

  @Override
  public boolean forget(Composer.Candidate c)
  {
    if (_history == null || c.words == null)
      return false;
    boolean forgotten = false;
    for (int i = 0; i + 1 < c.words.length; i += 2)
      forgotten |= _history.forget(c.words[i], c.words[i + 1]);
    return forgotten;
  }

  @Override
  public List<Composer.Candidate> predict(final String prefix, int max_count)
  {
    final int len = prefix.length();
    final Map<String, Integer> costs = new HashMap<String, Integer>();
    final Map<String, String> readings = new HashMap<String, String>();
    if (len < MIN_PREDICTION_LEN)
      return new ArrayList<Composer.Candidate>();
    byte[] key = new byte[len];
    for (int i = 0; i < len; i++)
      key[i] = (byte)_dict.encode(prefix.charAt(i));
    _dict.completions(key, 0, len, PREDICTION_SCAN,
        new JaDictionary.CompletionCallback() {
          public void found(String r, int first, int count)
          {
            if (r.length() > len + MAX_PREDICTION_EXTRA_LEN)
              return;
            int n = Math.min(count, PREDICTION_ENTRIES_PER_READING);
            for (int e = first; e < first + n; e++)
            {
              String s = _dict.entry_surface(e, r);
              add_prediction(costs, readings, r, s,
                  _dict.entry_cost(e) - bonus(r, s));
            }
          }
        });
    if (_history != null)
      for (String r : _history.readings())
        if (r.length() > len && r.startsWith(prefix))
          for (String s : _history.surfaces(r))
            add_prediction(costs, readings, r, s, LEARNED_COST - bonus(r, s));
    List<String> surfaces = new ArrayList<String>(costs.keySet());
    Collections.sort(surfaces, new Comparator<String>() {
      public int compare(String a, String b)
      {
        return Integer.compare(costs.get(a), costs.get(b));
      }
    });
    List<Composer.Candidate> results = new ArrayList<Composer.Candidate>();
    for (String s : surfaces)
    {
      if (results.size() >= max_count)
        break;
      String r = readings.get(s);
      results.add(new Composer.Candidate(s, r.length(),
            new String[]{ r, s }, true));
    }
    return results;
  }

  static void add_prediction(Map<String, Integer> costs,
      Map<String, String> readings, String reading, String surface, int cost)
  {
    Integer prev = costs.get(surface);
    if (prev != null && prev <= cost)
      return;
    costs.put(surface, cost);
    readings.put(surface, reading);
  }

  /** Conversions of the beginning of the reading, the words of the
      cheapest paths first. */
  void add_prefixes(String reading, List<List<Node>> ends,
      List<Composer.Candidate> results, Set<String> seen, int max_count)
  {
    int len = reading.length();
    compute_to_end(ends, len);
    List<Node> firsts = new ArrayList<Node>();
    for (int j = 1; j < len; j++)
      for (Node n : ends.get(j))
        if (n.start == 0 && n.known && n.n > 0
            && n.to_end != Integer.MAX_VALUE)
          firsts.add(n);
    Collections.sort(firsts, new Comparator<Node>() {
      public int compare(Node a, Node b)
      {
        return Integer.compare(a.path_cost[0] + a.to_end,
            b.path_cost[0] + b.to_end);
      }
    });
    int added = 0;
    for (Node n : firsts)
    {
      if (added >= MAX_PREFIXES || results.size() >= max_count)
        break;
      if (add_unique(results, seen, word_candidate(reading, n)))
        added++;
    }
  }

  /** Compute [Node.to_end] for every nodes. */
  void compute_to_end(List<List<Node>> ends, int len)
  {
    // Nodes by start position.
    List<List<Node>> starts = new ArrayList<List<Node>>(len + 1);
    for (int i = 0; i <= len; i++)
      starts.add(new ArrayList<Node>());
    for (List<Node> l : ends)
      for (Node n : l)
        starts.get(n.start).add(n);
    for (int i = len - 1; i >= 0; i--)
      for (Node n : starts.get(i))
      {
        if (n.end == len)
        {
          n.to_end = _dict.connection(n.rid, BOS_EOS_ID);
          continue;
        }
        int best = Integer.MAX_VALUE;
        for (Node m : starts.get(n.end))
          if (m.to_end != Integer.MAX_VALUE)
            best = Math.min(best,
                _dict.connection(n.rid, m.lid) + m.cost + m.to_end);
        n.to_end = best;
      }
  }

  static boolean add_unique(List<Composer.Candidate> results, Set<String> seen,
      Composer.Candidate c)
  {
    if (!seen.add(c.text))
      return false;
    results.add(c);
    return true;
  }

  static Composer.Candidate word_candidate(String reading, Node n)
  {
    String r = reading.substring(n.start, n.end);
    return new Composer.Candidate(n.surface, n.end,
        new String[]{ r, n.surface });
  }

  /** The candidate made of the words of a path. Words that are written as
      they are read are not remembered, they are often particles. */
  static Composer.Candidate path_candidate(String reading, Node n, int k)
  {
    List<Node> nodes = new ArrayList<Node>();
    while (n != null && n.start != n.end)
    {
      nodes.add(n);
      int pk = n.path_prev_k[k];
      n = n.path_prev[k];
      k = pk;
    }
    Collections.reverse(nodes);
    StringBuilder text = new StringBuilder();
    List<String> words = new ArrayList<String>();
    for (Node w : nodes)
    {
      text.append(w.surface);
      String r = reading.substring(w.start, w.end);
      if (w.known && !w.surface.equals(r))
      {
        words.add(r);
        words.add(w.surface);
      }
    }
    return new Composer.Candidate(text.toString(), reading.length(),
        words.toArray(new String[0]));
  }

  /** The nodes of the lattice, by end position. */
  List<List<Node>> build(final String reading)
  {
    final int len = reading.length();
    final List<List<Node>> ends = new ArrayList<List<Node>>(len + 1);
    for (int i = 0; i <= len; i++)
      ends.add(new ArrayList<Node>());
    final byte[] key = new byte[len];
    for (int i = 0; i < len; i++)
      key[i] = (byte)_dict.encode(reading.charAt(i));
    int i = 0;
    while (i < len)
    {
      final int start = i;
      if (key[i] == 0)
      {
        // Characters that can't be in a reading are kept as they are.
        int j = i + 1;
        while (j < len && key[j] == 0)
          j++;
        ends.get(j).add(new Node(i, j, _dict.unknown_id, _dict.unknown_id, 0,
              reading.substring(i, j), false));
        i = j;
        continue;
      }
      // A single character, in case nothing else matches.
      ends.get(i + 1).add(new Node(i, i + 1, _dict.unknown_id,
            _dict.unknown_id, UNKNOWN_COST, reading.substring(i, i + 1),
            false));
      _dict.prefixes(key, i, MAX_WORD_LEN, new JaDictionary.PrefixCallback() {
        public void found(int wlen, int first, int count)
        {
          String r = reading.substring(start, start + wlen);
          List<Node> dst = ends.get(start + wlen);
          int n = Math.min(count, MAX_ENTRIES_PER_READING);
          for (int e = first; e < first + n; e++)
          {
            String s = _dict.entry_surface(e, r);
            dst.add(new Node(start, start + wlen, _dict.entry_left_id(e),
                  _dict.entry_right_id(e),
                  Math.max(_dict.entry_cost(e) - bonus(r, s), 0), s, true));
          }
        }
      });
      add_learned_words(reading, start, ends);
      i++;
    }
    return ends;
  }

  int bonus(String reading, String surface)
  {
    return (_history == null) ? 0 : _history.bonus(reading, surface);
  }

  /** Words chosen by the user that are not in the dictionary, like the
      reading itself in katakana. */
  void add_learned_words(String reading, int start, List<List<Node>> ends)
  {
    if (_history == null)
      return;
    int max = Math.min(reading.length(), start + MAX_WORD_LEN);
    for (int end = start + 1; end <= max; end++)
    {
      String r = reading.substring(start, end);
      List<String> surfaces = _history.surfaces(r);
      if (surfaces == null)
        continue;
      List<Node> dst = ends.get(end);
      for (String s : surfaces)
      {
        if (has_node(dst, start, s))
          continue;
        dst.add(new Node(start, end, _dict.unknown_id, _dict.unknown_id,
              Math.max(LEARNED_COST - bonus(r, s), 0), s, true));
      }
    }
  }

  static boolean has_node(List<Node> nodes, int start, String surface)
  {
    for (Node n : nodes)
      if (n.start == start && n.known && n.surface.equals(surface))
        return true;
    return false;
  }
}
