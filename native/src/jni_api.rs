//! JNI bindings for `app.checkmate.core.NativeCore` (a Kotlin `object`).

use jni::objects::{JByteArray, JObject, JString};
use jni::sys::{jint, jstring};
use jni::JNIEnv;

use crate::{packfile, review, rules};

fn get(env: &mut JNIEnv, s: &JString) -> String {
    env.get_string(s).map(|s| s.into()).unwrap_or_default()
}

fn ret(env: &mut JNIEnv, s: &str) -> jstring {
    env.new_string(s).map(|j| j.into_raw()).unwrap_or(std::ptr::null_mut())
}

macro_rules! str_fn {
    ($name:ident, |$a:ident| $body:expr) => {
        #[unsafe(no_mangle)]
        pub extern "system" fn $name(mut env: JNIEnv, _this: JObject, a: JString) -> jstring {
            let $a = get(&mut env, &a);
            let out: String = $body;
            ret(&mut env, &out)
        }
    };
    ($name:ident, |$a:ident, $b:ident| $body:expr) => {
        #[unsafe(no_mangle)]
        pub extern "system" fn $name(mut env: JNIEnv, _this: JObject, a: JString, b: JString) -> jstring {
            let $a = get(&mut env, &a);
            let $b = get(&mut env, &b);
            let out: String = $body;
            ret(&mut env, &out)
        }
    };
}

str_fn!(Java_app_checkmate_core_NativeCore_legalMoves, |fen| rules::legal_moves(&fen));
str_fn!(Java_app_checkmate_core_NativeCore_play, |fen, uci| rules::play(&fen, &uci).unwrap_or_default());
str_fn!(Java_app_checkmate_core_NativeCore_sanToUci, |fen, san| rules::san_to_uci(&fen, &san).unwrap_or_default());
str_fn!(Java_app_checkmate_core_NativeCore_lineToSan, |fen, line| rules::line_to_san(&fen, &line));
str_fn!(Java_app_checkmate_core_NativeCore_validateFen, |fen| rules::validate_fen(&fen));
str_fn!(Java_app_checkmate_core_NativeCore_parsePgn, |pgn| rules::parse_pgn(&pgn));
str_fn!(Java_app_checkmate_core_NativeCore_review, |input| match review::review(&input) {
    Ok(s) => s,
    Err(e) => format!("E\t{e}\n"),
});

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_checkmate_core_NativeCore_status(mut env: JNIEnv, _this: JObject, fen: JString) -> jint {
    let fen = get(&mut env, &fen);
    rules::status(&fen)
}

/// Decompresses one puzzle-pack chunk; returns its text ("" on error).
#[unsafe(no_mangle)]
pub extern "system" fn Java_app_checkmate_core_NativeCore_decodeChunk(mut env: JNIEnv, _this: JObject, data: JByteArray) -> jstring {
    let bytes = env.convert_byte_array(&data).unwrap_or_default();
    let out = packfile::decode_chunk(&bytes).unwrap_or_default();
    ret(&mut env, &out)
}
