use jni::objects::JClass;
use jni::sys::jstring;
use jni::JNIEnv;

#[no_mangle]
pub extern "system" fn Java_com_example_rustapp_MainActivity_greetingFromRust(
    env: JNIEnv,
    _class: JClass,
) -> jstring {
    let output = env
        .new_string("Halo dari Rust (JNI arm64-v8a release)!")
        .expect("Gagal membuat string JNI");
    output.into_raw()
}
