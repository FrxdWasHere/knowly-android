# Fixture corpus — shared web/Android contracts

Synthetic, deterministic fixtures pinning Knowly backup-v2 behaviour and
learning-engine golden vectors, generated from Knowly web at commit
`e12f1dcb55b5db10fb2dc82e4a006f632bce8afe` (see `manifest.json` provenance).
No real user data; media is a 1px transparent PNG data URL.

- `F-01`…`F-17` — backup fixtures: valid (all 9 question types), minimal,
  empty, legacy v1, corrupt, future/missing version, damaged envelope,
  lying/missing manifest, damaged internals, Potato leak, media
  duplication, large 500-card, hostile, round-trip master, leniency garbage.
  Each entry in `manifest.json` records SHA-256, byte size, what the web
  parser did, and what Android must do (`androidExpected`).
- `golden-vectors.json` — grading (all 9 types), similarity, SRS, XP,
  level, streak, seeded shuffle, partial-credit vectors. Verified against
  real web modules: 144/144 checks pass (`verification-results.json`).
- `backup-expectations.json` — expected Android outcomes per fixture.
- `generate_*.py`, `verify.ts` — generators/verifier for provenance.
  Regenerating is a contract change, reviewed as such.
- `verify_manifest.py` — CI hash check. Run it before tests:

```sh
python3 fixtures/verify_manifest.py
```

Rules: neither web nor Android may edit a fixture to make an implementation
pass. Android deviations from web behaviour (Potato stripped, manifest
recomputed, true byteSize, total parser) are named in the manifest notes
and `docs/ARCHITECTURE.md`.
