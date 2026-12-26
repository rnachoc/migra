# Frozen advisories for the golden tests

`advisories.jsonl` is a small part of the [OSV](https://osv.dev) database for Maven, downloaded on 2026-12-26 from
`https://osv-vulnerabilities.storage.googleapis.com/Maven/all.zip`. It holds only the advisories about libraries of the
golden targets, and only the fields that OSV-Scanner needs to match a version.

The advisories come from the [GitHub Advisory Database](https://github.com/advisories), licensed under
[CC-BY 4.0](https://creativecommons.org/licenses/by/4.0/). The texts of the advisories were removed.

The golden tests use this file because the real database changes every day. An analysis of a real application uses the
real one (`make osv-database`). Never use this file to decide whether a library is safe.

`fixture.py` cuts the file out of a full database and packs it for the scanner.
