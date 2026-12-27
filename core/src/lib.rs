uniffi::setup_scaffolding!();

/// M0 check: proves Kotlin can call Rust on the device. Replaced by search in M1.
#[uniffi::export]
pub fn hello(name: String) -> String {
    format!("Hello {name}, from Rust on {}", std::env::consts::ARCH)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn hello_handles_non_ascii() {
        assert!(hello("Köpenick".into()).starts_with("Hello Köpenick, from Rust on "));
    }
}
