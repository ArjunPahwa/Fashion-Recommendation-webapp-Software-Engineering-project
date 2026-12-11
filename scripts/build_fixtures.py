#!/usr/bin/env python3
"""Build the small import fixtures from the raw H&M dataset.

The raw dataset is 3.5 GB of transactions over 1.37 million customers and
105,542 articles. None of that belongs in PostgreSQL: the application needs
popularity counts for the 4,982 articles that have visual embeddings, and the
purchase history of a few thousand customers. This script streams the raw
files once and writes those small artifacts.

Nothing it reads or writes is ever committed. The H&M dataset is licensed for
non-commercial, academic use and must not be redistributed (CLAUDE.md
section 6); data/ is gitignored, and this script is the reproduction recipe
that takes its place in the repository.

Usage:
    python3 scripts/build_fixtures.py [--catalogue-only] [RAW_DIR] [OUT_DIR]

--catalogue-only rewrites products.jsonl and product_vectors.bin alone, taking
purchase counts from the popularity.csv a previous full build wrote. It is for
adding a catalogue column without re-streaming 3.5 GB of transactions, and
without re-running the date rebase, which would move every imported
interaction to a new "today".

Defaults:
    RAW_DIR  ~/Desktop/Course/HnM/data/raw
    OUT_DIR  <repository>/data/artifacts
"""

import csv
import json
import sys
from collections import Counter
from pathlib import Path

import numpy as np
import pandas as pd

# Customers are selected from those with a usable but not extreme history.
# Fewer than MIN purchases gives a profile too thin to mean anything; more than
# MAX selects the heaviest buyers in the dataset, who are not representative.
# Selection is then by customer_id ascending, so it is fully deterministic and
# involves no random seed to record.
MIN_PURCHASES = 5
MAX_PURCHASES = 100
CUSTOMER_COUNT = 2000

CHUNK_ROWS = 2_000_000

# Interaction timestamps are rebased so that the dataset's final day becomes
# the day the fixtures were built, preserving every gap between purchases.
#
# Without this, time decay is meaningless here. The dataset ends in September
# 2020, so against wall-clock time every imported purchase is over six years
# old and decays to nothing whatever half-life is chosen: the decay function
# would be working correctly and producing noise for all 2,000 profiles.
# Rebasing puts the imported history on the same timeline as interactions
# recorded in the application, so one is comparable with the other.
#
# This is a deliberate transformation of the data and is stated as such in the
# report. Both dates are written: t_dat is the dataset's own, occurred_at is
# the rebased one the application uses.
REBASE_INTERACTION_DATES = True

BPR_FILE = "bpr_recommendations.csv"
BPR_COLUMNS = ["customer_id", "article_id", "rank", "score"]

TRANSACTION_COLUMNS = ["t_dat", "customer_id", "article_id"]
CUSTOMER_COLUMNS = ["customer_id", "age", "club_member_status"]
ARTICLE_COLUMNS = ["article_id", "prod_name", "product_type_name",
                   "product_group_name", "colour_group_name", "department_name",
                   "index_group_name", "detail_desc"]

EMBEDDING_DIMENSIONS = 768


def fail(message: str) -> None:
    print(f"ERROR: {message}", file=sys.stderr)
    raise SystemExit(1)


def check_columns(path: Path, required: list[str]) -> None:
    """Read only the header and confirm the columns this script relies on.

    Worth the extra read: a renamed column would otherwise surface as an empty
    result much later, and the raw files are not under our control.
    """
    header = pd.read_csv(path, nrows=0)
    missing = [column for column in required if column not in header.columns]
    if missing:
        fail(f"{path.name} is missing {missing}; it has {list(header.columns)}")


def read_popularity(path: Path) -> Counter:
    """Purchase counts as a previous full build wrote them to popularity.csv."""
    with open(path, newline="") as handle:
        return Counter({row["article_id"]: int(row["purchase_count"])
                        for row in csv.DictReader(handle)})


def check_selection_unchanged(previous: Path, article_ids: set) -> None:
    """Stop if the catalogue would hold different products from last time.

    The product images are matched to today's 4,982 articles. A change to the
    selection would leave products without photographs and photographs
    without products, silently. Adding a column must never do that, so the
    build refuses to overwrite a catalogue whose ids would differ. A first
    build has nothing to compare with.
    """
    if not previous.exists():
        return
    with open(previous) as handle:
        before = {json.loads(line)["id"] for line in handle if line.strip()}
    if before != article_ids:
        fail(f"the catalogue selection would change: {len(before - article_ids)} "
             f"products dropped and {len(article_ids - before)} added against "
             f"{previous}. The images match the current selection; refusing.")


