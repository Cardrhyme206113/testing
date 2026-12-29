#!/usr/bin/env python3
"""Exercise the actual production layout and tests in isolation, no game rebuild."""
import os, re, subprocess, sys, tempfile
from pathlib import Path
src=Path(sys.argv[1]); nightly=os.environ.get('NIGHTLY')
hud=(src/'crates/horizon-client-render/src/touch/web_hud.rs').read_text()
stock=(src/'crates/horizon-client-render/src/hud_layout.rs').read_text()
start=hud.index('#[derive(Clone, Copy, Debug, PartialEq)]')
stop=hud.index('fn sprite_icon(',start)
test_start=hud.index('#[cfg(test)]',stop)
test_end=hud.find('// Optional Starling touch glyph shapes only.',test_start)
if test_end==-1:test_end=len(hud)
actual_bar=re.search(r'pub fn hotbar_origin\(w: i32, h: i32\) -> \[i32; 2\] \{[^}]+\}',stock)
assert actual_bar and 'pub fn layout(' in hud[start:stop] and '#[test]' in hud[test_start:test_end]
code='mod hud_layout {\n'+actual_bar[0]+'\n}\n'+hud[start:stop]+hud[test_start:test_end]
with tempfile.TemporaryDirectory() as td:
 p=Path(td)/'test.rs'; p.write_text(code)
 if nightly: compiler=['rustup','run',nightly,'rustc']
 else: compiler=['rustc']
 subprocess.run([*compiler,'--test','--edition=2024',str(p),'-o',str(Path(td)/'layout-test')],check=True)
 subprocess.run([str(Path(td)/'layout-test'),'--nocapture'],check=True)
