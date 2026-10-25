#!/usr/bin/env python3
"""Builds the full-Bible files the app downloads (served by BibleController).

Reads the six public-domain translations from github.com/midvash/bible-data at a pinned commit and writes
src/main/resources/bible/<id>.json.gz (one whole Bible per translation) and translations.json (the list).

    python3 scripts/bible/build_bible.py            # download the source files and build
    python3 scripts/bible/build_bible.py --src DIR  # use <DIR>/<id>.json files downloaded before

Each book has the same chapter/verse shape as the psalm files bundled in the app (assets/bible/*_psalms.json),
plus `name` and `abbreviation`, the book's name and short name (for the app's book grid) in the translation's
language. Verse numbers are kept as in the source: some are missing on purpose (WEB leaves out textually doubtful
verses) and three are empty in every digital Károli (John 21:1, Acts 12:6, Acts 15:18); the build lists them and
the app shows the gaps.

Verse numbering is labelled per chapter: a chapter numbered unlike KJV has `"numbering": "<label>"`, all others are
"kjv". Two translations' verse numbers mean the same verses in a chapter when its labels are equal (parallel reading
lines them up, a highlight made in one can be shown in the other). Labels: "heb" for the psalms whose title is
counted as verse 1 (Károli and Norsk 1930; KJV, WEB, Luther and Elberfelder put the title into verse 1; Norsk keeps
KJV's verse count there by running the last verses together, nothing is lost), "kar" for Károli's other chapters
numbered unlike KJV, and the chapters in OWN_NUMBERING. Any other chapter whose verse numbers are not a subset of
KJV's stops the build, so a new translation's differences have to be looked at and labelled.

Only the Python standard library is needed. The output is reproducible (no timestamps in the gzip header), so
an unchanged source gives unchanged files and the app does not download them again.
"""
import argparse
import gzip
import hashlib
import json
import pathlib
import sys
import urllib.request

SOURCE_REPO = "midvash/bible-data"
SOURCE_COMMIT = "d9fe1779447717bbfcb578e505b893125cad581c"

OUT_DIR = pathlib.Path(__file__).resolve().parents[2] / "src/main/resources/bible"

# id (= source slug, = the app's BibleTranslation.id), source language folder, the app's short name, and whether a
# psalm's title is its verse 1
TRANSLATIONS = [
    {"id": "kar", "lang": "hu", "shortName": "Károli", "psalmTitleIsVerse": True},
    {"id": "web", "lang": "en", "shortName": "WEB", "psalmTitleIsVerse": False},
    {"id": "kjv", "lang": "en", "shortName": "KJV", "psalmTitleIsVerse": False},
    {"id": "luth1912", "lang": "de", "shortName": "Luther", "psalmTitleIsVerse": False},
    {"id": "elb1905", "lang": "de", "shortName": "Elberfelder", "psalmTitleIsVerse": False},
    {"id": "nb1930", "lang": "nb", "shortName": "Norsk", "psalmTitleIsVerse": True},
]

# Chapters a translation numbers in its own way (label = the translation): Norsk 1930 divides Dan 10 into 20 verses,
# not 21; WEB puts the closing doxology (KJV Rom 16:25-27) after Rom 14:23 as 14:24-26.
OWN_NUMBERING = {("nb1930", "Dan", 10), ("web", "Rom", 14)}

# Verses missing from the source text (not a numbering difference): empty in every digital Károli found.
MISSING_VERSES = {("kar", "John", 21): {1}, ("kar", "Acts", 12): {6}, ("kar", "Acts", 15): {18}}

# Text fixes for glitches in the source: wrong character encoding, footnote markers without footnotes,
# non-breaking spaces before closing quotes, a backtick used as an apostrophe.
TEXT_FIXES = {
    "kar": [("`", "’")],
    "web": [(" ", " ")],
    "nb1930": [("Ã¦", "æ"), ("Ã¸", "ø"), ("Ã¥", "å"), ("*", ""), ("¦", ""), ("¸", "")],
}