def read_bpr_customers(bpr_path):
    """Every customer the BPR model produced candidates for."""
    customers = set()
    for chunk in pd.read_csv(bpr_path, usecols=["customer_id"],
                             dtype=str, chunksize=CHUNK_ROWS):
        customers.update(chunk["customer_id"])
    return customers


def write_bpr_candidates(bpr_path, selected, article_ids, out_dir):
    """The BPR candidate lists for the selected customers only.

    Also drops candidates for articles that are not in the catalogue. The
    research pipeline selected 5,000 articles and 18 of them have no embedding,
    so a few recommendations point at products this application does not hold.
    The count is reported rather than silently absorbed.
    """
    kept = []
    dropped = 0
    for chunk in pd.read_csv(bpr_path, usecols=BPR_COLUMNS,
                             dtype={"customer_id": str, "article_id": str,
                                    "rank": int, "score": float},
                             chunksize=CHUNK_ROWS):
        mine = chunk[chunk["customer_id"].isin(selected)]
        in_catalogue = mine[mine["article_id"].isin(article_ids)]
        dropped += len(mine) - len(in_catalogue)
        kept.append(in_catalogue)

    candidates = pd.concat(kept, ignore_index=True).sort_values(
        ["customer_id", "rank"], kind="stable")
    candidates.to_csv(out_dir / "bpr_candidates.csv", index=False)

    if dropped:
        print(f"  dropped {dropped:,} BPR candidates for articles "
              "outside the catalogue")
    return len(candidates), dropped


def rebase(interactions):
    """Shift every timestamp so the dataset's last day becomes today.

    Gaps between a customer's purchases are preserved exactly; only the origin
    moves. See REBASE_INTERACTION_DATES for why.
    """
    dates = pd.to_datetime(interactions["t_dat"], format="%Y-%m-%d")
    today = pd.Timestamp.now("UTC").tz_convert(None).normalize()
    shift = today - dates.max()
    interactions = interactions.copy()
    interactions["occurred_at"] = (dates + shift).dt.strftime("%Y-%m-%dT%H:%M:%SZ")
    interactions["kind"] = "PURCHASE"
    return interactions, shift


def write_catalogue(articles_path, article_ids, popularity, embedding_ids,
                    embedding_vectors, out_dir) -> None:
    """Write the catalogue the application imports, and its vectors.

    Two files that must agree: products.csv sorted by id, and
    product_vectors.bin holding one 768-float row per product in exactly that
    order. Keeping the order implicit rather than repeating the ids in the
    binary means there is one thing to get right instead of two, and the
    application verifies it: file size must be rows x 768 x 4 bytes.

    The vectors are written as little-endian float32 because that is what a
    Java ByteBuffer reads directly. The .npz the research pipeline produced is
    a zip of numpy files, which Java has no reason to be able to open.
    """
    if embedding_vectors.shape[1] != EMBEDDING_DIMENSIONS:
        fail(f"embeddings are {embedding_vectors.shape[1]}-dimensional, "
             f"but the schema requires {EMBEDDING_DIMENSIONS}")

    frame = pd.read_csv(articles_path, usecols=ARTICLE_COLUMNS,
                        dtype=str, keep_default_na=False)
    frame = frame[frame["article_id"].isin(article_ids)]
    if len(frame) != len(article_ids):
        fail(f"articles.csv holds {len(frame)} of the {len(article_ids)} "
             "articles that have embeddings")

    frame = frame.rename(columns={
        "prod_name": "name",
        "product_type_name": "product_type",
        "product_group_name": "product_group",
        "colour_group_name": "colour_group",
        "department_name": "department",
        # Ladieswear, Menswear, Divided, Baby/Children or Sport. The dataset's
        # own answer to "who is this for?", read by the shopping-for policies.
        "index_group_name": "index_group",
        "detail_desc": "detail_description",
    })
    frame["purchase_count"] = frame["article_id"].map(
        lambda article_id: popularity.get(article_id, 0))
    frame = frame.rename(columns={"article_id": "id"})
    frame = frame.sort_values("id", kind="stable")

    # JSON Lines rather than CSV, for one reason: detail_description is free
    # text containing commas, quotation marks and newlines. CSV would need a
    # correct RFC 4180 reader on the Java side, with its own tests, to read one
    # file; JSON escapes all three and the application already has a JSON
    # parser. The other fixtures stay CSV because their fields are ids, dates
    # and small enumerations that cannot contain a separator.
    frame.to_json(out_dir / "products.jsonl", orient="records", lines=True,
                  force_ascii=False)

    # Reorder the vectors to match products.csv row for row.
    position = {article_id: index for index, article_id in enumerate(embedding_ids)}
    order = [position[article_id] for article_id in frame["id"]]
    ordered = np.ascontiguousarray(embedding_vectors[order], dtype="<f4")

    vectors_path = out_dir / "product_vectors.bin"
    ordered.tofile(vectors_path)

    expected = len(frame) * EMBEDDING_DIMENSIONS * 4
    actual = vectors_path.stat().st_size
    if actual != expected:
        fail(f"{vectors_path.name} is {actual} bytes, expected {expected}")

    norms = np.linalg.norm(ordered, axis=1)
    print(f"catalogue written: {len(frame):,} products, "
          f"vector norms {norms.min():.4f}-{norms.max():.4f}")


