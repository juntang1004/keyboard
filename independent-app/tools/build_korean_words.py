"""Build the offline Korean word-count table from Tatoeba's detailed Korean export."""
import argparse
import bz2
import hashlib
import re
from collections import Counter
from pathlib import Path

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("export", type=Path, help="kor_sentences_detailed.tsv.bz2")
    parser.add_argument("output", type=Path, help="Android assets directory")
    args = parser.parse_args()
    words = Counter()
    authors = set()
    sentences = 0
    with bz2.open(args.export, "rt", encoding="utf-8") as source:
        for line in source:
            _, language, sentence, owner, *_ = line.rstrip("\n").split("\t")
            if language != "kor":
                continue
            sentences += 1
            words.update(w for w in re.findall(r"[가-힣]+", sentence) if len(w) <= 32)
            if owner and owner != "\\N":
                authors.add(owner)
    args.output.mkdir(parents=True, exist_ok=True)
    with (args.output / "korean_words.tsv").open("w", encoding="utf-8", newline="\n") as table:
        for word, count in sorted(words.items()):
            table.write(f"{word}\t{count}\n")
    notice = ("Korean word-frequency table · Tatoeba contributors\n"
              "Source: https://downloads.tatoeba.org/exports/per_language/kor/kor_sentences_detailed.tsv.bz2\n"
              "License: Creative Commons Attribution 2.0 France, https://creativecommons.org/licenses/by/2.0/fr/\n"
              "Export documentation: https://tatoeba.org/en/downloads\n"
              "Changes: Korean tokens were extracted and counted. No sentences are included.\n"
              f"Input SHA-256: {hashlib.sha256(args.export.read_bytes()).hexdigest()}\n"
              f"Sentences: {sentences}; distinct tokens: {len(words)}\n"
              "Contributors credited in the export (and contributors of unowned sentences):\n")
    (args.output / "TATOEBA-NOTICE.txt").write_text(notice + "\n".join(sorted(authors)) + "\n",encoding="utf-8")
    print(f"{sentences} sentences, {len(words)} tokens, {len(authors)} contributors")

if __name__ == "__main__":
    main()
