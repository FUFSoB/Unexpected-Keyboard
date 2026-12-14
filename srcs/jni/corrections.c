#include "corrections.h"
#include <jni.h>
#include <libcdict_format.h>
#include <stdbool.h>
#include <string.h>

/** ************************************************************************
    Costs
    ************************************************************************ */

/** A letter and its variants, eg. "е" and "ё". */
#define COST_VARIANT 5
/** Key next to the intended one or similar sounding letter. */
#define COST_NEIGHBOR 60
#define COST_SUBSTITUTE 95
/** A letter was typed once instead of twice and the opposite. */
#define COST_DOUBLE 50
/** Letter missing from the query. */
#define COST_MISSING 75
/** Apostrophe or hyphen missing from the query, they are often omitted. */
#define COST_MISSING_PUNCT 5
/** Extra letter in the query. */
#define COST_EXTRA 80
#define COST_SWAP 55
/** Added to the costs above for the first letter, which is rarely wrong. */
#define COST_FIRST_LETTER 40
/** How much the frequency of a word, between 0 and 15, weights against the
    costs above. */
#define FREQ_WEIGHT 10

static int is_word_punct(int32_t cp)
{
  return cp == '\'' || cp == 0x2019 || cp == '-';
}

/** Highest total cost depending on the length of the query. */
static int max_cost(int length)
{
  if (length < 3) return COST_VARIANT * 2;
  if (length < 5) return 100;
  if (length < 7) return 160;
  return 195;
}

/** ************************************************************************
    Trie cursor
    ************************************************************************ */

/** A position in the trie. */
typedef struct
{
  void const *node;
  int offset; /** Number of bytes consumed in the current PREFIX node. */
  int index; /** Number of words before this position. */
  bool final; /** Whether a word ends here. Its index is [index]. */
} cursor_t;

static inline int decode_int24(uint8_t const *ar)
{
  return (int)(int8_t)ar[0] * 0x10000 + ((ar[1] << 8) | ar[2]);
}

static inline cursor_t cursor_enter(void const *parent, int ptr, int index)
{
  return (cursor_t){ .node = PTR_NODE(ptr, parent), .offset = 0,
    .index = index, .final = PTR_IS_FINAL(ptr) };
}

/** Number of bytes that can follow. */
static inline int cursor_length(cursor_t const *c)
{
  if (NODE_KIND(c->node) == PREFIX)
    return 1;
  return ((branches_t const*)c->node)->length;
}

/** Follow the [i]th transition. Returns the corresponding byte. */
static inline uint8_t cursor_child(cursor_t const *c, int i, cursor_t *dst)
{
  int index = c->index + (c->final ? 1 : 0);
  if (NODE_KIND(c->node) == PREFIX)
  {
    prefix_t const *p = c->node;
    if (c->offset + 1 == PREFIX_LENGTH(p))
      *dst = cursor_enter(p, decode_int24(p->next_ptr), index);
    else
      *dst = (cursor_t){ .node = p, .offset = c->offset + 1, .index = index,
        .final = false };
    return p->prefix[c->offset];
  }
  branches_t const *b = c->node;
  *dst = cursor_enter(b, branch(b, i), index + branch_number(b, i));
  return b->labels[i];
}

/** Follow the transitions for the code point [cp]. */
static bool cursor_step(cursor_t c, int32_t cp, cursor_t *dst)
{
  uint8_t bytes[4];
  int n;
  if (cp < 0x80)
  { bytes[0] = cp; n = 1; }
  else if (cp < 0x800)
  { bytes[0] = 0xC0 | (cp >> 6); n = 2; }
  else if (cp < 0x10000)
  { bytes[0] = 0xE0 | (cp >> 12); n = 3; }
  else
  { bytes[0] = 0xF0 | (cp >> 18); n = 4; }
  for (int i = 1; i < n; i++)
    bytes[i] = 0x80 | ((cp >> (6 * (n - 1 - i))) & 0x3F);
  for (int i = 0; i < n; i++)
  {
    int len = cursor_length(&c);
    cursor_t next;
    int j = 0;
    while (j < len && cursor_child(&c, j, &next) != bytes[i])
      j++;
    if (j == len)
      return false;
    c = next;
  }
  *dst = c;
  return true;
}

