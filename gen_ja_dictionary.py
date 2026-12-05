#!/usr/bin/env python
"""
Generates the dictionary used for Japanese kana to kanji conversion from the
open source dictionary of Mozc:
  https://github.com/google/mozc/tree/master/src/data/dictionary_oss

Usage: gen_ja_dictionary.py <dictionary_oss dir> <output file>
  [--max-cost N] [--max-reading-length N]

The dictionary_oss directory must contain 'dictionary0*.txt' and
'connection_single_column.txt'. The license of the data is in its README.txt,
which must be distributed with the generated file.

Format of the output, read by 'srcs/juloo.keyboard2/ja/JaDictionary.java'.
Integers are big endian. Costs are divided by COST_SCALE to fit in a byte.

  header:
    magic "UKJA", u16 version, u16 n_chars, u16 n_ids, u16 unknown_id,
    u16 n_pos, u16 block_size, u32 n_readings, u32 n_blocks, u32 n_entries,
    u32 n_exceptions, u32 stream_length, u32 pool_length
  chars: u16[n_chars]
    The characters of the readings. A reading is stored as one byte per
    character, the index of the character in this table plus one.
  pos: n_pos * { u16 left_id, u16 right_id }
  Connection costs between a word with right id 'r' and a following word with
  left id 'l', entry 'i = r * n_ids + l' of the matrix:
    modes: u8[n_ids]
      The most common cost of each row.
    bits: u64[n_words]
      Bit 'i % 64' of word 'i / 64' is set when the cost is not the mode.
    rank: u32[n_words]
      Number of bits set in the previous words.
    exceptions: u8[n_exceptions]
      Costs that are not the mode, indexed by the number of bits set before.
  blocks: n_blocks * { u32 stream_offset, u32 first_entry }
    Readings are sorted and grouped by 'block_size'.
  stream: u8[stream_length]
    For each reading: u8 prefix length shared with the previous reading of the
    block, u8 suffix length, the suffix, the number of entries as a varint.
  entries: n_entries * { u16 pos, u8 cost, u32 surface }
    Sorted by cost for each reading. The 2 high bits of 'surface' are its
    kind: 1 for the reading itself, 2 for the reading in katakana, 0 for a
    string in the pool. For kind 0, the next 4 bits are the number of
    characters at the end of the reading that follow the string, the
    remaining 26 bits are its offset in the pool.
  pool: u16[pool_length]
    Strings as a length followed by UTF-16 characters.
"""

import sys, glob, os, struct, argparse, collections

VERSION = 1
COST_SCALE = 64
MAX_CHARS = 255
BLOCK_SIZE = 16
# Part of speech for words that are not in the dictionary: "名詞,一般".
UNKNOWN_ID = 1851

SURFACE_POOL = 0
SURFACE_READING = 1
SURFACE_KATAKANA = 2
MAX_SUFFIX = 15

def katakana(s):
    return "".join(chr(ord(c) + 0x60) if "ぁ" <= c <= "ゖ" else c for c in s)

