"""What the GitHub workflows may run and do: outside actions by exact commit, tokens with stated rights."""

import re
import unittest
from pathlib import Path

GITHUB = Path(__file__).resolve().parents[2] / ".github"
USES = re.compile(r"""^\s*(?:-\s+)?["']?uses["']?\s*:\s*(.+?)\s*$""")
ANY_USES = re.compile(r"""^[^#]*\buses["']?\s*:""")
WRITES = re.compile(r"""([\w-]+)["']?\s*:\s*["']?write\b""")
PINNED = re.compile(r"[\w.-]+/[\w./-]+@[0-9a-f]{40}\s+# v\d+\.\d+\.\d+")


def yaml_files(folder):
    return sorted([*folder.rglob("*.yml"), *folder.rglob("*.yaml")])


def unpinned(text):
    """The outside actions that a tag or branch names: whoever controls it can change what we run."""
    found = []
    for line in filter(ANY_USES.match, text.splitlines()):
        match = USES.match(line)
        # A step written in another way, such as {uses: a/b@v2}, is reported whole: write it as the others.
        value = match.group(1) if match else line.strip()
        if not value.strip("\"'").startswith(("./", "actions/")) and not PINNED.fullmatch(value):
            found.append(value)
    return found


def without_permissions(text):
    """The jobs whose token has the repository's default rights, which include writing to it, or all rights."""
    if re.search(r"^\s*permissions:\s*[\"']?write-all", text, re.MULTILINE):
        return ["write-all"]
    if re.search(r"^permissions:", text, re.MULTILINE):
        return []
    jobs = re.split(r"^jobs:.*$", text, maxsplit=1, flags=re.MULTILINE)[-1]
    first = re.search(r"^( +)[^\s#]", jobs, re.MULTILINE)
    if not first:
        return ["no jobs found"]
    parts = re.split(rf"^{first.group(1)}([^\s#][^:]*):.*$", jobs, flags=re.MULTILINE)
    return [name for name, body in zip(parts[1::2], parts[2::2])
            if not re.search(rf"^{first.group(1)} +permissions:", body, re.MULTILINE)]


def write_rights(text):
    """The rights to change something that the workflow gives to its token, at any level."""
    return [right for line in text.splitlines() for right in WRITES.findall(line.split("#")[0])]


class WorkflowActionsTest(unittest.TestCase):
    def test_outside_actions_are_pinned_to_a_commit(self):
        files = yaml_files(GITHUB / "workflows") + yaml_files(GITHUB / "actions")
        self.assertTrue(files)
        found = [f"{file.relative_to(GITHUB)}: {value}" for file in files
                 for value in unpinned(file.read_text(encoding="utf-8"))]
        self.assertEqual([], found, "use owner/action@<40-character commit> # vX.Y.Z")

    def test_every_workflow_states_its_permissions(self):
        files = yaml_files(GITHUB / "workflows")
        self.assertTrue(files)
        found = [f"{file.name}: {job}" for file in files
                 for job in without_permissions(file.read_text(encoding="utf-8"))]
        self.assertEqual([], found, "add permissions: contents: read, or what the job needs")

    def test_only_the_telluride_bump_may_write(self):
        found = [f"{file.name}: {right}" for file in yaml_files(GITHUB / "workflows")
                 for right in write_rights(file.read_text(encoding="utf-8"))]
        # It pushes a commit and starts CI on it. Outside code in any other job could misuse such a right.
        self.assertEqual(["telluride-bump.yml: contents", "telluride-bump.yml: actions"], found)

    def test_what_counts_as_pinned(self):
        sha = "0123456789abcdef0123456789abcdef01234567"
        for good in ("actions/checkout@v7", "./.github/actions/android-setup", f"a/b@{sha} # v1.2.3",
                     f"a/b/c@{sha} # v1.2.3"):
            self.assertEqual([], unpinned(f"      - uses: {good}"), good)
        for bad in ("a/b@v2", "a/b@main", f"a/b@{sha[:12]} # v1.2.3", f"a/b@{sha}", f"a/b@{sha} # v1",
                    "docker://alpine:3", '"a/b@v2"', "actions-rs/toolchain@v1"):
            self.assertEqual([bad], unpinned(f"      - uses: {bad}"), bad)
            self.assertEqual([bad], unpinned(f"        uses: {bad}"), bad)
        self.assertEqual(["- {name: x, uses: a/b@v2}"], unpinned("      - {name: x, uses: a/b@v2}"))
        self.assertEqual([], unpinned("      # it uses: a/b@v2"))

    def test_what_counts_as_stated_permissions(self):
        self.assertEqual([], without_permissions("permissions:\n  contents: read\njobs:\n  a:\n    steps:\n"))
        self.assertEqual(["b"], without_permissions(
            "on: push\njobs:\n  a:\n    permissions:\n      contents: read\n  b:\n    steps:\n"))
        self.assertEqual(['"a"'], without_permissions('jobs:\n    # first\n    "a":\n        steps:\n'))
        self.assertEqual(["no jobs found"], without_permissions("jobs: {a: {steps: []}}\n"))
        self.assertEqual(["write-all"], without_permissions("permissions: write-all\njobs:\n  a:\n"))
        self.assertEqual(["write-all"], without_permissions("jobs:\n  a:\n    permissions: write-all\n"))

    def test_what_counts_as_a_write_right(self):
        for text in ("permissions:\n  packages: write\n", "jobs:\n  a:\n    permissions:\n      packages: write\n",
                     "  packages: write # to publish\n", "permissions: {contents: read, packages: write}\n",
                     "  'packages': \"write\"\n"):
            self.assertEqual(["packages"], write_rights(text), text)
        self.assertEqual(["permissions"], write_rights("    \"permissions\": write-all\n"))
        self.assertEqual([], write_rights("  contents: read\n  # packages: write\n  id-token: none\n"))


if __name__ == "__main__":
    unittest.main()