/** ************************************************************************
    Results
    ************************************************************************ */

typedef struct
{
  cdict_t const *dict;
  corrections_query_t const *q;
  int max_cost;
  correction_t *dst; /** Sorted, best first. */
  int *scores; /** Score for each elements of [dst]. */
  int length;
  int count;
  /** Cost of replacing each letter of the query by the cheapest of its
      neighbors, see [neighbor_costs]. */
  int min_neighbor[CORRECTIONS_MAX_LENGTH];
} search_t;

/** Index of the word that the word at [index] is an alias to. */
static int resolve_alias(cdict_t const *dict, int index)
{
  if (dict->aliases_length == 0)
    return index;
  char word[256];
  int len = cdict_word(dict, index, word, sizeof(word));
  cdict_result_t r;
  cdict_find(dict, word, len, &r);
  return r.found ? r.index : index;
}

static void add_result(search_t *s, int index, int cost)
{
  if (cost == 0)
    return; // The query itself
  index = resolve_alias(s->dict, index);
  int score = cdict_freq(s->dict, index) * FREQ_WEIGHT - cost;
  // Find the position of the new element and whether it is already present.
  int pos = 0;
  while (pos < s->length && s->scores[pos] >= score)
  {
    if (s->dst[pos].index == index)
      return;
    pos++;
  }
  int end = pos;
  while (end < s->length && s->dst[end].index != index)
    end++;
  if (end == s->length)
  {
    if (pos >= s->count)
      return;
    if (s->length < s->count)
      s->length++;
    else
      end--;
  }
  memmove(&s->dst[pos + 1], &s->dst[pos], (end - pos) * sizeof(*s->dst));
  memmove(&s->scores[pos + 1], &s->scores[pos], (end - pos) * sizeof(int));
  s->dst[pos] = (correction_t){ .index = index, .cost = cost };
  s->scores[pos] = score;
}

/** ************************************************************************
    Search
    ************************************************************************ */

static void search(search_t *s, cursor_t const *c, int i, int cost);

/** Cost of replacing the letter [i] of the query by its neighbor [j]. */
static int neighbor_cost(corrections_query_t const *q, int i, int j)
{
  int c = (q->neighbor_costs == NULL) ? COST_NEIGHBOR
    : q->neighbor_costs[i * q->n_neighbors + j];
  return c + (i == 0 ? COST_FIRST_LETTER : 0);
}

static int substitution_cost(search_t const *s, int i, int32_t cp)
{
  corrections_query_t const *q = s->q;
  for (int j = 0; j < q->n_variants; j++)
    if (q->variants[i * q->n_variants + j] == cp)
      return COST_VARIANT;
  int cost = COST_SUBSTITUTE + (i == 0 ? COST_FIRST_LETTER : 0);
  int32_t const *n = q->neighbors + i * q->n_neighbors;
  for (int j = 0; j < q->n_neighbors; j++)
    if (n[j] == cp && neighbor_cost(q, i, j) < cost)
      cost = neighbor_cost(q, i, j);
  return cost;
}

/** The letter [cp] can be found at the current position, leading to [c]. */
static void search_letter(search_t *s, cursor_t const *c, int32_t cp, int i,
    int cost)
{
  corrections_query_t const *q = s->q;
  int first = (i == 0) ? COST_FIRST_LETTER : 0;
  if (i < q->length)
  {
    if (cp == q->word[i])
      search(s, c, i + 1, cost);
    else
    {
      int sub = cost + substitution_cost(s, i, cp);
      if (sub <= s->max_cost)
        search(s, c, i + 1, sub);
      // Two letters are swapped
      int swap = cost + COST_SWAP + first;
      cursor_t next;
      if (swap <= s->max_cost && i + 1 < q->length && cp == q->word[i + 1]
          && cursor_step(*c, q->word[i], &next))
        search(s, &next, i + 2, swap);
    }
  }
  // Inserting before or after a same letter is equivalent, do only the latter.
  int missing = cost + first
    + ((i > 0 && is_word_punct(cp)) ? COST_MISSING_PUNCT
        : (i > 0 && cp == q->word[i - 1]) ? COST_DOUBLE : COST_MISSING);
  if (missing <= s->max_cost && (i == q->length || cp != q->word[i]))
    search(s, c, i, missing);
}

