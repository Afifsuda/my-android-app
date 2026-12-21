use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jint, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;
use std::collections::BTreeMap;
use std::sync::{Mutex, OnceLock};

struct FileEntry {
    content: String,
    history: Vec<String>,
    history_index: usize,
}

impl FileEntry {
    fn new(content: String) -> Self {
        Self {
            history: vec![content.clone()],
            content,
            history_index: 0,
        }
    }

    fn write(&mut self, next: String) {
        if self.content == next {
            return;
        }
        self.content = next.clone();
        self.history.truncate(self.history_index + 1);
        self.history.push(next);
        if self.history.len() > 100 {
            self.history.remove(0);
        } else {
            self.history_index += 1;
        }
    }

    fn undo(&mut self) -> Option<&str> {
        if self.history_index == 0 {
            return None;
        }
        self.history_index -= 1;
        self.content = self.history[self.history_index].clone();
        Some(&self.content)
    }

    fn redo(&mut self) -> Option<&str> {
        if self.history_index + 1 >= self.history.len() {
            return None;
        }
        self.history_index += 1;
        self.content = self.history[self.history_index].clone();
        Some(&self.content)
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
                "# CloudIDE Native (Kotlin + Rust)\n\nUI ditulis dengan Kotlin native (tanpa WebView).\nKontrol, file store, search, dan undo/redo ditangani oleh Rust via JNI.\n".to_string(),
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

#[no_mangle]
pub extern "system" fn Java_com_afif_nativeide_NativeCore_nativeInit(
    env: JNIEnv,
    _class: JClass,
) -> jstring {
    let _ = state();
    to_jstring(&env, "Rust Core v1.0 · arm64-v8a")
}

#[no_mangle]
pub extern "system" fn Java_com_afif_nativeide_NativeCore_nativeValidatePackage(
    mut env: JNIEnv,
    _class: JClass,
    pkg: JString,
) -> jboolean {
    let s = read_jstring(&mut env, &pkg);
    if is_valid_package(s.trim()) {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

#[no_mangle]
pub extern "system" fn Java_com_afif_nativeide_NativeCore_nativeCountLines(
    mut env: JNIEnv,
    _class: JClass,
    text: JString,
) -> jint {
    let s = read_jstring(&mut env, &text);
    let count = s.bytes().filter(|&b| b == b'\n').count() + 1;
    count as jint
}

#[no_mangle]
pub extern "system" fn Java_com_afif_nativeide_NativeCore_nativeSearchAll(
    mut env: JNIEnv,
    _class: JClass,
    text: JString,
    query: JString,
) -> jstring {
    let haystack = read_jstring(&mut env, &text).to_lowercase();
    let needle = read_jstring(&mut env, &query).to_lowercase();
    if needle.is_empty() {
        return to_jstring(&env, "");
    }
    let mut positions: Vec<String> = Vec::new();
    let mut byte_idx = 0usize;
    while let Some(found) = haystack[byte_idx..].find(&needle) {
        let abs_byte = byte_idx + found;
        let char_idx = haystack[..abs_byte].chars().count();
        positions.push(char_idx.to_string());
        byte_idx = abs_byte + needle.len();
    }
    to_jstring(&env, &positions.join(","))
}

#[no_mangle]
pub extern "system" fn Java_com_afif_nativeide_NativeCore_nativeGetFileList(
    env: JNIEnv,
    _class: JClass,
) -> jstring {
    let guard = state().lock().unwrap();
    let joined = guard
        .files
        .keys()
        .cloned()
        .collect::<Vec<_>>()
        .join("\n");
    to_jstring(&env, &joined)
}

#[no_mangle]
pub extern "system" fn Java_com_afif_nativeide_NativeCore_nativeReadFile(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jstring {
    let key = read_jstring(&mut env, &path);
    let guard = state().lock().unwrap();
    let content = guard
        .files
        .get(&key)
        .map(|f| f.content.as_str())
        .unwrap_or("");
    to_jstring(&env, content)
}

#[no_mangle]
pub extern "system" fn Java_com_afif_nativeide_NativeCore_nativeWriteFile(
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
pub extern "system" fn Java_com_afif_nativeide_NativeCore_nativeCreateFile(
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
pub extern "system" fn Java_com_afif_nativeide_NativeCore_nativeDeleteFile(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jboolean {
    let key = read_jstring(&mut env, &path);
    let mut guard = state().lock().unwrap();
    if guard.files.remove(&key).is_some() {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

#[no_mangle]
pub extern "system" fn Java_com_afif_nativeide_NativeCore_nativeUndo(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jstring {
    let key = read_jstring(&mut env, &path);
    let mut guard = state().lock().unwrap();
    let res = guard
        .files
        .get_mut(&key)
        .and_then(|e| e.undo())
        .map(|s| s.to_string());
    match res {
        Some(text) => to_jstring(&env, &text),
        None => to_jstring(&env, ""),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_afif_nativeide_NativeCore_nativeRedo(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jstring {
    let key = read_jstring(&mut env, &path);
    let mut guard = state().lock().unwrap();
    let res = guard
        .files
        .get_mut(&key)
        .and_then(|e| e.redo())
        .map(|s| s.to_string());
    match res {
        Some(text) => to_jstring(&env, &text),
        None => to_jstring(&env, ""),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_afif_nativeide_NativeCore_nativeCanUndo(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jboolean {
    let key = read_jstring(&mut env, &path);
    let guard = state().lock().unwrap();
    let ok = guard
        .files
        .get(&key)
        .map(|e| e.history_index > 0)
        .unwrap_or(false);
    if ok { JNI_TRUE } else { JNI_FALSE }
}

#[no_mangle]
pub extern "system" fn Java_com_afif_nativeide_NativeCore_nativeCanRedo(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jboolean {
    let key = read_jstring(&mut env, &path);
    let guard = state().lock().unwrap();
    let ok = guard
        .files
        .get(&key)
        .map(|e| e.history_index + 1 < e.history.len())
        .unwrap_or(false);
    if ok { JNI_TRUE } else { JNI_FALSE }
}

#[no_mangle]
pub extern "system" fn Java_com_afif_nativeide_NativeCore_nativeClearFiles(
    _env: JNIEnv,
    _class: JClass,
) -> jboolean {
    let mut guard = state().lock().unwrap();
    guard.files.clear();
    JNI_TRUE
}
