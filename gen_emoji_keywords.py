"""Generate the emoji keywords used to suggest emojis from the typed words.

The keywords come from the Unicode CLDR annotations: every emoji has several
keywords in each language, for example "sleep", "zzz" and "tired" for 😴.

Usage: python gen_emoji_keywords.py <output dir>

The output directory receives one file per language, '<cldr locale>.txt', with
a line per keyword: the keyword, a tab and the emojis separated by spaces, the
most relevant first. 'index.txt' maps the name of each dictionary, as in
res/values/dictionaries.xml, to the file to use. The CLDR license is written
to 'LICENSE.txt'.
"""

import os
import re
import sys
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET

CLDR_TAG = 'release-48'
CLDR_URL = f'https://raw.githubusercontent.com/unicode-org/cldr/{CLDR_TAG}'
CACHE_DIR = os.path.join('build', 'cldr-annotations', CLDR_TAG)
EMOJIS_PATH = 'res/raw/emojis.txt'
DICTIONARIES_PATH = 'res/values/dictionaries.xml'

# Dictionaries whose name doesn't give the CLDR locale by dropping the region.
LOCALE_OVERRIDES = {
    'iw': 'he',
    'hi_ZZ': 'hi_Latn',
    'sr_ZZ': 'sr_Latn',
    'fa_IR': 'fa',
    'hy_east': 'hy',
    'gom': 'kok',
    'nb': 'no',
    'tl': 'fil',
}

# Keep the files small: keywords shared by many emojis, like "face", are not
# useful past the first ones.
MAX_EMOJIS_PER_KEYWORD = 16
# Shorter words are not completed into emojis by the keyboard.
MIN_KEYWORD_LENGTH = 3

# Skin tone modifiers, the variants are not suggested.
SKIN_TONES = set(range(0x1F3FB, 0x1F400))

WORD_SEP = re.compile(r'[\s,.:;!?"“”„«»()\[\]/]+')


def fetch(path):
    """Download a file from the CLDR repository, cached. Returns [None] if it
    doesn't exist."""
    dst = os.path.join(CACHE_DIR, path)
    missing = dst + '.missing'
    if os.path.exists(dst):
        return open(dst, encoding='utf-8').read()
    if os.path.exists(missing):
        return None
    os.makedirs(os.path.dirname(dst), exist_ok=True)
    try:
        with urllib.request.urlopen(f'{CLDR_URL}/{path}') as r:
            data = r.read().decode('utf-8')
    except urllib.error.HTTPError as e:
        if e.code != 404:
            raise
        open(missing, 'w').close()
        return None
    with open(dst, 'w', encoding='utf-8') as f:
        f.write(data)
    return data


def load_emojis():
    """The emojis of the emoji pane, by their form without variation
    selectors, in the order of the pane."""
    emojis = {}
    for line in open(EMOJIS_PATH, encoding='utf-8'):
        e = line.rstrip('\n')
        if not e or e[0].isdigit():
            continue
        emojis.setdefault(strip_vs(e), (len(emojis), e))
    return emojis


def strip_vs(s):
    return s.replace('️', '').replace('︎', '')


def dictionary_locales():
    root = ET.parse(DICTIONARIES_PATH).getroot()
    for arr in root.findall('string-array'):
        if arr.get('name') == 'dictionaries_locale':
            return [it.text.strip() for it in arr.findall('item')]
    raise Exception('dictionaries_locale not found')


def cldr_locale(dict_name):
    if dict_name in LOCALE_OVERRIDES:
        return LOCALE_OVERRIDES[dict_name]
    return dict_name.split('_')[0]


def words(text):
    for w in WORD_SEP.split(text.lower()):
        w = w.strip("'’-")
        if len(w) >= MIN_KEYWORD_LENGTH:
            yield w


def parse_annotations(data, emojis, keywords, names):
    """Add the keywords of each emoji to [keywords], a dict from emoji to set of
    words, and the words of their names to [names]."""
    root = ET.fromstring(data)
    for a in root.iter('annotation'):
        cp = strip_vs(a.get('cp'))
        if cp not in emojis or any(ord(c) in SKIN_TONES for c in cp):
            continue
        if a.text is None or a.text.strip() == '↑↑↑':
            continue
        if a.get('type') == 'tts':
            ws = set(words(a.text))
            names.setdefault(cp, set()).update(ws)
        else:
            ws = set()
            for k in a.text.split('|'):
                ws.update(words(k))
        keywords.setdefault(cp, set()).update(ws)


def gen_locale(locale, emojis):
    """Returns the lines of the file or [None] if CLDR has no annotations."""
    keywords = {}
    names = {}
    found = False
    for d in ('annotations', 'annotationsDerived'):
        data = fetch(f'common/{d}/{locale}.xml')
        if data is not None:
            parse_annotations(data, emojis, keywords, names)
            found = found or d == 'annotations'
    if not found:
        return None
    by_keyword = {}
    for e, ws in keywords.items():
        for w in ws:
            by_keyword.setdefault(w, []).append(e)
    lines = []
    for w in sorted(by_keyword):
        # The emoji named after the word first, then in the order of the
        # emoji pane, which puts the common ones first.
        es = sorted(by_keyword[w],
                    key=lambda e: (names.get(e) != {w}, emojis[e][0]))
        es = es[:MAX_EMOJIS_PER_KEYWORD]
        lines.append(w + '\t' + ' '.join(emojis[e][1] for e in es))
    return lines


def main():
    out_dir = sys.argv[1]
    os.makedirs(out_dir, exist_ok=True)
    emojis = load_emojis()
    generated = {}
    index = []
    for dict_name in dictionary_locales():
        locale = cldr_locale(dict_name)
        if locale not in generated:
            lines = gen_locale(locale, emojis)
            generated[locale] = lines is not None
            if lines is not None:
                with open(os.path.join(out_dir, f'{locale}.txt'), 'w',
                          encoding='utf-8') as f:
                    f.write('\n'.join(lines) + '\n')
        if generated[locale]:
            index.append(f'{dict_name} {locale}')
        else:
            print(f'No emoji keywords for {dict_name}')
    with open(os.path.join(out_dir, 'index.txt'), 'w', encoding='utf-8') as f:
        f.write('\n'.join(index) + '\n')
    license_text = fetch('LICENSE')
    with open(os.path.join(out_dir, 'LICENSE.txt'), 'w', encoding='utf-8') as f:
        f.write('Emoji keywords from the Unicode CLDR annotations, '
                + CLDR_TAG + '.\n\n' + license_text)
    print(f'Generated emoji keywords for {len(index)} dictionaries')


main()