def read_embeddings(path: Path):
    """The ids in the embedding artifact decide the catalogue.

    Every id is a zero-padded 10-character string: read as an integer,
    '0108775015' becomes 108775015 and nothing matches. dtype=str everywhere
    is not defensive habit, it is the difference between working and silently
    empty.
    """
    embedding_file = np.load(path, allow_pickle=False)
    embedding_ids = embedding_file["article_ids"].tolist()
    article_ids = set(embedding_ids)
    print(f"catalogue: {len(article_ids):,} articles with embeddings")
    return embedding_ids, embedding_file["embeddings"], article_ids


def build_catalogue_only(raw_dir: Path, out_dir: Path) -> None:
    articles = raw_dir / "articles.csv"
    embeddings = out_dir / "vit_b16_embeddings.npz"
    popularity_path = out_dir / "popularity.csv"
    for path in (articles, embeddings, popularity_path):
        if not path.exists():
            fail(f"{path} not found; a catalogue-only build needs a previous full build")
    check_columns(articles, ARTICLE_COLUMNS)

    embedding_ids, embedding_vectors, article_ids = read_embeddings(embeddings)
    check_selection_unchanged(out_dir / "products.jsonl", article_ids)
    write_catalogue(articles, article_ids, read_popularity(popularity_path),
                    embedding_ids, embedding_vectors, out_dir)
    print(f"\ncatalogue only, written to {out_dir}")


