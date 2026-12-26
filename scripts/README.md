# scripts/

- `gen_catalog.py` — builds `catalog.json` (schema v1) from `catalog_data/` into `crates/cb-catalog/catalog/catalog.json` and `app/src/main/assets/catalog.json`; verifies SHA-256 against `catalog.sha256` (`--check`).
- `catalog_data/catalog_*.tsv` — technologies (71 languages + 10 platforms). Columns are separated by `§` (U+00A7); lists inside a column by ` ; `; versions by ` ~ `; version fields by `¦` (U+00A6).
- `catalog_data/graphics.json`, `kernels.json` — graphics APIs (6) and kernel descriptions (5).
- `gen_refdata.py` — independent Python implementation of kernel spec v1, writes `tests/refdata.json` and `tests/refdata.tsv` (cross-engine reference digests).
- `ci_report.sh` — posts errors + tail of a CI log to an issue (used by workflows on failure).

All generated files are verified in CI: Rust, C and Kotlin engines must reproduce the same digests.

Note: `.github/workflows/bootstrap.yml` is a one-shot helper that unpacks a SHA-256-pinned source pack; it is deleted after the initial import.

CI trigger note: pushes made by `GITHUB_TOKEN` (bootstrap commits, keystore bootstrap) do not start new workflow runs; a user-authored commit is needed to re-run CI on the applied tree.
