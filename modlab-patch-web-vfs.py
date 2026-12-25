"""Retain lazy resource entries and COW bytes when mod content overlays are built."""
import pathlib,sys
p=pathlib.Path(sys.argv[1])/'crates/horizon-os/src/fs.rs'
s=p.read_text()
def change(a,b,n=1):
 global s
 assert s.count(a)==n,(a[:100],s.count(a),n)
 s=s.replace(a,b)
change('            data: Vec<u8>,\n            modified: SystemTime,','            data: Arc<Vec<u8>>,\n            modified: SystemTime,')
change('            pack: Option<Arc<str>>,','            pack: Option<Arc<str>>,\n            source: Option<Arc<str>>,')
change('!["/tmp", "/.local"]','!["/tmp", "/.local", "/.horizon-cache"]')
change('    fn prefetch(key: &str) {\n        let pack', '''    fn prefetch(key: &str) {
        let source = match vfs().nodes.get(key) {
            Some(Node::Remote { source: Some(source), .. }) => Some(source.clone()),
            _ => None,
        };
        if let Some(source) = source {
            // An overlay name refers to the same immutable prepared resource.
            // Fetch through the original manifest path, not through the overlay.
            if source.as_ref() != key {
                prefetch(&source);
                let mut vfs = vfs();
                if let Some(node @ Node::File { .. }) = vfs.nodes.get(source.as_ref()).cloned() {
                    if matches!(vfs.nodes.get(key), Some(Node::Remote { .. })) {
                        vfs.nodes.insert(key.to_owned(), node);
                    }
                    return;
                }
            }
        }
        let pack''')
# Arc storage is copied only on mutation, preserving original copy semantics.
change('                        data,\n                        modified: SystemTime::now(),','                        data: Arc::new(data),\n                        modified: SystemTime::now(),')
change('                            data,\n                            modified: SystemTime::now(),','                            data: Arc::new(data),\n                            modified: SystemTime::now(),')
change('        if !matches!(vfs.nodes.get(key), Some(Node::Remote { .. })) {\n            return None;\n        }\n        let remote', '''        let key = match vfs.nodes.get(key) {
            Some(Node::Remote { source: Some(source), .. }) => source.as_ref(),
            Some(Node::Remote { .. }) => key,
            _ => return None,
        };
        let remote''')
change('io::Result<&mut Vec<u8>>','io::Result<&mut Arc<Vec<u8>>>')
change('data: content.to_vec(),','data: Arc::new(content.to_vec()),')
change('Node::Remote { len, pack }','Node::Remote { len, pack, source: None }')
change('Node::File { data, modified });','Node::File { data: Arc::new(data), modified });')
change('Change::File(data.clone())','Change::File(data.as_ref().clone())')
change('vfs().data(&k, path).cloned()','vfs().data(&k, path).map(|d| d.as_ref().clone())')
change('data: contents.as_ref().to_vec(),','data: Arc::new(contents.as_ref().to_vec()),')
change('data: Vec::new(),','data: Arc::new(Vec::new()),')
change('                data.clear();','                Arc::make_mut(data).clear();')
change('vfs.data(&self.key, &self.path)?.resize(len as usize, 0);','Arc::make_mut(vfs.data(&self.key, &self.path)?).resize(len as usize, 0);')
change('            let data = vfs.data(&self.key, &self.path)?;\n            if self.append {','            let data = Arc::make_mut(vfs.data(&self.key, &self.path)?);\n            if self.append {')
change('''    /// No links in memory: a copy stands in.
    pub fn hard_link(original: impl AsRef<Path>, link: impl AsRef<Path>) -> io::Result<()> {
        copy(original, link).map(|_| ())
    }''','''    /// A snapshot link stands in for a hard link. Immutable data shares its allocation;
    /// writes detach, and a lazy resource retains its original fetch path.
    pub fn hard_link(original: impl AsRef<Path>, link: impl AsRef<Path>) -> io::Result<()> {
        let source_path = original.as_ref();
        let link_path = link.as_ref();
        let source = key(source_path);
        let target = key(link_path);
        let mut vfs = vfs();
        if vfs.nodes.contains_key(&target) {
            return Err(io::Error::new(io::ErrorKind::AlreadyExists, "already exists"));
        }
        if !matches!(parent_key(&target).and_then(|p| vfs.nodes.get(p)), Some(Node::Dir)) {
            return Err(not_found(link_path));
        }
        let node = match vfs.nodes.get(&source) {
            Some(node @ Node::File { .. }) => node.clone(),
            Some(Node::Remote { len, source: origin, .. }) => Node::Remote {
                len: *len, pack: None, source: Some(origin.clone().unwrap_or_else(|| source.clone().into())),
            },
            Some(Node::Dir) => return Err(io::Error::new(io::ErrorKind::IsADirectory, "is a directory")),
            None => return Err(not_found(source_path)),
        };
        vfs.nodes.insert(target.clone(), node);
        vfs.touch(&target, false);
        Ok(())
    }''')
p.write_text(s)
