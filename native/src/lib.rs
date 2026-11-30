//! checkmate_core — native chess core for the Checkmate Android app.

pub mod pack;
pub mod review;
pub mod rules;

#[cfg(any(target_os = "android", feature = "jni-host"))]
mod jni_api;
