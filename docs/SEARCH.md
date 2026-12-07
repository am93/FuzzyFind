# Search

`FuzzySearchEngine` (pure JDK, thread-safe, no I/O) implements `SearchEngine` over `ArtifactIndex` views.

## Normalisation

Text is lower-cased and split into words at separators (`_ . - : / space`, anything that is not a letter or digit),
lower-to-upper camel changes (`getCustomer`), acronym ends (`XMLParser` is XML + Parser) and letter/digit changes
(`INT2327` is INT + 2327). The "compact" form is the words concatenated, so `INT2327`, `INT-2327` and `int_2327` are
equal and `getcust` is a prefix of the compact form of `getCustomerDetails`. Field weights: name (display name) >
qualified name > package > description (type name is the lowest).

## Scoring tiers (higher wins; the best tier per record counts)

| Score | Tier |
|---|---|
| 10000 | exact name (case-insensitive) |
| 9800 | exact name after normalisation (`INT2327` vs `INT-2327`) |
| 9000 | exact qualified name |
| 8000+ | compact name prefix (`getcust`), bonus for coverage |
| 7000+ | match starting at a word boundary (`details` in `getCustomerDetails`); multi-word queries where each query word is a prefix of a name word, any order |
| 6000+ | one query word split into 2-4 pieces (each >= 2 chars) that are prefixes of distinct name words in any order (`ordval` -> `validateOrder`) |
| 5100+ | plain substring of the compact name |
| 4200-4990 | in-order subsequence on the name, bonus for word starts and runs, penalty for gaps (`custdet`); needs >= 3 chars and span <= 3 x length + 4 |
| 3900/3800/3700 | substring of qualified name / namespace (prefix, inside, normalised) (`com.mycomp`) |
| ~3000-2700 | typo tolerance: bounded optimal-string-alignment (Damerau-Levenshtein) distance to a name word or name prefix; limit 1 edit for 4-7 chars, 2 for >= 8, none below 4 |
| 1500 / 1000 / 800 | package contains query / description contains query / artifact type name matches |

Multi-word queries first try the compact form above; otherwise every query word must match somewhere (name word prefix
100, name substring 85, qualified name 50, typo 45, package 25, description 12, type 8) and the score is
`600 + 64 x average` (+150 if all words are name prefixes in query order). Bonuses are kept below the gap to the next tier, so exact > prefix > word
boundary > subsequence > typo always holds. Non-alphanumeric-only queries fall back to a raw substring match.

## Ordering, limit, highlights

Ties: score desc, display name (case-insensitive), type id, qualified name, profile id, package: deterministic
regardless of input order. A bounded heap keeps the top `limit` (no sort of all matches); `totalMatches` counts all.
`MatchRange`s are computed only for the returned items: NAME / QUALIFIED_NAME / PACKAGE / DESCRIPTION, half-open,
adjacent characters merged (`INT-2327` for `INT2327` yields `[0,3)` and `[4,8)`). Type matches have no range.

## Performance design

Per immutable `ArtifactIndex` (weak, identity keyed cache; `prepare(index)` can warm it) the engine keeps the record
array and three 64-bit character masks per record (name; qualified name + namespace; all text incl. package,
description, type). A query first rejects records whose masks lack the query letters (allowing the typo budget), then
applies the filters, then scores with reusable scratch buffers (no per-record allocation for lower-casing). Cancellation
is polled every 4096 records; a cancelled search returns the partial result with `isCancelled()`.

Measured with `SearchPerformanceTest` (500,000 synthetic records, 14 queries x 5 warm rounds, JDK 17, one Apple laptop,
**this machine only**): first-use data build about 0.13 s; warm p50 about 67 ms, p95 about 155 ms, worst about 160 ms
(single thread; short very common queries such as `a` and `adapter` are the slowest). The test asserts only p95 < 1 s.
