"""Verify that a requested Surefire integration suite ran without skips."""

import argparse
import sys
from pathlib import Path
from xml.etree import ElementTree


def verify(path: Path, suite_name: str) -> str:
    suite = ElementTree.parse(path).getroot()
    if suite.tag != "testsuite" or suite.get("name") != suite_name:
        raise ValueError(f"Unexpected suite in {path}")
    counts = {key: int(suite.attrib[key]) for key in ("tests", "skipped", "failures", "errors")}
    summary = (
        f"{suite_name}: executed={counts['tests'] - counts['skipped']}, "
        f"skipped={counts['skipped']}, failures={counts['failures']}, errors={counts['errors']}"
    )
    if counts["tests"] < 1 or any(counts[key] != 0 for key in ("skipped", "failures", "errors")):
        raise ValueError(summary)
    return summary


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("suite")
    parser.add_argument("--reports", type=Path, default=Path("target/surefire-reports"))
    args = parser.parse_args()
    try:
        print(verify(args.reports / f"TEST-{args.suite}.xml", args.suite))
    except (OSError, ValueError, KeyError, ElementTree.ParseError) as error:
        print(error, file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
