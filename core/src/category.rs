//! Groups raw OSM types into the few categories people look for, and finds them in what was
//! typed. This table is the only place that says what belongs to a category.

use crate::normalize;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, uniffi::Enum)]
pub enum Category {
    Coffee,
    Restaurant,
    FastFood,
    Bar,
    Supermarket,
    Bakery,
    Pharmacy,
    Doctor,
    Cash,
    Toilet,
    DrinkingWater,
    Hotel,
    Park,
    Culture,
    Bike,
}

/// A category to offer for what was typed, such as cafés in Kreuzberg.
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct CategoryOffer {
    pub category: Category,
    /// The name of a district, or none for everywhere.
    pub area: Option<String>,
}

struct Entry {
    category: Category,
    /// Values of `Place::kind`.
    kinds: &'static [&'static str],
    /// What people type, in English and German, already normalised. Plurals are listed only
    /// if they do not start with the singular: "bars" is covered by `matches_plural`.
    words: &'static [&'static str],
}

const TABLE: &[Entry] = &[
    Entry {
        category: Category::Coffee,
        kinds: &["cafe", "coffee"],
        words: &["cafe", "coffee", "coffee shop", "kaffee", "kaffeehaus"],
    },
    Entry {
        category: Category::Restaurant,
        kinds: &["restaurant", "food_court"],
        words: &["restaurant", "food", "essen", "gaststaette"],
    },
    Entry {
        category: Category::FastFood,
        kinds: &["fast_food"],
        words: &["fast food", "fastfood", "imbiss", "snack", "takeaway"],
    },
    Entry {
        category: Category::Bar,
        kinds: &["bar", "pub", "biergarten"],
        words: &["bar", "pub", "kneipe", "biergarten", "beer garden"],
    },
    Entry {
        category: Category::Supermarket,
        kinds: &["supermarket"],
        words: &[
            "supermarket",
            "supermarkt",
            "supermaerkte",
            "groceries",
            "grocery",
            "lebensmittel",
        ],
    },
    Entry {
        category: Category::Bakery,
        kinds: &["bakery", "pastry"],
        words: &[
            "bakery",
            "bakeries",
            "baecker",
            "baeckerei",
            "konditorei",
            "pastry",
        ],
    },
    Entry {
        category: Category::Pharmacy,
        kinds: &["pharmacy"],
        words: &["pharmacy", "pharmacies", "apotheke"],
    },
    Entry {
        category: Category::Doctor,
        kinds: &["doctors", "clinic"],
        words: &["doctor", "arzt", "aerzte", "arztpraxis", "clinic", "praxis"],
    },
    Entry {
        category: Category::Cash,
        kinds: &["atm", "bank"],
        words: &[
            "atm",
            "bank",
            "bargeld",
            "cash",
            "cash machine",
            "geldautomat",
        ],
    },
    Entry {
        category: Category::Toilet,
        kinds: &["toilets"],
        words: &[
            "toilet",
            "toilette",
            "public toilet",
            "oeffentliche toilette",
            "wc",
            "klo",
            "restroom",
            "bathroom",
        ],
    },
    Entry {
        category: Category::DrinkingWater,
        kinds: &["drinking_water"],
        words: &[
            "drinking water",
            "water",
            "trinkwasser",
            "trinkbrunnen",
            "wasser",
        ],
    },
    Entry {
        category: Category::Hotel,
        kinds: &["hotel", "hostel", "guest_house", "motel"],
        words: &["hotel", "hostel", "motel", "guest house", "pension"],
    },
    Entry {
        category: Category::Park,
        kinds: &["park"],
        words: &["park"],
    },
    Entry {
        category: Category::Culture,
        kinds: &["museum", "gallery", "theatre", "cinema", "arts_centre"],
        words: &[
            "culture",
            "kultur",
            "museum",
            "museen",
            "gallery",
            "galleries",
            "galerie",
            "theatre",
            "theater",
            "cinema",
            "kino",
        ],
    },
    Entry {
        category: Category::Bike,
        kinds: &["bicycle", "bicycle_repair_station"],
        words: &[
            "bike",
            "bike shop",
            "bike repair",
            "bicycle",
            "fahrrad",
            "fahrraeder",
            "fahrradladen",
            "fahrradwerkstatt",
        ],
    },
];

