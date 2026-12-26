#!/usr/bin/env python3
"""
Strict JUnit XML test report verifier for Offline Music Player CI.

Guarantees:
- Never reports a test suite as passed if XML reports are missing, empty, or skipped.
- Verifies every expected test class actually executed (`tests > 0`), with
  `failures == 0`, `errors == 0`, and `skipped == 0`.
- Prints and optionally writes a Markdown report suitable for CI artifacts and
  GitHub Actions `$GITHUB_STEP_SUMMARY`.
"""

import argparse
import glob
import os
import sys
import xml.etree.ElementTree as ET
from collections import defaultdict


def parse_junit_xml_files(search_dirs):
    xml_files = []
    for d in search_dirs:
        if os.path.isdir(d):
            xml_files.extend(sorted(glob.glob(os.path.join(d, "**", "*.xml"), recursive=True)))

    per_class = defaultdict(lambda: {"tests": 0, "failures": 0, "errors": 0, "skipped": 0, "time": 0.0})
    parse_errors = []

    for xf in xml_files:
        try:
            root = ET.parse(xf).getroot()
        except Exception as exc:
            parse_errors.append(f"{xf}: {exc}")
            continue

        suites = [root] if root.tag == "testsuite" else list(root.findall(".//testsuite"))
        for suite in suites:
            testcases = suite.findall("testcase")
            if testcases:
                for tc in testcases:
                    cls = tc.attrib.get("classname") or suite.attrib.get("name") or os.path.basename(xf)
                    entry = per_class[cls]
                    entry["tests"] += 1
                    entry["time"] += float(tc.attrib.get("time", "0") or 0.0)
                    if tc.find("failure") is not None:
                        entry["failures"] += 1
                    if tc.find("error") is not None:
                        entry["errors"] += 1
                    if tc.find("skipped") is not None:
                        entry["skipped"] += 1
            else:
                cls = suite.attrib.get("name") or os.path.basename(xf)
                entry = per_class[cls]
                entry["tests"] += int(suite.attrib.get("tests", "0") or 0)
                entry["failures"] += int(suite.attrib.get("failures", "0") or 0)
                entry["errors"] += int(suite.attrib.get("errors", "0") or 0)
                entry["skipped"] += int(suite.attrib.get("skipped", "0") or 0)
                entry["time"] += float(suite.attrib.get("time", "0") or 0.0)

    return xml_files, dict(per_class), parse_errors


def main():
    parser = argparse.ArgumentParser(description="Verify JUnit XML test results strictly.")
    parser.add_argument("--title", required=True, help="Report section title")
    parser.add_argument("--dirs", nargs="+", required=True, help="Directories containing JUnit XML files")
    parser.add_argument("--expected-classes", nargs="*", default=[], help="Fully qualified class names that must execute")
    parser.add_argument("--markdown-out", default=None, help="Optional path to write Markdown summary")
    args = parser.parse_args()

    xml_files, per_class, parse_errors = parse_junit_xml_files(args.dirs)

    total_tests = sum(v["tests"] for v in per_class.values())
    total_failures = sum(v["failures"] for v in per_class.values())
    total_errors = sum(v["errors"] for v in per_class.values())
    total_skipped = sum(v["skipped"] for v in per_class.values())

    missing_classes = [c for c in args.expected_classes if c not in per_class or per_class[c]["tests"] == 0]
    failing_classes = [c for c, v in sorted(per_class.items()) if v["failures"] > 0 or v["errors"] > 0]
    skipped_classes = [c for c, v in sorted(per_class.items()) if v["skipped"] > 0]

    passed = (
        len(xml_files) > 0
        and len(parse_errors) == 0
        and total_tests > 0
        and total_failures == 0
        and total_errors == 0
        and total_skipped == 0
        and len(missing_classes) == 0
    )

    lines = [
        f"### {args.title}",
        "",
        f"- **Status:** {'PASSED' if passed else 'FAILED'}",
        f"- **XML Report Files Parsed:** `{len(xml_files)}`",
        f"- **Executed Tests:** `{total_tests}` | **Failures:** `{total_failures}` | **Errors:** `{total_errors}` | **Skipped:** `{total_skipped}`",
        "",
        "| Test Class | Executed | Failures | Errors | Skipped | Duration (s) | Status |",
        "| :--- | :---: | :---: | :---: | :---: | :---: | :---: |",
    ]

    all_classes = sorted(set(per_class.keys()) | set(args.expected_classes))
    for cls in all_classes:
        if cls not in per_class or per_class[cls]["tests"] == 0:
            lines.append(f"| `{cls}` | 0 | 0 | 0 | 0 | 0.00 | **NOT EXECUTED** |")
        else:
            v = per_class[cls]
            if v["failures"] > 0 or v["errors"] > 0:
                st = "**FAILED**"
            elif v["skipped"] > 0:
                st = "**SKIPPED**"
            else:
                st = "PASS"
            lines.append(
                f"| `{cls}` | {v['tests']} | {v['failures']} | {v['errors']} | {v['skipped']} | {v['time']:.2f} | {st} |"
            )

    if parse_errors:
        lines.append("")
        lines.append("**XML Parse Errors:**")
        for err in parse_errors:
            lines.append(f"- `{err}`")

    if missing_classes:
        lines.append("")
        lines.append("**Missing / Unexecuted Expected Classes:**")
        for cls in missing_classes:
            lines.append(f"- `{cls}`")

    report = "\n".join(lines) + "\n"
    print(report)

    if args.markdown_out:
        os.makedirs(os.path.dirname(os.path.abspath(args.markdown_out)), exist_ok=True)
        with open(args.markdown_out, "w", encoding="utf-8", newline="\n") as out:
            out.write(report)

    if not passed:
        if len(xml_files) == 0:
            print("ERROR: No JUnit XML test reports were produced.", file=sys.stderr)
        if missing_classes:
            print(f"ERROR: Expected test classes did not execute: {', '.join(missing_classes)}", file=sys.stderr)
        if failing_classes:
            print(f"ERROR: Failing test classes: {', '.join(failing_classes)}", file=sys.stderr)
        if skipped_classes:
            print(f"ERROR: Skipped test classes detected (skipped tests are not treated as passed): {', '.join(skipped_classes)}", file=sys.stderr)
        sys.exit(1)


if __name__ == "__main__":
    main()
