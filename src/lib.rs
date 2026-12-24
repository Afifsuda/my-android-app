use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jint, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;
use std::collections::BTreeMap;
use std::sync::{Mutex, OnceLock};

const MAX_HISTORY_BYTES: usize = 2 * 1024 * 1024;
const MAX_HISTORY_STEPS: usize = 200;

struct HistoryPatch {
    prefix: usize,
    removed: String,
    inserted: String,
}

impl HistoryPatch {
    fn from_diff(old: &str, new: &str) -> Self {
        let old_b = old.as_bytes();
        let new_b = new.as_bytes();
        let mut prefix = 0usize;
        let min_len = old_b.len().min(new_b.len());
        while prefix < min_len && old_b[prefix] == new_b[prefix] {
            prefix += 1;
        }
        while prefix > 0 && (!old.is_char_boundary(prefix) || !new.is_char_boundary(prefix)) {
            prefix -= 1;
        }
        let mut suffix = 0usize;
        let old_rem = old_b.len() - prefix;
        let new_rem = new_b.len() - prefix;
        let max_suf = old_rem.min(new_rem);
        while suffix < max_suf && old_b[old_b.len() - 1 - suffix] == new_b[new_b.len() - 1 - suffix] {
            suffix += 1;
        }
        while suffix > 0
            && (!old.is_char_boundary(old_b.len() - suffix)
                || !new.is_char_boundary(new_b.len() - suffix))
        {
            suffix -= 1;
        }
        let old_end = old_b.len() - suffix;
        let new_end = new_b.len() - suffix;
        Self {
            prefix,
            removed: old[prefix..old_end].to_string(),
            inserted: new[prefix..new_end].to_string(),
        }
    }

    fn apply_forward(&self, cur: &str) -> String {
        let end = (self.prefix + self.removed.len()).min(cur.len());
        let mut out = String::with_capacity(cur.len() + self.inserted.len() - self.removed.len().min(cur.len()));
        out.push_str(&cur[..self.prefix.min(cur.len())]);
        out.push_str(&self.inserted);
        out.push_str(&cur[end..]);
        out
    }

    fn apply_backward(&self, cur: &str) -> String {
        let end = (self.prefix + self.inserted.len()).min(cur.len());
        let mut out = String::with_capacity(cur.len() + self.removed.len() - self.inserted.len().min(cur.len()));
        out.push_str(&cur[..self.prefix.min(cur.len())]);
        out.push_str(&self.removed);
        out.push_str(&cur[end..]);
        out
    }

    fn byte_size(&self) -> usize {
        self.removed.len() + self.inserted.len() + std::mem::size_of::<usize>()
    }
}

struct FileEntry {
    content: String,
    undo_stack: Vec<HistoryPatch>,
    redo_stack: Vec<HistoryPatch>,
    history_bytes: usize,
}

impl FileEntry {
    fn new(content: String) -> Self {
        Self {
            content,
            undo_stack: Vec::new(),
            redo_stack: Vec::new(),
            history_bytes: 0,
        }
    }

    fn write(&mut self, next: String) {
        if self.content == next {
            return;
        }
        let patch = HistoryPatch::from_diff(&self.content, &next);
        self.content = next;
        for p in self.redo_stack.drain(..) {
            self.history_bytes = self.history_bytes.saturating_sub(p.byte_size());
        }
        self.history_bytes += patch.byte_size();
        self.undo_stack.push(patch);
        while self.undo_stack.len() > MAX_HISTORY_STEPS
            || (self.history_bytes > MAX_HISTORY_BYTES && self.undo_stack.len() > 1)
        {
            let dropped = self.undo_stack.remove(0);
            self.history_bytes = self.history_bytes.saturating_sub(dropped.byte_size());
        }
    }

    fn undo(&mut self) -> Option<&str> {
        let patch = self.undo_stack.pop()?;
        self.content = patch.apply_backward(&self.content);
        self.redo_stack.push(patch);
        Some(&self.content)
    }

    fn redo(&mut self) -> Option<&str> {
        let patch = self.redo_stack.pop()?;
        self.content = patch.apply_forward(&self.content);
        self.undo_stack.push(patch);
        Some(&self.content)
    }

    fn can_undo(&self) -> bool {
        !self.undo_stack.is_empty()
    }

