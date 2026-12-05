package juloo.keyboard2.dict;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import juloo.keyboard2.suggestions.WordSearch;

/** An immutable set of words added by the user. Lookups ignore the case and
    the diacritics, like the dictionaries do. */
public final class PersonalWords
{
  public static final PersonalWords EMPTY =
    new PersonalWords(new ArrayList<String>());

  /** Words indexed by [WordSearch.normalize]. */
  final TreeMap<String, String> _words = new TreeMap<String, String>();

  public PersonalWords(Collection<String> words)
  {
    for (String w : words)
      if (w != null && w.length() > 0)
        _words.put(WordSearch.normalize(w), w);
  }

  /** Returns [null] if the word is not found. [normalized] is the result of
      [WordSearch.normalize]. */
  public String find(String normalized)
  {
    return _words.get(normalized);
  }

  /** Words starting with [normalized] but not equal to it. */
  public List<String> suffixes(String normalized, int count)
  {
    List<String> r = new ArrayList<String>();
    for (Map.Entry<String, String> e :
        _words.tailMap(normalized, false).entrySet())
    {
      if (r.size() >= count || !e.getKey().startsWith(normalized))
        break;
      r.add(e.getValue());
    }
    return r;
  }
}
