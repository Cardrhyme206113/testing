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
code += '\n#[cfg(test)]\nmod independent_qa {\n    use super::*;\n    #[test]\n    fn grid_realistic_screen_geometry_and_status_keepouts() {\n        let ids=["joy","sprint","jump","down","attack","use","chat","pause","full","inv"];\n        let widths=[320,321,360,375,390,400,414,427,480,533,570,600,633,640,720,768,844,855,960];\n        let heights=[240,241,256,267,293,320,360,390,400,480,540,633,690,720,768,820,844,960];\n        for wi in widths { for hi in heights { for scale in [0.5,0.75,1.0,1.25,1.5] {\n            for offhand in [-1,0,1] { for attack_side in [-1,0,1] { for row_height in [60.0,80.0,100.0] {\n                let (w,h)=(wi as f32,hi as f32);\n                let p=Layout {width:w,height:h,playing:true,text_entry:false,show_hotbar:true,offhand,attack_side,scale,status_top:h-row_height};\n                let boxes=layout(p);\n                for id in ids { assert!(boxes.iter().any(|b|b.id==id), "missing {id}: {p:?}"); }\n                assert_eq!(boxes.iter().filter(|b|b.id.starts_with("slot")).count(),9,"missing slots: {p:?}");\n                for (i,c) in boxes.iter().enumerate(){\n                    assert!(inside(c.rect,w,h),"{c:?} outside {p:?}");\n                    assert!(!boxes[i+1..].iter().any(|b|overlaps(c.rect,b.rect)),"{c:?} overlaps on {p:?}");\n                }\n                let [left, y]=crate::hud_layout::hotbar_origin(wi,hi);let (left,y)=(left as f32,y as f32);\n                let [ext_l,ext_r]=p.side_extents();\n                let keep_status=[left,h-row_height,182.0,row_height-23.0];\n                let keep_offhand_l=[left-ext_l,y-1.0,ext_l,23.0];let keep_offhand_r=[left+182.0,y-1.0,ext_r,23.0];\n                for c in boxes.iter().filter(|b|!b.id.starts_with("slot")) {\n                    assert!(!overlaps(c.rect,keep_status),"{c:?} obscures survival rows: {p:?}");\n                    assert!(!overlaps(c.rect,keep_offhand_l),"{c:?} obscures left offhand: {p:?}");\n                    assert!(!overlaps(c.rect,keep_offhand_r),"{c:?} obscures right offhand: {p:?}");\n                }\n            } } }\n        } } }\n    }\n}\n'
with tempfile.TemporaryDirectory() as td:
 p=Path(td)/'test.rs'; p.write_text(code)
 if nightly: compiler=['rustup','run',nightly,'rustc']
 else: compiler=['rustc']
 subprocess.run([*compiler,'--test','--edition=2024','-O',str(p),'-o',str(Path(td)/'layout-test')],check=True)
 subprocess.run([str(Path(td)/'layout-test'),'--nocapture'],check=True)