    fn can_redo(&self) -> bool {
        !self.redo_stack.is_empty()
    }
}

struct CoreState {
    files: BTreeMap<String, FileEntry>,
}

impl CoreState {
    fn new_default() -> Self {
        let mut files = BTreeMap::new();
        files.insert(
            "src/lib.rs".to_string(),
            FileEntry::new(
                "pub fn hello() -> &'static str {\n    \"Halo dari Rust Core!\"\n}\n".to_string(),
            ),
        );
        files.insert(
            "MainActivity.kt".to_string(),
            FileEntry::new(
                "package com.example.app\n\nimport android.app.Activity\nimport android.os.Bundle\n\nclass MainActivity : Activity() {\n    override fun onCreate(savedInstanceState: Bundle?) {\n        super.onCreate(savedInstanceState)\n    }\n}\n".to_string(),
            ),
        );
        files.insert(
            "README.md".to_string(),
            FileEntry::new(
                "# CloudIDE Native (Kotlin + Rust)\n\nUI ditulis dengan Kotlin native (tanpa WebView).\nKontrol, file store, search, highlight, dan undo/redo delta ditangani oleh Rust via JNI.\n".to_string(),
            ),
        );
        Self { files }
    }
}

static STATE: OnceLock<Mutex<CoreState>> = OnceLock::new();

fn state() -> &'static Mutex<CoreState> {
    STATE.get_or_init(|| Mutex::new(CoreState::new_default()))
}

fn read_jstring(env: &mut JNIEnv, input: &JString) -> String {
    env.get_string(input)
        .map(|s| s.into())
        .unwrap_or_default()
}

fn to_jstring(env: &JNIEnv, text: &str) -> jstring {
    env.new_string(text)
        .expect("Gagal membuat string JNI")
        .into_raw()
}

fn is_valid_package(pkg: &str) -> bool {
    let parts: Vec<&str> = pkg.split('.').collect();
    if parts.len() < 2 {
        return false;
    }
    for part in parts {
        let mut chars = part.chars();
        match chars.next() {
            Some(c) if c.is_ascii_lowercase() => {}
            _ => return false,
        }
        if !chars.all(|c| c.is_ascii_lowercase() || c.is_ascii_digit() || c == '_') {
            return false;
        }
    }
    true
}

fn search_positions(haystack: &str, needle: &str) -> Vec<usize> {
    let h = haystack.to_lowercase();
    let n = needle.to_lowercase();
    if n.is_empty() {
        return Vec::new();
    }
    let mut positions = Vec::new();
    let mut byte_idx = 0usize;
    while let Some(found) = h[byte_idx..].find(&n) {
        let abs_byte = byte_idx + found;
        let char_idx = h[..abs_byte].chars().count();
        positions.push(char_idx);
        byte_idx = abs_byte + n.len();
    }
    positions
}

fn is_ident_start(b: u8) -> bool {
    b.is_ascii_alphabetic() || b == b'_'
}

fn is_ident_part(b: u8) -> bool {
    b.is_ascii_alphanumeric() || b == b'_'
}

fn is_keyword(word: &str) -> bool {
    matches!(
        word,
        "fun" | "val" | "var" | "class" | "object" | "interface" | "return" | "if" | "else"
            | "when" | "for" | "while" | "in" | "is" | "as" | "override" | "private" | "public"
            | "protected" | "import" | "package" | "fn" | "let" | "mut" | "pub" | "struct"
            | "impl" | "enum" | "match" | "use" | "mod" | "const" | "function" | "async"
            | "await" | "try" | "catch" | "finally" | "null" | "true" | "false" | "this"
            | "super" | "void" | "new" | "throw" | "break" | "continue" | "layout" | "uniform" | "buffer" | "shared" | "in" | "out" | "inout" | "vec2" | "vec3" | "vec4" | "ivec2" | "uvec3" | "float" | "int" | "uint" | "bool" | "image2D" | "readonly" | "writeonly" | "rgba8" | "local_size_x" | "local_size_y" | "local_size_z" | "binding" | "std430"
    )
}

