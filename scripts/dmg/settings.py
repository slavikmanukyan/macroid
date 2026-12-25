"""Finder layout in points, relative to the top left of the content area."""
from pathlib import Path

stage = Path(defines["stage"])
format = "UDZO"
files = [str(stage / "Macroid.app")]
symlinks = {"Applications": "/Applications"}
icon = str(stage / "Macroid.app/Contents/Resources/AppIcon.icns")
background = str(stage / "background.png")
window_rect = ((160, 140), (640, 360))
icon_locations = {"Macroid.app": (165, 203), "Applications": (475, 203)}
icon_size = 112
text_size = 14