/** Call [search_letter] for every letters that can follow [c]. [cp] contains
    the bits decoded so far, [remaining] is the number of bytes that are
    expected to complete the code point. */
static void search_letters(search_t *s, cursor_t const *c, int32_t cp,
    int remaining, int i, int cost)
{
  int len = cursor_length(c);
  for (int j = 0; j < len; j++)
  {
    cursor_t next;
    uint8_t b = cursor_child(c, j, &next);
    int32_t next_cp;
    int next_remaining;
    if (remaining > 0)
    { next_cp = (cp << 6) | (b & 0x3F); next_remaining = remaining - 1; }
    else if (b < 0x80) { next_cp = b; next_remaining = 0; }
    else if (b < 0xE0) { next_cp = b & 0x1F; next_remaining = 1; }
    else if (b < 0xF0) { next_cp = b & 0x0F; next_remaining = 2; }
    else { next_cp = b & 0x07; next_remaining = 3; }
    if (next_remaining > 0)
      search_letters(s, &next, next_cp, next_remaining, i, cost);
    else
      search_letter(s, &next, next_cp, i, cost);
  }
}

/** Replace the letter [i] by its neighbors that are within the limit. */
static void search_cheap_neighbors(search_t *s, cursor_t const *c, int i,
    int cost)
{
  corrections_query_t const *q = s->q;
  int32_t const *n = q->neighbors + i * q->n_neighbors;
  for (int j = 0; j < q->n_neighbors; j++)
  {
    int sub = cost + neighbor_cost(q, i, j);
    cursor_t next;
    // The letter itself and its variants are tried by [search].
    if (n[j] == 0 || sub > s->max_cost || n[j] == q->word[i]
        || substitution_cost(s, i, n[j]) < neighbor_cost(q, i, j))
      continue;
    if (cursor_step(*c, n[j], &next))
      search(s, &next, i + 1, sub);
  }
}

/** Match the query starting from the letter [i] with the words under [c]. */
static void search(search_t *s, cursor_t const *c, int i, int cost)
{
  corrections_query_t const *q = s->q;
  if (i == q->length && c->final)
    add_result(s, c->index, cost);
  // Only try the edits that might be within the limit.
  if (cost + COST_DOUBLE <= s->max_cost)
  {
    if (i < q->length)
    {
      int extra = cost + (i == 0 ? COST_FIRST_LETTER : 0)
        + ((i > 0 && q->word[i] == q->word[i - 1]) ? COST_DOUBLE : COST_EXTRA);
      if (extra <= s->max_cost)
        search(s, c, i + 1, extra);
    }
    search_letters(s, c, 0, 0, i, cost);
  }
  else if (i < q->length)
  {
    cursor_t next;
    if (cursor_step(*c, q->word[i], &next))
      search(s, &next, i + 1, cost);
    for (int j = 0; j < q->n_variants; j++)
    {
      int32_t variant = q->variants[i * q->n_variants + j];
      if (variant != 0 && cost + COST_VARIANT <= s->max_cost
          && cursor_step(*c, variant, &next))
        search(s, &next, i + 1, cost + COST_VARIANT);
    }
    // A neighbor that was nearly touched can be cheaper than [COST_DOUBLE],
    // see [neighbor_costs].
    if (cost + s->min_neighbor[i] <= s->max_cost)
      search_cheap_neighbors(s, c, i, cost);
  }
}