fn highlight_tokens(src: &str, ext: &str) -> String {
    let mut out = String::new();
    let bytes = src.as_bytes();
    let len = bytes.len();
    let mut i = 0usize;
    let mut u16_pos = 0usize;

    let push_span = |buf: &mut String, start: usize, end: usize, kind: char| {
        if end > start {
            buf.push_str(&start.to_string());
            buf.push(',');
            buf.push_str(&end.to_string());
            buf.push(',');
            buf.push(kind);
            buf.push('\n');
        }
    };

    let advance_u16 = |s: &str| -> usize { s.encode_utf16().count() };

    let is_code = matches!(
        ext,
        "kt" | "java" | "rs" | "js" | "ts" | "dart" | "c" | "cpp" | "cs" | "glsl" | "comp" | "frag" | "vert" | "wgsl"
    );
    let is_markup = matches!(ext, "xml" | "html");
    let is_style = matches!(ext, "css" | "scss");
    let is_cfg = matches!(ext, "yml" | "yaml" | "toml" | "json" | "properties" | "gradle");

    if !is_code && !is_markup && !is_style && !is_cfg {
        return out;
    }

    while i < len {
        let b = bytes[i];

        if (is_code || is_style) && b == b'/' && i + 1 < len && bytes[i + 1] == b'*' {
            let start = u16_pos;
            let bstart = i;
            i += 2;
            while i + 1 < len && !(bytes[i] == b'*' && bytes[i + 1] == b'/') {
                i += 1;
            }
            if i + 1 < len {
                i += 2;
            } else {
                i = len;
            }
            u16_pos += advance_u16(&src[bstart..i]);
            push_span(&mut out, start, u16_pos, 'c');
            continue;
        }
        if is_code && b == b'/' && i + 1 < len && bytes[i + 1] == b'/' {
            let start = u16_pos;
            let bstart = i;
            while i < len && bytes[i] != b'\n' {
                i += 1;
            }
            u16_pos += advance_u16(&src[bstart..i]);
            push_span(&mut out, start, u16_pos, 'c');
            continue;
        }
        if is_cfg && b == b'#' {
            let start = u16_pos;
            let bstart = i;
            while i < len && bytes[i] != b'\n' {
                i += 1;
            }
            u16_pos += advance_u16(&src[bstart..i]);
            push_span(&mut out, start, u16_pos, 'c');
            continue;
        }
        if is_markup && b == b'<' && i + 3 < len && &bytes[i..i + 4] == b"<!--" {
            let start = u16_pos;
            let bstart = i;
            i += 4;
            while i + 2 < len && !(bytes[i] == b'-' && bytes[i + 1] == b'-' && bytes[i + 2] == b'>') {
                i += 1;
            }
            if i + 2 < len {
                i += 3;
            } else {
                i = len;
            }
            u16_pos += advance_u16(&src[bstart..i]);
            push_span(&mut out, start, u16_pos, 'c');
            continue;
        }

        if (is_code || is_markup || is_cfg || is_style) && (b == b'"' || (is_cfg && b == b'\'')) {
            let quote = b;
            let start = u16_pos;
            let bstart = i;
            i += 1;
            while i < len {
                if bytes[i] == b'\\' && i + 1 < len {
                    i += 2;
                    continue;
                }
                if bytes[i] == quote {
                    i += 1;
                    break;
                }
                if is_code && bytes[i] == b'\n' {
                    break;
                }
                i += 1;
            }
            u16_pos += advance_u16(&src[bstart..i]);
            push_span(&mut out, start, u16_pos, 's');
            continue;
        }

        if b.is_ascii_digit() && (i == 0 || !is_ident_part(bytes[i - 1])) {
            let start = u16_pos;
            let bstart = i;
            while i < len && (bytes[i].is_ascii_digit() || bytes[i] == b'.') {
                i += 1;
            }
            if i < len && matches!(bytes[i], b'f' | b'F' | b'L' | b'u') {
                i += 1;
            }
            u16_pos += advance_u16(&src[bstart..i]);
            push_span(&mut out, start, u16_pos, 'n');
            continue;
        }

        if is_markup && b == b'<' {
            let start = u16_pos;
            let bstart = i;
            i += 1;
            if i < len && bytes[i] == b'/' {
                i += 1;
            }
            while i < len && (bytes[i].is_ascii_alphanumeric() || matches!(bytes[i], b'_' | b'-' | b':')) {
                i += 1;
            }
            if i > bstart + 1 {
                u16_pos += advance_u16(&src[bstart..i]);
                push_span(&mut out, start, u16_pos, 'k');
                continue;
            }
            i = bstart;
        }

        if is_ident_start(b) {
            let start = u16_pos;
            let bstart = i;
            i += 1;
            while i < len && is_ident_part(bytes[i]) {
                i += 1;
            }
            let word = &src[bstart..i];
            u16_pos += word.len();
            if is_code {
                if is_keyword(word) {
                    push_span(&mut out, start, u16_pos, 'k');
                } else if word.as_bytes()[0].is_ascii_uppercase() {
                    push_span(&mut out, start, u16_pos, 't');
                }
            } else if is_cfg && (word == "true" || word == "false" || word == "null") {
                push_span(&mut out, start, u16_pos, 'n');
            }
            continue;
        }

        let ch = src[i..].chars().next().unwrap();
        i += ch.len_utf8();
        u16_pos += ch.len_utf16();
    }

    out
}

