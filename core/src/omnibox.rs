pub const HOME_URL: &str = "https://www.google.com/";
pub const SEARCH_URL_BASE: &str = "https://www.google.com/search?q=";

pub fn resolve_address(input: &str) -> String {
    let input = input.trim();
    if input.is_empty() {
        return HOME_URL.to_string();
    }
    if has_web_scheme(input) {
        return input.to_string();
    }
    if looks_like_host(input) {
        return format!("https://{input}");
    }
    format!("{SEARCH_URL_BASE}{}", percent_encode_query(input))
}

fn has_web_scheme(input: &str) -> bool {
    let lower = input.to_ascii_lowercase();
    for scheme in ["http://", "https://"] {
        if let Some(rest) = lower.strip_prefix(scheme) {
            return !rest.is_empty() && !input.chars().any(char::is_whitespace);
        }
    }
    false
}

fn looks_like_host(input: &str) -> bool {
    if input.chars().any(char::is_whitespace) {
        return false;
    }
    let authority_end = input.find(['/', '?', '#']).unwrap_or(input.len());
    let authority = &input[..authority_end];
    if authority.is_empty() {
        return false;
    }
    let mut parts = authority.splitn(2, ':');
    let host = parts.next().unwrap_or("");
    if let Some(port) = parts.next() {
        if port.is_empty() || !port.chars().all(|c| c.is_ascii_digit()) {
            return false;
        }
    }
    if host.eq_ignore_ascii_case("localhost") {
        return true;
    }
    if !host.contains('.') {
        return false;
    }
    let labels_valid = host.split('.').all(|label| {
        !label.is_empty() && label.chars().all(|c| c.is_ascii_alphanumeric() || c == '-')
    });
    if !labels_valid {
        return false;
    }
    if host
        .split('.')
        .all(|label| label.chars().all(|c| c.is_ascii_digit()))
    {
        return host.matches('.').count() == 3;
    }
    let last = host.rsplit('.').next().unwrap_or("");
    last.len() >= 2 && last.chars().any(|c| c.is_ascii_alphabetic())
}

fn percent_encode_query(query: &str) -> String {
    const HEX: &[u8; 16] = b"0123456789ABCDEF";
    let mut out = String::with_capacity(query.len());
    for &byte in query.as_bytes() {
        if byte.is_ascii_alphanumeric() || matches!(byte, b'-' | b'_' | b'.' | b'~') {
            out.push(byte as char);
        } else {
            out.push('%');
            out.push(HEX[(byte >> 4) as usize] as char);
            out.push(HEX[(byte & 0x0f) as usize] as char);
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn empty_input_goes_home() {
        assert_eq!(resolve_address("  "), HOME_URL);
    }

    #[test]
    fn plain_domain_gets_https() {
        assert_eq!(resolve_address("example.com"), "https://example.com");
        assert_eq!(
            resolve_address("rust-lang.org/docs?q=1"),
            "https://rust-lang.org/docs?q=1"
        );
    }

    #[test]
    fn scheme_is_kept() {
        assert_eq!(resolve_address("http://example.com"), "http://example.com");
        assert_eq!(
            resolve_address("HTTPS://example.com/a"),
            "HTTPS://example.com/a"
        );
    }

    #[test]
    fn localhost_and_ip() {
        assert_eq!(resolve_address("localhost:3000"), "https://localhost:3000");
        assert_eq!(resolve_address("192.168.1.1"), "https://192.168.1.1");
    }

    #[test]
    fn words_become_search() {
        assert_eq!(
            resolve_address("rust browser"),
            "https://www.google.com/search?q=rust%20browser"
        );
        assert_eq!(
            resolve_address("rust"),
            "https://www.google.com/search?q=rust"
        );
        assert_eq!(
            resolve_address("apa itu http?"),
            "https://www.google.com/search?q=apa%20itu%20http%3F"
        );
    }

    #[test]
    fn non_web_schemes_are_searched_not_opened() {
        assert_eq!(
            resolve_address("javascript:alert(1)"),
            "https://www.google.com/search?q=javascript%3Aalert%281%29"
        );
        assert_eq!(
            resolve_address("file:///etc/passwd"),
            "https://www.google.com/search?q=file%3A%2F%2F%2Fetc%2Fpasswd"
        );
    }

    #[test]
    fn invalid_hosts_are_searched() {
        assert_eq!(
            resolve_address("example..com"),
            "https://www.google.com/search?q=example..com"
        );
        assert_eq!(
            resolve_address("example.c"),
            "https://www.google.com/search?q=example.c"
        );
        assert_eq!(
            resolve_address("example.123"),
            "https://www.google.com/search?q=example.123"
        );
        assert_eq!(
            resolve_address("host:abc"),
            "https://www.google.com/search?q=host%3Aabc"
        );
    }
}