# Book names in the order of bookId 1..66, in the translation's language (English names come from the source)
BOOK_NAMES = {
    "hu": [
        "1 Mózes", "2 Mózes", "3 Mózes", "4 Mózes", "5 Mózes", "Józsué", "Bírák", "Ruth", "1 Sámuel", "2 Sámuel",
        "1 Királyok", "2 Királyok", "1 Krónika", "2 Krónika", "Ezsdrás", "Nehémiás", "Eszter", "Jób", "Zsoltárok",
        "Példabeszédek", "Prédikátor", "Énekek éneke", "Ézsaiás", "Jeremiás", "Jeremiás siralmai", "Ezékiel",
        "Dániel", "Hóseás", "Jóel", "Ámósz", "Abdiás", "Jónás", "Mikeás", "Náhum", "Habakuk", "Sofóniás", "Aggeus",
        "Zakariás", "Malakiás",
        "Máté", "Márk", "Lukács", "János", "Apostolok cselekedetei", "Róma", "1 Korinthus", "2 Korinthus", "Galata",
        "Efézus", "Filippi", "Kolossé", "1 Thesszalonika", "2 Thesszalonika", "1 Timóteus", "2 Timóteus", "Titusz",
        "Filemon", "Zsidók", "Jakab", "1 Péter", "2 Péter", "1 János", "2 János", "3 János", "Júdás", "Jelenések",
    ],
    "de": [
        "1. Mose", "2. Mose", "3. Mose", "4. Mose", "5. Mose", "Josua", "Richter", "Rut", "1. Samuel", "2. Samuel",
        "1. Könige", "2. Könige", "1. Chronik", "2. Chronik", "Esra", "Nehemia", "Ester", "Hiob", "Psalmen",
        "Sprüche", "Prediger", "Hoheslied", "Jesaja", "Jeremia", "Klagelieder", "Hesekiel", "Daniel", "Hosea",
        "Joel", "Amos", "Obadja", "Jona", "Micha", "Nahum", "Habakuk", "Zefanja", "Haggai", "Sacharja", "Maleachi",
        "Matthäus", "Markus", "Lukas", "Johannes", "Apostelgeschichte", "Römer", "1. Korinther", "2. Korinther",
        "Galater", "Epheser", "Philipper", "Kolosser", "1. Thessalonicher", "2. Thessalonicher", "1. Timotheus",
        "2. Timotheus", "Titus", "Philemon", "Hebräer", "Jakobus", "1. Petrus", "2. Petrus", "1. Johannes",
        "2. Johannes", "3. Johannes", "Judas", "Offenbarung",
    ],
    "nb": [
        "1. Mosebok", "2. Mosebok", "3. Mosebok", "4. Mosebok", "5. Mosebok", "Josva", "Dommerne", "Rut",
        "1. Samuelsbok", "2. Samuelsbok", "1. Kongebok", "2. Kongebok", "1. Krønikebok", "2. Krønikebok", "Esra",
        "Nehemja", "Ester", "Job", "Salmene", "Ordspråkene", "Forkynneren", "Høysangen", "Jesaja", "Jeremia",
        "Klagesangene", "Esekiel", "Daniel", "Hosea", "Joel", "Amos", "Obadja", "Jona", "Mika", "Nahum", "Habakkuk",
        "Sefanja", "Haggai", "Sakarja", "Malaki",
        "Matteus", "Markus", "Lukas", "Johannes", "Apostlenes gjerninger", "Romerne", "1. Korinter", "2. Korinter",
        "Galaterne", "Efeserne", "Filipperne", "Kolosserne", "1. Tessaloniker", "2. Tessaloniker", "1. Timoteus",
        "2. Timoteus", "Titus", "Filemon", "Hebreerne", "Jakob", "1. Peter", "2. Peter", "1. Johannes",
        "2. Johannes", "3. Johannes", "Judas", "Åpenbaringen",
    ],
}