def quantize(cost):
    return min(255, (cost + COST_SCALE // 2) // COST_SCALE)

def read_entries(d, max_cost, max_len):
    entries = []
    for f in sorted(glob.glob(os.path.join(d, "dictionary0*.txt"))):
        with open(f, encoding="utf-8") as inp:
            for line in inp:
                fields = line.rstrip("\n").split("\t")
                if len(fields) < 5:
                    continue
                reading, lid, rid, cost, surface = fields[:5]
                cost = int(cost)
                if cost > max_cost or len(reading) > max_len or not reading:
                    continue
                entries.append((reading, int(lid), int(rid), cost, surface))
    return entries

def read_matrix(d):
    with open(os.path.join(d, "connection_single_column.txt")) as inp:
        n = int(inp.readline())
        m = bytearray(n * n)
        i = -1
        for i, line in enumerate(inp):
            m[i] = quantize(int(line))
    assert i + 1 == n * n
    return n, m

def encode_matrix(n, m):
    modes = bytearray(n)
    n_words = (n * n + 63) // 64
    bits = [0] * n_words
    exceptions = bytearray()
    for r in range(n):
        row = m[r * n:(r + 1) * n]
        mode = collections.Counter(row).most_common(1)[0][0]
        modes[r] = mode
        for l in range(n):
            if row[l] != mode:
                i = r * n + l
                bits[i // 64] |= 1 << (i % 64)
                exceptions.append(row[l])
    rank = []
    total = 0
    for w in bits:
        rank.append(total)
        total += bin(w).count("1")
    out = bytes(modes) + struct.pack(">%dQ" % n_words, *bits) \
        + struct.pack(">%dI" % n_words, *rank) + bytes(exceptions)
    return len(exceptions), out

def char_table(entries):
    count = collections.Counter()
    for e in entries:
        count.update(e[0])
    chars = [c for c, _ in count.most_common() if ord(c) <= 0xFFFF]
    return sorted(chars[:MAX_CHARS])

def varint(n):
    b = bytearray()
    while n >= 0x80:
        b.append((n & 0x7F) | 0x80)
        n >>= 7
    b.append(n)
    return bytes(b)

def common_prefix(a, b):
    n = 0
    while n < len(a) and n < len(b) and a[n] == b[n]:
        n += 1
    return n

def common_suffix(a, b):
    n = 0
    while n < len(a) and n < len(b) and a[-1 - n] == b[-1 - n]:
        n += 1
    return n

class Pool:
    def __init__(self):
        self.units = []
        self.index = {}

    def add(self, s):
        if s not in self.index:
            self.index[s] = len(self.units)
            b = s.encode("utf-16-be")
            self.units.append(len(b) // 2)
            self.units.extend(struct.unpack(">%dH" % (len(b) // 2), b))
        return self.index[s]

    def surface_ref(self, reading, surface):
        if surface == reading:
            return SURFACE_READING << 30
        if surface == katakana(reading):
            return SURFACE_KATAKANA << 30
        # The kana at the end of the surface are often the same as in the
        # reading, the beginning is shared by the forms of a word.
        suffix = min(common_suffix(reading, surface), MAX_SUFFIX,
                len(surface) - 1)
        offset = self.add(surface[:len(surface) - suffix])
        assert offset < (1 << 26)
        return (suffix << 26) | offset

def main():
    p = argparse.ArgumentParser()
    p.add_argument("mozc_dir")
    p.add_argument("output")
    p.add_argument("--max-cost", type=int, default=10000)
    p.add_argument("--max-reading-length", type=int, default=16)
    args = p.parse_args()
    entries = read_entries(args.mozc_dir, args.max_cost,
            args.max_reading_length)
    chars = char_table(entries)
    code = {c: i + 1 for i, c in enumerate(chars)}
    by_reading = collections.defaultdict(dict)
    for reading, lid, rid, cost, surface in entries:
        if any(c not in code for c in reading):
            continue
        key = (lid, rid, surface)
        prev = by_reading[reading].get(key)
        if prev is None or cost < prev:
            by_reading[reading][key] = cost
    n_ids, matrix = read_matrix(args.mozc_dir)
    n_exceptions, matrix_bytes = encode_matrix(n_ids, matrix)
    encoded = sorted((bytes(code[c] for c in r), r) for r in by_reading)
    pos_index = {}
    pool = Pool()
    blocks = []
    stream = bytearray()
    entry_bytes = bytearray()
    n_entries = 0
    prev = b""
    for i, (enc, reading) in enumerate(encoded):
        if i % BLOCK_SIZE == 0:
            blocks.append((len(stream), n_entries))
            prev = b""
        shared = min(common_prefix(prev, enc), 255)
        suffix = enc[shared:]
        es = sorted(by_reading[reading].items(), key=lambda kv: kv[1])
        stream += bytes([shared, len(suffix)]) + suffix + varint(len(es))
        prev = enc
        for (lid, rid, surface), cost in es:
            pos = pos_index.setdefault((lid, rid), len(pos_index))
            entry_bytes += struct.pack(">HBI", pos, quantize(cost),
                    pool.surface_ref(reading, surface))
            n_entries += 1
    pos_table = sorted(pos_index.items(), key=lambda kv: kv[1])
    assert len(pos_table) < 0x10000
    with open(args.output, "wb") as out:
        out.write(b"UKJA")
        out.write(struct.pack(">HHHHHHIIIIII", VERSION, len(chars), n_ids,
            UNKNOWN_ID, len(pos_table), BLOCK_SIZE, len(encoded), len(blocks),
            n_entries, n_exceptions, len(stream), len(pool.units)))
        out.write(struct.pack(">%dH" % len(chars), *(ord(c) for c in chars)))
        for (lid, rid), _ in pos_table:
            out.write(struct.pack(">HH", lid, rid))
        out.write(matrix_bytes)
        for off, first in blocks:
            out.write(struct.pack(">II", off, first))
        out.write(stream)
        out.write(entry_bytes)
        out.write(struct.pack(">%dH" % len(pool.units), *pool.units))
    print("%d readings, %d entries, %d pos, %d chars, pool %d, %d bytes" % (
        len(encoded), n_entries, len(pos_table), len(chars), len(pool.units),
        os.path.getsize(args.output)), file=sys.stderr)

main()
