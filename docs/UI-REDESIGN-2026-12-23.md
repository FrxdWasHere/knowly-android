# UI redesign — 2026-12-23 (Fred: "layout itself cramped")

Before screenshots: `knowly-android-screenshots-49ba0f0` (sidebar era).
Critique that drove the redesign:

- The 72dp sidebar rail stole content width on every tab root, so
  cards wrapped tall, titles broke mid-phrase, and every screen felt
  squeezed against the rail. **Fix: bottom bar** (Home/Review/
  Library/Import/More, Import its own item), full content width back.
- Competing cards everywhere: stat tiles, KPI cards, tile grids all
  shouting at once. **Fix: one clear primary action per screen**,
  stats merged into calm summary strips, lighter rows, fewer boxes.
- Tight gutters/padding (16dp) and section gaps (24dp) packed
  sections together. **Fix: 20dp phone gutter, 20dp card padding,
  32dp section gaps**, airier page headers.
- Study: question, options, and Check competed in one column.
  **Fix: quiet progress, focused stem, airy option rows, pinned
  uncrowded primary action.**
- Reader: text ran edge-to-edge beside the rail. **Fix: centred
  reading column (~680dp max), generous block spacing.**
- Create/Forge: equal-weight choices. **Fix: clear primary create
  action, sectioned forms with breathing room.**
- 200% text: bottom-bar labels ellipsized. **Fix: label scale capped
  at 1.3x, semantics unchanged; adaptive columns by width/font scale.**

Inspo images were layout/density reference only — no data, values,
or assets taken. Paper & Ink identity unchanged. Features, data,
callbacks, testTags, and EN/FIL parity preserved.