# Short book names for the app's book grid, same order, in the translation's language
BOOK_ABBREVIATIONS = {
    "hu": [
        "1Móz", "2Móz", "3Móz", "4Móz", "5Móz", "Józs", "Bír", "Ruth", "1Sám", "2Sám", "1Kir", "2Kir", "1Krón",
        "2Krón", "Ezsd", "Neh", "Eszt", "Jób", "Zsolt", "Péld", "Préd", "Én", "Ézs", "Jer", "JSir", "Ez", "Dán",
        "Hós", "Jóel", "Ámós", "Abd", "Jón", "Mik", "Náh", "Hab", "Sof", "Agg", "Zak", "Mal",
        "Máté", "Márk", "Luk", "Ján", "Apcs", "Róm", "1Kor", "2Kor", "Gal", "Ef", "Fil", "Kol", "1Thess", "2Thess",
        "1Tim", "2Tim", "Tit", "Filem", "Zsid", "Jak", "1Pét", "2Pét", "1Ján", "2Ján", "3Ján", "Júd", "Jel",
    ],
    "en": [
        "Gen", "Exod", "Lev", "Num", "Deut", "Josh", "Judg", "Ruth", "1Sam", "2Sam", "1Kgs", "2Kgs", "1Chr", "2Chr",
        "Ezra", "Neh", "Esth", "Job", "Ps", "Prov", "Eccl", "Song", "Isa", "Jer", "Lam", "Ezek", "Dan", "Hos", "Joel",
        "Amos", "Obad", "Jonah", "Mic", "Nah", "Hab", "Zeph", "Hag", "Zech", "Mal",
        "Matt", "Mark", "Luke", "John", "Acts", "Rom", "1Cor", "2Cor", "Gal", "Eph", "Phil", "Col", "1Thess",
        "2Thess", "1Tim", "2Tim", "Titus", "Phlm", "Heb", "Jas", "1Pet", "2Pet", "1John", "2John", "3John", "Jude",
        "Rev",
    ],
    "de": [
        "1Mo", "2Mo", "3Mo", "4Mo", "5Mo", "Jos", "Ri", "Rut", "1Sam", "2Sam", "1Kön", "2Kön", "1Chr", "2Chr", "Esr",
        "Neh", "Est", "Hi", "Ps", "Spr", "Pred", "Hld", "Jes", "Jer", "Klgl", "Hes", "Dan", "Hos", "Joel", "Am", "Ob",
        "Jona", "Mi", "Nah", "Hab", "Zef", "Hag", "Sach", "Mal",
        "Mt", "Mk", "Lk", "Joh", "Apg", "Röm", "1Kor", "2Kor", "Gal", "Eph", "Phil", "Kol", "1Thess", "2Thess",
        "1Tim", "2Tim", "Tit", "Phlm", "Hebr", "Jak", "1Petr", "2Petr", "1Joh", "2Joh", "3Joh", "Jud", "Offb",
    ],
    "nb": [
        "1Mos", "2Mos", "3Mos", "4Mos", "5Mos", "Jos", "Dom", "Rut", "1Sam", "2Sam", "1Kong", "2Kong", "1Krøn",
        "2Krøn", "Esra", "Neh", "Est", "Job", "Sal", "Ordsp", "Fork", "Høys", "Jes", "Jer", "Klag", "Esek", "Dan",
        "Hos", "Joel", "Amos", "Obad", "Jona", "Mi", "Nah", "Hab", "Sef", "Hag", "Sak", "Mal",
        "Matt", "Mark", "Luk", "Joh", "Apg", "Rom", "1Kor", "2Kor", "Gal", "Ef", "Fil", "Kol", "1Tess", "2Tess",
        "1Tim", "2Tim", "Tit", "Filem", "Hebr", "Jak", "1Pet", "2Pet", "1Joh", "2Joh", "3Joh", "Jud", "Åp",
    ],
}


def load_source(t, src_dir):
    if src_dir:
        return json.loads((pathlib.Path(src_dir) / f"{t['id']}.json").read_text(encoding="utf-8"))
    base = f"https://raw.githubusercontent.com/{SOURCE_REPO}/{SOURCE_COMMIT}/versions/{t['lang']}/{t['id']}"
    print(f"  downloading {t['id']}", file=sys.stderr)
    with urllib.request.urlopen(f"{base}/{t['id']}.json") as r:
        return json.load(r)


def load_metadata(t, src_dir):
    if src_dir and (pathlib.Path(src_dir) / f"{t['id']}.metadata.json").exists():
        return json.loads((pathlib.Path(src_dir) / f"{t['id']}.metadata.json").read_text(encoding="utf-8"))
    base = f"https://raw.githubusercontent.com/{SOURCE_REPO}/{SOURCE_COMMIT}/versions/{t['lang']}/{t['id']}"
    with urllib.request.urlopen(f"{base}/metadata.json") as r:
        return json.load(r)


def clean(text, fixes):
    for old, new in fixes:
        text = text.replace(old, new)
    return " ".join(text.split())


