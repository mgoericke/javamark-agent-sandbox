"""Claude Code status line: agent name, sandbox marker, model, folder, Git branch, context usage and cost.

Claude Code passes the session as JSON on stdin and shows what this prints.
"""

import json
import os
import subprocess
import sys
from pathlib import Path

HERE = Path(__file__).parent
SBX_HOOK = "/usr/local/bin/sbx-claude-hook"
BAR_WIDTH = 10


def rgb(color):
    return tuple(int(color[i : i + 2], 16) for i in (1, 3, 5))


def paint(text, color, background=False, bold=False):
    r, g, b = color
    return f"\033[{'1;' if bold else ''}{48 if background else 38};2;{r};{g};{b}m{text}\033[0m"


def mix(start, end, share):
    return tuple(round(a + (b - a) * share) for a, b in zip(start, end))


def pill(text, start, end):
    """Text on a background that fades from one color to the other, in black or white, whichever reads better."""
    cells = []
    for i, char in enumerate(text):
        back = mix(start, end, i / max(len(text) - 1, 1))
        front = "16" if back[0] * 0.299 + back[1] * 0.587 + back[2] * 0.114 > 140 else "231"
        cells.append(f"\033[1;38;5;{front};48;2;{back[0]};{back[1]};{back[2]}m{char}")
    return "".join(cells) + "\033[0m"


def clean(text):
    """Branch and folder names come from the project: no control characters into the terminal."""
    return "".join(char for char in str(text) if char.isprintable())


def git(folder, *args):
    try:
        result = subprocess.run(
            ["git", "--no-optional-locks", "-C", folder, *args], capture_output=True, text=True, timeout=1
        )
    except (OSError, subprocess.SubprocessError):
        return ""
    return result.stdout.strip() if result.returncode == 0 else ""


def forward(raw):
    """sbx uses the status line to show the session in its desktop app. Pass the data on, without waiting for it."""
    if not os.access(SBX_HOOK, os.X_OK):
        return
    try:
        process = subprocess.Popen(
            [SBX_HOOK, "claude-status"],
            stdin=subprocess.PIPE,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
            start_new_session=True,
        )
        process.stdin.write(raw)
        process.stdin.close()
    except OSError:
        pass


def main():
    raw = sys.stdin.buffer.read()
    forward(raw)
    try:
        session = json.loads(raw)
    except ValueError:
        session = {}

    try:
        colors = json.loads((HERE / "theme.json").read_text(encoding="utf-8"))["overrides"]
    except OSError:
        colors = {}
    accent = rgb(colors.get("claude", "#d97757"))
    second = rgb(colors.get("suggestion", "#b1b9f9"))
    quiet = rgb(colors.get("inactive", "#999999"))
    good = rgb(colors.get("success", "#4eba65"))
    warn = rgb(colors.get("warning", "#ffc107"))
    bad = rgb(colors.get("error", "#ff6b80"))

    name = (HERE / "name").read_text(encoding="utf-8")
    parts = [pill(f" {clean(name)} ", accent, second) + paint(" ⛱ sandbox", second)]

    model = (session.get("model") or {}).get("display_name")
    if model:
        parts.append(paint(clean(model), accent, bold=True))

    folder = (session.get("workspace") or {}).get("current_dir") or os.getcwd()
    place = paint(clean(Path(folder).name or folder), quiet)
    branch = git(folder, "branch", "--show-current") or git(folder, "rev-parse", "--short", "HEAD")
    if branch:
        changed = git(folder, "status", "--porcelain", "--untracked-files=no")
        place += paint(f" ⎇ {clean(branch)}", good) + (paint(" ●", warn) if changed else "")
    parts.append(place)

    used = (session.get("context_window") or {}).get("used_percentage") or 0
    filled = min(BAR_WIDTH, round(used / 100 * BAR_WIDTH))
    level = good if used < 60 else warn if used < 85 else bad
    parts.append(paint("━" * filled, level) + paint("━" * (BAR_WIDTH - filled) + f" {used:.0f}%", quiet))

    cost = (session.get("cost") or {}).get("total_cost_usd") or 0
    if cost >= 0.01:
        parts.append(paint(f"${cost:.2f}", quiet))

    sys.stdout.reconfigure(encoding="utf-8")
    print(paint(" │ ", quiet).join(parts))


main()
