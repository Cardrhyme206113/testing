import sys,shutil
from pathlib import Path
p,b=map(Path,sys.argv[1:])
s=p.read_text()
old='            lod_distance: 0,\n            far_detail: FarDetail::Full,'
new='            lod_distance: if cfg!(target_arch = "wasm32") { 128 } else { 0 },\n            far_detail: FarDetail::Full,'
if new in s: print('Web LOD defaults already updated.')
elif s.count(old)==1:
    b.parent.mkdir(parents=True,exist_ok=True)
    if not b.exists():shutil.copy2(p,b)
    p.write_text(s.replace(old,new,1));print('Browser now defaults to 128 chunks Full detail.')
else:raise SystemExit('Unexpected graphics source, stopped without modifying it.')
