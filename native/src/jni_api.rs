//! JNI bindings for `app.checkmate.core.NativeCore` (a Kotlin `object`).

use jni::objects::{JObject, JString};
use jni::sys::{jboolean, jint, jlong, jstring};
use jni::JNIEnv;
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};

use crate::{pack, review, rules};

static IMPORT_PROGRESS: AtomicU64 = AtomicU64::new(0);
static IMPORT_CANCEL: AtomicBool = AtomicBool::new(false);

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

/// Blocking import; call from a background thread. Returns "OK\t<count>" or "E\t<message>".
#[unsafe(no_mangle)]
pub extern "system" fn Java_app_checkmate_core_NativeCore_importPack(
    mut env: JNIEnv,
    _this: JObject,
    src: JString,
    dst: JString,
    min_popularity: jint,
    validate: jboolean,
) -> jstring {
    let src = PathBuf::from(get(&mut env, &src));
    let dst = PathBuf::from(get(&mut env, &dst));
    IMPORT_PROGRESS.store(0, Ordering::Relaxed);
    IMPORT_CANCEL.store(false, Ordering::Relaxed);
    let opts = pack::ImportOpts { min_popularity, validate: validate != 0, ..Default::default() };
    let out = match pack::import(&src, &dst, &opts, &IMPORT_PROGRESS, &IMPORT_CANCEL) {
        Ok(n) => format!("OK\t{n}"),
        Err(e) => format!("E\t{e}"),
    };
    ret(&mut env, &out)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_checkmate_core_NativeCore_importProgress(_env: JNIEnv, _this: JObject) -> jlong {
    IMPORT_PROGRESS.load(Ordering::Relaxed) as jlong
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_checkmate_core_NativeCore_cancelImport(_env: JNIEnv, _this: JObject) {
    IMPORT_CANCEL.store(true, Ordering::Relaxed);
}
