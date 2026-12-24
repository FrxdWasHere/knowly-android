# Notices and carve-outs

The MIT licence in `LICENSE` covers the **source code** in this repository.

The following are **not** licensed under MIT and all rights are reserved by
Frederic Liam De Guzman:

- The **Knowly name, logo, and brand identity** (see `TRADEMARK.md`).
- **Sample/demo study content** and any bundled course/deck content, unless a
  file explicitly states its own licence. The Android demo profile uses a
  small, freshly authored sample; the Knowly web sample profile is not part
  of this repository and is not MIT-licensed by inclusion anywhere.
- Screenshots, store/listing artwork, and other brand assets, unless stated.

Third-party dependencies keep their own licences (permissive: MIT / ISC /
BSD-2-Clause / Apache-2.0 / OFL-1.1 for fonts). A generated
third-party-notices file/SBOM is produced for releases from the Gradle
dependency graph plus the bundled assets declared in
`scripts/release/generate_sbom.py` (validated against the tree, full
licence texts copied from the shipped `assets/licenses/` files); do not
hand-edit licence lists — they drift.

Fonts: Space Grotesk, DM Sans, and JetBrains Mono are bundled under the
SIL Open Font License 1.1. A subset of Noto Sans Math Regular (Greek and
math symbols, embedded in printed PDFs) is likewise bundled under the
SIL Open Font License 1.1. Icons derived from Lucide are ISC-licensed
with notice (MIT for the Feather-derived portions).
