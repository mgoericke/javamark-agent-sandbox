"""Runs when the kit is built: turns the kit's arguments into Claude Code settings. Usage: build.py <output folder>"""

import json
import os
import shutil
import sys
from pathlib import Path

from pyfiglet import Figlet

THEMES = Path(__file__).parent / "themes"
BANNER_FONT = "calvin_s"
BANNER_WIDTH = 76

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


def draw(name: str) -> list[str]:
    """The name in three lines of thin letters, or as plain text if it does not fit."""
    figlet = Figlet(font=BANNER_FONT, width=1000)
    # The font has no apostrophe.
    for char in "'\u2019":
        figlet.Font.chars[ord(char)] = ["\u2577"] + [" "] * (figlet.Font.height - 1)
        figlet.Font.width[ord(char)] = 1
    # It also skips other letters it doesn't have, such as umlauts. Better plain text than a name with a hole.
    if any(not "".join(figlet.Font.chars.get(ord(char), [])).strip() for char in name if char != " "):
        return [name]
    lines = [line.rstrip() for line in figlet.renderText(name).splitlines()]
    lines = [line for line in lines if line]
    return lines if max(map(len, lines)) <= BANNER_WIDTH else [name]


def paint(lines: list[str], color: str) -> str:
    red, green, blue = (int(color[i : i + 2], 16) for i in (1, 3, 5))
    return "\n".join(f"\033[38;2;{red};{green};{blue}m{line}\033[0m" for line in lines)


out = Path(sys.argv[1])
name = " ".join(os.environ["NAME"].split()) or "Agent Sandbox"
theme = os.environ["THEME"]
verbs = [verb.strip() for verb in os.environ["VERBS"].split(",") if verb.strip()] or VERBS

accent = "#d97757"
if theme != "none":
    accent = json.loads((THEMES / f"{theme}.json").read_text(encoding="utf-8"))["overrides"]["claude"]

settings = {
    "companyAnnouncements": [paint(draw(name) if os.environ["BANNER"] == "small" else [name], accent)],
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