def main() -> None:
    arguments = [argument for argument in sys.argv[1:] if argument != "--catalogue-only"]
    catalogue_only = len(arguments) != len(sys.argv) - 1
    raw_dir = Path(arguments[0]).expanduser() if len(arguments) > 0 \
        else Path.home() / "Desktop/Course/HnM/data/raw"
    out_dir = Path(arguments[1]).expanduser() if len(arguments) > 1 \
        else Path(__file__).resolve().parent.parent / "data/artifacts"

    if catalogue_only:
        build_catalogue_only(raw_dir, out_dir)
        return

    transactions = raw_dir / "transactions_train.csv"
    customers = raw_dir / "customers.csv"
    articles = raw_dir / "articles.csv"
    embeddings = out_dir / "vit_b16_embeddings.npz"
    # The research pipeline's output sits beside raw/, not inside it. Read
    # only: nothing under the research folder is ever written to.
    bpr = raw_dir.parent / "processed" / BPR_FILE

    for path in (transactions, customers, articles, embeddings, bpr):
        if not path.exists():
            fail(f"{path} not found")

    check_columns(transactions, TRANSACTION_COLUMNS)
    check_columns(customers, CUSTOMER_COLUMNS)
    check_columns(articles, ARTICLE_COLUMNS)
    check_columns(bpr, BPR_COLUMNS)

    embedding_ids, embedding_vectors, article_ids = read_embeddings(embeddings)
    check_selection_unchanged(out_dir / "products.jsonl", article_ids)

    # ---- pass 1: popularity, and how much history each customer has ---------

    popularity: Counter[str] = Counter()
    per_customer: Counter[str] = Counter()
    rows_read = 0

    print(f"pass 1 of 2 over {transactions.name} ({transactions.stat().st_size / 1e9:.1f} GB)")
    for chunk in pd.read_csv(transactions, usecols=TRANSACTION_COLUMNS,
                             dtype=str, chunksize=CHUNK_ROWS):
        rows_read += len(chunk)
        kept = chunk[chunk["article_id"].isin(article_ids)]
        popularity.update(kept["article_id"])
        per_customer.update(kept["customer_id"])
        print(f"  {rows_read:,} rows read, {sum(popularity.values()):,} in catalogue",
              end="\r", flush=True)
    print()

    if not popularity:
        fail("no transaction referenced an article with an embedding; "
             "check that article_id was read as text in both files")

    # A customer is only useful here if all three candidate sources can run
    # for them, and BPR has no factors for a customer its model never saw.
    # Selecting from the BPR output rather than checking afterwards means the
    # intersection cannot come out empty.
    bpr_customers = read_bpr_customers(bpr)
    print(f"BPR output covers {len(bpr_customers):,} customers")

    eligible = [
        customer for customer, count in per_customer.items()
        if MIN_PURCHASES <= count <= MAX_PURCHASES and customer in bpr_customers
    ]
    if not eligible:
        fail("no customer has both a purchase history in the catalogue and BPR "
             "candidates; the two selections do not overlap at all")

    selected = sorted(eligible)[:CUSTOMER_COUNT]

    if len(selected) < CUSTOMER_COUNT:
        print(f"  note: only {len(selected):,} customers met the history window")
    selected_set = set(selected)
    print(f"selected {len(selected):,} customers "
          f"with {MIN_PURCHASES}-{MAX_PURCHASES} purchases in the catalogue")

    # ---- pass 2: the purchase history of those customers only --------------

    print("pass 2 of 2")
    kept_chunks = []
    rows_read = 0
    for chunk in pd.read_csv(transactions, usecols=TRANSACTION_COLUMNS,
                             dtype=str, chunksize=CHUNK_ROWS):
        rows_read += len(chunk)
        kept_chunks.append(chunk[
            chunk["customer_id"].isin(selected_set)
            & chunk["article_id"].isin(article_ids)])
        print(f"  {rows_read:,} rows read", end="\r", flush=True)
    print()

    interactions = pd.concat(kept_chunks, ignore_index=True)
    # Sorted so the file is byte-identical between runs, which makes a
    # re-import reproducible and a diff meaningful.
    interactions = interactions.sort_values(
        ["customer_id", "t_dat", "article_id"], kind="stable")

    shift = pd.Timedelta(0)
    if REBASE_INTERACTION_DATES:
        interactions, shift = rebase(interactions)
        print(f"interaction dates shifted forward by {shift.days:,} days "
              f"({shift.days / 365.25:.1f} years)")

    # ---- the selected customers' own attributes ----------------------------

    customer_rows = []
    for chunk in pd.read_csv(customers, usecols=CUSTOMER_COLUMNS,
                             dtype=str, chunksize=500_000):
        customer_rows.append(chunk[chunk["customer_id"].isin(selected_set)])
    customer_subset = pd.concat(customer_rows, ignore_index=True) \
        .sort_values("customer_id", kind="stable")

    # ---- write ------------------------------------------------------------

    out_dir.mkdir(parents=True, exist_ok=True)

    popularity_frame = pd.DataFrame(
        sorted(popularity.items()), columns=["article_id", "purchase_count"])
    popularity_frame.to_csv(out_dir / "popularity.csv", index=False)

    write_catalogue(articles, article_ids, popularity, embedding_ids,
                    embedding_vectors, out_dir)

    bpr_rows, bpr_dropped = write_bpr_candidates(bpr, selected_set,
                                                 article_ids, out_dir)
    interactions.to_csv(out_dir / "interactions.csv", index=False)
    customer_subset.to_csv(out_dir / "customers_subset.csv", index=False)

    summary = {
        "catalogue_articles": len(article_ids),
        "articles_with_any_purchase": len(popularity),
        "articles_with_no_purchase": len(article_ids) - len(popularity),
        "total_purchases_in_catalogue": int(sum(popularity.values())),
        "embedding_dimensions": EMBEDDING_DIMENSIONS,
        "customers_selected": len(selected),
        "interactions_written": int(len(interactions)),
        "interactions_per_customer_mean":
            round(len(interactions) / max(len(selected), 1), 2),
        "customer_history_window": [MIN_PURCHASES, MAX_PURCHASES],
        "selection_rule": ("customer_id ascending among those in the purchase window "
                           "that also have BPR candidates; no randomness"),
        "interaction_dates_rebased": REBASE_INTERACTION_DATES,
        "rebase_shift_days": int(shift.days),
        "bpr_candidates_written": bpr_rows,
        "bpr_candidates_dropped_outside_catalogue": bpr_dropped,
    }
    (out_dir / "fixtures_summary.json").write_text(json.dumps(summary, indent=2))

    print()
    for key, value in summary.items():
        print(f"  {key}: {value}")
    print(f"\nwritten to {out_dir}")


if __name__ == "__main__":
    main()
