#!/usr/bin/env python3
"""Generates the <custom-attributes> completion catalog (issue #65) from a zkdoc checkout.

Usage: python3 generate_catalog.py <zkdoc checkout> > <output json>

A library property belongs in the catalog when its zk_config_ref page includes
all-scopes-available.html, i.e. the documentation says it may be set in <custom-attributes>.
Name, default, since and edition come from the page; OVERRIDES covers what the page does not
say or says wrongly. The script fails when a page cannot be read without an override, or when an
override names no page, so a documentation change shows up as a failed run, not a silent gap.
"""

import json
import pathlib
import re
import subprocess
import sys

CONFIG_REF_DIR = "zk_config_ref"
ALL_SCOPES = re.compile(r"\{%\s*include\s+all-scopes-available\.html\s*%\}")
TITLE = re.compile(r'^title:\s*"([^"]+)"', re.M)
SINCE = re.compile(r'\{%\s*include\s+supported-since\.html\s+version="([^"]+)"\s*%\}')
EE = re.compile(r'\{%\s*include\s+edition-availability\.html\s+edition="ee"\s*%\}')
# The first "Default:" in the body is the current one; pages list older defaults after it.
DEFAULT = re.compile(r"Default:\s*`?\s*([^`\n]*?)\s*`?\s*$", re.M)
NO_DEFAULT = ("unset", "none")

BOOLEAN_VALUES = ["true", "false"]

# Source-code check behind #65-D2: the documentation marks these all scopes, but ZK reads them
# with Library.getProperty only, so a <custom-attributes> value has no effect.
EXCLUDED = {
    "org.zkoss.web.util.resource.dir": "read once at startup by WebManager",
    "org.zkoss.zkmax.touch.disabled": "written into the global zk.touchEnabled by Wpds",
    "org.zkoss.zul.progressbox.position": "written into zkopt by HtmlPageRenders",
}

# The documentation misspells this name; ZK reads org.zkoss.zul.model... (Attributes.java).
RENAMED = {
    "org.zkoss.model.selectiveComponentUpdate.enable":
        "org.zkoss.zul.model.selectiveComponentUpdate.enable",
}

AUTO_SORT = {"kind": "ENUM", "values": ["true", "false", "ignore.change"]}
RESPONSIVE = {"kind": "ENUM", "values": ["stacking", "none"]}
# A list of <breakpoint>-<value> tokens: free text, nothing to offer.
RESPONSIVE_COLUMNS = {"kind": "STRING", "values": []}
# Tree reads these only when the EE feature is present (Tree.java), the pages do not say so.
EE_ONLY_IN_SOURCE = {"ee": True}

OVERRIDES = {
    # The pages give default false and mention ignore.change only in prose.
    "org.zkoss.zul.grid.autoSort": AUTO_SORT,
    "org.zkoss.zul.listbox.autoSort": AUTO_SORT,
    "org.zkoss.zul.tree.autoSort": AUTO_SORT,
    # Default "unset": the values are listed in prose only.
    "org.zkoss.zul.grid.responsive": RESPONSIVE,
    "org.zkoss.zul.listbox.responsive": RESPONSIVE,
    "org.zkoss.zul.grid.responsive.columns": RESPONSIVE_COLUMNS,
    "org.zkoss.zul.listbox.responsive.columns": RESPONSIVE_COLUMNS,
    "org.zkoss.zul.tree.initRodSize": EE_ONLY_IN_SOURCE,
    "org.zkoss.zul.tree.maxRodPageSize": EE_ONLY_IN_SOURCE,
    "org.zkoss.zul.tree.throttleMillis": EE_ONLY_IN_SOURCE,
    # HtmlPageRenders reads it from the page only; the page's own example uses scope="page".
    "org.zkoss.zk.ui.input.grouping.allowed": {"note": "page scope only"},
}

# The element's own attributes, from zuml_ref/custom_attributes.md (its Syntax block).
ELEMENT_DOC = "zuml_ref/custom_attributes"
ELEMENT_ATTRIBUTES = [
    {"name": "scope", "kind": "ENUM",
     "values": ["component", "space", "page", "desktop", "session", "application"],
     "defaultValue": None},
    {"name": "composite", "kind": "ENUM", "values": ["none", "list", "map"], "defaultValue": "none"},
    {"name": "if", "kind": "STRING", "values": [], "defaultValue": None},
    {"name": "unless", "kind": "STRING", "values": [], "defaultValue": None},
]


def main(zkdoc):
    pages = sorted((zkdoc / CONFIG_REF_DIR).glob("*.md"))
    entries = [read_property(page) for page in pages if ALL_SCOPES.search(page.read_text())]
    names = {entry["name"] for entry in entries}
    check_overrides_are_used(names)
    properties = [apply_overrides(entry) for entry in entries if entry["name"] not in EXCLUDED]
    catalog = {
        "source": "zkdoc " + CONFIG_REF_DIR + " at " + git_head(zkdoc),
        "generatedBy": "tool/custom-attributes/generate_catalog.py",
        "elementAttributes": [element_attribute(attribute) for attribute in ELEMENT_ATTRIBUTES],
        "libraryProperties": sorted(properties, key=lambda entry: entry["name"]),
    }
    json.dump(catalog, sys.stdout, indent=2)
    sys.stdout.write("\n")


def read_property(page):
    text = page.read_text()
    name = TITLE.search(text).group(1)
    default = page_default(text)
    entry = {
        "name": name,
        "kind": None,
        "values": [],
        "defaultValue": default,
        "since": min_version(SINCE.findall(text)),
        "ee": bool(EE.search(text)),
        "note": None,
        "docPath": CONFIG_REF_DIR + "/" + page.stem,
    }
    if default in BOOLEAN_VALUES:
        entry.update(kind="BOOLEAN", values=BOOLEAN_VALUES)
    elif default is not None and default.isdigit():
        entry["kind"] = "INTEGER"
    return entry


def page_default(text):
    body = text.split("---", 2)[2]
    match = DEFAULT.search(body)
    if match is None or match.group(1).lower().startswith(NO_DEFAULT):
        return None
    return match.group(1)


def min_version(versions):
    if not versions:
        return None
    return min(versions, key=lambda version: [int(part) for part in version.split(".")])


def apply_overrides(entry):
    entry.update(OVERRIDES.get(entry["name"], {}))
    entry["name"] = RENAMED.get(entry["name"], entry["name"])
    if entry["kind"] is None:
        sys.exit("No value kind for " + entry["name"] + ": add an override")
    return entry


def check_overrides_are_used(names):
    stale = (set(EXCLUDED) | set(RENAMED) | set(OVERRIDES)) - names
    if stale:
        sys.exit("Overrides name no all-scopes page: " + ", ".join(sorted(stale)))


def element_attribute(attribute):
    return dict(attribute, since=None, ee=False, note=None, docPath=ELEMENT_DOC)


def git_head(zkdoc):
    return subprocess.run(["git", "-C", str(zkdoc), "rev-parse", "--short", "HEAD"],
                          check=True, capture_output=True, text=True).stdout.strip()


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    main(pathlib.Path(sys.argv[1]))
