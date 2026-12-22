"""Runs when the kit is built: turns the kit's arguments into Claude Code settings. Usage: build.py <output folder>"""

import json
import os
import shutil
import sys
from pathlib import Path

from pyfiglet import Figlet

THEMES = Path(__file__).parent / "themes"
BANNER_WIDTH = 76
BANNER_LINES = 12
FONTS = {"big": ["ansi_shadow", "calvin_s"], "small": ["calvin_s"], "text": []}
# The fonts have no apostrophe.
APOSTROPHES = {"ansi_shadow": ["██╗", "╚█║", " ╚╝"], "calvin_s": ["╷"]}
VERBS = [
    "Building sandcastles",
    "Digging deeper",
    "Sifting through the sand",
    "Escaping the sandbox (just kidding)",
    "Counting grains",
    "Brewing coffee",
    "Shoveling bits",
    "Looking for buried treasure",
    "Polishing seashells",
    "Waiting for the tide",
    "Negotiating with the compiler",
    "Blaming the cache",
]


def draw(name: str, style: str) -> list[str]:
    """The name in big letters, one word below the other if it is long, or as plain text if it does not fit."""
    for font in FONTS[style]:
        figlet = Figlet(font=font, width=BANNER_WIDTH)
        apostrophe = APOSTROPHES[font]
        width = max(map(len, apostrophe))
        rows = apostrophe + [""] * (figlet.Font.height - len(apostrophe))
        for char in "'’":
            figlet.Font.chars[ord(char)] = [row.ljust(width) for row in rows]
            figlet.Font.width[ord(char)] = width
        # Fonts skip letters they don't have, such as umlauts. Better plain text than a name with a hole.
        if any(not "".join(figlet.Font.chars.get(ord(char), [])).strip() for char in name if char != " "):
            continue
        lines = [line.rstrip() for line in figlet.renderText(name).splitlines()]
        lines = [line for line in lines if line]
        if lines and len(lines) <= BANNER_LINES and max(map(len, lines)) <= BANNER_WIDTH:
            return lines
    return [name]


def rgb(color: str) -> list[int]:
    return [int(color[i : i + 2], 16) for i in (1, 3, 5)]


def fade(lines: list[str], start: list[int], end: list[int]) -> str:
    """Colors the lines from left to right."""
    width = max(map(len, lines))
    painted = []
    for line in lines:
        text = ""
        for i, char in enumerate(line):
            color = ";".join(str(round(a + (b - a) * i / width)) for a, b in zip(start, end))
            text += char if char == " " else f"\033[38;2;{color}m{char}"
        painted.append(text + "\033[0m")
    return "\n".join(painted)


out = Path(sys.argv[1])
name = " ".join(os.environ["NAME"].split()) or "Sandbox Agent"
theme = os.environ["THEME"]
verbs = [verb.strip() for verb in os.environ["VERBS"].split(",") if verb.strip()] or VERBS

colors = {"claude": "#d97757", "suggestion": "#b1b9f9"}
if theme != "none":
    colors = json.loads((THEMES / f"{theme}.json").read_text(encoding="utf-8"))["overrides"]

settings = {
    "companyAnnouncements": [
        fade(draw(name, os.environ["BANNER"]), rgb(colors["claude"]), rgb(colors["suggestion"]))
    ],
    "statusLine": {"type": "command", "command": "python3 -I /opt/agent-look/statusline.py", "refreshInterval": 30},
    "spinnerVerbs": {"mode": "replace", "verbs": verbs},
}

look = out / "opt/agent-look"
look.mkdir(parents=True)
(look / "name").write_text(name, encoding="utf-8")
if theme != "none":
    settings["theme"] = "custom:agent-look"
    shutil.copy(THEMES / f"{theme}.json", look / "theme.json")

# A file of its own: sbx writes ~/.claude/settings.json from scratch whenever it creates a sandbox.
managed = out / "etc/claude-code/managed-settings.d"
managed.mkdir(parents=True)
(managed / "50-agent-look.json").write_text(json.dumps(settings, indent=2), encoding="utf-8")