/// Ignored, because nearby is the default anyway.
const NEARBY: &[&str] = &[
    "near me",
    "nearby",
    "in der naehe",
    "in meiner naehe",
    "um die ecke",
];

/// Connects a category with a district, as in "coffee in kreuzberg".
const IN: &str = "in";

/// Shorter beginnings of a word say too little: "ba" is a bar, a bakery or a bank.
const MIN_PREFIX: usize = 3;

/// Offers beyond this would push the places off the screen.
const MAX_OFFERS: usize = 3;

impl Category {
    pub const ALL: [Self; TABLE.len()] = {
        let mut all = [Self::Coffee; TABLE.len()];
        let mut i = 0;
        while i < all.len() {
            all[i] = TABLE[i].category;
            i += 1;
        }
        all
    };

    /// The values of `Place::kind` that belong to this category.
    pub fn kinds(self) -> &'static [&'static str] {
        let entry = TABLE.iter().find(|entry| entry.category == self);
        entry.expect("every category is in the table").kinds
    }
}

/// Finds categories in a normalised query. `districts` is called only if a category word is
/// followed or preceded by something else, and returns district names, most local first and
/// separated by ", ".
pub(crate) fn offers<E>(
    query: &str,
    districts: impl FnOnce() -> Result<Vec<String>, E>,
) -> Result<Vec<CategoryOffer>, E> {
    let query = without_nearby(query);
    // What is left of the query once the category is taken out.
    let mut found: Vec<(Category, &str)> = Vec::new();
    for entry in TABLE {
        let rest = entry
            .words
            .iter()
            .filter_map(|word| rest_after(query, word))
            .min_by_key(|rest| rest.len());
        found.extend(rest.map(|rest| (entry.category, rest)));
    }
    let mut offers = Vec::new();
    let mut areas: Vec<Area> = Vec::new();
    if found.iter().any(|(_, rest)| !rest.is_empty()) {
        areas = Area::all(&districts()?);
    }
    for (category, rest) in found {
        if rest.is_empty() {
            offers.push(CategoryOffer {
                category,
                area: None,
            });
        } else {
            offers.extend(matching(&areas, rest).map(|area| CategoryOffer {
                category,
                area: Some(area.name.clone()),
            }));
        }
    }
    offers.truncate(MAX_OFFERS);
    Ok(offers)
}

fn without_nearby(query: &str) -> &str {
    NEARBY
        .iter()
        .find_map(|phrase| query.strip_suffix(phrase)?.strip_suffix(' '))
        .unwrap_or(query)
}

/// Takes a category word off the start or the end of the query. At the end it may be unfinished.
fn rest_after<'a>(query: &'a str, word: &str) -> Option<&'a str> {
    if is_word(query, word) || is_beginning(query, word) {
        return Some("");
    }
    // "coffee kreuzberg", "coffee in kreuzberg"
    let first = (query.match_indices(' ').rev()).find(|(i, _)| is_word(&query[..*i], word));
    if let Some((i, _)) = first {
        let rest = &query[i + 1..];
        let area = rest.strip_prefix(IN).and_then(|r| r.strip_prefix(' '));
        return Some(area.unwrap_or(rest));
    }
    // "kreuzberg coffee", "kreuzberg cof"
    let last = query.match_indices(' ').find(|(i, _)| {
        let end = &query[i + 1..];
        is_word(end, word) || is_beginning(end, word)
    });
    last.map(|(i, _)| &query[..i])
}

fn is_word(typed: &str, word: &str) -> bool {
    typed == word || matches_plural(typed, word)
}

/// English "-s" and German "-n", "-en", "-s": "bars", "apotheken", "banken", "kinos".
fn matches_plural(typed: &str, word: &str) -> bool {
    matches!(typed.strip_prefix(word), Some("s" | "n" | "en"))
}

fn is_beginning(typed: &str, word: &str) -> bool {
    typed.len() >= MIN_PREFIX && word.starts_with(typed)
}

struct Area {
    name: String,
    norm: String,
}