#[no_mangle]
pub extern "system" fn Java_com_afif_nativeshader_NativeCore_nativeInit(
    env: JNIEnv,
    _class: JClass,
) -> jstring {
    let _ = state();
    to_jstring(&env, "Shader Rust Core v1.0 · arm64-v8a")
}

#[no_mangle]
pub extern "system" fn Java_com_afif_nativeshader_NativeCore_nativeValidatePackage(
    mut env: JNIEnv,
    _class: JClass,
    pkg: JString,
) -> jboolean {
    let s = read_jstring(&mut env, &pkg);
    if is_valid_package(s.trim()) { JNI_TRUE } else { JNI_FALSE }
}

#[no_mangle]
pub extern "system" fn Java_com_afif_nativeshader_NativeCore_nativeCountLines(
    mut env: JNIEnv,
    _class: JClass,
    text: JString,
) -> jint {
    let s = read_jstring(&mut env, &text);
    (s.bytes().filter(|&b| b == b'\n').count() + 1) as jint
}

#[no_mangle]
pub extern "system" fn Java_com_afif_nativeshader_NativeCore_nativeSearchAll(
    mut env: JNIEnv,
    _class: JClass,
    text: JString,
    query: JString,
) -> jstring {
    let haystack = read_jstring(&mut env, &text);
    let needle = read_jstring(&mut env, &query);
    let positions: Vec<String> = search_positions(&haystack, &needle)
        .into_iter()
        .map(|p| p.to_string())
        .collect();
    to_jstring(&env, &positions.join(","))
}

#[no_mangle]
pub extern "system" fn Java_com_afif_nativeshader_NativeCore_nativeHighlight(
    mut env: JNIEnv,
    _class: JClass,
    text: JString,
    ext: JString,
) -> jstring {
    let src = read_jstring(&mut env, &text);
    let e = read_jstring(&mut env, &ext).to_lowercase();
    let tokens = highlight_tokens(&src, &e);
    to_jstring(&env, &tokens)
}

#[no_mangle]
pub extern "system" fn Java_com_afif_nativeshader_NativeCore_nativeGetFileList(
    env: JNIEnv,
    _class: JClass,
) -> jstring {
    let guard = state().lock().unwrap();
    let joined = guard.files.keys().cloned().collect::<Vec<_>>().join("\n");
    to_jstring(&env, &joined)
}

