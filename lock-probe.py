"""Diagnostic-only build: force genuine worker-held LOD queue contention.
Connect on port 25567 to replay the old blocking behavior; 25565 uses the fix.
Never ship this instrumented client as production.
"""
from pathlib import Path
import sys
p=Path(sys.argv[1]);s=p.read_text()
old='''        let mut state = self.state.lock().unwrap();
        if let Some((_, Some(tx))) = state.waiting.remove(&id) {'''
new='''        let mut state = self.state.lock().unwrap();
        #[cfg(target_arch = "wasm32")]
        {
            static HOLD_COUNT: AtomicUsize = AtomicUsize::new(0);
            let held = HOLD_COUNT.fetch_add(1, Ordering::Relaxed);
            if held < 32 {
                if held < 4 { eprintln!("[LOD LOCK PROBE] worker deliberately holds inbox lock for 100 ms"); }
                horizon_os::thread::sleep(Duration::from_millis(100));
            }
        }
        if let Some((_, Some(tx))) = state.waiting.remove(&id) {'''
assert s.count(old)==1;s=s.replace(old,new,1)
old='''            Err(std::sync::TryLockError::WouldBlock) => return Vec::new(),'''
new='''            Err(std::sync::TryLockError::WouldBlock) => {
                static BUSY_COUNT: AtomicUsize = AtomicUsize::new(0);
                let busy = BUSY_COUNT.fetch_add(1, Ordering::Relaxed) + 1;
                if busy <= 20 || busy % 100 == 0 {
                    eprintln!("[LOD LOCK PROBE] page hit contended inbox: {busy}");
                }
                if horizon_os::env::args().any(|arg| arg.ends_with(":25567")) {
                    eprintln!("[LOD LOCK PROBE] replaying old blocking lock");
                    self.state.lock().unwrap()
                } else {
                    return Vec::new();
                }
            },'''
assert s.count(old)==1;s=s.replace(old,new,1)
p.write_text(s)
