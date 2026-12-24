from pathlib import Path
import sys
p=Path(sys.argv[1]);s=p.read_text()
old='''            out += "    ";
            if let Some(&next) = at.get(n + 1) {
                let (size, _) = layout(f.ty);
                let (_, align) = layout(Self::WGSL.fields[next].ty);
                let placed = (Self::OFFSETS[i] + size).next_multiple_of(align);
                if placed != Self::OFFSETS[next] {
                    out += &format!("@size({}) ", Self::OFFSETS[next] - Self::OFFSETS[i]);
                }
            }
            out += &format!("{}: {},\\n", f.name, f.ty);'''
new='''            out += &format!("    {}: {},\\n", f.name, f.ty);
            if let Some(&next) = at.get(n + 1) {
                let (size, _) = layout(f.ty);
                let (_, align) = layout(Self::WGSL.fields[next].ty);
                let mut end = Self::OFFSETS[i] + size;
                let target = Self::OFFSETS[next];
                // Real members, rather than @size, preserve offsets through the
                // Naga WGSL writer used by the browser WebGPU backend. In particular
                // the 8-byte reserved fog gap must not shift render_distance onwards.
                assert!(end.next_multiple_of(align) <= target);
                while end.next_multiple_of(align) < target {
                    out += &format!("    horizon_frame_pad_{}: u32,\\n", end);
                    end += 4;
                }
                assert_eq!(end.next_multiple_of(align), target);
            }'''
assert s.count(old)==1
s=s.replace(old,new)
s=s.replace('keeps them (`@size`).','keeps them as explicit padding fields.')
# Test every optional-field permutation through Naga parse+WGSL reserialization.
s += '''
#[cfg(test)]
mod webgpu_frame_layout_tests {
    #[test]
    fn webgpu_frame_layout_roundtrip() {
        use super::Frame;
        use naga::{TypeInner, valid::{Validator, ValidationFlags, Capabilities}};
        for bits in 0u32..128 {
            let yes = |n: u32| (bits & (1u32 << n)) != 0;
            let mut source = Frame::declared_pack_wgsl(yes(0),yes(1),yes(2),yes(3),yes(4),yes(5),yes(6));
            source.push_str("@group(0) @binding(0) var<uniform> frame: Frame; @compute @workgroup_size(1) fn main() { let v = frame.night_vision; }");
            let original = naga::front::wgsl::parse_str(&source).expect("frame parse");
            let info = Validator::new(ValidationFlags::all(),Capabilities::all()).validate(&original).expect("frame validation");
            let roundtrip = naga::back::wgsl::write_string(&original,&info,naga::back::wgsl::WriterFlags::empty()).expect("write WGSL");
            let rewritten = naga::front::wgsl::parse_str(&roundtrip).expect("roundtrip parse");
            for (name,module) in [("original",&original),("roundtrip",&rewritten)] {
                let frame = module.types.iter().find(|(_,t)|t.name.as_deref()==Some("Frame")).expect("Frame").1;
                let TypeInner::Struct{members,..}=&frame.inner else {panic!("Frame not struct")};
                for member in members {
                    if let Some(i)=Frame::WGSL.fields.iter().position(|f|Some(f.name)==member.name.as_deref()) {
                        assert_eq!(member.offset as usize,Frame::OFFSETS[i],"{name}, flags {bits}, field {:?}",member.name);
                    }
                }
            }
        }
    }
}
'''
p.write_text(s)
c=p.parents[1]/'Cargo.toml'
t=c.read_text();needle='"wgsl-in", "spv-out"'
assert t.count(needle)==1
c.write_text(t.replace(needle,'"wgsl-in", "wgsl-out", "spv-out"'))
