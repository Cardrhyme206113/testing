"""Generate one static code-mod engine from verified 26.3 packages."""
import hashlib,io,json,os,pathlib,re,sys,tomllib,urllib.request,zipfile,shutil
root=pathlib.Path(sys.argv[1]).resolve(); base=root.parent
pin='fa6cf5bea3e05e04cb47564cb4894162a5980e2a'
mixins='e59da9094f0c2fdda6c627fe9eff22dec6a906f0'
allrows=json.loads(pathlib.Path(sys.argv[2]).read_text())
selected='bettermineshafts mns mes mss yungsextras create_rs refined_storage_horizon farmersdelight sophisticatedcore mocreatures_horizon jei_horizon toms_storage'.split()
rows={r['id']:r for r in allrows}
mods=base/'static-mods';mods.mkdir(exist_ok=True)
entries=[];built=[];deps=[]
for id in selected:
 r=rows[id];path=mods/id;path.mkdir(exist_ok=True)
 if len(sys.argv)>3:
  b=(pathlib.Path(sys.argv[3])/(id+'.hmod')).read_bytes()
 else:
  request=urllib.request.Request(r['url'],headers={'User-Agent':'CardSMP experimental mod build'})
  with urllib.request.urlopen(request,timeout=60) as f:b=f.read(64*1024*1024+1)
 assert len(b)<=64*1024*1024 and hashlib.sha256(b).hexdigest()==r['sha256']
 z=zipfile.ZipFile(io.BytesIO(b))
 for m in z.infolist():
  p=pathlib.PurePosixPath(m.filename)
  assert not p.is_absolute() and '..' not in p.parts
  assert (m.external_attr>>16 & 0o170000)!=0o120000
 z.extractall(path)
 manifest=path/'Cargo.toml'; text=manifest.read_text()
 name=tomllib.loads(text)['package']['name']
 text=text.replace('.horizon/sdk/api/crates/horizon-mod-api',str(root/'crates/horizon-mod-api'))
 manifest.write_text(text)
 m=tomllib.loads((path/'horizon-mod.toml').read_text())
 assert m['id']==id and m['version']==r['version']
 if m.get('native',{}).get('mixin') and id!='create_rs':raise ValueError('unhandled mixins '+id)
 alias='lab_'+id
 deps.append(f'{alias} = {{ package = "{name}", path = "{path}" }}')
 side={'both':'Both','client':'Client','server':'Server'}[m.get('side','client')]
 entries.append(f'mod_api::ModEntry::new("{id}", {alias}::hooks()),')
 built.append(f'mod_api::__private::native::BuiltMod {{ id: "{id}", version: "{m["version"]}", side: mod_api::Side::{side} }},')
# Build-engine starts the same hooks on both native and browser targets.
p=root/'crates/horizon-game/Cargo.toml'
s=p.read_text();assert s.count('[dependencies]')==1
p.write_text(s.replace('[dependencies]','[dependencies]\nmod-api = { package = "horizon-mod-api", path = "../horizon-mod-api" }\n'+'\n'.join(deps)))
p=root/'crates/horizon-game/src/lib.rs'
s=p.read_text();anchor='    horizon_mod_host::main_with(Vec::new(), &[], &[], startup);';assert s.count(anchor)==1
p.write_text(s.replace(anchor,'    static BUILT: &[mod_api::__private::native::BuiltMod] = &[\n        '+'\n        '.join(built)+'\n    ];\n    let mods = vec![\n        '+'\n        '.join(entries)+'\n    ];\n    horizon_mod_host::main_with(mods, &[], BUILT, startup);'))
# The Create package has one real source mixin: local player collision with moving structures.
# Transplant the publisher's helper at the exact equivalent hook on the pinned browser fork.
p=root/'crates/horizon-client/Cargo.toml'; s=p.read_text()
p.write_text(s.replace('[dependencies]','[dependencies]\nmod_create = { package = "mod-create", path = "'+str(mods/'create_rs')+'" }',1))
p=root/'crates/horizon-client/src/game/network/remote/mod.rs';s=p.read_text()
anchor='    fn remote_send_state(&mut self, input: u8) {\n        self.remote_send_state_body(input)\n    }'
assert s.count(anchor)==1
helper=(mods/'create_rs/src/mixins/local_player_solid.rs').read_text()
assert 'fn local_player_solid(game: &mut Game' in helper
s=s.replace(anchor,'    fn remote_send_state(&mut self, input: u8) {\n        if mod_api::__private::mod_index("create_rs").is_some_and(mod_api::__private::mod_index_on) { local_player_solid(self); }\n        self.remote_send_state_body(input)\n    }')
p.write_text(s+'\n'+helper)
(base/'modlab-built.json').write_text(json.dumps([rows[id] for id in selected],indent=2))
print('Static integration prepared:',', '.join(selected))