def build_books(t, source):
    names = BOOK_NAMES.get(t["lang"])
    books = []
    for b in source["books"]:
        books.append({
            "book": b["book"],
            "bookId": b["bookId"],
            "name": names[b["bookId"] - 1] if names else b["englishName"],
            "abbreviation": BOOK_ABBREVIATIONS[t["lang"]][b["bookId"] - 1],
            "englishName": b["englishName"],
            "testament": b["testament"],
            "chapters": [
                {
                    "chapter": c["chapter"],
                    "verses": [{"number": v["number"], "text": clean(v["text"], TEXT_FIXES.get(t["id"], []))}
                               for v in c["verses"]],
                }
                for c in b["chapters"]
            ],
        })
    if [b["bookId"] for b in books] != list(range(1, 67)):
        sys.exit(f"{t['id']}: expected the 66 books in order")
    return books


def layout(books):
    return {(b["book"], c["chapter"]): [v["number"] for v in c["verses"]] for b in books for c in b["chapters"]}


def check(t, books):
    """Stops on empty verses and lists the missing verse numbers."""
    for b in books:
        for c in b["chapters"]:
            if any(not v["text"] for v in c["verses"]):
                sys.exit(f"{t['id']}: {b['book']} {c['chapter']} has an empty verse")
    lay = layout(books)
    for (book, chapter), numbers in lay.items():
        missing = sorted(set(range(1, max(numbers) + 1)) - set(numbers))
        if missing:
            print(f"  {t['id']}: {book} {chapter} has no verse {', '.join(map(str, missing))}", file=sys.stderr)


def label_numbering(t, books, kjv_layout, titled_psalms):
    """Sets `numbering` on the chapters numbered unlike KJV (see the top of this file)."""
    lay = layout(books)
    if lay.keys() != kjv_layout.keys():
        sys.exit(f"{t['id']}: chapters differ from KJV")
    for b in books:
        for c in b["chapters"]:
            key = (b["book"], c["chapter"])
            numbers = set(lay[key])
            if t["psalmTitleIsVerse"] and b["book"] == "Ps" and c["chapter"] in titled_psalms:
                label = "heb"
            elif (t["id"], *key) in OWN_NUMBERING:
                label = t["id"]
            elif t["id"] == "kar":
                # Károli's differences shift the verses (Job 40-41, Song 6, ...), even where it has fewer of them
                if numbers | MISSING_VERSES.get((t["id"], *key), set()) == set(kjv_layout[key]):
                    continue
                label = "kar"
            elif numbers <= set(kjv_layout[key]):
                # verses left out on purpose (WEB), the others keep their numbers
                continue
            else:
                sys.exit(f"{t['id']}: {key[0]} {key[1]} is numbered unlike KJV; label it (OWN_NUMBERING)")
            c["numbering"] = label


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--src", help="folder with <id>.json files downloaded before (whole-Bible source files)")
    args = parser.parse_args()

    OUT_DIR.mkdir(parents=True, exist_ok=True)
    built = {t["id"]: (t, build_books(t, load_source(t, args.src)), load_metadata(t, args.src)) for t in TRANSLATIONS}
    kjv_layout = layout(built["kjv"][1])
    # The psalms with a title of their own: Károli counts it as a verse, so it has more verses there than KJV
    titled_psalms = {chapter for (book, chapter), numbers in layout(built["kar"][1]).items()
                     if book == "Ps" and len(numbers) > len(kjv_layout[(book, chapter)])}

    manifest = []
    for t, books, meta in built.values():
        check(t, books)
        label_numbering(t, books, kjv_layout, titled_psalms)
        data = {
            "id": t["id"],
            "name": meta["name"],
            "language": meta["language"],
            "books": books,
        }
        raw = json.dumps(data, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
        packed = gzip.compress(raw, compresslevel=9, mtime=0)
        (OUT_DIR / f"{t['id']}.json.gz").write_bytes(packed)
        manifest.append({
            "id": t["id"],
            "shortName": t["shortName"],
            "name": meta["name"],
            "language": meta["language"],
            "year": meta["year"],
            "license": meta["license"],
            "licenseNote": meta.get("licenseNote"),
            "verses": sum(len(c["verses"]) for b in books for c in b["chapters"]),
            # changes whenever the text does: the app compares it to decide whether to download again
            "version": hashlib.sha256(raw).hexdigest()[:16],
        })
        print(f"{t['id']}: {len(raw) / 1e6:.1f} MB, gzipped {len(packed) / 1e6:.2f} MB", file=sys.stderr)

    (OUT_DIR / "translations.json").write_text(json.dumps({
        "source": f"https://github.com/{SOURCE_REPO}/tree/{SOURCE_COMMIT}",
        "translations": manifest,
    }, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