#[no_mangle]
pub extern "system" fn Java_com_afif_nativeshader_NativeCore_nativeReadFile(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jstring {
    let key = read_jstring(&mut env, &path);
    let guard = state().lock().unwrap();
    let content = guard.files.get(&key).map(|f| f.content.as_str()).unwrap_or("");
    to_jstring(&env, content)
}

#[no_mangle]
pub extern "system" fn Java_com_afif_nativeshader_NativeCore_nativeWriteFile(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
    content: JString,
) -> jboolean {
    let key = read_jstring(&mut env, &path);
    let val = read_jstring(&mut env, &content);
    let mut guard = state().lock().unwrap();
    if let Some(entry) = guard.files.get_mut(&key) {
        entry.write(val);
    } else {
        guard.files.insert(key, FileEntry::new(val));
    }
    JNI_TRUE
}

#[no_mangle]
pub extern "system" fn Java_com_afif_nativeshader_NativeCore_nativeCreateFile(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jboolean {
    let key = read_jstring(&mut env, &path).trim().to_string();
    if key.is_empty() {
        return JNI_FALSE;
    }
    let mut guard = state().lock().unwrap();
    if guard.files.contains_key(&key) {
        return JNI_FALSE;
    }
    guard.files.insert(key, FileEntry::new(String::new()));
    JNI_TRUE
}

#[no_mangle]
pub extern "system" fn Java_com_afif_nativeshader_NativeCore_nativeDeleteFile(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jboolean {
    let key = read_jstring(&mut env, &path);
    let mut guard = state().lock().unwrap();
    if guard.files.remove(&key).is_some() { JNI_TRUE } else { JNI_FALSE }
}

#[no_mangle]
pub extern "system" fn Java_com_afif_nativeshader_NativeCore_nativeUndo(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jstring {
    let key = read_jstring(&mut env, &path);
    let mut guard = state().lock().unwrap();
    let res = guard.files.get_mut(&key).and_then(|e| e.undo()).map(|s| s.to_string());
    to_jstring(&env, res.as_deref().unwrap_or(""))
}

#[no_mangle]
pub extern "system" fn Java_com_afif_nativeshader_NativeCore_nativeRedo(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jstring {
    let key = read_jstring(&mut env, &path);
    let mut guard = state().lock().unwrap();
    let res = guard.files.get_mut(&key).and_then(|e| e.redo()).map(|s| s.to_string());
    to_jstring(&env, res.as_deref().unwrap_or(""))
}

#[no_mangle]
pub extern "system" fn Java_com_afif_nativeshader_NativeCore_nativeCanUndo(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jboolean {
    let key = read_jstring(&mut env, &path);
    let guard = state().lock().unwrap();
    let ok = guard.files.get(&key).map(|e| e.can_undo()).unwrap_or(false);
    if ok { JNI_TRUE } else { JNI_FALSE }
}

#[no_mangle]
pub extern "system" fn Java_com_afif_nativeshader_NativeCore_nativeCanRedo(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jboolean {
    let key = read_jstring(&mut env, &path);
    let guard = state().lock().unwrap();
    let ok = guard.files.get(&key).map(|e| e.can_redo()).unwrap_or(false);
    if ok { JNI_TRUE } else { JNI_FALSE }
}

#[no_mangle]
pub extern "system" fn Java_com_afif_nativeshader_NativeCore_nativeClearFiles(
    _env: JNIEnv,
    _class: JClass,
) -> jboolean {
    let mut guard = state().lock().unwrap();
    guard.files.clear();
    JNI_TRUE
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_is_valid_package() {
        assert!(is_valid_package("com.afif.nativeide"));
        assert!(is_valid_package("id.app_1.demo"));
        assert!(!is_valid_package("single"));
        assert!(!is_valid_package("Com.Upper.Case"));
        assert!(!is_valid_package("com..empty"));
    }

    #[test]
    fn test_search_positions() {
        assert_eq!(search_positions("Halo halo HALO", "halo"), vec![0, 5, 10]);
        assert!(search_positions("abc", "").is_empty());
    }

    #[test]
    fn test_delta_undo_redo() {
        let mut entry = FileEntry::new("fun main() { println(\"hi\") }".to_string());
        entry.write("fun main() { println(\"halo dunia\") }".to_string());
        entry.write("fun main() { println(\"halo 👋\") }".to_string());
        assert!(entry.can_undo());
        assert_eq!(entry.undo().unwrap(), "fun main() { println(\"halo dunia\") }");
        assert_eq!(entry.undo().unwrap(), "fun main() { println(\"hi\") }");
        assert!(!entry.can_undo());
        assert_eq!(entry.redo().unwrap(), "fun main() { println(\"halo dunia\") }");
    }

    #[test]
    fn test_highlight_tokens_basic() {
        let toks = highlight_tokens("fun Main() { val x = 42 // ok\n}", "kt");
        assert!(toks.contains(",k\n"));
        assert!(toks.contains(",t\n"));
        assert!(toks.contains(",n\n"));
        assert!(toks.contains(",c\n"));
    }
}