impl Area {
    /// "Wedding, Mitte" gives both Wedding and Mitte. Sorted by name, without duplicates.
    fn all(districts: &[String]) -> Vec<Self> {
        let mut names: Vec<&str> = districts.iter().flat_map(|d| d.split(", ")).collect();
        names.sort_unstable();
        names.dedup();
        names
            .into_iter()
            .map(|name| Self {
                name: name.to_string(),
                norm: normalize(name),
            })
            .collect()
    }
}

/// The district with exactly this name, or else all that start with it.
fn matching<'a>(areas: &'a [Area], typed: &'a str) -> impl Iterator<Item = &'a Area> {
    let exact = areas.iter().any(|area| area.norm == typed);
    areas.iter().filter(move |area| match exact {
        true => area.norm == typed,
        false => typed.len() >= MIN_PREFIX && area.norm.starts_with(typed),
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::convert::Infallible;

    fn offered(query: &str) -> Vec<(Category, Option<String>)> {
        let districts = [
            "Kreuzberg, Friedrichshain-Kreuzberg",
            "Friedrichshain, Friedrichshain-Kreuzberg",
            "Schöneberg, Tempelhof-Schöneberg",
            "Wedding, Mitte",
            "Mitte",
        ];
        let districts = || Ok::<_, Infallible>(districts.map(String::from).to_vec());
        let offers = offers(&normalize(query), districts).unwrap();
        offers.into_iter().map(|o| (o.category, o.area)).collect()
    }

    #[test]
    fn table_is_consistent() {
        for (i, entry) in TABLE.iter().enumerate() {
            for word in entry.words {
                assert_eq!(normalize(word), *word);
            }
            for other in &TABLE[..i] {
                assert_ne!(entry.category, other.category);
                assert!(!entry.kinds.iter().any(|k| other.kinds.contains(k)));
                assert!(!entry.words.iter().any(|w| other.words.contains(w)));
            }
        }
    }

    #[test]
    fn words_in_both_languages() {
        use Category::*;
        for (query, category) in [
            ("coffee", Coffee),
            ("Café", Coffee),
            ("cafés", Coffee),
            ("Kaffee", Coffee),
            ("pharmacy", Pharmacy),
            ("Apotheken", Pharmacy),
            ("toilets", Toilet),
            ("öffentliche Toiletten", Toilet),
            ("WC", Toilet),
            ("Bäckerei", Bakery),
            ("Ärzte", Doctor),
            ("Banken", Cash),
            ("bike shops", Bike),
            ("fast food", FastFood),
        ] {
            assert_eq!(offered(query), [(category, None)], "{query}");
        }
    }

    #[test]
    fn unfinished_words() {
        assert_eq!(offered("cof"), [(Category::Coffee, None)]);
        assert_eq!(offered("fast f"), [(Category::FastFood, None)]);
        assert!(offered("co").is_empty());
        assert!(offered("").is_empty());
    }

    #[test]
    fn nearby_is_ignored() {
        for query in ["coffee near me", "Kaffee in der Nähe", "coffee nearby"] {
            assert_eq!(offered(query), [(Category::Coffee, None)], "{query}");
        }
        assert!(offered("near me").is_empty());
    }

    #[test]
    fn districts() {
        for query in [
            "coffee kreuzberg",
            "Kreuzberg coffee",
            "Cafés in Kreuzberg",
            "coffee kreuz",
            "kreuzberg cof",
        ] {
            let expected = [(Category::Coffee, Some("Kreuzberg".into()))];
            assert_eq!(offered(query), expected, "{query}");
        }
        assert_eq!(
            offered("wc schöneberg"),
            [(Category::Toilet, Some("Schöneberg".into()))]
        );
        // Several districts fit until one of them is typed in full.
        let areas =
            |query| -> Vec<_> { offered(query).into_iter().map(|o| o.1.unwrap()).collect() };
        assert_eq!(
            areas("bar friedrichs"),
            ["Friedrichshain", "Friedrichshain-Kreuzberg"]
        );
        assert_eq!(areas("bar friedrichshain"), ["Friedrichshain"]);
    }

    #[test]
    fn names_are_not_categories() {
        for query in [
            "coffee fellows",
            "barbarossaplatz",
            "parkstraße",
            "deutsche bank",
            "museum für naturkunde",
            "torstr 12",
            "kreuzberg",
        ] {
            assert!(offered(query).is_empty(), "{query}");
        }
    }
}
