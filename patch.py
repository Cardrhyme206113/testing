import sys
from pathlib import Path
import shutil
src=Path(sys.argv[1])
backup=Path(sys.argv[2])
old='''    pub fn requests(&self) -> Vec<Vec<u8>> {
        let mut state = self.state.lock().unwrap();
        state.outbox.drain(..).map(|(_, data)| data).collect()
    }'''
new='''    pub fn requests(&self) -> Vec<Vec<u8>> {
        // The game's browser thread cannot call Atomics.wait. Keep all
        // messages queued if a sampler or the network worker owns the lock;
        // the next tick retries without losing requests or changing epochs.
        #[cfg(target_arch = "wasm32")]
        let mut state = match self.state.try_lock() {
            Ok(state) => state,
            Err(std::sync::TryLockError::WouldBlock) => return Vec::new(),
            Err(std::sync::TryLockError::Poisoned(error)) => {
                panic!("far terrain inbox poisoned: {error}")
            }
        };
        #[cfg(not(target_arch = "wasm32"))]
        let mut state = self.state.lock().unwrap();
        state.outbox.drain(..).map(|(_, data)| data).collect()
    }'''
text=src.read_text()
if new in text:
    print('LOD fix already applied')
else:
    if text.count(old)!=1: raise SystemExit('Unexpected source version; no changes made.')
    backup.parent.mkdir(parents=True,exist_ok=True)
    if not backup.exists(): shutil.copy2(src,backup)
    src.write_text(text.replace(old,new,1))
    print('LOD request queue made nonblocking on WebAssembly.')

text=src.read_text()
additional = [
    ("pub fn cancel(&self) {", "pub fn reset(&self) {"),
    ("pub fn reset(&self) {", "fn epoch(&self) -> u64 {"),
    ("fn epoch(&self) -> u64 {", "/// A slot for `request`"),
]
for begin,end in additional:
    start=text.index(begin); stop=text.index(end,start+len(begin))
    section=text[start:stop]
    updated=section.replace("self.accept.lock().unwrap()", "horizon_os::sync::lock(&self.accept).unwrap()")
    updated=updated.replace("self.state.lock().unwrap()", "horizon_os::sync::lock(&self.state).unwrap()")
    text=text[:start]+updated+text[stop:]
src.write_text(text)
print("Browser-safe lifecycle locks applied.")