int corrections_find(cdict_t const *dict, corrections_query_t const *query,
    correction_t *dst, int count)
{
  if (query->length <= 0 || query->length > CORRECTIONS_MAX_LENGTH
      || count <= 0)
    return 0;
  int scores[count];
  search_t s = {
    .dict = dict, .q = query, .max_cost = max_cost(query->length),
    .dst = dst, .scores = scores, .length = 0, .count = count
  };
  for (int i = 0; i < query->length; i++)
  {
    s.min_neighbor[i] = COST_SUBSTITUTE + COST_FIRST_LETTER;
    for (int j = 0; j < query->n_neighbors; j++)
      if (query->neighbors[i * query->n_neighbors + j] != 0
          && neighbor_cost(query, i, j) < s.min_neighbor[i])
        s.min_neighbor[i] = neighbor_cost(query, i, j);
  }
  cursor_t root = cursor_enter(dict->root_node, 0, 0);
  search(&s, &root, 0, 0);
  return s.length;
}

/** ************************************************************************
    Java bindings
    ************************************************************************ */

#define MAX_COUNT 16

JNIEXPORT jint JNICALL
Java_juloo_keyboard2_suggestions_Corrections_find_1native(JNIEnv *env,
    jclass cls, jobject jdict, jintArray jword, jintArray jvariants,
    jint n_variants, jintArray jneighbors, jintArray jneighbor_costs,
    jint n_neighbors, jintArray jdst)
{
  (void)cls;
  // This must be kept consistent with the [_ptr] field in [Cdict.java].
  jfieldID ptr_id =
    (*env)->GetFieldID(env, (*env)->GetObjectClass(env, jdict), "_ptr", "J");
  if (ptr_id == NULL)
    return 0; // Throws
  cdict_t const *dict =
    (cdict_t const*)(intptr_t)(*env)->GetLongField(env, jdict, ptr_id);
  int length = (*env)->GetArrayLength(env, jword);
  int count = (*env)->GetArrayLength(env, jdst) / 2;
  if (length > CORRECTIONS_MAX_LENGTH || count > MAX_COUNT
      || (*env)->GetArrayLength(env, jvariants) != length * n_variants
      || (*env)->GetArrayLength(env, jneighbors) != length * n_neighbors
      || (*env)->GetArrayLength(env, jneighbor_costs) != length * n_neighbors)
    return 0;
  jint *word = (*env)->GetIntArrayElements(env, jword, NULL);
  jint *variants = (*env)->GetIntArrayElements(env, jvariants, NULL);
  jint *neighbors = (*env)->GetIntArrayElements(env, jneighbors, NULL);
  jint *neighbor_costs =
    (*env)->GetIntArrayElements(env, jneighbor_costs, NULL);
  int n = 0;
  correction_t results[MAX_COUNT];
  if (word != NULL && variants != NULL && neighbors != NULL
      && neighbor_costs != NULL)
  {
    corrections_query_t q = {
      .word = word, .length = length,
      .variants = variants, .n_variants = n_variants,
      .neighbors = neighbors, .n_neighbors = n_neighbors,
      .neighbor_costs = neighbor_costs
    };
    n = corrections_find(dict, &q, results, count);
  }
  if (word != NULL)
    (*env)->ReleaseIntArrayElements(env, jword, word, JNI_ABORT);
  if (variants != NULL)
    (*env)->ReleaseIntArrayElements(env, jvariants, variants, JNI_ABORT);
  if (neighbors != NULL)
    (*env)->ReleaseIntArrayElements(env, jneighbors, neighbors, JNI_ABORT);
  if (neighbor_costs != NULL)
    (*env)->ReleaseIntArrayElements(env, jneighbor_costs, neighbor_costs,
        JNI_ABORT);
  for (int i = 0; i < n; i++)
  {
    jint r[2] = { results[i].index, results[i].cost };
    (*env)->SetIntArrayRegion(env, jdst, i * 2, 2, r);
  }
  return n;
}
