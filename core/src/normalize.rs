/// Normalises text for indexing and for querying. Both sides must use this function.
///
/// Lowercases, spells out umlauts and `ß`, drops other accents, turns punctuation into
/// spaces and expands `str` / `str.` to `strasse`, as a word or as a suffix.
pub fn normalize(text: &str) -> String {
    let mut plain = String::with_capacity(text.len() + 8);
    for c in text.chars().flat_map(char::to_lowercase) {
        match c {
            'ß' => plain.push_str("ss"),
            'ä' | 'æ' => plain.push_str("ae"),
            'ö' | 'ø' | 'œ' => plain.push_str("oe"),
            'ü' => plain.push_str("ue"),
            // Decomposed umlaut: the base letter is already there.
            '\u{308}' if plain.ends_with(['a', 'o', 'u']) => plain.push('e'),
            '\u{300}'..='\u{36f}' => {}
            // Inside words: "McDonald's" and "McDonalds" must match.
            '\'' | '’' | '‘' | '`' | '´' | '\u{ad}' | '\u{200b}'..='\u{200d}' => {}
            c if c.is_alphanumeric() => plain.push(strip_accent(c)),
            _ => plain.push(' '),
        }
    }

    let mut out = String::with_capacity(plain.len() + 8);
    for word in plain.split_whitespace() {
        if !out.is_empty() {
            out.push(' ');
        }
        out.push_str(word);
        if word.ends_with("str") {
            out.push_str("asse");
        }
    }
    out
}

/// Like [`normalize`], but also joins a letter to its number: "12 A" becomes "12a".
pub fn normalize_house_number(number: &str) -> String {
    let mut out = String::new();
    for token in normalize(number).split(' ') {
        let joins = is_letter(token) && out.ends_with(|c: char| c.is_ascii_digit());
        if !joins && !out.is_empty() {
            out.push(' ');
        }
        out.push_str(token);
    }
    out
}

pub(crate) fn is_letter(token: &str) -> bool {
    token.len() == 1 && token.as_bytes()[0].is_ascii_alphabetic()
}

/// Accents common in European names. Umlauts are handled before this.
fn strip_accent(c: char) -> char {
    match c {
        'à' | 'á' | 'â' | 'ã' | 'å' | 'ā' | 'ă' | 'ą' => 'a',
        'ç' | 'ć' | 'č' => 'c',
        'ď' | 'đ' => 'd',
        'è' | 'é' | 'ê' | 'ë' | 'ē' | 'ę' | 'ě' => 'e',
        'ğ' => 'g',
        'ì' | 'í' | 'î' | 'ï' | 'ī' | 'ı' => 'i',
        'ł' => 'l',
        'ñ' | 'ń' | 'ň' => 'n',
        'ò' | 'ó' | 'ô' | 'õ' | 'ō' | 'ő' => 'o',
        'ř' => 'r',
        'ś' | 'ş' | 'š' | 'ș' => 's',
        'ť' | 'ț' => 't',
        'ù' | 'ú' | 'û' | 'ū' | 'ů' | 'ű' => 'u',
        'ý' | 'ÿ' => 'y',
        'ź' | 'ż' | 'ž' => 'z',
        _ => c,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[track_caller]
    fn check(cases: &[(&str, &str)]) {
        for (input, expected) in cases {
            assert_eq!(normalize(input), *expected, "input: {input:?}");
        }
    }

    #[test]
    fn case_and_whitespace() {
        check(&[
            ("", ""),
            ("  \t ", ""),
            ("  Unter   den\tLinden ", "unter den linden"),
            ("KaDeWe", "kadewe"),
        ]);
    }

    #[test]
    fn umlauts_and_eszett() {
        check(&[
            ("Köpenick", "koepenick"),
            ("Koepenick", "koepenick"),
            ("KÖPENICK", "koepenick"),
            ("Ko\u{308}penick", "koepenick"),
            ("Schloß", "schloss"),
            ("GROẞ", "gross"),
            ("Übergang Änderung", "uebergang aenderung"),
        ]);
    }

    #[test]
    fn street_spellings_agree() {
        for s in ["Torstraße", "Torstrasse", "Torstr.", "torstr", "TORSTRAẞE"] {
            assert_eq!(normalize(s), "torstrasse", "input: {s:?}");
        }
        for s in ["Berliner Straße", "Berliner Str.", "berliner str"] {
            assert_eq!(normalize(s), "berliner strasse", "input: {s:?}");
        }
        check(&[
            ("Str. des 17. Juni", "strasse des 17 juni"),
            ("Torstr.12", "torstrasse 12"),
        ]);
    }

    #[test]
    fn str_inside_a_word_is_kept() {
        check(&[
            ("Strausberger Platz", "strausberger platz"),
            ("Straßenbahn", "strassenbahn"),
            ("Industriestr.", "industriestrasse"),
        ]);
    }

    #[test]
    fn punctuation() {
        check(&[
            ("Karl-Marx-Allee", "karl marx allee"),
            (
                "S+U Alexanderplatz/Dircksenstr.",
                "s u alexanderplatz dircksenstrasse",
            ),
            ("McDonald’s", "mcdonalds"),
            ("...", ""),
        ]);
    }

    #[test]
    fn accents_and_other_scripts() {
        check(&[
            ("Café Crème", "cafe creme"),
            ("Cafe\u{301}", "cafe"),
            ("Hasır Şiş", "hasir sis"),
            ("İstanbul", "istanbul"),
            ("Кафе", "кафе"),
        ]);
    }

    #[test]
    fn normalising_twice_changes_nothing() {
        for s in ["Str. des 17. Juni", "Schloßstr.", "Café Ü", "S+U Bhf. Zoo"] {
            assert_eq!(normalize(&normalize(s)), normalize(s));
        }
    }

    #[test]
    fn house_numbers() {
        for (input, expected) in [
            ("12", "12"),
            ("12A", "12a"),
            ("12 a", "12a"),
            ("12-14", "12 14"),
            ("12 / 13 b", "12 13b"),
            ("", ""),
        ] {
            assert_eq!(normalize_house_number(input), expected, "input: {input:?}");
        }
    }
}
