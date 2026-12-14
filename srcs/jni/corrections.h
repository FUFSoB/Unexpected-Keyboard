/** Spelling corrections on top of libcdict.

    [cdict_distance] counts edits in bytes. Letters outside of ASCII are encoded
    with several bytes, which makes a missing or an extra Cyrillic letter cost
    two edits. This walks the same dictionaries but works on code points, knows
    about swapped letters and gives a lower cost to likely mistakes. */

#include <libcdict.h>
#include <stdint.h>

/** Length of the longest supported query, in code points. */
#define CORRECTIONS_MAX_LENGTH 48

typedef struct
{
  int32_t const *word; /** Code points. */
  int length;
  int32_t const *variants;
  /** For each letters in [word], [n_variants] letters that are nearly
      equivalent (eg. "е" and "ё"). Padded with [0]. */
  int n_variants;
  int32_t const *neighbors;
  /** For each letters in [word], [n_neighbors] letters that are close on the
      keyboard. Padded with [0]. */
  int n_neighbors;
  /** Cost of replacing a letter by each of its [neighbors], depending on
      where the key was touched. [NULL] to use the same cost for all. */
  int32_t const *neighbor_costs;
} corrections_query_t;

typedef struct
{
  int index; /** Word index, after alias resolution. */
  int cost; /** How different the word is from the query. */
} correction_t;

/** Find the words that are the most likely to be what the user meant to type.
    Write up to [count] elements to [dst], best first. Return the number of
    elements written. The query itself is not returned. */
int corrections_find(cdict_t const *dict, corrections_query_t const *query,
    correction_t *dst, int count);
