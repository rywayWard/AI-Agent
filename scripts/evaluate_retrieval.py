"""Evaluate ranked document IDs against labeled queries. Uses only the standard library."""

import argparse
import json
from collections import defaultdict
from math import fsum
from pathlib import Path


def at_k(relevant, ranked, k):
    results = list(dict.fromkeys(ranked))[:k]
    matched_ranks = [rank for rank, doc in enumerate(results, 1) if doc in relevant]
    return (
        len(matched_ranks) / len(relevant),
        1 / matched_ranks[0] if matched_ranks else 0.0,
    )


def document_ids(value, label):
    if not isinstance(value, list) or any(not isinstance(item, str) or not item.strip() for item in value):
        raise ValueError(f"{label}: expected an array of nonempty document IDs")
    return value


def evaluate(cases, k):
    if not isinstance(cases, list) or not cases or k < 1:
        raise ValueError("Provide at least one labeled case and a positive k")
    groups = defaultdict(lambda: defaultdict(list))
    query_ids = set()
    for case in cases:
        if not isinstance(case, dict):
            raise ValueError("Each case must be an object")
        query_id = case.get("id")
        category = case.get("category")
        if not isinstance(query_id, str) or not query_id.strip() or query_id in query_ids:
            raise ValueError("Each case requires a unique, nonempty query ID")
        if not isinstance(category, str) or not category.strip() or category == "all":
            raise ValueError(f"{query_id}: category must be nonempty and cannot be 'all'")
        query_ids.add(query_id)
        relevant = set(document_ids(case.get("relevant"), f"{query_id}.relevant"))
        if not relevant:
            raise ValueError(f"{query_id}: label at least one relevant document")
        for method in ("baseline", "candidate"):
            ranked = document_ids(case.get(method), f"{query_id}.{method}")
            scores = at_k(relevant, ranked, k)
            groups["all"][method].append(scores)
            groups[category][method].append(scores)

    report = {"k": k, "groups": {}}
    for category, methods in sorted(groups.items()):
        scores = {}
        for method, rows in methods.items():
            scores[method] = {
                "recall": fsum(row[0] for row in rows) / len(rows),
                "mrr": fsum(row[1] for row in rows) / len(rows),
            }
        report["groups"][category] = {
            "queries": len(methods["baseline"]),
            **scores,
            "delta": {metric: scores["candidate"][metric] - scores["baseline"][metric]
                      for metric in ("recall", "mrr")},
        }
    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("cases", type=Path)
    parser.add_argument("--k", type=int, default=5)
    args = parser.parse_args()
    try:
        report = evaluate(json.loads(args.cases.read_text(encoding="utf-8-sig")), args.k)
    except (ValueError, OSError) as error:
        parser.error(str(error))
    print(json.dumps(report, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
